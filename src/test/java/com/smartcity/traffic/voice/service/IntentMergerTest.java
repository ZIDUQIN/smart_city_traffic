package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceInterpretRequest;
import com.smartcity.traffic.voice.dto.VoiceSession;
import com.smartcity.traffic.voice.llm.DialogTurn;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 合并规则：用户点选 &gt; 规则听清的原话 &gt; 模型；模型给的每个值都要过校验。
 * 基准日固定 2026-11-18（周三）。
 */
class IntentMergerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 18);

    private final IntentParser parser = new IntentParser();

    private final IntentMerger merger = new IntentMerger();

    private VoiceSession session() {
        VoiceSession s = new VoiceSession();
        s.setToday(TODAY);
        s.getIntent().setTravelDate(TODAY.toString());
        s.getIntent().setPassengerCount(1);
        s.getIntent().setSeatPreference("SECOND_CLASS");
        return s;
    }

    private IntentMerger.Merged merge(VoiceSession s, String text, String pick, DialogTurn turn) {
        VoiceInterpretRequest request = new VoiceInterpretRequest();
        request.setTravelDate(pick);
        VoiceIntent rule = parser.parse(text, TODAY);
        return merger.merge(s, request, turn, rule, TODAY, 7, text);
    }

    @Test
    @DisplayName("日期：模型只给标签，换算在本地做")
    void dateLabel() {
        VoiceSession s = session();
        IntentMerger.Merged m = merge(s, "我老伴走", null,
                new DialogTurn(null, null, "TOMORROW", null, null, null, null, null, "明儿个"));

        assertThat(m.intent().getTravelDate()).isEqualTo(TODAY.plusDays(1).toString());
        assertThat(s.isDateExplicit()).isTrue();
    }

    @Test
    @DisplayName("日期：前端点选的优先级高于模型")
    void pickWins() {
        VoiceSession s = session();
        VoiceInterpretRequest request = new VoiceInterpretRequest();
        request.setTravelDate("2026-11-21");
        VoiceIntent rule = parser.parse("明天走", TODAY);
        IntentMerger.Merged m = merger.merge(s, request,
                new DialogTurn(null, null, "TOMORROW", null, null, null, null, null, null),
                rule, TODAY, 7, "明天走");

        assertThat(m.intent().getTravelDate()).isEqualTo("2026-11-21");
    }

    @Test
    @DisplayName("日期：超出窗口的标签丢弃，会话里那天不变")
    void dateOutOfWindow() {
        VoiceSession s = session();
        IntentMerger.Merged m = merge(s, "我老伴走", null,
                new DialogTurn(null, null, "2027-03-01", null, null, null, null, null, null));

        assertThat(m.intent().getTravelDate()).isEqualTo(TODAY.toString());
    }

    @Test
    @DisplayName("人数：1..5 才收，越界丢弃")
    void countRange() {
        assertThat(merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, null, 3, null, null, null, null))
                .intent().getPassengerCount()).isEqualTo(3);

        assertThat(merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, null, 9, null, null, null, null))
                .intent().getPassengerCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("席别：白名单外不认，大小写不敏感")
    void seatWhitelist() {
        assertThat(merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, null, null, "first_class", null, null, null))
                .intent().getSeatPreference()).isEqualTo("FIRST_CLASS");

        assertThat(merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, null, null, "VIP", null, null, null))
                .intent().getSeatPreference()).isEqualTo("SECOND_CLASS");
    }

    @Test
    @DisplayName("时段：标签与 HH:mm 都收，非法值丢弃")
    void timeWhitelist() {
        VoiceIntent ok = merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, "AFTERNOON", null, null, null, null, null)).intent();
        assertThat(ok.getDepartTimePreference()).isEqualTo("AFTERNOON");
        assertThat(ok.isDepartTimeGuessed()).isTrue();

        assertThat(merge(session(), "我老伴走", null,
                new DialogTurn(null, null, null, "25:99", null, null, null, null, null))
                .intent().getDepartTimePreference()).isNull();
    }

    @Test
    @DisplayName("站名片段：必须在原话里原样出现，编的片段丢弃")
    void slotsMustExist() {
        IntentMerger.Merged real = merge(session(), "我要去省城", null,
                new DialogTurn("省城", null, null, null, null, null, null, null, null));
        assertThat(real.fromSlot()).isEqualTo("省城");

        IntentMerger.Merged fake = merge(session(), "我要去省城", null,
                new DialogTurn("西安北", null, null, null, null, null, null, null, null));
        assertThat(fake.fromSlot()).isNull();
    }

    @Test
    @DisplayName("用户已经说过的字段，模型改不动")
    void explicitWins() {
        VoiceSession s = session();
        s.setSeatExplicit(true);
        s.getIntent().setSeatPreference("FIRST_CLASS");

        IntentMerger.Merged m = merge(s, "我老伴走", null,
                new DialogTurn(null, null, null, null, null, "SECOND_CLASS", null, null, null));

        assertThat(m.intent().getSeatPreference()).isEqualTo("FIRST_CLASS");
    }

    @Test
    @DisplayName("模型没说话：规则照常填日期、人数、席别")
    void ruleFallback() {
        IntentMerger.Merged m = merge(session(), "后天俩人一等座", null, null);

        assertThat(m.intent().getTravelDate()).isEqualTo(TODAY.plusDays(2).toString());
        assertThat(m.intent().getPassengerCount()).isEqualTo(2);
        assertThat(m.intent().getSeatPreference()).isEqualTo("FIRST_CLASS");
    }
}
