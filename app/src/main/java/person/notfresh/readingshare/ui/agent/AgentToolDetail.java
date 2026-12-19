package person.notfresh.readingshare.ui.agent;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 写操作确认弹窗的**描述文案**格式化 —— 纯逻辑,不含 IO,便于单测。
 *
 * <p><b>为什么把「拼文案」从弹窗里抽出来</b>:弹窗(UI 层)要查库拿标题,
 * 但「标题怎么显示、id 怎么隐藏」是纯格式化逻辑,两者混在一起会让 UI 类
 * 变成既查库又拼字符串的杂物间。拆开之后格式化规则可以独立测。</p>
 *
 * <p><b>为什么不接收 JSON 字符串</b>:JVM 单测里 {@code org.json} 是 stub
 * 会抛 not mocked(仓库既有约定,见 SyncFieldPolicyTest)。JSON 解析留在弹窗层,
 * 这里只处理已经解析好的键值对 —— 纯 Java,可直接单测。</p>
 *
 * <p><b>核心规则(用户拍板)</b>:链接相关操作要**同时**看到 id 和标题 ——
 * id 维持原值不变(LLM 传的参数原样回显),标题作为 {@code link_title}
 * 另起一行紧跟其后。</p>
 */
public final class AgentToolDetail {

    /** 标题查不到时的兜底文案。 */
    public static final String UNTITLED = "未命名";

    /** 参数名:链接 id。值原样显示,不改。 */
    public static final String KEY_LINK_ID = "link_id";

    /** 参数名:链接标题。由查库结果补出来,不在 LLM 传的参数里。 */
    public static final String KEY_LINK_TITLE = "link_title";

    private AgentToolDetail() {
    }

    /**
     * 生成工具调用的可读描述。
     *
     * @param toolName  工具名
     * @param params    参数键值对(保持插入顺序);可为 null
     * @param linkTitle 参数里 link_id 对应的链接标题;查不到传 null
     * @return 多行文本,首行工具名,后续每行「参数名: 值」
     */
    public static String describe(String toolName, Map<String, String> params, String linkTitle) {
        StringBuilder sb = new StringBuilder();
        sb.append(toolName == null ? "" : toolName);
        sb.append('\n');
        if (params != null) {
            for (Map.Entry<String, String> e : params.entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
                // link_id 后面紧跟一行标题 —— id 保持原值,标题另起一行
                if (KEY_LINK_ID.equals(e.getKey()) && hasTitle(linkTitle)) {
                    sb.append(KEY_LINK_TITLE).append(": ").append(linkTitle.trim()).append('\n');
                }
            }
        }
        return sb.toString().trim();
    }

    /** 标题是否可用(非 null 且非空白)。 */
    private static boolean hasTitle(String title) {
        return title != null && !title.trim().isEmpty();
    }

    /**
     * 从参数里取 link_id —— 没有或非法返回 -1。
     *
     * <p>单独一个方法,避免调用方各自解析一遍。</p>
     */
    public static long linkIdOf(Map<String, String> params) {
        if (params == null) {
            return -1L;
        }
        String raw = params.get(KEY_LINK_ID);
        if (raw == null || raw.trim().isEmpty()) {
            return -1L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /** 标题兜底 —— 空标题统一显示「未命名」。 */
    public static String titleOrUntitled(String title) {
        if (title == null) return UNTITLED;
        String trimmed = title.trim();
        return trimmed.isEmpty() ? UNTITLED : trimmed;
    }

    /** 便捷构造 —— 按插入顺序建参数表。 */
    public static Map<String, String> params(String... keyValuePairs) {
        Map<String, String> map = new LinkedHashMap<>();
        if (keyValuePairs == null) {
            return map;
        }
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            map.put(keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }
}
