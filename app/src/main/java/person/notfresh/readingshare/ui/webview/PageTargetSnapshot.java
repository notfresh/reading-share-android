package person.notfresh.readingshare.ui.webview;

/**
 * {@link PageTarget} 的<b>不可变快照</b> —— 必须在<b>主线程</b>取值。
 *
 * <p><b>为什么需要快照</b>：两个宿主（{@code WebViewActivity} /
 * {@code ReaderFragment}）的 {@link PageTarget#url()} / {@link #originalUrl()} /
 * {@link #title()} 实现里都要读 WebView（{@code webView.getUrl()} 等），
 * 而 <b>WebView 的方法只能在创建它的线程（主线程）上调用</b>，否则抛：
 * <pre>java.lang.RuntimeException: A WebView method was called on thread 'xxx'.
 * All WebView methods must be called on the same thread.</pre>
 *
 * <p>而打标签/改标题的落库流程跑在 IO 线程上，直接用 {@code PageTarget} 取 URL
 * 必然踩这个坑（2026-12 实测：阅读页打标签崩在这里）。修法不是「把 IO 挪回主线程」
 * ——那会阻塞 UI；而是<b>在主线程把值拍成快照</b>，后台线程只读快照，不再触碰 WebView。</p>
 *
 * <p><b>快照时机</b>：弹窗打开时（主线程）拍一次。此后 URL / 标题都不再变——
 * 页面不会在弹窗打开期间自己跳走。</p>
 */
public final class PageTargetSnapshot implements PageTarget {

    private final Long linkId;
    private final String url;
    private final String originalUrl;
    private final String title;

    private PageTargetSnapshot(Long linkId, String url, String originalUrl, String title) {
        this.linkId = linkId;
        this.url = url;
        this.originalUrl = originalUrl;
        this.title = title;
    }

    /**
     * 在<b>主线程</b>对 target 取值，生成快照。
     *
     * @param target 原始 target；null 返回 null
     * @return 快照；target 为 null 时返回 null
     */
    public static PageTargetSnapshot capture(PageTarget target) {
        if (target == null) {
            return null;
        }
        return new PageTargetSnapshot(
                target.linkId(),
                target.url(),
                target.originalUrl(),
                target.title());
    }

    @Override
    public Long linkId() {
        return linkId;
    }

    @Override
    public String url() {
        return url;
    }

    @Override
    public String originalUrl() {
        return originalUrl;
    }

    @Override
    public String title() {
        return title;
    }
}
