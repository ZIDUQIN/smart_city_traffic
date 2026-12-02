package com.smartcity.traffic.voice.llm;

import com.smartcity.traffic.voice.config.VoiceProperties;
import com.smartcity.traffic.voice.dto.VoiceSession;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真模型联调（默认跳过）。
 *
 * <p>跑法：设置 DEEPSEEK_API_KEY 与 VOICE_LLM_LIVE=1 后执行
 * {@code mvn -Dtest=VoiceDialogLiveTest test}。</p>
 *
 * <p>测的是"每轮对话到底能不能用"：JSON 是否合法、字段是否抽对、2 秒超时够不够。</p>
 */
class VoiceDialogLiveTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    private static final String BASE_URL = "https://api.deepseek.com/v1";

    /** 语料：覆盖说得全、只说一半、方言词、听不出来四类 */
    private static final String[][] CASES = {
            {"我要去北京", "只说目的地"},
            {"西安北", "补出发地"},
            {"后天从西安北去北京西，后晌走，俩人一等座", "一句话说全"},
            {"我老伴儿带上娃，明儿个从省城走", "方言＋人数靠猜"},
            {"这周五去成都东 一张", "星期＋人数"},
            {"快点儿，最近的一趟，从宝鸡到西安", "赶时间"},
            {"从宝鸡到西安，坐头等", "席别"},
            {"随便说说", "什么都听不出来"}
    };

    private static String key() {
        String key = System.getProperty("live.key");
        if (key == null || key.isBlank()) {
            key = System.getenv("DEEPSEEK_API_KEY");
        }
        return key;
    }

    private static boolean enabled() {
        return "1".equals(System.getenv("VOICE_LLM_LIVE")) && key() != null;
    }

    private static VoiceDialogClient client(int timeoutSeconds) {
        String key = key();
        System.out.println("[LIVE] key length = " + (key == null ? 0 : key.length()));

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .model("deepseek-chat")
                .baseUrl(BASE_URL)
                .apiKey(key)
                .timeout(Duration.ofSeconds(30))
                .build();
        OpenAiChatModel model = OpenAiChatModel.builder().options(options).build();

        ObjectProvider<ChatClient.Builder> provider = new ObjectProvider<>() {
            @Override
            public ChatClient.Builder getObject() {
                return ChatClient.builder(model);
            }
        };
        VoiceProperties properties = new VoiceProperties();
        properties.getLlm().setEnabled(true);
        properties.getLlm().setTimeoutSeconds(timeoutSeconds);
        return new VoiceDialogClient(provider, properties);
    }

    private static VoiceSession session() {
        VoiceSession session = new VoiceSession();
        session.setSessionId("live");
        session.setToday(TODAY);
        session.getIntent().setTravelDate(TODAY.toString());
        session.getIntent().setPassengerCount(1);
        session.getIntent().setSeatPreference("SECOND_CLASS");
        return session;
    }

    @Test
    @DisplayName("真模型：8 句话的理解质量与耗时")
    void understand() {
        Assumptions.assumeTrue(enabled(), "未开启真模型联调");

        VoiceDialogClient client = client(15);
        int ok = 0;
        long total = 0;
        long max = 0;

        for (String[] c : CASES) {
            long start = System.currentTimeMillis();
            DialogTurn turn = client.read(c[0], TODAY, session());
            long cost = System.currentTimeMillis() - start;
            total += cost;
            max = Math.max(max, cost);
            if (turn != null) {
                ok++;
            }
            System.out.printf("[LIVE] %-4s %5dms %-14s %s%n",
                    turn == null ? "MISS" : "OK", cost, c[1], c[0]);
            if (turn != null) {
                System.out.printf("       from=%s to=%s date=%s time=%s count=%s seat=%s ask=%s text=%s why=%s%n",
                        turn.fromSlot(), turn.toSlot(), turn.dateLabel(), turn.departTime(),
                        turn.passengerCount(), turn.seatPreference(), turn.askField(), turn.askText(), turn.why());
            }
        }

        System.out.printf("[LIVE] 成功 %d/%d，平均 %dms，最慢 %dms%n",
                ok, CASES.length, total / CASES.length, max);
        assertThat(ok).isGreaterThanOrEqualTo(6);
    }

    @Test
    @DisplayName("真模型：生产配置的 3 秒超时能接住几句")
    void threeSecondTimeout() {
        Assumptions.assumeTrue(enabled(), "未开启真模型联调");

        VoiceDialogClient client = client(3);
        int ok = 0;
        for (int i = 0; i < 4; i++) {
            long start = System.currentTimeMillis();
            DialogTurn turn = client.read(CASES[i][0], TODAY, session());
            long cost = System.currentTimeMillis() - start;
            if (turn != null) {
                ok++;
            }
            System.out.printf("[3S] %-4s %5dms %s%n", turn == null ? "MISS" : "OK", cost, CASES[i][0]);
        }
        System.out.printf("[3S] 成功 %d/4%n", ok);
        assertThat(ok).isGreaterThanOrEqualTo(2);
    }
}
