package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceInterpretRequest;
import com.smartcity.traffic.voice.dto.VoiceSession;
import com.smartcity.traffic.voice.llm.DialogTurn;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Set;

/**
 * 把三方信息合成一份意图：用户点选 &gt; 规则听清的原话 &gt; 模型这轮听懂的。
 *
 * <p>规则不是"兜底"：原话里明明说了"明天""俩人""一等座"，这四个字就是最硬的证据，
 * 模型再说别的也不该把它盖掉。模型负责的是规则听不出来的那部分——"后晌""儿个""带上娃"。
 * 所有模型给的字段都要过一遍校验，不合法的单条丢弃、不报错；
 * 用户已经明确说过的字段，后面的"没说"不会把它改回默认值。</p>
 */
@Component
public class IntentMerger {

    private static final Set<String> SEATS = Set.of("SECOND_CLASS", "FIRST_CLASS", "BUSINESS");

    private static final Set<String> TIMES = Set.of("EARLIEST", "ASAP", "MORNING", "AFTERNOON", "EVENING");

    private static final int MAX_TICKETS = 5;

    /** 合并结果：意图 + 这轮可以拿去匹配站名的两个原话片段 */
    public record Merged(VoiceIntent intent, String fromSlot, String toSlot) {
    }

    public Merged merge(VoiceSession session, VoiceInterpretRequest request, DialogTurn turn,
                        VoiceIntent rule, LocalDate today, int windowDays, String cleaned) {

        VoiceIntent intent = session.getIntent();

        // 1. 日期：前端点选 > 规则听清的原话 > 模型标签；都没有就保持会话里原来那天
        LocalDate picked = iso(request.getTravelDate());
        if (picked != null) {
            intent.setTravelDate(picked.toString());
            session.setDateExplicit(true);
        } else if (explicit(rule, "date")) {
            intent.setTravelDate(rule.getTravelDate());
            session.setDateExplicit(true);
        } else if (turn != null && turn.dateLabel() != null) {
            LocalDate d = toDate(turn.dateLabel(), today);
            if (d != null && inWindow(d, today, windowDays)) {
                intent.setTravelDate(d.toString());
                session.setDateExplicit(true);
            }
        }
        if (blank(intent.getTravelDate())) {
            intent.setTravelDate(today.toString());
        }

        // 2. 人数：说过就不再问、也不再改
        if (!session.isCountExplicit()) {
            if (explicit(rule, "count")) {
                intent.setPassengerCount(rule.getPassengerCount());
                session.setCountExplicit(true);
            } else {
                Integer count = turn == null ? null : turn.passengerCount();
                if (count != null && count >= 1 && count <= MAX_TICKETS) {
                    intent.setPassengerCount(count);
                    session.setCountExplicit(true);
                }
            }
        }

        // 3. 席别：白名单外的值一律不认
        if (!session.isSeatExplicit()) {
            if (explicit(rule, "seat")) {
                intent.setSeatPreference(rule.getSeatPreference());
                session.setSeatExplicit(true);
            } else {
                String seat = turn == null ? null : seat(turn.seatPreference());
                if (seat != null) {
                    intent.setSeatPreference(seat);
                    session.setSeatExplicit(true);
                }
            }
        }

        // 4. 时段：模型猜的要打标，播报得交代"我按几点找"
        if (!session.isTimeExplicit()) {
            if (explicit(rule, "departTime")) {
                intent.setDepartTimePreference(rule.getDepartTimePreference());
                intent.setDepartTimeGuessed(false);
                session.setTimeExplicit(true);
            } else {
                String time = turn == null ? null : time(turn.departTime());
                if (time != null) {
                    intent.setDepartTimePreference(time);
                    intent.setDepartTimeGuessed(true);
                    session.setTimeExplicit(true);
                }
            }
        }

        // 5. 站名片段：必须能在原话里原样找到，模型编不出来
        String fromSlot = slot(turn == null ? null : turn.fromSlot(), cleaned);
        String toSlot = slot(turn == null ? null : turn.toSlot(), cleaned);
        if (fromSlot != null && fromSlot.equals(toSlot)) {
            fromSlot = null;
        }

        intent.setParserSource(turn == null ? "rule" : "rule+model");
        return new Merged(intent, fromSlot, toSlot);
    }

    private boolean explicit(VoiceIntent rule, String field) {
        return rule != null && rule.getMissingFields() != null && !rule.getMissingFields().contains(field);
    }

    private String slot(String raw, String cleaned) {
        if (raw == null || raw.isBlank() || cleaned == null) {
            return null;
        }
        String s = raw.trim();
        return cleaned.contains(s) ? s : null;
    }

    private String seat(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toUpperCase();
        return SEATS.contains(s) ? s : null;
    }

    private String time(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim().toUpperCase();
        if (TIMES.contains(s)) {
            return s;
        }
        if (s.matches("\\d{2}:\\d{2}")) {
            int hour = Integer.parseInt(s.substring(0, 2));
            int minute = Integer.parseInt(s.substring(3, 5));
            if (hour <= 23 && minute <= 59) {
                return s;
            }
        }
        return null;
    }

    private LocalDate iso(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private LocalDate toDate(String label, LocalDate today) {
        String value = label.trim().toUpperCase();
        switch (value) {
            case "TODAY":
                return today;
            case "TOMORROW":
                return today.plusDays(1);
            case "DAY_AFTER":
                return today.plusDays(2);
            case "IN_3_DAYS":
                return today.plusDays(3);
            default:
                return iso(value);
        }
    }

    private boolean inWindow(LocalDate date, LocalDate today, int windowDays) {
        return !date.isBefore(today) && !date.isAfter(today.plusDays(Math.max(1, windowDays) - 1));
    }

    private boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
