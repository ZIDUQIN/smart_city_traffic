package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.CorrectionResult;
import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceInterpretRequest;
import com.smartcity.traffic.voice.dto.VoiceSession;
import com.smartcity.traffic.voice.llm.DialogTurn;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多轮对话回归：按 Controller 的顺序把 解析 → 模型 → 合并 → 站名 → 追问 串一遍。
 *
 * <p>验证的是"这一轮问什么、下一轮还缺什么"，不是某个方法的返回值。</p>
 */
class VoiceConversationTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 18);

    private final IntentParser parser = new IntentParser();

    private final IntentMerger merger = new IntentMerger();

    private final AskPlanner planner = new AskPlanner();

    private StationCorrector corrector;

    private VoiceSession session;

    private String lastAsk;

    @BeforeEach
    void setUp() {
        Set<String> routes = new HashSet<>();
        routes.add("西安北→北京西");
        routes.add("西安北→北京南");
        List<com.smartcity.traffic.dto.StationVO> stations = VoiceTestSupport.stations();
        VoiceTestSupport.StubTicketService ticket = new VoiceTestSupport.StubTicketService(stations, routes);
        corrector = new StationCorrector(new StationIndex(ticket), ticket);

        session = new VoiceSession();
        session.setToday(TODAY);
        session.getIntent().setTravelDate(TODAY.toString());
        session.getIntent().setPassengerCount(1);
        session.getIntent().setSeatPreference("SECOND_CLASS");
    }

    /** 一轮：和 Controller 里同一套顺序（解析 → 合并 → 站名 → 决定问什么） */
    private void turn(String text, DialogTurn turn) {
        VoiceIntent rule = parser.parse(text, TODAY);
        VoiceInterpretRequest request = new VoiceInterpretRequest();
        IntentMerger.Merged merged = merger.merge(session, request, turn, rule, TODAY, 7, text);

        String fromSlot = merged.fromSlot() != null ? merged.fromSlot() : merged.intent().getFromStation();
        String toSlot = merged.toSlot() != null ? merged.toSlot() : merged.intent().getToStation();
        CorrectionResult correction = corrector.correct(text, TODAY, fromSlot, toSlot);

        // 和 Controller 同序：本轮认出来的 > 会话里已经定的
        String from = correction.getChosenFrom() != null
                ? correction.getChosenFrom() : merged.intent().getFromStation();
        String to = correction.getChosenTo() != null
                ? correction.getChosenTo() : merged.intent().getToStation();
        merged.intent().setFromStation(from);
        merged.intent().setToStation(to);

        lastAsk = planner.next(session);
    }

    @Test
    @DisplayName("四轮补齐：只说到哪儿 → 出发地 → 站名并列 → 时段")
    void fillByAsking() {
        // 第 1 轮：只说目的地
        turn("我要去北京", null);
        assertThat(lastAsk).isEqualTo("from");
        assertThat(session.getIntent().getFromStation()).isNull();

        // 第 2 轮：用户补出发地（模型摘出片段）
        turn("西安北", new DialogTurn("西安北", null, null, null, null, null, null, null, null));
        assertThat(session.getIntent().getFromStation()).isEqualTo("西安北");
        assertThat(session.getIntent().getToStation()).isNull();
        assertThat(lastAsk).isEqualTo("to");

        // 第 3 轮：用户只说了城市，北京西/北京南都通车 → 必须让他点
        turn("北京", new DialogTurn(null, "北京", null, null, null, null, null, null, null));
        assertThat(session.getIntent().getToStation()).isNull();
        assertThat(lastAsk).isEqualTo("to");

        // 第 4 轮：点了北京西 → 站名齐，接着问时段
        turn("北京西", new DialogTurn(null, "北京西", null, null, null, null, null, null, null));
        assertThat(session.getIntent().getToStation()).isEqualTo("北京西");
        assertThat(lastAsk).isEqualTo("departTime");
    }

    @Test
    @DisplayName("一句话说全：站名、时段、人数、席别都到齐，不再追问")
    void oneShot() {
        turn("后天从西安北去北京西，后晌走，俩人一等座",
                new DialogTurn("西安北", "北京西", "DAY_AFTER", "AFTERNOON", 2, "FIRST_CLASS",
                        null, null, "一句话说全"));

        assertThat(session.getIntent().getFromStation()).isEqualTo("西安北");
        assertThat(session.getIntent().getToStation()).isEqualTo("北京西");
        assertThat(session.getIntent().getTravelDate()).isEqualTo(TODAY.plusDays(2).toString());
        assertThat(session.getIntent().getDepartTimePreference()).isEqualTo("AFTERNOON");
        assertThat(session.getIntent().getPassengerCount()).isEqualTo(2);
        assertThat(lastAsk).isNull();
    }

    @Test
    @DisplayName("模型没说话：规则仍然能把站名和时段理出来")
    void ruleOnly() {
        turn("从西安北去北京西，下午三点走", null);

        assertThat(session.getIntent().getFromStation()).isEqualTo("西安北");
        assertThat(session.getIntent().getToStation()).isEqualTo("北京西");
        assertThat(session.getIntent().getDepartTimePreference()).isEqualTo("15:00");
        assertThat(session.isTimeExplicit()).isTrue();
    }
}
