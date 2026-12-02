package com.smartcity.traffic.voice.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模型输出过滤：越界的追问项和过长的追问句不能流到用户耳朵里。
 */
class VoiceDialogSanitizeTest {

    private DialogTurn turn(String askField, String askText) {
        return new DialogTurn("西安北", null, null, null, null, null, askField, askText, "理由");
    }

    @Test
    @DisplayName("合规的追问原样保留")
    void validKept() {
        DialogTurn t = VoiceDialogClient.sanitize(turn("from", "您从哪儿上车？"));

        assertThat(t.askField()).isEqualTo("from");
        assertThat(t.askText()).isEqualTo("您从哪儿上车？");
    }

    @Test
    @DisplayName("模型自己问人数：追问项的字段和话一起丢掉")
    void invalidAskDropped() {
        DialogTurn t = VoiceDialogClient.sanitize(turn("passengerCount", "您几位一起走？"));

        assertThat(t.askField()).isNull();
        assertThat(t.askText()).isNull();
        // 业务字段不能跟着被丢
        assertThat(t.fromSlot()).isEqualTo("西安北");
    }

    @Test
    @DisplayName("追问句超过 20 字：只丢话，保留要问的项，让模板补上")
    void longTextDropped() {
        String longText = "您慢慢说，我想知道您打算从哪个车站上车，这样我好帮您查车次";
        DialogTurn t = VoiceDialogClient.sanitize(turn("from", longText));

        assertThat(t.askField()).isEqualTo("from");
        assertThat(t.askText()).isNull();
    }

    @Test
    @DisplayName("没说缺什么：追问句也不该单独留下")
    void emptyAskCleared() {
        DialogTurn t = VoiceDialogClient.sanitize(turn(null, "您从哪儿上车？"));

        assertThat(t.askField()).isNull();
        assertThat(t.askText()).isNull();
    }
}
