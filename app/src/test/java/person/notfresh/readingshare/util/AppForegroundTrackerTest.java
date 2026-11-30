package person.notfresh.readingshare.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * App 前台计数测试。
 *
 * 锁的是「什么时候才算真的进了后台」——
 * 阅读页要靠这个判断该不该申请后台保活。
 * 判断错了两种后果:
 * 1. 切个 Tab 就申请保活 → 白费电 + 通知栏冒一条没用的「后台播放」
 * 2. App 真的进了后台却没申请 → 切桌面音频断
 */
public class AppForegroundTrackerTest {

    private AppForegroundTracker tracker;

    @Before
    public void setUp() {
        tracker = new AppForegroundTracker();
    }

    @Test
    public void initialState_isBackgrounded() {
        assertTrue(tracker.isBackgrounded());
        assertEquals(0, tracker.getForegroundCount());
    }

    @Test
    public void oneActivityForeground_isNotBackgrounded() {
        tracker.onForeground();
        assertFalse(tracker.isBackgrounded());
        assertEquals(1, tracker.getForegroundCount());
    }

    @Test
    public void activityStops_isBackgrounded() {
        tracker.onForeground();
        tracker.onBackground();
        assertTrue(tracker.isBackgrounded());
        assertEquals(0, tracker.getForegroundCount());
    }

    @Test
    public void switchTab_activityCountStaysOne() {
        // 场景:MainActivity 前台 → 切到别的 Tab(Activity 没 stop,只是 Fragment 换)
        // App 还在前台 → 不能判成后台
        tracker.onForeground();
        assertFalse(tracker.isBackgrounded());
    }

    @Test
    public void appGoesBackground_isBackgrounded() {
        tracker.onForeground();
        tracker.onBackground();
        assertTrue(tracker.isBackgrounded());
    }

    @Test
    public void twoActivitiesOneStops_stillNotBackgrounded() {
        // 场景:MainActivity + WebViewActivity,关掉其中一个
        tracker.onForeground();  // MainActivity
        tracker.onForeground();  // WebViewActivity
        tracker.onBackground();  // MainActivity stop
        assertFalse(tracker.isBackgrounded());
        assertEquals(1, tracker.getForegroundCount());
    }

    @Test
    public void activityHandover_doesNotFalselyReportBackground() {
        // 场景:MainActivity → WebViewActivity
        // MainActivity.onStop 先跑(WebViewActivity.onStart 后跑)
        // 中间态计数会短暂为 0 —— 这就是不能用布尔标志的原因
        tracker.onForeground();  // MainActivity
        tracker.onBackground();  // MainActivity stop
        tracker.onForeground();  // WebViewActivity start
        assertFalse(tracker.isBackgrounded());
        assertEquals(1, tracker.getForegroundCount());
    }

    @Test
    public void countNeverGoesNegative() {
        tracker.onBackground();
        tracker.onBackground();
        tracker.onBackground();
        assertEquals(0, tracker.getForegroundCount());
        assertTrue(tracker.isBackgrounded());
    }

    @Test
    public void countDoesNotGoNegativeAfterUnbalancedStop() {
        tracker.onForeground();
        tracker.onBackground();
        tracker.onBackground();
        assertEquals(0, tracker.getForegroundCount());
    }

    @Test
    public void reset_clearsCount() {
        tracker.onForeground();
        tracker.reset();
        assertEquals(0, tracker.getForegroundCount());
        assertTrue(tracker.isBackgrounded());
    }
}
