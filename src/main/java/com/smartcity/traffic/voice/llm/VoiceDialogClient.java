package com.smartcity.traffic.voice.llm;

import com.smartcity.traffic.voice.config.VoiceProperties;
import com.smartcity.traffic.voice.dto.VoiceIntent;
import com.smartcity.traffic.voice.dto.VoiceSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * 每轮对话的"理解"：这句话新增了什么信息，下一句该怎么问。
 *
 * <p><b>边界</b>：模型不判断站名，只摘原话片段；不做日期算术，只给标签；
 * 不下单、不查票、不判断有没有票。它理解，代码认证。</p>
 *
 * <p><b>失败即降级</b>：超时、401、返回不合法一律返回 null，
 * 调用方退回纯规则路径，用户听到的话不变。</p>
 */
@Component
public class VoiceDialogClient {

    private static final Logger log = LoggerFactory.getLogger(VoiceDialogClient.class);

    /** 追问项只有这四个，模型越界一律丢弃——"问什么"不能交给它 */
    private static final Set<String> ASK_FIELDS = Set.of("from", "to", "departTime", "seat");

    /** 一句追问的字数上限：超过这个长度就不像口头话，退回模板 */
    private static final int MAX_ASK_TEXT = 20;

    private static final String SYSTEM = """
            你是火车站售票窗口的老售票员，正在帮一位不识字、只会说方言的老人买票。

            你只做两件事：
            1. 听懂这一句话里新说了什么；
            2. 组织下一句追问。

            铁律：
            1. 站名只给"原话片段"：用户怎么说的就怎么抄（"北边那个站""省城"都行），
               绝对不许写库里的站名，不许判断一个城市有几个站，没说就填 null。
            2. 已知字段不要重复抽。用户这轮没提的，一律 null，不要拿旧信息充数。
            3. 日期只给标签，不要做日期算术：TODAY / TOMORROW / DAY_AFTER / IN_3_DAYS / yyyy-MM-dd。
            4. 人数只能是 1 到 5 的整数，听不准就 null。
            5. 席别只输出 SECOND_CLASS / FIRST_CLASS / BUSINESS；说"便宜/省钱/随便/都行"就填 SECOND_CLASS。
            6. 时刻只输出 EARLIEST / ASAP / MORNING / AFTERNOON / EVENING / HH:mm。
            7. askField 只能填 from / to / departTime / seat 之一，什么都不缺就 null；
               askText 是一句对老人说的话，不超过 20 字，不要书面语，不要重复上一轮问过的原话。
            8. 只输出 JSON，不要任何解释性文字。
            """;

    private final ObjectProvider<ChatClient.Builder> builderProvider;

    private final VoiceProperties properties;

    private volatile ChatClient chatClient;

    public VoiceDialogClient(ObjectProvider<ChatClient.Builder> builderProvider, VoiceProperties properties) {
        this.builderProvider = builderProvider;
        this.properties = properties;
    }

    /**
     * 读一轮对话。
     *
     * @return 模型的理解；未启用、调用失败或返回不合法时返回 null
     */
    public DialogTurn read(String text, LocalDate today, VoiceSession session) {
        if (!properties.getLlm().isEnabled()) {
            return null;
        }
        ChatClient client = client();
        if (client == null) {
            log.debug("没有可用的对话模型，本轮走规则");
            return null;
        }

        try {
            CompletableFuture<DialogTurn> future = CompletableFuture.supplyAsync(() ->
                    client.prompt()
                            .system(SYSTEM)
                            .user(prompt(text, today, session))
                            .call()
                            .entity(DialogTurn.class));

            DialogTurn turn = future.get(
                    Math.max(1, properties.getLlm().getTimeoutSeconds()), TimeUnit.SECONDS);
            turn = sanitize(turn);
            if (turn != null) {
                log.info("对话理解：from={}, to={}, date={}, time={}, count={}, seat={}, ask={}, why={}",
                        turn.fromSlot(), turn.toSlot(), turn.dateLabel(), turn.departTime(),
                        turn.passengerCount(), turn.seatPreference(), turn.askField(), turn.why());
            }
            return turn;
        } catch (Exception e) {
            // 超时 / 401 / 返回不是合法 JSON 都走这里：当作模型没说话，规则继续
            log.warn("对话模型调用失败，本轮退回规则：{}", e.toString());
            return null;
        }
    }

    private ChatClient client() {
        if (chatClient != null) {
            return chatClient;
        }
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        if (builder != null) {
            chatClient = builder.build();
        }
        return chatClient;
    }

    /**
     * 启动后空跑一次。
     *
     * <p>第一次调用要付 TLS 建连和连接池初始化的成本（实测 2.8 秒），
     * 这笔钱不该让老人开口第一句来付。异步执行，失败只记 debug，不影响启动。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        if (!properties.getLlm().isEnabled()) {
            return;
        }
        CompletableFuture.runAsync(() -> {
            long start = System.currentTimeMillis();
            try {
                ChatClient client = client();
                if (client == null) {
                    return;
                }
                client.prompt().system("只回一个字").user("好").call().content();
                log.info("对话模型预热完成：{}ms", System.currentTimeMillis() - start);
            } catch (Exception e) {
                // 没配 key / 网络不通都在这里：预热失败不影响业务，真正调用时照旧降级
                log.debug("对话模型预热失败，按需降级：{}", e.toString());
            }
        });
    }

    /**
     * 模型偶尔会越界（例如自己决定问"几个人"）或把追问写成一长句。
     * 这里只做丢弃，不改写：宁可退回模板，也不把模型的话原样念给老人。
     */
    static DialogTurn sanitize(DialogTurn turn) {
        if (turn == null) {
            return null;
        }
        String ask = turn.askField() == null ? null : turn.askField().trim();
        boolean askOk = ask == null || ask.isEmpty() || ASK_FIELDS.contains(ask);
        if (!askOk) {
            log.debug("模型给了非法追问项 {}，整句丢弃", ask);
            return new DialogTurn(turn.fromSlot(), turn.toSlot(), turn.dateLabel(), turn.departTime(),
                    turn.passengerCount(), turn.seatPreference(), null, null, turn.why());
        }
        String text = turn.askText() == null ? null : turn.askText().trim();
        if (text != null && text.length() > MAX_ASK_TEXT) {
            log.debug("模型追问太长（{} 字），退回模板", text.length());
            return new DialogTurn(turn.fromSlot(), turn.toSlot(), turn.dateLabel(), turn.departTime(),
                    turn.passengerCount(), turn.seatPreference(), ask, null, turn.why());
        }
        if (ask == null || ask.isEmpty()) {
            return new DialogTurn(turn.fromSlot(), turn.toSlot(), turn.dateLabel(), turn.departTime(),
                    turn.passengerCount(), turn.seatPreference(), null, null, turn.why());
        }
        return turn;
    }

    private String prompt(String text, LocalDate today, VoiceSession session) {
        VoiceIntent intent = session.getIntent();
        StringBuilder sb = new StringBuilder(512);
        sb.append("今天是 ").append(today).append("（").append(weekday(today)).append("）。\n\n");
        sb.append("这轮用户原话：").append(text).append("\n\n");

        sb.append("这场对话里已经确定的（不要再抽一遍）：\n");
        known(sb, "出发站", intent.getFromStation());
        known(sb, "到达站", intent.getToStation());
        known(sb, "日期", session.isDateExplicit() ? intent.getTravelDate() : null);
        known(sb, "人数", session.isCountExplicit() ? String.valueOf(intent.getPassengerCount()) : null);
        known(sb, "席别", session.isSeatExplicit() ? intent.getSeatPreference() : null);
        known(sb, "时刻", session.isTimeExplicit() ? intent.getDepartTimePreference() : null);
        known(sb, "上一轮问的是", session.getLastAsked());

        sb.append("""

                请只抽这一句话里新增的信息，其余 null。
                输出 JSON：{"fromSlot":"原话片段或 null","toSlot":"原话片段或 null","dateLabel":"标签或 null","departTime":"标签或 null","passengerCount":整数或 null,"seatPreference":"标签或 null","askField":"from/to/departTime/seat 或 null","askText":"一句问话或 null","why":"一句话理由"}
                """);
        return sb.toString();
    }

    private void known(StringBuilder sb, String name, String value) {
        if (value != null && !value.isBlank()) {
            sb.append("- ").append(name).append("：").append(value).append("\n");
        }
    }

    private String weekday(LocalDate date) {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[date.getDayOfWeek().getValue() - 1];
    }
}
