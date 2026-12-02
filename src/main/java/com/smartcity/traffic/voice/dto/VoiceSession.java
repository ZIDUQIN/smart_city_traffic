package com.smartcity.traffic.voice.dto;

import java.time.LocalDate;

/**
 * 一次语音会话：这轮之前已经确定下来的东西。
 *
 * <p>没有它，每句话都要当成全新的一句，模型只能看见一句话，
 * 也就只能做填空；有了它，模型才知道“还缺什么、刚才问过什么”。</p>
 */
public class VoiceSession {

    private String sessionId;

    /** 会话开始那天的服务器日期，整个会话不漂移 */
    private LocalDate today;

    /** 已经确定的购票意图（站点、日期、人数、席别、时段） */
    private VoiceIntent intent = new VoiceIntent();

    /** 用户明确说过日期，之后的“没说”不能把它改回默认值 */
    private boolean dateExplicit;

    /** 用户明确说过人数 */
    private boolean countExplicit;

    /** 用户明确说过席别（说了“一等座”或“随便”都算表过态） */
    private boolean seatExplicit;

    /** 用户明确说过几点走 */
    private boolean timeExplicit;

    /** 上一轮问的是哪一项，避免同一句追问连着问两遍 */
    private String lastAsked;

    private int turns;

    public boolean stationMissing() {
        return blank(intent.getFromStation()) || blank(intent.getToStation());
    }

    private boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public LocalDate getToday() {
        return today;
    }

    public void setToday(LocalDate today) {
        this.today = today;
    }

    public VoiceIntent getIntent() {
        return intent;
    }

    public void setIntent(VoiceIntent intent) {
        this.intent = intent;
    }

    public boolean isDateExplicit() {
        return dateExplicit;
    }

    public void setDateExplicit(boolean dateExplicit) {
        this.dateExplicit = dateExplicit;
    }

    public boolean isCountExplicit() {
        return countExplicit;
    }

    public void setCountExplicit(boolean countExplicit) {
        this.countExplicit = countExplicit;
    }

    public boolean isSeatExplicit() {
        return seatExplicit;
    }

    public void setSeatExplicit(boolean seatExplicit) {
        this.seatExplicit = seatExplicit;
    }

    public boolean isTimeExplicit() {
        return timeExplicit;
    }

    public void setTimeExplicit(boolean timeExplicit) {
        this.timeExplicit = timeExplicit;
    }

    public String getLastAsked() {
        return lastAsked;
    }

    public void setLastAsked(String lastAsked) {
        this.lastAsked = lastAsked;
    }

    public int getTurns() {
        return turns;
    }

    public void setTurns(int turns) {
        this.turns = turns;
    }
}
