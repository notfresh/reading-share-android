package person.notfresh.readingshare.ui.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Map;

/**
 * {@link AgentToolDetail} 的单测 —— 确认弹窗的文案规则。
 *
 * <p>核心规则(用户拍板):<b>所有涉及链接的操作都显示标题,不显示 id</b>。</p>
 *
 * <p>刻意不碰 org.json —— JVM 单测里它是 stub 会抛 not mocked
 * (仓库既有约定,见 SyncFieldPolicyTest)。</p>
 */
public class AgentToolDetailTest {

    @Test
    public void linkIdIsReplacedByTitle() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params, "深度好文");
        assertTrue(detail.contains("link_id: 深度好文"));
        assertFalse("不该再显示裸 id", detail.contains("link_id: 42"));
    }

    @Test
    public void titleIsAppliedToEveryToolWithLinkId() {
        // 不只是 delete_link —— 所有带 link_id 的写工具都换标题
        String[] tools = {
                "add_tag_to_link", "remove_tag_from_link",
                "set_link_remark", "set_link_pinned", "delete_link",
        };
        for (String tool : tools) {
            Map<String, String> params = AgentToolDetail.params("link_id", "7");
            String detail = AgentToolDetail.describe(tool, params, "某篇文章");
            assertTrue(tool + " 应显示标题", detail.contains("link_id: 某篇文章"));
            assertFalse(tool + " 不该显示裸 id", detail.contains("link_id: 7"));
        }
    }

    @Test
    public void otherParamsKeepTheirValues() {
        Map<String, String> params = AgentToolDetail.params(
                "link_id", "42", "tag", "小红书");
        String detail = AgentToolDetail.describe("add_tag_to_link", params, "深度好文");
        assertTrue(detail.contains("tag: 小红书"));
        assertTrue(detail.contains("link_id: 深度好文"));
    }

    @Test
    public void fallsBackToIdWhenTitleMissing() {
        // 链接查不到 —— 宁可显示 id,也不要让用户看到空值
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params, null);
        assertTrue(detail.contains("link_id: 42"));
    }

    @Test
    public void fallsBackToIdWhenTitleBlank() {
        Map<String, String> params = AgentToolDetail.params("link_id", "42");
        String detail = AgentToolDetail.describe("delete_link", params, "   ");
        assertTrue(detail.contains("link_id: 42"));
    }

    @Test
    public void toolWithoutLinkIdIsUnaffected() {
        Map<String, String> params = AgentToolDetail.params("url", "https://example.com");
        String detail = AgentToolDetail.describe("open_link", params, "无关标题");
        assertTrue(detail.contains("url: https://example.com"));
        assertFalse(detail.contains("无关标题"));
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
                AgentToolDetail.params("link_id", "1"), "标题");
        assertTrue(detail.startsWith("delete_link"));
    }
}
