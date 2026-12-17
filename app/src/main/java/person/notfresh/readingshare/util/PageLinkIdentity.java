package person.notfresh.readingshare.util;

/**
 * 「当前页面 ↔ 库里那条链接」的身份判定规则。
 *
 * <p><b>为什么单独成类</b>：这个判定决定「标签打到哪条链接上」—— 判错就是
 * <b>静默</b>把标签打到了别的对象上。真实事故（2026-12）：在 A 页里跳到 B 页
 * （B 还没入库）后加标签，标签被打到了队列里的 A 上，B 永远不会被创建 ——
 * 因为代码无条件信任了 {@code linkId}（那是「队列里那条」，页内跳转后并不会变）。
 * 规则本身是纯函数（不碰 DAO），单独成类才能被普通 JUnit 覆盖，不必真机验证。</p>
 *
 * <p><b>两个候选 URL</b>：当前页 URL（{@code webView.getUrl()}）+ 重定向前原 URL
 * （{@code webView.getOriginalUrl()}）。短链 302 到真页时，库里存的是短链、
 * 页面当前 URL 已是真页，只比前者会漏 —— 与 §27.4 重定向白名单同一条规则。</p>
 */
public final class PageLinkIdentity {

    private PageLinkIdentity() {
        // utility class
    }

    /**
     * 库里那条记录的 URL 是否就是当前页面。
     *
     * @param rowUrl      库里那条记录的 URL；null / 空 = 不匹配
     * @param pageUrl     当前页 URL（{@code webView.getUrl()}）
     * @param originalUrl 重定向前原 URL（{@code webView.getOriginalUrl()}）；可空
     * @return true = 库里那条就是当前页面（该打在那条上）；
     *         false = 当前页面是另一条链接（页内跳走 → 该新建一条）
     */
    public static boolean matches(String rowUrl, String pageUrl, String originalUrl) {
        if (rowUrl == null || rowUrl.isEmpty()) return false;
        if (rowUrl.equals(pageUrl)) return true;
        if (originalUrl == null || originalUrl.isEmpty()) return false;
        return rowUrl.equals(originalUrl);
    }
}
