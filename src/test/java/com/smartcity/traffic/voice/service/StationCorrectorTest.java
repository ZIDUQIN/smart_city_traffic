package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.dto.RemainResponse;
import com.smartcity.traffic.dto.StationVO;
import com.smartcity.traffic.dto.TrainSearchVO;
import com.smartcity.traffic.service.TicketService;
import com.smartcity.traffic.voice.dto.CorrectionResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 站名纠错算法回归：用真实的 61 个站名，配一个可控的"通车表"。
 *
 * <p>重点不是"分数等于几"，而是三件事：方言同音能不能落到对站、
 * 同城多站分不开时会不会强制点选、缺站时会不会静默默认。</p>
 */
class StationCorrectorTest {

    private static final LocalDate DATE = LocalDate.of(2026, 11, 18);

    private StationCorrector corrector;

    private final Set<String> routes = new HashSet<>();

    @BeforeEach
    void setUp() {
        List<StationVO> stations = VoiceTestSupport.stations();
        // 通车表：只认这几条。西安（非西安北）到北京西故意设为不通车，
        // 用来验证"文本像"不够、"业务成立"才是硬证据的判定顺序。
        routes.add("西安北→北京西");
        routes.add("北京西→西安北");
        routes.add("北京南→西安北");
        routes.add("西安北→北京南");
        // 上海方向只有上海虹桥通车，上海松江不通车：给 09 号那个整词同音用例留出判定依据
        routes.add("西安北→上海虹桥");

        VoiceTestSupport.StubTicketService ticket = new VoiceTestSupport.StubTicketService(stations, routes);
        StationIndex index = new StationIndex(ticket);
        corrector = new StationCorrector(index, ticket);
    }

    @Test
    @DisplayName("方言同音：西岸/北金西 应落到 西安北/北京西")
    void correctDialectHomophone() {
        CorrectionResult r = corrector.correct("从西岸去北金西", DATE);

        List<String> fromNames = names(r.getCandidates().getFrom());
        List<String> toNames = names(r.getCandidates().getTo());

        assertThat(fromNames).contains("西安北");
        assertThat(toNames).contains("北京西");
        // 北京西 必须是第一候选，否则"北金西"的识别就错了
        assertThat(r.getCandidates().getTo().get(0).getStationName()).isEqualTo("北京西");
        assertThat(r.getCandidates().getTo().get(0).getScore()).isGreaterThanOrEqualTo(0.85);
    }

    @Test
    @DisplayName("同城多站靠车次反查定下来，且不打扰用户")
    void correctByRouteProbe() {
        CorrectionResult r = corrector.correct("从西岸去北金西", DATE);

        // "西安"分数可能比"西安北"高，但西安到北京西不通车，只有西安北通车
        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("北京西");
        assertThat(r.isNeedConfirm()).isFalse();
        assertThat(r.getMissing()).isEmpty();
    }

    @Test
    @DisplayName("说的是完整站名：直接采用，不能再让用户点一次")
    void exactStationNameAuto() {
        CorrectionResult r = corrector.correct("从西安北去北京西", DATE);

        // 用户说的就是真实站名，系统必须认得出来，
        // 不能因为"西安"这个 2 字前缀把同城三站顶成并列而反过来追问用户
        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("北京西");
        assertThat(r.isNeedConfirm()).isFalse();
        assertThat(r.getMissing()).isEmpty();
    }

    @Test
    @DisplayName("只说目的地：出发站必须问，不能默认")
    void missingFromStation() {
        CorrectionResult r = corrector.correct("去北京", DATE);

        assertThat(r.getMissing()).contains("from");
        assertThat(r.isNeedConfirm()).isTrue();
        assertThat(r.getChosenFrom()).isNull();
    }

    @Test
    @DisplayName("同城两站都通车且分数接近：必须强制点选")
    void ambiguousSameCity() {
        CorrectionResult r = corrector.correct("从西安北去北京", DATE);

        List<String> toNames = names(r.getCandidates().getTo());
        assertThat(toNames).contains("北京南", "北京西");
        assertThat(r.isNeedConfirm()).isTrue();
    }

    @Test
    @DisplayName("完全听不出来：不给候选，直接进入兜底")
    void nothingRecognized() {
        CorrectionResult r = corrector.correct("随便说说", DATE);

        assertThat(r.isNeedConfirm()).isTrue();
        assertThat(r.getChosenFrom()).isNull();
        assertThat(r.getChosenTo()).isNull();
    }

    @Test
    @DisplayName("整词同音错字：上海红桥 必须定到 上海虹桥，不能被 上海 这 2 字前缀拉成并列")
    void wholeNameTypoBeatsShortPrefix() {
        CorrectionResult r = corrector.correct("从西安北去上海红桥", DATE);

        // "上海"只占"上海虹桥"的一半，不该拿它当证据；
        // 真正对上的是"上海红桥"整词（红/虹同音），所以第一候选必须是上海虹桥
        assertThat(r.getCandidates().getTo().get(0).getStationName()).isEqualTo("上海虹桥");
        assertThat(r.getChosenTo()).isEqualTo("上海虹桥");
        assertThat(r.isNeedConfirm()).isFalse();
    }

    @Test
    @DisplayName("倒装语序：去上海，从西安北走 → 两头都能定下来")
    void invertedOrder() {
        CorrectionResult r = corrector.correct("去上海，从西安北走", DATE);

        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("上海虹桥");
        assertThat(r.getMissing()).isEmpty();
        assertThat(r.isNeedConfirm()).isFalse();
    }

    @Test
    @DisplayName("片段带动作词：从西安北走，去北京西 → 走 不能进站名")
    void particleTrimmed() {
        CorrectionResult r = corrector.correct("从西安北走，去北京西", DATE);

        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("北京西");
    }

    @Test
    @DisplayName("没有从字：西安北走，去上海 也要能切出出发地")
    void headBeforeQu() {
        CorrectionResult r = corrector.correct("西安北走，去上海", DATE);

        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("上海虹桥");
    }

    @Test
    @DisplayName("只说从哪儿走：缺的是到达站，不能把整句当目的地")
    void fromOnly() {
        CorrectionResult r = corrector.correct("从西安北", DATE);

        assertThat(r.getMissing()).contains("to").doesNotContain("from");
        assertThat(r.isNeedConfirm()).isTrue();
    }

    @Test
    @DisplayName("方言代称：省城 → 西安，再由通车反查定到西安北")
    void cityAlias() {
        CorrectionResult r = corrector.correct("从省城走，去北京西", DATE);

        // 代称只展开到城市，具体哪个站仍由"哪条线真通车"决定
        assertThat(names(r.getCandidates().getFrom())).contains("西安北");
        assertThat(r.getChosenFrom()).isEqualTo("西安北");
        assertThat(r.getChosenTo()).isEqualTo("北京西");
    }

    private List<String> names(List<com.smartcity.traffic.voice.dto.StationCandidate> candidates) {
        return candidates.stream()
                .map(com.smartcity.traffic.voice.dto.StationCandidate::getStationName)
                .collect(Collectors.toList());
    }

}
