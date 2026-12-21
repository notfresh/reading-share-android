package person.notfresh.readingshare.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * 标题栏标题取值规则 —— <b>DB 标题优先</b>，网页标题兜底。
 */
public class ToolbarTitleTest {

    @Test
    public void dbTitleWins() {
        assertEquals("我写的标题", ToolbarTitle.resolve("我写的标题", "网页标题"));
    }

    @Test
    public void fallsBackToWebTitleWhenDbEmpty() {
        assertEquals("网页标题", ToolbarTitle.resolve("", "网页标题"));
        assertEquals("网页标题", ToolbarTitle.resolve(null, "网页标题"));
        assertEquals("网页标题", ToolbarTitle.resolve("   ", "网页标题"));
    }

    @Test
    public void bothEmptyReturnsNull() {
        assertNull(ToolbarTitle.resolve(null, null));
        assertNull(ToolbarTitle.resolve("", ""));
        assertNull(ToolbarTitle.resolve("  ", "   "));
    }

    @Test
    public void truncatesLongTitle() {
        String long50 = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        String result = ToolbarTitle.resolve(long50, null);
        assertEquals(31, result.length());
        assertEquals("…", result.substring(30));
    }

    @Test
    public void exactlyMaxLengthNotTruncated() {
        String exactly30 = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        assertEquals(30, exactly30.length());
        assertEquals(exactly30, ToolbarTitle.resolve(exactly30, null));
    }

    @Test
    public void shortTitleNotTruncated() {
        assertEquals("短标题", ToolbarTitle.resolve("短标题", null));
    }

    @Test
    public void trimsWhitespace() {
        assertEquals("标题", ToolbarTitle.resolve("  标题  ", null));
    }

    @Test
    public void pickDoesNotTruncate() {
        String long40 = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        assertEquals(long40, ToolbarTitle.pick(long40, null));
    }
}
