package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.dto.StationVO;
import com.smartcity.traffic.voice.dto.CorrectionResult;
import com.smartcity.traffic.voice.dto.StationCandidate;
import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceInterpretRequest;
import com.smartcity.traffic.voice.dto.VoiceSession;
import com.smartcity.traffic.voice.llm.DialogTurn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全链路场景回归：规则解析 → 模型理解（假模型）→ 合并 → 站名纠错。
 *
 * <p>验证的是"老人说一句方言，系统最后摆出什么"，每条都会打印一行结论。</p>
 */
class VoiceChainScenarioTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 18);

    private final IntentParser parser = new IntentParser();

    private final IntentMerger merger = new IntentMerger();

    private StationCorrector corrector;

    private final Set<String> routes = new HashSet<>();

    @BeforeEach
    void setUp() {
        List<StationVO> stations = VoiceTestSupport.stations();
        routes.add("西安北→北京西");
        routes.add("北京西→西安北");
        routes.add("西安北→北京南");
        routes.add("西安北→上海虹桥");

        VoiceTestSupport.StubTicketService ticket = new VoiceTestSupport.StubTicketService(stations, routes);
        corrector = new StationCorrector(new StationIndex(ticket), ticket);
    }

    private record Chain(VoiceIntent intent, CorrectionResult correction, boolean modelUsed,
                         List<String> fromNames, List<String> toNames) {
    }

    private Chain run(String text, DialogTurn turn) {
        VoiceSession session = new VoiceSession();
        session.setToday(TODAY);
        session.getIntent().setTravelDate(TODAY.toString());
        session.getIntent().setPassengerCount(1);
        session.getIntent().setSeatPreference("SECOND_CLASS");

        VoiceIntent rule = parser.parse(text, TODAY);
        IntentMerger.Merged merged = merger.merge(
                session, new VoiceInterpretRequest(), turn, rule, TODAY, 7, text);
        CorrectionResult correction = corrector.correct(text, TODAY, merged.fromSlot(), merged.toSlot());

        Chain chain = new Chain(merged.intent(), correction, turn != null,
                plain(correction.getCandidates().getFrom()),
                plain(correction.getCandidates().getTo()));
        print(text, chain);
        return chain;
    }

    private void print(String text, Chain c) {
        System.out.printf(
                "[场景] %s%n  日期=%s 人数=%s 席别=%s 时段=%s 调模型=%s%n"
                        + "  出发=%s 到达=%s 需确认=%s 缺=%s%n  出发候选=%s 到达候选=%s%n",
                text, c.intent.getTravelDate(), c.intent.getPassengerCount(),
                c.intent.getSeatPreference(), c.intent.getDepartTimePreference(), c.modelUsed,
                c.correction.getChosenFrom(), c.correction.getChosenTo(),
                c.correction.isNeedConfirm(), c.correction.getMissing(),
                display(c.correction.getCandidates().getFrom()),
                display(c.correction.getCandidates().getTo()));
    }

    private List<String> plain(List<StationCandidate> candidates) {
        List<String> out = new ArrayList<>();
        for (StationCandidate c : candidates) {
            out.add(c.getStationName());
        }
        return out;
    }

    private List<String> display(List<StationCandidate> candidates) {
        List<String> out = new ArrayList<>();
        for (StationCandidate c : candidates) {
            double score = c.getScore() == null ? 0 : c.getScore();
            out.add(c.getStationName() + "(" + String.format("%.2f", score) + ")");
        }
        return out;
    }

    @Test
    @DisplayName("场景1 说法完整：两条方言错字都能定下来，不打扰用户")
    void completeSentence() {
        Chain c = run("从西岸去北金西", null);
        assertThat(c.correction.getChosenFrom()).isEqualTo("西安北");
        assertThat(c.correction.getChosenTo()).isEqualTo("北京西");
        assertThat(c.correction.isNeedConfirm()).isFalse();
        assertThat(c.modelUsed).isFalse();
    }

    @Test
    @DisplayName("场景2 只说目的地：追问出发站，不默认、不查票")
    void destOnly() {
        Chain c = run("我要去西安", null);
        assertThat(c.correction.getMissing()).contains("from");
        assertThat(c.correction.isNeedConfirm()).isTrue();
        assertThat(c.correction.getChosenFrom()).isNull();
    }

    @Test
    @DisplayName("场景3 只说城市名：上海虹桥要能选中，不能被'上海'两字拉成并列")
    void cityOnlySh() {
        Chain c = run("从西安北去上海", null);
        assertThat(c.toNames).contains("上海虹桥");
        assertThat(c.correction.getChosenTo()).isEqualTo("上海虹桥");
        assertThat(c.correction.isNeedConfirm()).isFalse();
    }

    @Test
    @DisplayName("场景4 同城两站都通车：摆两个给人点，模型一律不介入站名")
    void ambiguousCityBothReachable() {
        Chain c = run("从西安北去北京", new DialogTurn(null, null, null, null, null, null,
                null, null, "席别乱填"));
        assertThat(c.toNames).contains("北京西", "北京南");
        assertThat(c.correction.isNeedConfirm()).isTrue();
        // 分不开就不算定：chosen 留空，交给用户点
        assertThat(c.correction.getChosenTo()).isNull();
    }

    @Test
    @DisplayName("场景5 模糊时段：模型把'后晌'补成 AFTERNOON，日期仍按当天")
    void fuzzyTimeFilledByModel() {
        Chain c = run("我老伴后晌走，从西安北去北京西",
                new DialogTurn(null, null, null, "AFTERNOON", null, null, null, null, "后晌=下午"));
        assertThat(c.modelUsed).isTrue();
        assertThat(c.intent.getDepartTimePreference()).isEqualTo("AFTERNOON");
        assertThat(c.intent.isDepartTimeGuessed()).isTrue();
        assertThat(c.intent.getTravelDate()).isEqualTo(TODAY.toString());
        assertThat(c.correction.getChosenTo()).isEqualTo("北京西");
    }

    @Test
    @DisplayName("场景6 '后天'规则已认：日期不被模型改口")
    void explicitDateImmutable() {
        Chain c = run("后天我老伴去北京，从西安北走",
                new DialogTurn(null, null, "TODAY", null, null, null, null, null, null));
        assertThat(c.intent.getTravelDate()).isEqualTo(TODAY.plusDays(2).toString());
    }

    @Test
    @DisplayName("场景7 人数没说：模型补 2 人可接受，9 人越界丢弃")
    void countFilledAndGuarded() {
        Chain ok = run("我老伴带上孩子，从西安北去北京西",
                new DialogTurn(null, null, null, null, 2, null, null, null, "带着孩子=2人"));
        assertThat(ok.intent.getPassengerCount()).isEqualTo(2);

        Chain bad = run("我老伴带上孩子，从西安北去北京西",
                new DialogTurn(null, null, null, null, 9, null, null, null, "乱填"));
        assertThat(bad.intent.getPassengerCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("场景8 席别说得很清楚：模型改不动")
    void explicitSeatImmutable() {
        Chain c = run("我老伴要一等座，从西安北去北京西",
                new DialogTurn(null, null, null, null, null, "SECOND_CLASS", null, null, null));
        assertThat(c.intent.getSeatPreference()).isEqualTo("FIRST_CLASS");
    }

    @Test
    @DisplayName("场景9 完全听不出来：不给候选，也不瞎猜")
    void nothing() {
        Chain c = run("随便说说", null);
        assertThat(c.correction.getChosenFrom()).isNull();
        assertThat(c.correction.getChosenTo()).isNull();
        assertThat(c.correction.isNeedConfirm()).isTrue();
    }

    @Test
    @DisplayName("场景10 倒装语序：去上海，从西安北走 → 直接出结果，不追问")
    void invertedOrder() {
        Chain c = run("去上海，从西安北走", null);
        assertThat(c.correction.getChosenFrom()).isEqualTo("西安北");
        assertThat(c.correction.getChosenTo()).isEqualTo("上海虹桥");
        assertThat(c.correction.isNeedConfirm()).isFalse();
    }

    @Test
    @DisplayName("场景11 只说到哪儿：追问出发地，并把已知那半句复述出来")
    void askDeparture() {
        Chain c = run("我要去上海", null);
        assertThat(c.correction.getMissing()).contains("from");
        assertThat(c.correction.getChosenFrom()).isNull();
        assertThat(c.toNames).contains("上海虹桥");

        VoiceSpeechBuilder speech = new VoiceSpeechBuilder();
        assertThat(speech.askDeparture("上海虹桥")).isEqualTo("到上海虹桥，您从哪儿上车？");
        assertThat(speech.askArrival("西安北")).isEqualTo("从西安北，您要到哪儿？");
    }

    @Test
    @DisplayName("场景12 模型给的原话片段：'省城'按代称展开成西安，再由通车反查定站")
    void slotFromModel() {
        Chain c = run("我从省城走，去北京西",
                new DialogTurn("省城", "北京西", null, null, null, null, null, null, null));
        // 代称只展开到城市，具体哪个站由"哪条线真通车"决定，不是把模型的话直接当站名
        assertThat(c.correction.getChosenFrom()).isEqualTo("西安北");
        assertThat(c.correction.getChosenTo()).isEqualTo("北京西");
        assertThat(c.correction.isNeedConfirm()).isFalse();
    }
}
