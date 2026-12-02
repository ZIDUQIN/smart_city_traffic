package com.smartcity.traffic.voice.service;

import com.smartcity.traffic.voice.dto.CorrectionResult;
import com.smartcity.traffic.voice.dto.DirectionalCandidates;
import com.smartcity.traffic.voice.dto.StationCandidate;
import com.smartcity.traffic.service.TicketService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 站名纠错：把"西岸""北金西"这种方言误识别的片段落到真实站名上。
 *
 * <p>五步固定顺序：切方向 → 打分 → 定日期（外部传入）→ 车次反查 → 分档决策。
 * 反查放在决策前，是为了把"文本像"升级成"业务成立"：同城两个站分数接近时，
 * 哪条线真通车就往哪边定，这是人耳听不出、只有系统能算出来的证据。</p>
 */
@Component
public class StationCorrector {

    private static final Logger log = LoggerFactory.getLogger(StationCorrector.class);

    /** 从A / 自A / 由A：片段到标点或"到去往"为止 */
    private static final Pattern FROM_SLOT = Pattern.compile("(?:从|自|由)\\s*([^，,。；;、到去往]+)");

    /** 到B / 去B / 往B：片段到标点或"从自由"为止 */
    private static final Pattern TO_SLOT = Pattern.compile("(?:到|去|往)\\s*([^，,。；;、从自由]+)");

    /** 没有"从"时，把"到/去/往"前面那截当出发地："西安北走，去上海" */
    private static final Pattern HEAD_BEFORE = Pattern.compile("(.+?)\\s*(?:到|去|往)\\s*(.+)");

    /** 片段两端要剥掉的口头词：老人说"从西安北走"，"走"不是站名的一部分 */
    private static final String[] TRIM_HEAD = {
            "请问", "咱们", "我们", "我想", "我要", "我", "俺", "想", "要", "准备", "打算", "现在", "先", "就"};

    private static final String[] TRIM_TAIL = {
            "走", "出发", "上车", "坐车", "坐", "那边", "这边", "吧", "啊", "呀", "呢", "了", "的", "先", "就"};

    /** 低于这个分不进候选列表，直接当"没听出来" */
    private static final double MIN_CANDIDATE = 0.40;

    /** 自动采用门槛 */
    private static final double AUTO_SCORE = 0.85;

    /** 与次高分的差距低于这个值就算"分不开"，交给用户点 */
    private static final double AUTO_GAP = 0.05;

    /**
     * 模糊匹配的分数上限。必须低于精确命中的 1.0：
     * 否则说了"西安北"，2 字窗口"西安"就先把同城的西安东/西安西一起顶到 1.0，
     * 三个站完全并列，系统反而分不出用户说的是哪个站。
     */
    private static final double FUZZY_CAP = 0.94;

    /**
     * 窗口覆盖率下限：匹配到的字数至少占站名的这个比例，这个窗口才算证据。
     *
     * <p>挡的是"上海"对上"上海虹桥/上海松江"这种：2 个字只占 4 字站名的一半，
     * 却因为"完全相同"加成 + 城市加成冲到和整词匹配一样的 0.94，
     * 结果上海红桥这种整词说法反而被两个"上海"前缀压成并列、系统不敢定站。
     * 0.6 让"西安"对"西安北"(0.67) 仍然有效，只掐掉"半截字对整站名"。</p>
     */
    private static final double MIN_WINDOW_COVERAGE = 0.6;

    /** 每个方向最多保留几个候选 */
    private static final int MAX_CANDIDATES = 5;

    /** 每个方向参与反查的候选数，最多 3×3 = 9 次查票 */
    private static final int PROBE_LIMIT = 3;

    /**
     * "唯一通车"也要文本分够高才自动采用。
     *
     * <p>反查是排除法，不是证实法：它只能说明候选里哪一组在业务上成立，
     * 不能证明用户说的就是这一组。0.55 太低——一个八竿子打不着的站，
     * 只因为"全库只有它通"就被顶上来，用户会拿到一张去错地方的票。
     * 抬到 0.75：同城近似（"咸阳"→"咸阳秦都" 0.88、"西安"→"西安北" 0.94）仍然通过，
     * 很明显不像的退回让用户点，点错了也是他自己的选择。</p>
     */
    private static final double UNIQUE_ADOPT_MIN = 0.75;

    /**
     * 说中了城市名（"咸阳"）时给该城市各站的分数。
     *
     * <p>压在 FUZZY_CAP 之下：它是"这个城市有这几个站"的补充信息，
     * 不该盖过用户实际说出站名（"咸阳北"）时拿到的更高分。</p>
     */
    private static final double CITY_SCORE = 0.88;

    /**
     * 固定代称：老人不说城市名，说"省城""京城"。
     *
     * <p>只在整段片段完全等于代称时展开，不做包含匹配——"省城"是陕西人对西安的叫法，
     * 换成别的省就不对；这里服务的是本项目的西安场景，宁可少认，不能认错。
     * 展开成城市名后照旧走城市命中 + 车次反查，不直接指定车站。</p>
     */
    private static final Map<String, String> CITY_ALIAS = Map.of(
            "省城", "西安",
            "京城", "北京",
            "魔都", "上海",
            "蓉城", "成都",
            "山城", "重庆",
            "羊城", "广州");

    private final StationIndex stationIndex;

    private final TicketService ticketService;

    public StationCorrector(StationIndex stationIndex, TicketService ticketService) {
        this.stationIndex = stationIndex;
        this.ticketService = ticketService;
    }

    /**
     * @param cleaned 已去掉日期/人数/席别的短句，例如"从西岸去北金西"
     * @param date    用于查票的日期，反查只判"通不通车"，不影响站名正确性
     */
    public CorrectionResult correct(String cleaned, LocalDate date) {
        // 站名只由规则决定。两个站都成立就都摆出来让用户点——
        // 模型在这个环节没有比规则多出任何信息，它只是在并列项里猜一个，
        // 猜错就把本来正确的那个屏蔽掉了。
        return decide(splitDirection(cleaned), date);
    }

    /**
     * 带片段的入口：模型已经从原话里摘出"哪一段是出发地、哪一段是目的地"，
     * 直接拿这两段去匹配，不再猜语序。两个片段都为空时退回自动切分。
     *
     * <p>片段仍然只是"原话里的词"，站名照旧由打分和车次反查决定。</p>
     */
    public CorrectionResult correct(String cleaned, LocalDate date, String fromSlot, String toSlot) {
        String from = clean(fromSlot);
        String to = clean(toSlot);
        if (from == null && to == null) {
            return decide(splitDirection(cleaned), date);
        }
        if (from != null && from.equals(to)) {
            from = null;
        }
        return decide(new Direction(from, to), date);
    }

    private CorrectionResult decide(Direction dir, LocalDate date) {
        CorrectionResult result = new CorrectionResult();
        DirectionalCandidates candidates = new DirectionalCandidates();

        List<StationCandidate> fromC = dir.from == null ? List.of() : score(dir.from);
        List<StationCandidate> toC = dir.to == null ? List.of() : score(dir.to);

        candidates.setFrom(fromC);
        candidates.setTo(toC);
        result.setCandidates(candidates);

        // 一侧"分数够高、又和次高分拉开距离"才算定下来；
        // 另一侧定不定都不影响它——用户补出发地时，到达站不该跟着丢
        String settledFrom = isAuto(fromC) ? fromC.get(0).getStationName() : null;
        String settledTo = isAuto(toC) ? toC.get(0).getStationName() : null;

        if (fromC.isEmpty()) {
            result.getMissing().add("from");
        }
        if (toC.isEmpty()) {
            result.getMissing().add("to");
        }
        if (!result.getMissing().isEmpty()) {
            // 有一头完全没听出来，不查票，直接让用户补；
            // 另一头如果已经听得很准，先记住它，下一轮不用让老人重复说
            result.setChosenFrom(settledFrom);
            result.setChosenTo(settledTo);
            result.setNeedConfirm(true);
            return result;
        }

        Probe probe = probeRoutes(fromC, toC, date);

        StationCandidate f0 = fromC.get(0);
        StationCandidate t0 = toC.get(0);
        boolean top1HasTrain = probe.hasTrain(f0.getStationName(), t0.getStationName());

        if (top1HasTrain) {
            // 同城两站都通车，才需要用户亲自点一下。
            // 第二个候选自己也得像（文本分够高）才算歧义：否则一句"郑州"里混进来的
            // "武汉"（只是音节擦边）会把本来清楚的线路拖成"您说的是哪个站"。
            boolean ambiguousFrom = fromC.size() > 1
                    && gap(fromC) < AUTO_GAP
                    && fromC.get(1).getScore() >= AUTO_SCORE
                    && probe.hasTrain(fromC.get(1).getStationName(), t0.getStationName());
            boolean ambiguousTo = toC.size() > 1
                    && gap(toC) < AUTO_GAP
                    && toC.get(1).getScore() >= AUTO_SCORE
                    && probe.hasTrain(f0.getStationName(), toC.get(1).getStationName());
            // chosen 只有一个含义：这一头定下来了。分不开的那头留空，
            // 调用方据此决定"写进会话"还是"摆候选让用户点"——两个信号不打架
            result.setChosenFrom(ambiguousFrom ? null : f0.getStationName());
            result.setChosenTo(ambiguousTo ? null : t0.getStationName());
            result.setNeedConfirm(ambiguousFrom || ambiguousTo);
            return result;
        }

        // 首选组合不通车，但恰好有一组通车：这是强证据，可以直接采用
        // —— 前提是这组本身的文本分够高，否则"唯一通车"可能只是数据稀疏的巧合
        Hit single = probe.singleHit();
        if (single != null) {
            double minScore = Math.min(scoreOf(single.from, fromC), scoreOf(single.to, toC));
            if (minScore >= UNIQUE_ADOPT_MIN) {
                result.setChosenFrom(single.from);
                result.setChosenTo(single.to);
                result.setNeedConfirm(false);
                log.debug("车次反查纠正站名：{} -> {}, {} -> {}（文本分 {}）",
                        f0.getStationName(), single.from, t0.getStationName(), single.to, minScore);
                return result;
            }
            // 文本分太低：通车不代表说的是这个站，退回让用户点一下
            log.debug("唯一通车但文本分过低（{}），退回点选", minScore);
            result.setChosenFrom(settledFrom);
            result.setChosenTo(settledTo);
            result.setNeedConfirm(true);
            return result;
        }

        if (probe.hitCount() == 0) {
            // 所有组合当天都没车：分数足够高就先用，避免无意义打扰
            boolean bothAuto = isAuto(fromC) && isAuto(toC);
            if (bothAuto) {
                result.setChosenFrom(f0.getStationName());
                result.setChosenTo(t0.getStationName());
                result.setNeedConfirm(false);
            } else {
                result.setChosenFrom(settledFrom);
                result.setChosenTo(settledTo);
                result.setNeedConfirm(true);
            }
            return result;
        }

        // 多组都通车、首选又没有车：只能让用户点
        result.setChosenFrom(settledFrom);
        result.setChosenTo(settledTo);
        result.setNeedConfirm(true);
        return result;
    }

    // ---------------- 方向切分 ----------------

    /**
     * 抽两个槽，不看语序。
     *
     * <p>老人说话四种常见排法都落到同一组 (from, to)：</p>
     * <ul>
     *   <li>从西安北去北京西</li>
     *   <li>去北京，从西安北走（目的地在前）</li>
     *   <li>从西安北走，去北京</li>
     *   <li>西安北到北京西（没有"从"字）</li>
     * </ul>
     *
     * <p>槽里取的是原文片段，不是站名——片段后面照旧交给打分和车次反查，
     * 所以"西安北站""西安北走"这类带尾巴的说法不会漏。</p>
     */
    private Direction splitDirection(String cleaned) {
        String text = cleaned == null ? "" : cleaned.trim();
        if (text.isEmpty()) {
            return new Direction(null, null);
        }

        String from = clean(slot(FROM_SLOT, text));
        String to = clean(slot(TO_SLOT, text));

        if (to == null && from != null) {
            // 只说了"从西安北"，还没说到哪儿
            return new Direction(from, null);
        }

        if (from == null && to != null) {
            // 没有"从"字，但"到/去/往"前面可能挂着出发地
            Matcher head = HEAD_BEFORE.matcher(text);
            if (head.find()) {
                from = clean(head.group(1));
            }
        }

        if (from != null && to != null && from.equals(to)) {
            // 同一截被两个槽抢到，等于只报了一个地名，出发站仍要问
            return new Direction(null, to);
        }
        if (from == null && to == null) {
            // 一个地名都没抽出来：整句当目的地，出发站必须问
            return new Direction(null, clean(text));
        }
        return new Direction(from, to);
    }

    private String slot(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 摘掉片段两端的标点、语气词和动作词。
     *
     * <p>"从西安北走"里的"走"不是站名的一部分，留着会让"西安北"变成一个
     * 谁也不认识的词；剥空就当用户没说，不能拿一个空串去打分。</p>
     */
    private String clean(String s) {
        if (s == null) {
            return null;
        }
        String r = s.trim();
        boolean changed = true;
        while (changed) {
            changed = false;
            String stripped = r.replaceAll("^[\\s，,。.；;、！!？?]+", "")
                    .replaceAll("[\\s，,。.；;、！!？?]+$", "");
            if (!stripped.equals(r)) {
                r = stripped;
                changed = true;
            }
            for (String head : TRIM_HEAD) {
                if (r.startsWith(head)) {
                    r = r.substring(head.length());
                    changed = true;
                }
            }
            for (String tail : TRIM_TAIL) {
                if (r.endsWith(tail)) {
                    r = r.substring(0, r.length() - tail.length());
                    changed = true;
                }
            }
        }
        return r.isEmpty() ? null : r;
    }

    // ---------------- 打分 ----------------

    private List<StationCandidate> score(String segment) {
        // 代称先展开成城市名（"省城"→"西安"），后面的打分、反查、决策全不用特殊处理
        String query = CITY_ALIAS.getOrDefault(segment, segment);

        // 分两桶收集：城市名命中的站必须全部露面，不能被后面的名额截断挤掉；
        // 拼音模糊命中的按分数竞争剩下的名额
        List<StationCandidate> fuzzy = new ArrayList<>();
        List<StationCandidate> cityHits = new ArrayList<>();

        for (StationIndex.Entry e : stationIndex.all()) {
            String name = e.getName();
            // 片段里出现了完整站名：最硬的证据，直接满分并短路。
            // 少了这条，"西安北"会被 2 字窗口"西安"先顶到上限，和西安东/西安西并列，
            // 用户明明说对了站名却还要被追问一次。
            if (name != null && !name.isEmpty() && query.contains(name)) {
                fuzzy.add(new StationCandidate(name, e.getCity(), 1.0, name));
                continue;
            }

            // 城市名命中：说的词里含完整的城市名（"咸阳"）。
            // 该城市下面所有站都要展示——用户说"咸阳"，他不知道咸阳有几个站、
            // 更不知道哪个站有车，只给一部分等于替他瞎猜
            boolean cityHit = e.getCity() != null && e.getCity().length() >= 2
                    && query.contains(e.getCity());

            double best = 0.0;
            String matched = null;
            int maxLen = Math.min(5, query.length());
            for (int len = 2; len <= maxLen; len++) {
                for (int i = 0; i + len <= query.length(); i++) {
                    String sub = query.substring(i, i + len);
                    if (!hasChinese(sub)) {
                        continue;
                    }
                    double v = scoreOne(e, query, sub);
                    if (v > best) {
                        best = v;
                        matched = sub;
                    }
                }
            }

            // 拼音对"咸阳秦都"只有 50% 覆盖率，会被 MIN_WINDOW_COVERAGE 掐成 0 分；
            // 城市名命中时用兜底分把它捞回来
            if (cityHit && CITY_SCORE > best) {
                best = CITY_SCORE;
                matched = e.getCity();
            }

            if (cityHit) {
                cityHits.add(new StationCandidate(name, e.getCity(), round3(best), matched));
            } else if (best >= MIN_CANDIDATE) {
                fuzzy.add(new StationCandidate(name, e.getCity(), round3(best), matched));
            }
        }

        sortByScore(fuzzy);
        sortByScore(cityHits);

        // 城市命中的站全部保留，剩余名额给拼音结果；同名只留一个
        List<StationCandidate> out = new ArrayList<>(cityHits);
        for (StationCandidate c : fuzzy) {
            if (out.size() >= MAX_CANDIDATES) {
                break;
            }
            if (!containsName(out, c.getStationName())) {
                out.add(c);
            }
        }
        sortByScore(out);
        return out.size() > MAX_CANDIDATES ? new ArrayList<>(out.subList(0, MAX_CANDIDATES)) : out;
    }

    /**
     * 候选排序：分数降序，"实际匹配到几个字"多的优先，站名长的优先。
     *
     * <p>"上海红桥"里 上海虹桥 是靠 4 个字全对上，上海松江 只是 2 字前缀"上海"撞上，
     * 两者原始分都封顶了，只能靠匹配长度把更可信的挑出来。</p>
     */
    private void sortByScore(List<StationCandidate> list) {
        list.sort(Comparator.comparingDouble(StationCandidate::getScore).reversed()
                .thenComparingInt(c -> c.getMatchedText() == null ? 0 : -c.getMatchedText().length())
                .thenComparingInt(c -> c.getStationName() == null ? 0 : -c.getStationName().length()));
    }

    private boolean containsName(List<StationCandidate> list, String name) {
        for (StationCandidate c : list) {
            if (c.getStationName() != null && c.getStationName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 单个片段对单个车站打分：在站名上滑同等长度的窗口，取最高分。
     * 片段比站名长时（"北金西西"），截取与站名等长的前段比较。
     */
    private double scoreOne(StationIndex.Entry e, String segment, String sub) {
        String name = e.getName();
        double best = 0.0;

        if (name.length() >= sub.length()) {
            int subLen = sub.length();
            double coverage = (double) subLen / name.length();
            if (coverage < MIN_WINDOW_COVERAGE) {
                return 0.0;
            }
            for (int i = 0; i + subLen <= name.length(); i++) {
                String win = name.substring(i, i + subLen);
                best = Math.max(best, windowScore(e, segment, win, sub, coverage));
            }
        } else {
            String win = sub.substring(0, name.length());
            best = windowScore(e, segment, name, win, 1.0);
        }
        return best;
    }

    private double windowScore(StationIndex.Entry e, String segment, String win, String sub, double coverage) {
        double charSim = charSim(win, sub);
        double pinyinSim = levSim(PinyinUtil.toPinyin(win), PinyinUtil.toPinyin(sub));
        double initialSim = levSim(PinyinUtil.initials(win), PinyinUtil.initials(sub));
        double lenMatch = win.length() == sub.length() ? 1.0 : 0.0;

        double v = 0.50 * charSim
                + 0.22 * pinyinSim
                + 0.13 * initialSim
                + 0.05 * lenMatch
                + 0.10 * coverage;

        if (win.equals(sub)) {
            v += 0.20;
        }
        if (e.getCity() != null && !e.getCity().isBlank() && segment.contains(e.getCity())) {
            v += 0.08;
        }
        // 只用 FUZZY_CAP 封顶：把 1.0 留给"片段里出现了完整站名"，两者之间要留出差距
        return Math.min(FUZZY_CAP, v);
    }

    /** 逐字拼音相似度：长的那个作分母，保证"少了字"和"多了字"都会被扣分 */
    private double charSim(String a, String b) {
        int n = Math.min(a.length(), b.length());
        if (n == 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            sum += syllableSim(PinyinUtil.syllable(a.charAt(i)), PinyinUtil.syllable(b.charAt(i)));
        }
        return sum / Math.max(a.length(), b.length());
    }

    /** 两个音节：完全相同 1.0；一个是另一个的前缀（jin / jing）给 0.8；其余按编辑距离 */
    private double syllableSim(String x, String y) {
        if (x.equals(y)) {
            return 1.0;
        }
        if (x.isEmpty() || y.isEmpty()) {
            return 0.0;
        }
        if (Math.abs(x.length() - y.length()) <= 2 && (x.startsWith(y) || y.startsWith(x))) {
            return 0.8;
        }
        return levSim(x, y);
    }

    private double levSim(String a, String b) {
        if (a.equals(b)) {
            return 1.0;
        }
        int max = Math.max(a.length(), b.length());
        if (max == 0) {
            return 0.0;
        }
        return 1.0 - (double) levenshtein(a, b) / max;
    }

    private int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }

    // ---------------- 决策 ----------------

    private boolean isAuto(List<StationCandidate> candidates) {
        if (candidates.isEmpty()) {
            return false;
        }
        double top = candidates.get(0).getScore();
        if (top < AUTO_SCORE) {
            return false;
        }
        return candidates.size() == 1 || gap(candidates) >= AUTO_GAP;
    }

    private double gap(List<StationCandidate> candidates) {
        if (candidates.size() < 2) {
            return 1.0;
        }
        return candidates.get(0).getScore() - candidates.get(1).getScore();
    }

    /** 从候选列表里取某个站名的文本分，取不到按 0 算 */
    private double scoreOf(String stationName, List<StationCandidate> candidates) {
        for (StationCandidate c : candidates) {
            if (c.getStationName().equals(stationName)) {
                return c.getScore();
            }
        }
        return 0.0;
    }

    // ---------------- 车次反查 ----------------

    private Probe probeRoutes(List<StationCandidate> fromC, List<StationCandidate> toC, LocalDate date) {
        Probe probe = new Probe();
        int fl = Math.min(PROBE_LIMIT, fromC.size());
        int tl = Math.min(PROBE_LIMIT, toC.size());

        for (int i = 0; i < fl; i++) {
            // 文本分明显不像的候选不参与反查。一句"郑州"里音节擦边混进来的"武汉"
            // 本身就不是用户说的站，让它参与"通不通车"的投票，会把唯一能走的线路搅成多组。
            if (fromC.get(i).getScore() < AUTO_SCORE) {
                continue;
            }
            for (int j = 0; j < tl; j++) {
                if (toC.get(j).getScore() < AUTO_SCORE) {
                    continue;
                }
                probe.query(fromC.get(i).getStationName(), toC.get(j).getStationName(), date);
            }
        }
        return probe;
    }

    /**
     * 反查某组站名当天通不通车。
     *
     * <p>只问"有没有车"，不走完整查票：完整查票会把每趟车的三种席别余票与票价都算一遍，
     * 而这个判断只生产一个布尔值。date 参数保留只为签名稳定——班次每天都跑，通车与否与日期无关。</p>
     */
    private boolean probeHasTrain(String from, String to, LocalDate date) {
        if (from == null || to == null || from.equals(to)) {
            return false;
        }
        try {
            return ticketService.routeExists(from, to);
        } catch (Exception e) {
            // 单组反查失败不影响其他组；站名纠错不能因为查票异常而整体失败
            log.debug("站名反查失败 {} -> {}: {}", from, to, e.getMessage());
            return false;
        }
    }

    private boolean hasChinese(String s) {
        for (char c : s.toCharArray()) {
            if (PinyinUtil.isChinese(c)) {
                return true;
            }
        }
        return false;
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    // ---------------- 内部结构 ----------------

    private static class Direction {
        private final String from;
        private final String to;

        Direction(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    private static class Hit {
        private final String from;
        private final String to;

        Hit(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    /** 反查结果缓存：同一个组合只查一次，避免决策阶段重复打库 */
    private class Probe {

        private final java.util.Map<String, Boolean> routes = new java.util.HashMap<>();

        private final java.util.Map<String, Hit> hitRoutes = new java.util.HashMap<>();

        void query(String from, String to, LocalDate date) {
            String key = key(from, to);
            if (routes.containsKey(key)) {
                return;
            }
            boolean hit = probeHasTrain(from, to, date);
            routes.put(key, hit);
            if (hit) {
                hitRoutes.put(key, new Hit(from, to));
            }
        }

        boolean hasTrain(String from, String to) {
            return Boolean.TRUE.equals(routes.get(key(from, to)));
        }

        int hitCount() {
            return hitRoutes.size();
        }

        Hit singleHit() {
            return hitRoutes.size() == 1 ? hitRoutes.values().iterator().next() : null;
        }

        private String key(String from, String to) {
            return from + "→" + to;
        }
    }
}
