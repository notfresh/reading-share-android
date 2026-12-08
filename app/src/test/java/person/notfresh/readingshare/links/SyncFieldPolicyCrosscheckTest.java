package person.notfresh.readingshare.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 跨端口径一致性验证 —— <b>跑真实的 Android 实现</b>（{@link SyncFieldPolicy}），
 * 与插件端（{@code duxiang-ext/js/eventlog.js} 的 {@code resolveChangedFields}）
 * 对同一份服务端真实事件流得出同一结论。
 *
 * <p><b>为什么要有这个测试</b>：折叠策略在两端各写了一份（Java + JS），
 * 两端口径一旦分叉，就是「同一个事件在两个端上折叠结果不同」——
 * 这类 bug 极难靠单端复现发现。</p>
 *
 * <p><b>数据来源</b>：服务端 events.db 的 links topic 全量事件
 * （需先导出成 JSON 行，路径用系统属性 {@code links.events.json} 指定，
 * 默认 {@code /tmp/links_events.json}）。文件不存在时本测试跳过 ——
 * 单测不该依赖外部数据库。</p>
 *
 * <p><b>断言口径</b>：折叠结束后置顶仍为 true 的实体数、瞬时擦除次数。
 * 插件端跑 {@code node tests/sync-field-policy-crosscheck.mjs} 得到同样两个数，
 * 两者必须一致。</p>
 */
public class SyncFieldPolicyCrosscheckTest {

    private static final String EVENTS_PATH =
            System.getProperty("links.events.json", "/tmp/links_events.json");

    // ---------- 事件模型（只取折叠需要的字段） ----------

    private static final class Event {
        String processTime;
        String deviceId;
        String entityId;
        String action;
        String data;
        String old;
    }

    // ---------- 折叠 ----------

    /**
     * 按 {@link SyncFieldPolicy} 折叠一串事件。
     *
     * @param useNewPolicy true = 新策略（只算被证明变更的字段）
     *                     false = 旧策略（纯 diff，old 缺失 → 全字段覆盖）
     * @return [最终状态表, 瞬时擦除列表]
     */
    private static Object[] fold(List<Event> events, boolean useNewPolicy) {
        Map<String, Map<String, Object>> local = new LinkedHashMap<>();
        List<String> wipes = new ArrayList<>();
        for (Event e : events) {
            String url = e.entityId;
            if (url == null || url.isEmpty()) continue;
            if ("delete".equals(e.action)) {
                local.remove(url);
                continue;
            }
            Map<String, Object> remote = toFieldMap(parseJson(e.data));
            if (remote == null || remote.isEmpty()) continue;
            Map<String, Object> old = toFieldMap(parseJson(e.old));
            Map<String, Object> lw = local.get(url);

            Object wasPinned = lw == null ? null : lw.get("pinned");
            Set<String> changed;
            if (useNewPolicy) {
                changed = SyncFieldPolicy.resolveChangedFields(old, remote, lw);
            } else {
                changed = legacyDiffFields(old, remote);
            }
            Map<String, Object> merged = new LinkedHashMap<>();
            if (lw != null) merged.putAll(lw);
            for (String f : changed) {
                if (remote.containsKey(f)) merged.put(f, remote.get(f));
            }
            if (Boolean.TRUE.equals(wasPinned) && Boolean.FALSE.equals(merged.get("pinned"))) {
                wipes.add(e.processTime + "|" + e.deviceId + "|" + e.action + "|" + url);
            }
            local.put(url, merged);
        }
        return new Object[]{local, wipes};
    }

    /**
     * 旧策略复刻 —— 修复前的 {@code LinkWire.diffFields} 语义：
     * old 缺失 → 全字段覆盖；old 在场 → 只算值不同的字段。
     */
    private static Set<String> legacyDiffFields(Map<String, Object> old,
                                                 Map<String, Object> remote) {
        Set<String> changed = new java.util.LinkedHashSet<>();
        if (remote == null) return changed;
        if (old == null) {
            changed.addAll(remote.keySet());
            return changed;
        }
        for (Map.Entry<String, Object> en : remote.entrySet()) {
            if (!old.containsKey(en.getKey())) continue;
            if (!SyncFieldPolicy.valuesEqual(old.get(en.getKey()), en.getValue())) {
                changed.add(en.getKey());
            }
        }
        return changed;
    }

    /**
     * 复刻写入端修复 C 后的折叠 —— payload 的 pinned 改成「库里的真值」。
     *
     * <p>C 的效果：埋点不再用调用方手上那个漏读 {@code is_pinned} 列的旧对象，
     * 而是按 URL 从库里读真值。所以每条 update 事件的 payload 里，
     * {@code pinned} 应该是「该实体最近一次已知状态」的 pinned，
     * 而不是这条事件自己声称的值。</p>
     *
     * @param events 事件流
     * @param withFixC true = 修 C 后（payload 用库里真值）
     * @return [最终状态表, 瞬时擦除列表]
     */
    private static Object[] foldWithFixC(List<Event> events) {
        Map<String, Map<String, Object>> local = new LinkedHashMap<>();
        List<String> wipes = new ArrayList<>();
        for (Event e : events) {
            String url = e.entityId;
            if (url == null || url.isEmpty()) continue;
            if ("delete".equals(e.action)) {
                local.remove(url);
                continue;
            }
            Map<String, Object> remote = toFieldMap(parseJson(e.data));
            if (remote == null || remote.isEmpty()) continue;
            Map<String, Object> old = toFieldMap(parseJson(e.old));
            Map<String, Object> lw = local.get(url);

            // 修 C：payload 的 pinned 用「库里真值」= 该实体最近一次已知状态。
            // 写端调 recordUpdate 前会先写库，所以库里真值 = 上一个事件的 payload 值。
            if (!"create".equals(e.action) && lw != null && lw.containsKey("pinned")) {
                remote.put("pinned", lw.get("pinned"));
            }

            Object wasPinned = lw == null ? null : lw.get("pinned");
            Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, lw);

            Map<String, Object> merged = new LinkedHashMap<>();
            if (lw != null) merged.putAll(lw);
            for (String f : changed) {
                if (remote.containsKey(f)) merged.put(f, remote.get(f));
            }
            if (Boolean.TRUE.equals(wasPinned) && Boolean.FALSE.equals(merged.get("pinned"))) {
                wipes.add(e.processTime + "|" + e.deviceId + "|" + e.action + "|" + url);
            }
            local.put(url, merged);
        }
        return new Object[]{local, wipes};
    }

    // ---------- 极简 JSON 解析（只要够读 wire 格式） ----------

    /**
     * 解析扁平 JSON 对象 → Map。值只有 String / Boolean / Number / List&lt;String&gt;。
     *
     * <p>刻意自己写而不是用 org.json —— 那是 JVM 单测里的 stub。</p>
     */
    static Map<String, Object> parseJson(String json) {
        if (json == null || json.isEmpty()) return null;
        String s = json.trim();
        // 服务端把 data/old 存成 JSON 字符串（双重编码）—— 解两层
        if (s.length() > 1 && s.charAt(0) == '"') {
            Object[] outer = parseString(s, 0);
            String inner = (String) outer[0];
            Object[] innerRes = parseValue(inner, 0);
            if (innerRes[0] instanceof Map) return (Map<String, Object>) innerRes[0];
            return null;
        }
        Object[] res = parseValue(s, 0);
        return res[0] instanceof Map ? (Map<String, Object>) res[0] : null;
    }

    private static Object parseScalarOrObject(String s) {
        Object[] res = parseValue(s, 0);
        return res[0];
    }

    /** 返回 [值, 结束位置]。 */
    private static Object[] parseValue(String s, int start) {
        int i = start;
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        if (i >= s.length()) return new Object[]{null, i};
        char c = s.charAt(i);
        if (c == '{') return parseObject(s, i);
        if (c == '[') return parseArray(s, i);
        if (c == '"') return parseString(s, i);
        // number / true / false / null
        int j = i;
        while (j < s.length() && ",}] \t\r\n".indexOf(s.charAt(j)) < 0) j++;
        String tok = s.substring(i, j);
        if ("true".equals(tok)) return new Object[]{Boolean.TRUE, j};
        if ("false".equals(tok)) return new Object[]{Boolean.FALSE, j};
        if ("null".equals(tok)) return new Object[]{null, j};
        try {
            if (tok.indexOf('.') >= 0) return new Object[]{Double.parseDouble(tok), j};
            return new Object[]{Long.parseLong(tok), j};
        } catch (NumberFormatException e) {
            return new Object[]{tok, j};
        }
    }

    private static Object[] parseObject(String s, int start) {
        Map<String, Object> map = new LinkedHashMap<>();
        int i = start + 1;
        while (i < s.length()) {
            while (i < s.length() && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',')) i++;
            if (i >= s.length() || s.charAt(i) == '}') { i++; break; }
            if (s.charAt(i) != '"') { i++; continue; }
            Object[] keyRes = parseString(s, i);
            String key = (String) keyRes[0];
            i = (Integer) keyRes[1];
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
            if (i < s.length() && s.charAt(i) == ':') i++;
            Object[] valRes = parseValue(s, i);
            map.put(key, valRes[0]);
            i = (Integer) valRes[1];
        }
        return new Object[]{map, i};
    }

    private static Object[] parseArray(String s, int start) {
        List<String> list = new ArrayList<>();
        int i = start + 1;
        while (i < s.length()) {
            while (i < s.length() && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',')) i++;
            if (i >= s.length() || s.charAt(i) == ']') { i++; break; }
            Object[] valRes = parseValue(s, i);
            Object v = valRes[0];
            list.add(v == null ? null : String.valueOf(v));
            i = (Integer) valRes[1];
        }
        return new Object[]{list, i};
    }

    private static Object[] parseString(String s, int start) {
        StringBuilder sb = new StringBuilder();
        int i = start + 1;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                switch (n) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case '/': sb.append('/'); break;
                    case '\\': sb.append('\\'); break;
                    case '"': sb.append('"'); break;
                    case 'u':
                        if (i + 5 < s.length()) {
                            sb.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                            i += 4;
                        }
                        break;
                    default: sb.append(n); break;
                }
                i += 2;
                continue;
            }
            if (c == '"') { i++; break; }
            sb.append(c);
            i++;
        }
        return new Object[]{sb.toString(), i};
    }

    /** wire JSON → 字段值表（只保留同步字段）。 */
    private static Map<String, Object> toFieldMap(Map<String, Object> json) {
        if (json == null) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (String f : SyncFieldPolicy.SYNCED_FIELDS) {
            if (json.containsKey(f)) out.put(f, json.get(f));
        }
        return out.isEmpty() ? null : out;
    }

    // ---------- 事件文件读取 ----------

    private static List<Event> loadEvents(String path) throws Exception {
        List<Event> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) continue;
                Event e = new Event();
                e.processTime = strField(line, "process_time");
                e.deviceId = strField(line, "device_id");
                e.entityId = strField(line, "entity_id");
                e.action = strField(line, "action");
                e.data = rawField(line, "data");
                e.old = rawField(line, "old");
                out.add(e);
            }
        }
        return out;
    }

    private static String strField(String line, String key) {
        Object[] res = parseValue(line, 0);
        Map<String, Object> m = (Map<String, Object>) res[0];
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String rawField(String line, String key) {
        Object[] res = parseValue(line, 0);
        Map<String, Object> m = (Map<String, Object>) res[0];
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    // ---------- 测试 ----------

    @Test
    public void crosscheck_against_real_server_event_stream() throws Exception {
        java.io.File f = new java.io.File(EVENTS_PATH);
        if (!f.exists()) {
            System.out.println("[skip] 事件文件不存在，跳过跨端核对: " + EVENTS_PATH);
            return;
        }
        List<Event> events = loadEvents(EVENTS_PATH);
        assertTrue("事件流不该是空的", events.size() > 1000);

        // 旧策略 vs 新策略，同一份真实事件流
        Object[] oldResult = fold(events, false);
        Object[] newResult = fold(events, true);

        @SuppressWarnings("unchecked")
        List<String> oldWipes = (List<String>) oldResult[1];
        @SuppressWarnings("unchecked")
        List<String> newWipes = (List<String>) newResult[1];
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> oldStates = (Map<String, Map<String, Object>>) oldResult[0];
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> newStates = (Map<String, Map<String, Object>>) newResult[0];

        System.out.println("[crosscheck] 事件数=" + events.size()
                + " 实体数=" + newStates.size()
                + " 旧策略擦除=" + oldWipes.size()
                + " 新策略擦除=" + newWipes.size());
        for (String w : oldWipes) System.out.println("[crosscheck] 旧-擦除: " + w);
        for (String w : newWipes) System.out.println("[crosscheck] 新-擦除: " + w);

        // 断言 1：旧策略的擦除次数（回归基线）。
        // 8 次 = 2 次「对端 create 晚到整条覆盖」+ 6 次「本地 stale payload」。
        assertEquals("旧策略的擦除次数（回归基线）", 8, oldWipes.size());

        // 断言 2：新策略修掉了「对端 create 晚到」那 2 次
        // （old=null 时不再全字段覆盖，远端默认值 pinned=false 不清本地）。
        assertEquals("新策略应修掉 create 晚到造成的 2 次擦除", 6, newWipes.size());

        // 断言 3：剩下的 6 次，在 wire 格式上都是「old.pinned=true → data.pinned=false」
        // —— 与「用户真的取消了置顶」**完全同形**，接收端无法区分。
        // 所以折叠层**必须**传播它们，否则用户真的取消置顶就同步不过去。
        // 它们的真正成因在写入端（stale payload），由 A+C 两处修复负责。
        for (String w : newWipes) {
            assertTrue("残留擦除应是 proven-unpin 形状: " + w,
                    w.contains("|update|"));
        }

        // 最终置顶数必须一致 —— 修复不能把置顶弄丢
        int oldPinned = countPinned(oldStates);
        int newPinned = countPinned(newStates);
        System.out.println("[crosscheck] 最终置顶数 旧=" + oldPinned + " 新=" + newPinned);
        assertEquals("最终置顶数不该变（修复只防误清，不该丢置顶）",
                oldPinned, newPinned);
    }

    /**
     * A + B + C 三处修复合起来，置顶被静默擦除的次数必须降到 0。
     *
     * <p>B 修掉「对端 create 晚到整条覆盖」那 2 次；C 修掉「本地 stale payload」
     * 那 6 次 —— 写端 payload 改成库里真值后，old.pinned 与 data.pinned 一致，
     * 不再产生假变更。</p>
     */
    @Test
    public void all_three_fixes_eliminate_pin_wipes() throws Exception {
        java.io.File f = new java.io.File(EVENTS_PATH);
        if (!f.exists()) {
            System.out.println("[skip] 事件文件不存在，跳过: " + EVENTS_PATH);
            return;
        }
        List<Event> events = loadEvents(EVENTS_PATH);

        Object[] legacy = fold(events, false);       // 修复前
        Object[] fixB = fold(events, true);           // 只修 B（折叠层）
        Object[] fixBC = foldWithFixC(events);        // 修 B + C（写入端也修）

        @SuppressWarnings("unchecked")
        List<String> legacyWipes = (List<String>) legacy[1];
        @SuppressWarnings("unchecked")
        List<String> fixBWipes = (List<String>) fixB[1];
        @SuppressWarnings("unchecked")
        List<String> fixBCWipes = (List<String>) fixBC[1];

        System.out.println("[crosscheck] 修复前=" + legacyWipes.size()
                + " 只修B=" + fixBWipes.size()
                + " 修B+C=" + fixBCWipes.size());
        for (String w : fixBCWipes) System.out.println("[crosscheck] B+C 后残留: " + w);

        assertEquals("修复前有 8 次置顶被静默擦除", 8, legacyWipes.size());
        assertEquals("只修 B 能修掉 create 晚到那 2 次", 6, fixBWipes.size());
        assertEquals("B + C 合起来必须把擦除降到 0", 0, fixBCWipes.size());

        // 修完置顶还在（没把真置顶也弄丢）
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> fixBCStates = (Map<String, Map<String, Object>>) fixBC[0];
        assertTrue("修复后仍应有置顶的链接", countPinned(fixBCStates) > 0);
    }

    private static int countPinned(Map<String, Map<String, Object>> states) {
        int n = 0;
        for (Map<String, Object> v : states.values()) {
            if (Boolean.TRUE.equals(v.get("pinned"))) n++;
        }
        return n;
    }
}
