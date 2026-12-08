package person.notfresh.readingshare.links;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 字段级 LWW 的字段取舍策略 —— 「这条远端事件该覆盖本地哪些字段」的**唯一决策处**。
 *
 * <p><b>为什么单独一个类</b>：折叠规则是「置顶被静默取消」这个 bug 的核心，
 * 但它天然要处理 JSON 结构；直接写在 {@link LinkWire} 里就只能靠真机验证
 * （org.json 在 JVM 单测里是 stub，调用即抛 not mocked）。把规则收敛到
 * 「纯 Map 进、Set 出」的这里，就能被普通 JUnit 覆盖。</p>
 *
 * <p><b>核心规则</b>（PROTOCOL §5.4：字段级 LWW 是**可选**策略，协议原文
 * 「old 缺失 → 退化为实体级 LWW」「本协议不强制客户端采用哪一种」——
 * 本实现把退化路径收紧为「远端不带信息量的字段不清本地」）：</p>
 *
 * <ol>
 *   <li><b>本地没有这条实体</b> → 整条落地（create 语义），远端所有字段都接收。</li>
 *   <li><b>old 能证明变更</b>（old 有该字段、data 有该字段、值不同）→ 覆盖。
 *       这是「用户确实改过」的证据，置顶 / 取消置顶都靠它传播。</li>
 *   <li><b>old 证明不了</b>（整条 old 缺失，或 old 缺该字段）→ 只有远端该字段
 *       <b>带信息量</b>（非默认值：title 非空、tags 非空、pinned=true…）且与本地
 *       不同的，才覆盖。远端传默认值 = 「我没带这个字段的信息」，拿它清本地
 *       就是把本地状态抹掉。</li>
 * </ol>
 *
 * <p><b>为什么第 3 条是关键</b>：远端 create 事件（old 恒为 null）晚到时，
 * 旧实现会整条覆盖本地 → 把本地已置顶的链接冲成未置顶（真实事故：置顶后
 * 4 分钟被对端一条 create 冲掉）。而 {@code pinned=false} 正是「未置顶」这个
 * 信息的缺省形态，不该覆盖本地的 {@code pinned=true}。</p>
 *
 * <p><b>值的形态约定</b>：Map 里的值只用 String / Number / Boolean / List&lt;String&gt;
 * 四种，不直接放 JSON 容器 —— 这样相等比较和默认值判定都能被纯 JUnit 验证。
 * JSON ↔ Map 的转换在 {@link LinkWire} 里做。</p>
 *
 * <p><b>跨端一致性</b>：插件端同一套规则见
 * {@code duxiang-ext/js/eventlog.js} 的 {@code diffFields} + {@code mergeByFields}，
 * 两边必须逐条对齐 —— 不对齐就是两端口径不同的又一次「折叠不一致」。</p>
 */
public final class SyncFieldPolicy {

    /** 参与同步的字段（顺序固定，便于比对与调试）。 */
    public static final List<String> SYNCED_FIELDS = Collections.unmodifiableList(
            Arrays.asList("title", "url", "tags", "timestamp", "pinned"));

    private SyncFieldPolicy() {
    }

    /**
     * 算出这条远端事件应当覆盖本地的哪些字段。
     *
     * @param oldWire 变更前快照（wire 字段值表）；null = 拿不到变更前状态
     * @param remoteWire 变更后快照（wire 字段值表）；null / 空 = 无内容可覆盖
     * @param localWire 本地当前状态（wire 字段值表）；null = 本地没有这条实体
     * @return 应当被远端覆盖的字段名集合（空集 = 本次什么都不动）
     */
    public static Set<String> resolveChangedFields(Map<String, Object> oldWire,
                                                    Map<String, Object> remoteWire,
                                                    Map<String, Object> localWire) {
        Set<String> changed = new LinkedHashSet<>();
        if (remoteWire == null || remoteWire.isEmpty()) {
            return changed; // 无内容 → 什么都不覆盖
        }
        if (localWire == null) {
            // 本地没有这条实体 → 整条落地（create 语义）
            changed.addAll(remoteWire.keySet());
            return changed;
        }
        for (Map.Entry<String, Object> entry : remoteWire.entrySet()) {
            String field = entry.getKey();
            Object remoteValue = entry.getValue();
            if (isProvenChanged(oldWire, field, remoteValue)) {
                // old 证明确实改过 → 覆盖
                changed.add(field);
                continue;
            }
            // 证明不了 → 只有远端带信息量、且与本地不同才覆盖
            if (isDefaultValue(field, remoteValue)) {
                continue; // 远端是默认值 = 没带这个字段的信息
            }
            if (valuesEqual(localWire.get(field), remoteValue)) {
                continue; // 与本地一致 → 覆盖了也没区别
            }
            changed.add(field);
        }
        return changed;
    }

    /**
     * old 是否能证明该字段确实被改过。
     *
     * <p>证明需要三件事同时成立：old 在场、old 有这个字段、两值不同。
     * 少任何一件都只能算「证明不了」—— 此时走默认值判定。</p>
     */
    private static boolean isProvenChanged(Map<String, Object> oldWire, String field,
                                           Object remoteValue) {
        if (oldWire == null) return false;
        if (!oldWire.containsKey(field)) return false;
        return !valuesEqual(oldWire.get(field), remoteValue);
    }

    /**
     * 字段的默认值 —— 远端传默认值等于「我没带这个字段的信息」。
     *
     * <p>{@code pinned} 的默认值是 {@code false}：这是「未置顶」这个信息的缺省
     * 形态，所以远端一个 {@code pinned=false} 不能清掉本地的 {@code pinned=true}。</p>
     */
    public static boolean isDefaultValue(String field, Object value) {
        if (value == null) return true;
        if ("pinned".equals(field)) {
            if (value instanceof Boolean) return !((Boolean) value);
            return "false".equalsIgnoreCase(String.valueOf(value));
        }
        if ("tags".equals(field)) {
            if (value instanceof List) return ((List<?>) value).isEmpty();
            if (value instanceof String) return ((String) value).trim().isEmpty();
            return false;
        }
        if ("timestamp".equals(field)) {
            if (value instanceof Number) return ((Number) value).longValue() == 0L;
            return "0".equals(String.valueOf(value));
        }
        // title / url 等字符串字段：空串 = 默认值
        return value instanceof String && ((String) value).isEmpty();
    }

    /**
     * 比较两个字段值是否相等。
     *
     * <p>List（tags）要逐元素比 —— 集合的 equals 是引用比较，不能用。
     * 数值可能是 Integer / Long / Double —— 按字符串比，避免类型差异误判成变更。</p>
     */
    static boolean valuesEqual(Object a, Object b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a instanceof List && b instanceof List) {
            List<?> x = (List<?>) a;
            List<?> y = (List<?>) b;
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) {
                if (!valuesEqual(x.get(i), y.get(i))) return false;
            }
            return true;
        }
        return String.valueOf(a).equals(String.valueOf(b));
    }

    /**
     * 取远端快照里「带信息量」的字段集合 —— 供只需要这类字段的调用方使用。
     *
     * @param remoteWire 远端快照；null 返回空集
     * @return 值非默认值的字段名集合
     */
    public static Set<String> informativeFields(Map<String, Object> remoteWire) {
        Set<String> out = new LinkedHashSet<>();
        if (remoteWire == null) return out;
        for (Map.Entry<String, Object> entry : remoteWire.entrySet()) {
            if (!isDefaultValue(entry.getKey(), entry.getValue())) {
                out.add(entry.getKey());
            }
        }
        return out;
    }

    /**
     * 把远端快照里带信息量的字段名按 SYNCED_FIELDS 顺序排一遍 —— 调试用。
     */
    public static List<String> ordered(List<String> fields) {
        List<String> out = new ArrayList<>();
        for (String f : SYNCED_FIELDS) {
            if (fields.contains(f)) out.add(f);
        }
        return out;
    }
}
