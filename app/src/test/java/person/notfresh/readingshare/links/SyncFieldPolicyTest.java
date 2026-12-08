package person.notfresh.readingshare.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * {@link SyncFieldPolicy} 的单测 —— 锁死「置顶被静默取消」这个 bug。
 *
 * <p><b>为什么能用普通 JUnit</b>：策略类刻意不依赖 org.json（那是 JVM 单测里
 * 的 stub，调用即抛 not mocked）—— 只吃 {@code Map<String,Object>}，
 * 值限于 String / Number / Boolean / List&lt;String&gt;。</p>
 *
 * <p>真实事故的三个场景各有对应用例：</p>
 * <ul>
 *   <li>{@code remote_create_does_not_clear_local_pin} —— 远端 create 晚到，
 *       不许把本地已置顶冲成未置顶（真实事故：置顶后 4 分钟被对端 create 冲掉）</li>
 *   <li>{@code remote_update_without_old_keeps_local_pin} —— 远端 update 缺 old
 *       （92/427 条真实事件如此）时，不许用默认值清本地</li>
 *   <li>{@code proven_unpin_still_propagates} —— 用户真的取消置顶时，
 *       变更必须能传播到对端（不能为了防误清而把真变更也拦住）</li>
 * </ul>
 */
public class SyncFieldPolicyTest {

    // ---------- 测试辅助 ----------

    private static Map<String, Object> wire(boolean pinned, String title) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("url", "https://example.com/a");
        m.put("tags", Collections.emptyList());
        m.put("timestamp", 1700000000000L);
        m.put("pinned", pinned);
        return m;
    }

    private static Map<String, Object> wireWithTags(boolean pinned, String... tags) {
        Map<String, Object> m = wire(pinned, "标题");
        m.put("tags", Arrays.asList(tags));
        return m;
    }

    // ---------- 场景 1：远端 create 晚到，不许清本地置顶 ----------

    @Test
    public void remote_create_does_not_clear_local_pin() {
        Map<String, Object> local = wire(true, "标题");   // 本地已置顶
        Map<String, Object> remote = wire(false, "标题");  // 远端 create 说「未置顶」

        // old = null（create 事件恒为 null）→ 证明不了变更
        Set<String> changed = SyncFieldPolicy.resolveChangedFields(null, remote, local);

        assertFalse("远端 create 不该覆盖本地 pinned",
                changed.contains("pinned"));
    }

    @Test
    public void remote_create_still_updates_non_default_fields() {
        Map<String, Object> local = wire(true, "旧标题");
        Map<String, Object> remote = wire(false, "新标题");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(null, remote, local);

        assertTrue("远端带来的新标题应该覆盖本地旧标题",
                changed.contains("title"));
        assertFalse("但默认值 pinned=false 不该覆盖",
                changed.contains("pinned"));
    }

    @Test
    public void remote_create_propagates_remote_pin_true() {
        Map<String, Object> local = wire(false, "标题");  // 本地未置顶
        Map<String, Object> remote = wire(true, "标题");  // 远端说已置顶

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(null, remote, local);

        assertTrue("远端的置顶=true 是带信息量的，应该传播",
                changed.contains("pinned"));
    }

    // ---------- 场景 2：远端 update 缺 old，不许用默认值清本地 ----------

    @Test
    public void remote_update_without_old_keeps_local_pin() {
        Map<String, Object> local = wire(true, "标题");
        Map<String, Object> remote = wire(false, "标题");

        // old 整体缺失（92/427 条真实 update 事件如此）
        Set<String> changed = SyncFieldPolicy.resolveChangedFields(null, remote, local);

        assertFalse("old 缺失时，远端默认值 pinned=false 不该清本地",
                changed.contains("pinned"));
    }

    @Test
    public void old_present_but_missing_field_does_not_prove_change() {
        Map<String, Object> local = wire(true, "标题");
        // old 里有 title/pinned 但没有 tags —— tags 证明不了
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("title", "标题");
        old.put("pinned", true);
        // remote 的 pinned 与 old 相同（没改）→ 证明不了变更；
        // remote 的 tags 是 old 没有的字段 → 也证明不了，但带信息量 → 该覆盖
        Map<String, Object> remote = wire(true, "标题");
        remote.put("tags", Collections.singletonList("新标签"));

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, local);

        assertTrue("old 缺 tags，远端带信息量的 tags 应该覆盖",
                changed.contains("tags"));
        assertFalse("pinned 前后一致 → 证明没改 → 不该覆盖",
                changed.contains("pinned"));
    }

    @Test
    public void old_missing_field_but_remote_proves_change_still_wins() {
        // old 缺 tags，remote 的 tags 与 local 不同且带信息量 → 覆盖
        // 但 pinned：old 有 pinned=true，remote 是 false → 证明确实改了 → 也覆盖
        Map<String, Object> local = wire(true, "标题");
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("title", "标题");
        old.put("pinned", true);
        Map<String, Object> remote = wire(false, "标题");
        remote.put("tags", Collections.singletonList("新标签"));

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, local);

        assertTrue("old 有 pinned=true 而 remote 是 false → 证明真变更 → 覆盖",
                changed.contains("pinned"));
        assertTrue("tags 证明不了但带信息量 → 覆盖",
                changed.contains("tags"));
    }

    // ---------- 场景 3：真变更必须能传播（不能为了防误清而拦掉真变更） ----------

    @Test
    public void proven_unpin_still_propagates() {
        // 用户真的点了「取消置顶」：old.pinned=true → data.pinned=false
        Map<String, Object> local = wire(true, "标题");
        Map<String, Object> old = wire(true, "标题");
        Map<String, Object> remote = wire(false, "标题");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, local);

        assertTrue("old 证明 pinned 从 true 改成 false → 必须传播",
                changed.contains("pinned"));
    }

    @Test
    public void proven_pin_still_propagates() {
        Map<String, Object> local = wire(false, "标题");
        Map<String, Object> old = wire(false, "标题");
        Map<String, Object> remote = wire(true, "标题");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, local);

        assertTrue("old 证明 pinned 从 false 改成 true → 必须传播",
                changed.contains("pinned"));
    }

    @Test
    public void proven_title_change_still_propagates() {
        Map<String, Object> local = wire(true, "旧标题");
        Map<String, Object> old = wire(true, "旧标题");
        Map<String, Object> remote = wire(true, "新标题");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(old, remote, local);

        assertTrue("改标题必须传播", changed.contains("title"));
        assertFalse("pinned 没变就不该在 changed 里",
                changed.contains("pinned"));
    }

    // ---------- 场景 4：本地没有这条实体 → 整条落地 ----------

    @Test
    public void local_absent_takes_whole_remote() {
        Map<String, Object> remote = wire(false, "标题");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(null, remote, null);

        assertEquals("本地没有这条 → 远端所有字段都接收",
                5, changed.size());
        assertTrue(changed.contains("pinned"));
        assertTrue(changed.contains("title"));
    }

    // ---------- 场景 5：空输入的边界 ----------

    @Test
    public void null_remote_yields_empty() {
        Set<String> changed = SyncFieldPolicy.resolveChangedFields(
                wire(true, "标题"), null, wire(true, "标题"));
        assertTrue("远端没内容 → 什么都不覆盖", changed.isEmpty());
    }

    @Test
    public void empty_remote_yields_empty() {
        Set<String> changed = SyncFieldPolicy.resolveChangedFields(
                wire(true, "标题"), new LinkedHashMap<String, Object>(), wire(true, "标题"));
        assertTrue(changed.isEmpty());
    }

    @Test
    public void identical_remote_yields_nothing() {
        Map<String, Object> same = wire(true, "标题");
        Set<String> changed = SyncFieldPolicy.resolveChangedFields(same, same, same);
        assertTrue("远端与本地完全一致 → 覆盖了也没区别", changed.isEmpty());
    }

    // ---------- 默认值判定 ----------

    @Test
    public void pinned_false_is_default_but_true_is_not() {
        assertTrue("pinned=false 是默认值",
                SyncFieldPolicy.isDefaultValue("pinned", false));
        assertFalse("pinned=true 不是默认值",
                SyncFieldPolicy.isDefaultValue("pinned", true));
    }

    @Test
    public void empty_tags_and_empty_title_are_defaults() {
        assertTrue(SyncFieldPolicy.isDefaultValue("tags", Collections.emptyList()));
        assertTrue(SyncFieldPolicy.isDefaultValue("title", ""));
        assertFalse(SyncFieldPolicy.isDefaultValue("title", "标题"));
    }

    @Test
    public void zero_timestamp_is_default() {
        assertTrue(SyncFieldPolicy.isDefaultValue("timestamp", 0L));
        assertFalse(SyncFieldPolicy.isDefaultValue("timestamp", 1700000000000L));
    }

    // ---------- 值相等判定（tags 逐元素比，不能用集合 equals） ----------

    @Test
    public void values_equal_compares_lists_elementwise() {
        assertTrue(SyncFieldPolicy.valuesEqual(
                Arrays.asList("a", "b"), Arrays.asList("a", "b")));
        assertFalse(SyncFieldPolicy.valuesEqual(
                Arrays.asList("a", "b"), Arrays.asList("a", "c")));
        assertFalse(SyncFieldPolicy.valuesEqual(
                Arrays.asList("a"), Arrays.asList("a", "b")));
    }

    @Test
    public void values_equal_handles_numbers_across_types() {
        assertTrue("Integer 1 与 Long 1 应视为相等",
                SyncFieldPolicy.valuesEqual(1, 1L));
        assertFalse(SyncFieldPolicy.valuesEqual(1, 2L));
    }

    @Test
    public void values_equal_handles_nulls() {
        assertTrue(SyncFieldPolicy.valuesEqual(null, null));
        assertFalse(SyncFieldPolicy.valuesEqual(null, false));
        assertFalse(SyncFieldPolicy.valuesEqual("x", null));
    }

    // ---------- 顺序工具 ----------

    @Test
    public void ordered_follows_synced_fields_order() {
        assertEquals(Arrays.asList("title", "tags", "pinned"),
                SyncFieldPolicy.ordered(Arrays.asList("pinned", "tags", "title")));
    }

    // ---------- 真实事故回放 ----------

    @Test
    public void replay_real_incident_remote_create_wipes_pin() {
        // 真实事件流（server events.db）：
        //   2026-11-03T01:04:51  dev=fcd150dd  create  pinned=false
        // 晚于本端的 2026-11-03T01:00:58 create pinned=true
        // 旧实现：old=null → 全字段覆盖 → 本地置顶被冲掉
        Map<String, Object> localPinned = wire(true, "sde thinking");
        Map<String, Object> remoteCreate = wire(false, "sde thinking");

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(
                null, remoteCreate, localPinned);

        assertFalse("真实事故场景：远端 create 不得冲掉本地置顶",
                changed.contains("pinned"));
    }

    @Test
    public void replay_real_incident_stale_payload_no_longer_propagates() {
        // 真实事故场景（2026-11-25T23:03:47）：
        //   用户打开一次链接（click_count+1）→ 埋点带出 stale 的 pinned=false
        //   → old.pinned=true → data.pinned=false → 另一端置顶被冲掉
        // 修法 C 之后，埋点的 payload 从库里读真值 → pinned 仍是 true
        //   → old.pinned=true, data.pinned=true → 不算变更 → 不传播假变更
        Map<String, Object> local = wire(true, "标题");
        Map<String, Object> old = wire(true, "标题");
        Map<String, Object> dataAfterFix = wire(true, "标题"); // 修复后 payload 带真值

        Set<String> changed = SyncFieldPolicy.resolveChangedFields(
                old, dataAfterFix, local);

        assertFalse("修复后 pinned 前后一致 → 不该产生变更",
                changed.contains("pinned"));
    }
}
