package person.notfresh.readingshare.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 「页内跳转后打标签」的身份判定规则。
 *
 * <p><b>事故背景</b>（2026-12）：在 A 页里点进 B 页（B 还没入库）后加标签，
 * 标签被打到了队列里的 A 上 —— 因为代码无条件信任 {@code linkId}（那是
 * 「队列里那条」，页内跳转后并不会变）。B 永远不会被创建。</p>
 *
 * <p>规则：库里那条记录的 URL 必须与「当前页 URL」或「重定向前原 URL」一致，
 * 才算同一页。两条候选的用法与 §27.4 重定向白名单一致。</p>
 */
public class PageLinkIdentityTest {

    private static final String A = "https://example.com/a";
    private static final String B = "https://example.com/b";
    private static final String SHORT = "https://xhslink.cn/o/AbCdEf";

    @Test
    public void exact_url_match_is_same_page() {
        assertTrue(PageLinkIdentity.matches(A, A, null));
    }

    @Test
    public void page_jumped_to_another_article_is_not_same_page() {
        // 库里那条是 A，当前页已经是 B —— 必须判为「不同页」
        assertFalse(PageLinkIdentity.matches(A, B, null));
    }

    @Test
    public void short_link_redirect_matches_original_url() {
        // 库里存短链，页面已 302 到真页 —— getOriginalUrl() 还是短链 → 同一条
        assertTrue(PageLinkIdentity.matches(SHORT, B, SHORT));
    }

    @Test
    public void null_or_empty_row_url_never_matches() {
        assertFalse(PageLinkIdentity.matches(null, A, null));
        assertFalse(PageLinkIdentity.matches("", A, null));
    }

    @Test
    public void null_or_empty_page_url_cannot_match_by_row_url() {
        // 当前页 URL 为空 → 无法证明是同一页（只有 originalUrl 能救）
        assertFalse(PageLinkIdentity.matches(A, null, null));
        assertFalse(PageLinkIdentity.matches(A, "", null));
    }

    @Test
    public void original_url_alone_can_prove_same_page() {
        assertTrue(PageLinkIdentity.matches(A, null, A));
    }

    @Test
    public void neither_candidate_matches_means_different_page() {
        assertFalse(PageLinkIdentity.matches(A, B, SHORT));
    }
}
