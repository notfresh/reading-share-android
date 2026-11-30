package person.notfresh.readingshare.util;

/**
 * App 前台 Activity 计数。
 *
 * <p>存在的理由(2026-11-23,2.8.3):
 * 阅读页是 Tab 内嵌的 Fragment,它的 onPause 有两种触发 ——
 * 用户切了别的 Tab(App 还活着),或者 App 整体进了后台。
 * 只有第二种才该申请后台保活(前台服务+WakeLock),
 * 第一种申请了纯属白费电,还会在通知栏冒一条没用的「后台播放」通知。</p>
 *
 * <p>用「计数」而不是布尔标志:App 里可能同时存在多个 Activity
 * (MainActivity + WebViewActivity),从阅读页跳到 WebViewActivity 时
 * MainActivity 会先 stop、WebViewActivity 后 start ——
 * 用布尔标志会出现「先减后加」的中间态,读到 false 就误判成进后台了。
 * 计数天然处理这种交接(中间态是 0 → 1,但两次调用是配对的)。</p>
 *
 * <p>纯 Java,不依赖 Android,可单测。</p>
 */
public final class AppForegroundTracker {

    private int foregroundCount = 0;

    /** Activity onStart:登记一个前台 Activity。 */
    public void onForeground() {
        foregroundCount++;
    }

    /**
     * Activity onStop:注销一个前台 Activity。
     *
     * <p>不会减到负数 —— Activity 生命周期不严格配对时(比如进程被杀)
     * 也不能让计数变成负数,否则后面 {@link #isBackgrounded()} 的判断全乱。</p>
     */
    public void onBackground() {
        if (foregroundCount > 0) {
            foregroundCount--;
        }
    }

    /**
     * 当前有几个前台 Activity。
     */
    public int getForegroundCount() {
        return foregroundCount;
    }

    /**
     * App 整体是否已进后台。
     *
     * @return true = 没有任何 Activity 在前台(可以去申请后台保活了)
     */
    public boolean isBackgrounded() {
        return foregroundCount <= 0;
    }

    /**
     * 重置(只给测试用)。
     */
    public void reset() {
        foregroundCount = 0;
    }
}
