package person.notfresh.readingshare.ui.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link AgentToolDetail} 的单测 —— 确认弹窗的文案规则。
 *
 * <p>核心规则(用户拍板):<b>id 维持原值不变,标题另起一行跟在后面</b>。</p>
 *
 * <p>刻意不碰 org.json —— JVM 单测里它是 stub 会抛 not mocked
 * (仓库既有约定,见 SyncFieldPolicyTest)。</p>
 */
public class AgentToolDetailTest {

    /** 造一份「参数名 → 标题」的映射。 */
    private static Map<String, String> titles(String... keyValuePairs) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i + 1 < keyValuePairs.length; i += 2) {
            map.put(keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }

    @Test
    public void linkIdKeepsItsValueAndTitleFollows() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params,
                titles("link_id", "深度好文"));
        assertTrue("id 应保持原值", detail.contains("link_id: 42"));
        assertTrue("标题应另起一行", detail.contains("link_id_title: 深度好文"));
    }

    @Test
    public void titleLineComesRightAfterIdLine() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params,
                titles("link_id", "深度好文"));
        int idIdx = detail.indexOf("link_id: 42");
        int titleIdx = detail.indexOf("link_id_title: 深度好文");
        assertTrue("两行都要有", idIdx >= 0 && titleIdx >= 0);
        assertTrue("标题行应紧跟 id 行之后", titleIdx > idIdx);
    }

    @Test
    public void subjectTitleIsAppendedToo() {
        Map<String, String> params = AgentToolDetail.params(
                "link_id", "42", "subject_id", "12");
        String detail = AgentToolDetail.describe("add_link_to_subject", params,
                titles("link_id", "深度好文", "subject_id", "技术文章"));
        assertTrue(detail.contains("link_id: 42"));
        assertTrue(detail.contains("link_id_title: 深度好文"));
        assertTrue(detail.contains("subject_id: 12"));
        assertTrue(detail.contains("subject_id_title: 技术文章"));
    }

    @Test
    public void titleIsAppendedToEveryToolWithLinkId() {
        String[] tools = {
                "add_tag_to_link", "remove_tag_from_link",
                "set_link_remark", "set_link_pinned", "delete_link",
        };
        for (String tool : tools) {
            Map<String, String> params = AgentToolDetail.params("link_id", "7");
            String detail = AgentToolDetail.describe(tool, params, titles("link_id", "某篇文章"));
            assertTrue(tool + " 应显示标题", detail.contains("link_id_title: 某篇文章"));
            assertTrue(tool + " id 应保持原值", detail.contains("link_id: 7"));
        }
    }

    @Test
    public void otherParamsKeepTheirValues() {
        Map<String, String> params = AgentToolDetail.params(
                "link_id", "42", "tag", "小红书");
        String detail = AgentToolDetail.describe("add_tag_to_link", params,
                titles("link_id", "深度好文"));
        assertTrue(detail.contains("tag: 小红书"));
        assertTrue(detail.contains("link_id: 42"));
        assertTrue(detail.contains("link_id_title: 深度好文"));
    }

    @Test
    public void noTitleLineWhenTitleMissing() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params, null);
        assertTrue(detail.contains("link_id: 42"));
        assertFalse("不该有空的标题行", detail.contains("_title"));
    }

    @Test
    public void noTitleLineWhenTitleBlank() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params, titles("link_id", "   "));
        assertTrue(detail.contains("link_id: 42"));
        assertFalse(detail.contains("_title"));
    }

    @Test
    public void toolWithoutResolvableParamsIsUnaffected() {
        Map<String, String> params = AgentToolDetail.params("url", "https://example.com");
        String detail = AgentToolDetail.describe("open_link", params, titles("link_id", "无关标题"));
        assertTrue(detail.contains("url: https://example.com"));
        assertFalse("没有对应参数就不该有标题行", detail.contains("_title"));
    }

    @Test
    public void linkIdIsParsed() {
        assertEquals(42L, AgentToolDetail.linkIdOf(AgentToolDetail.params("link_id", "42")));
        assertEquals(42L, AgentToolDetail.linkIdOf(AgentToolDetail.params("link_id", " 42 ")));
        assertEquals(-1L, AgentToolDetail.linkIdOf(AgentToolDetail.params("tag", "x")));
        assertEquals(-1L, AgentToolDetail.linkIdOf(AgentToolDetail.params("link_id", "abc")));
        assertEquals(-1L, AgentToolDetail.linkIdOf(AgentToolDetail.params("link_id", "")));
        assertEquals(-1L, AgentToolDetail.linkIdOf(null));
    }

    @Test
    public void subjectIdIsParsed() {
        assertEquals(12L, AgentToolDetail.longParamOf(
                AgentToolDetail.params("subject_id", "12"), "subject_id"));
        assertEquals(-1L, AgentToolDetail.longParamOf(
                AgentToolDetail.params("subject_id", "abc"), "subject_id"));
        assertEquals(-1L, AgentToolDetail.longParamOf(null, "subject_id"));
    }

    @Test
    public void emptyTitleFallsBackToUntitled() {
        assertEquals("未命名", AgentToolDetail.titleOrUntitled(null));
        assertEquals("未命名", AgentToolDetail.titleOrUntitled(""));
        assertEquals("未命名", AgentToolDetail.titleOrUntitled("   "));
        assertEquals("标题", AgentToolDetail.titleOrUntitled("标题"));
    }

    @Test
    public void describeHandlesNullArgs() {
        String detail = AgentToolDetail.describe("delete_link", null, null);
        assertTrue(detail.contains("delete_link"));
    }

    @Test
    public void describeIncludesToolNameFirst() {
        String detail = AgentToolDetail.describe("delete_link",
                AgentToolDetail.params("link_id", "1"), titles("link_id", "标题"));
        assertTrue(detail.startsWith("delete_link"));
    }
}
