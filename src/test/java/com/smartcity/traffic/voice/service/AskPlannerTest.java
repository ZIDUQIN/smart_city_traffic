package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.VoiceSession;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 问什么、按什么顺序问：站名 → 时段 → 席别，人数不问。
 */
class AskPlannerTest {

    private final AskPlanner planner = new AskPlanner();

    private VoiceSession session(String from, String to, boolean time, boolean seat) {
        VoiceSession s = new VoiceSession();
        s.getIntent().setFromStation(from);
        s.getIntent().setToStation(to);
        s.setTimeExplicit(time);
        s.setSeatExplicit(seat);
        return s;
    }

    @Test
    @DisplayName("缺站名先问站名，站名顺序是出发地在前")
    void stationFirst() {
        assertThat(planner.next(session(null, null, false, false))).isEqualTo("from");
        assertThat(planner.next(session("西安北", null, false, false))).isEqualTo("to");
    }

    @Test
    @DisplayName("站名齐了先问时段，再问席别")
    void timeThenSeat() {
        assertThat(planner.next(session("西安北", "北京西", false, false))).isEqualTo("departTime");
        assertThat(planner.next(session("西安北", "北京西", true, false))).isEqualTo("seat");
    }

    @Test
    @DisplayName("都齐了就不再问")
    void nothingLeft() {
        assertThat(planner.next(session("西安北", "北京西", true, true))).isNull();
    }

    @Test
    @DisplayName("人数永远不主动问")
    void neverAsksCount() {
        VoiceSession s = session("西安北", "北京西", true, true);
        s.setCountExplicit(false);
        assertThat(planner.next(s)).isNull();
    }
}
