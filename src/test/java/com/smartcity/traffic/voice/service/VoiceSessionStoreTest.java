package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.VoiceSession;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 会话号的归属：id 是前端传的，必须和用户绑在一起。
 */
class VoiceSessionStoreTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 18);

    private final VoiceSessionStore store = new VoiceSessionStore();

    @Test
    @DisplayName("同一个用户带同一个号：拿回同一场对话")
    void sameUserSameSession() {
        VoiceSession first = store.of(7L, "abc", TODAY);
        first.getIntent().setFromStation("西安北");
        store.save(7L, first);

        VoiceSession again = store.of(7L, "abc", TODAY);
        assertThat(again.getIntent().getFromStation()).isEqualTo("西安北");
    }

    @Test
    @DisplayName("换个人拿同一个号：拿不到别人的行程")
    void otherUserCannotReuseId() {
        VoiceSession mine = store.of(7L, "abc", TODAY);
        mine.getIntent().setToStation("北京西");
        store.save(7L, mine);

        VoiceSession other = store.of(8L, "abc", TODAY);
        assertThat(other.getIntent().getToStation()).isNull();
    }

    @Test
    @DisplayName("没带号：发一个新号，前端下一轮带回来即可")
    void blankIdGetsNewOne() {
        VoiceSession session = store.of(7L, null, TODAY);
        assertThat(session.getSessionId()).isNotBlank();
        assertThat(session.getIntent().getTravelDate()).isEqualTo(TODAY.toString());
        assertThat(session.getIntent().getPassengerCount()).isEqualTo(1);
    }
}
