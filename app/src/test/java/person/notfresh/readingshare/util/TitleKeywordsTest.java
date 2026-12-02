package person.notfresh.readingshare.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Set;

/**
 * 标题关键词抽取的契约：中文出 bigram、英文出单词、停用词被滤掉。
 */
public class TitleKeywordsTest {

    @Test
    public void chineseTitle_yieldsBigrams() {
        Set<String> kw = TitleKeywords.extract("深入理解计算机系统");
        assertTrue(kw.contains("深入"));
        assertTrue(kw.contains("系统"));
        assertTrue(kw.contains("计算"));
    }

    @Test
    public void englishTitle_yieldsLowercaseWords() {
        Set<String> kw = TitleKeywords.extract("Design Patterns in Java");
        assertTrue(kw.contains("design"));
        assertTrue(kw.contains("patterns"));
        assertTrue(kw.contains("java"));
    }

    @Test
    public void stopWords_areFiltered() {
        Set<String> kw = TitleKeywords.extract("The Art of Computer Programming");
        assertFalse(kw.contains("the"));
        assertFalse(kw.contains("of"));
        assertTrue(kw.contains("computer"));
    }

    @Test
    public void sameTitle_yieldsSameKeywords() {
        assertEquals(TitleKeywords.extract("数据库系统原理"),
                TitleKeywords.extract("数据库系统原理"));
    }

    @Test
    public void nullOrEmpty_yieldsEmptySet() {
        assertTrue(TitleKeywords.extract(null).isEmpty());
        assertTrue(TitleKeywords.extract("").isEmpty());
        assertTrue(TitleKeywords.extract("   ").isEmpty());
    }

    @Test
    public void similarTitles_shareKeywords() {
        Set<String> a = TitleKeywords.extract("深入理解计算机系统");
        Set<String> b = TitleKeywords.extract("深入理解操作系统");
        assertTrue("两篇标题应共享关键词",
                a.stream().anyMatch(b::contains));
    }
}
