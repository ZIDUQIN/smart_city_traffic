package com.smartcity.traffic.voice.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析出的购票意图。语音链路里始终不出现 passengerId——选了"几张"不等于选了"谁"。
 */
public class VoiceIntent {

    private String fromStation;

    private String toStation;

    /** yyyy-MM-dd */
    private String travelDate;

    /** SECOND_CLASS / FIRST_CLASS / BUSINESS */
    private String seatPreference;

    /**
     * "什么时候走"：null（没说）/ EARLIEST / ASAP / MORNING / AFTERNOON / EVENING / HH:mm。
     * ASAP 的含义是"当前时刻之后最近的一趟"，与 EARLIEST（当天第一趟）不是一回事。
     */
    private String departTimePreference;

    private Integer passengerCount;

    /**
     * 时段是模型猜出来的（用户只说了"后晌"这类模糊话）。
     *
     * <p>只影响播报语气：猜的就要说出来"我按下午给您找"，让用户有机会否掉，
     * 不能当成用户的原话直接推荐。</p>
     */
    private boolean departTimeGuessed;

    /** rule：全部由规则得到；rule+model：模型补齐过缺失字段 */
    private String parserSource;

    /**
     * 规则没拿到、但可以用软默认先顶上的字段名：date / count / seat / departTime。
     *
     * <p>合并时用它判断“这个字段用户是否已经明确说过”：不在列表里才允许模型补，
     * 在列表里就保持规则结果。它不参与下单；缺 from / to 不在这里，那属于必须让用户补的硬缺口。</p>
     */
    private List<String> missingFields = new ArrayList<>();

    public String getFromStation() {
        return fromStation;
    }

    public void setFromStation(String fromStation) {
        this.fromStation = fromStation;
    }

    public String getToStation() {
        return toStation;
    }

    public void setToStation(String toStation) {
        this.toStation = toStation;
    }

    public String getTravelDate() {
        return travelDate;
    }

    public void setTravelDate(String travelDate) {
        this.travelDate = travelDate;
    }

    public String getSeatPreference() {
        return seatPreference;
    }

    public void setSeatPreference(String seatPreference) {
        this.seatPreference = seatPreference;
    }

    public String getDepartTimePreference() {
        return departTimePreference;
    }

    public void setDepartTimePreference(String departTimePreference) {
        this.departTimePreference = departTimePreference;
    }

    public Integer getPassengerCount() {
        return passengerCount;
    }

    public void setPassengerCount(Integer passengerCount) {
        this.passengerCount = passengerCount;
    }

    public boolean isDepartTimeGuessed() {
        return departTimeGuessed;
    }

    public void setDepartTimeGuessed(boolean departTimeGuessed) {
        this.departTimeGuessed = departTimeGuessed;
    }

    public String getParserSource() {
        return parserSource;
    }

    public void setParserSource(String parserSource) {
        this.parserSource = parserSource;
    }

    public List<String> getMissingFields() {
        return missingFields;
    }

    public void setMissingFields(List<String> missingFields) {
        this.missingFields = missingFields == null ? new ArrayList<>() : missingFields;
    }
}
