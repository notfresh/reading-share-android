package person.notfresh.readingshare.util;

import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

import person.notfresh.readingshare.WebViewBackgroundService;

/**
 * WebView 音频后台保活(2026-11-01,2.4.8)。
 *
 * <p>单一来源:Activity 与阅读页(ReaderFragment)共用的「切后台继续播」三件套 ——
 * 前台服务 {@link WebViewBackgroundService} + PARTIAL WakeLock。原来这套逻辑
 * 只写在 WebViewActivity.onPause/onResume,阅读页重写时没搬过去,切桌面音频必断。</p>
 *
 * <p>用法:onPause(或宿主失去前台)调 {@link #acquire},onResume/onDestroy 调 {@link #release}。
 * 静态单实例即可 —— 服务和 WakeLock 都是进程级的,不需要每宿主一份。</p>
 *
 * <p>MediaSession / JS 桥(mini player 折叠)不在这里 —— 那是 Activity 私有的折叠体验,
 * 后台播放本身不依赖它们。</p>
 *
 * <p><b>两种 acquire 的区别(2026-11-23,2.8.3)</b>:
 * <ul>
 *   <li>{@link #acquire} —— 宿主自己不可见就是后台了(独立 Activity)。无条件 acquire。</li>
 *   <li>{@link #acquireIfAppBackgrounded} —— 宿主是 Tab 内嵌的 Fragment,
 *       onPause 可能只是「用户切了 Tab」,App 还在前台。
 *       这时启动前台服务纯属浪费(还会在通知栏冒一条「后台播放」),
 *       所以要等确认 App 整体进后台了才 acquire。</li>
 * </ul>
 */
public final class BackgroundAudioKeeper {

    private static final String TAG = "BackgroundAudioKeeper";
    private static final long WAKELOCK_TIMEOUT_MS = 30 * 60 * 1000L;

    private static PowerManager.WakeLock wakeLock;

    /**
     * App 前台 Activity 计数(单一来源)。
     *
     * 由 Activity 的 onStart/onStop 上报({@link #onAppForeground}/{@link #onAppBackground})。
     */
    private static final AppForegroundTracker FOREGROUND = new AppForegroundTracker();

    private BackgroundAudioKeeper() {
        // utility class
    }

    /** Activity onStart:登记一个前台 Activity。 */
    public static void onAppForeground() {
        FOREGROUND.onForeground();
    }

    /** Activity onStop:注销一个前台 Activity。 */
    public static void onAppBackground() {
        FOREGROUND.onBackground();
    }

    /**
     * App 整体是否已进后台。
     *
     * @return true = 没有任何 Activity 在前台(可以去申请保活了)
     */
    public static boolean isAppBackgrounded() {
        return FOREGROUND.isBackgrounded();
    }

    /** 进后台:启前台服务 + 拿 WakeLock(重复调用安全)。 */
    public static void acquire(Context context) {
        Context app = context.getApplicationContext();
        try {
            app.startForegroundService(new Intent(app, WebViewBackgroundService.class));
        } catch (Exception e) {
            // Android 12+ 前台服务限制等场景:保活失败只影响后台播放,不让宿主崩
            android.util.Log.w(TAG, "startForegroundService failed", e);
        }
        if (wakeLock == null) {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WebViewAudio::WakeLock");
            }
        }
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire(WAKELOCK_TIMEOUT_MS);
        }
    }

    /**
     * 进后台:启前台服务 + 拿 WakeLock —— 但**只在 App 整体已进后台时**才做。
     *
     * 给 Tab 内嵌的 Fragment 用:用户只是切了个 Tab 时 App 还活着,
     * 这时申请保活是白费电,还会在通知栏冒一条没用的「后台播放」通知。
     *
     * @return true = 真的申请了保活
     */
    public static boolean acquireIfAppBackgrounded(Context context) {
        if (!isAppBackgrounded()) {
            // App 还在前台(比如用户只是切了 Tab)→ 不申请保活
            return false;
        }
        acquire(context);
        return true;
    }

    /** 回前台/销毁:停服务 + 释放 WakeLock(重复调用安全)。 */
    public static void release(Context context) {
        Context app = context.getApplicationContext();
        try {
            app.stopService(new Intent(app, WebViewBackgroundService.class));
        } catch (Exception e) {
            android.util.Log.w(TAG, "stopService failed", e);
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }
}
