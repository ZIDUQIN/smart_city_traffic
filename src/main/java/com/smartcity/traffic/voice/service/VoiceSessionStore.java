package com.smartcity.traffic.voice.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.smartcity.traffic.voice.dto.VoiceSession;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 会话暂存：一次购票对话的上下文，10 分钟没人说话就丢。
 *
 * <p>放本机内存而不是 Redis：语音会话只活几分钟，丢了最多重说一句；
 * 多实例部署时同一会话必须落在同一台（粘性会话），这条写在设计文档里。</p>
 */
@Component
public class VoiceSessionStore {

    private final Cache<String, VoiceSession> cache = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(10))
            .maximumSize(10_000)
            .build();

    /**
     * 取会话：前端带回来的 id 已过期就按新会话重开，但沿用同一个 id，
     * 免得前端每轮都要换号。
     *
     * <p>缓存键拼上用户 id：会话号是前端传的，只能是"这个人的第几场对话"，
     * 不能成为读别人行程的钥匙。</p>
     */
    public VoiceSession of(Long userId, String sessionId, LocalDate today) {
        String id = sessionId == null || sessionId.isBlank() ? newId() : sessionId;
        String key = key(userId, id);
        VoiceSession existing = cache.getIfPresent(key);
        if (existing != null) {
            return existing;
        }
        VoiceSession created = new VoiceSession();
        created.setSessionId(id);
        created.setToday(today);
        created.getIntent().setTravelDate(today.toString());
        created.getIntent().setPassengerCount(1);
        created.getIntent().setSeatPreference("SECOND_CLASS");
        return created;
    }

    public void save(Long userId, VoiceSession session) {
        if (session != null && session.getSessionId() != null) {
            cache.put(key(userId, session.getSessionId()), session);
        }
    }

    private String key(Long userId, String sessionId) {
        return (userId == null ? 0L : userId) + "|" + sessionId;
    }

    private String newId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
