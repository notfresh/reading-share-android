package person.notfresh.readingshare.util;

/**
 * 标题栏标题的**取值与截断**规则 —— 阅读页等页面设置 ActionBar 标题时统一走这里。
 *
 * <p>取值优先级（DB 优先）：</p>
 * <ol>
 *   <li>{@code dbTitle} —— 你保存链接时自己写的标题，最准、最稳定（页面可能没有标题、或标题很长很乱）</li>
 *   <li>{@code webTitle} —— 网页自己报告的标题（{@code webView.getTitle()}），DB 没有时兜底</li>
 *   <li>都没有 → 返回 {@code null}，调用方保留原标题（如导航 label）</li>
 * </ol>
 */
public final class ToolbarTitle {

    /** 标题栏最多显示的字符数（超长截断加省略号）。 */
    private static final int MAX_LENGTH = 30;

    private ToolbarTitle() {
    }

    /**
     * 取标题栏该显示的标题 —— <b>DB 标题优先</b>，网页标题兜底。
     *
     * @param dbTitle  数据库里这条链接的标题（可空）
     * @param webTitle 网页自己报告的标题（可空）
     * @return 可直接显示的标题；两个来源都空时返回 {@code null}（调用方保留原标题）
     */
    public static String resolve(String dbTitle, String webTitle) {
        String picked = pick(dbTitle, webTitle);
        return picked == null ? null : truncate(picked);
    }

    /**
     * 按优先级挑一个非空标题（不截断）。
     *
     * @return 选中的标题；都是空时返回 {@code null}
     */
    public static String pick(String dbTitle, String webTitle) {
        String db = clean(dbTitle);
        if (db != null) return db;
        return clean(webTitle);
    }

    /**
     * 截断过长标题。
     *
     * @param title 原标题
     * @return 截断后的标题；空串原样返回
     */
    public static String truncate(String title) {
        if (title == null) return "";
        String t = title.trim();
        if (t.length() <= MAX_LENGTH) return t;
        return t.substring(0, MAX_LENGTH) + "…";
    }

    /** 去掉空白；空/全空白返回 {@code null}。 */
    private static String clean(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
