package com.smartcity.traffic.voice.llm;

/**
 * 模型对"这一句话"的理解结果。
 *
 * <p>站名只给<b>原话片段</b>，不给站名——片段必须能在原话里原样找到，
 * 对站名库由规则完成，模型编不出来。</p>
 *
 * @param fromSlot       出发地片段，如"北边那个站"；没说就是 null
 * @param toSlot         目的地片段
 * @param dateLabel      TODAY / TOMORROW / DAY_AFTER / IN_3_DAYS / yyyy-MM-dd
 * @param departTime     EARLIEST / ASAP / MORNING / AFTERNOON / EVENING / HH:mm
 * @param passengerCount 1..5
 * @param seatPreference SECOND_CLASS / FIRST_CLASS / BUSINESS
 * @param askField       它认为下一步该问的项：from / to / departTime / seat
 * @param askText        它组织的一句问话，必须短、口语
 * @param why            一句话理由，只进日志
 */
public record DialogTurn(
        String fromSlot,
        String toSlot,
        String dateLabel,
        String departTime,
        Integer passengerCount,
        String seatPreference,
        String askField,
        String askText,
        String why) {
}
