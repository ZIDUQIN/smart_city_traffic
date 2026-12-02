package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceSession;
import org.springframework.stereotype.Component;

/**
 * 下一句该问什么。顺序固定：站名 → 时段 → 席别。
 *
 * <p>人数不问：默认一个人，播报里念出来让用户自己改。
 * 问的顺序由代码定，不交给模型——它能决定"怎么问"，但不能决定"问什么"，
 * 否则同一场对话可能被问成一张表单。</p>
 */
@Component
public class AskPlanner {

    /** @return from / to / departTime / seat；什么都不缺返回 null */
    public String next(VoiceSession session) {
        VoiceIntent intent = session.getIntent();
        if (blank(intent.getFromStation())) {
            return "from";
        }
        if (blank(intent.getToStation())) {
            return "to";
        }
        if (!session.isTimeExplicit() && intent.getDepartTimePreference() == null) {
            return "departTime";
        }
        if (!session.isSeatExplicit()) {
            return "seat";
        }
        return null;
    }

    private boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
