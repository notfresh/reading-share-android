package person.notfresh.readingshare.ui.reader;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.core.reader.ReaderQueue;
import person.notfresh.readingshare.core.reader.ReaderSource;
import person.notfresh.readingshare.core.reader.UrlRoute;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.dialog.AddOverrideRuleDialog;
import person.notfresh.readingshare.db.LinkDao;
import person.notfresh.readingshare.model.LinkItem;
import person.notfresh.readingshare.model.ReaderSourceSpec;
import person.notfresh.readingshare.model.WebViewOverrideRule;
import person.notfresh.readingshare.reader.ReaderSources;
import person.notfresh.readingshare.util.ExternalLinkOpener;
import person.notfresh.readingshare.util.BackgroundAudioKeeper;
import person.notfresh.readingshare.util.ReaderSourceStore;
import person.notfresh.readingshare.util.ToolbarTitle;
import person.notfresh.readingshare.ui.webview.WebViewMenuActions;
import person.notfresh.readingshare.ui.webview.WebViewNavControls;
import person.notfresh.readingshare.util.WebViewDefaults;
import person.notfresh.readingshare.util.WebViewCachePolicy;
import person.notfresh.readingshare.util.WebViewOverrideRules;

/**
 * 阅读页（内嵌 WebView）：按"可配置来源"组成队列，支持上一条 / 下一条 / 随机。
 *
 * <p>职责划分（高内聚）：
 * <ul>
 *   <li>队列与翻页语义 → {@link ReaderQueue}（内核，纯 Java）</li>
 *   <li>URL 判定 → {@link UrlRoute}；打开外部应用 → {@link ExternalLinkOpener}</li>
 *   <li>本类只做 UI 接线：WebView 生命周期、把内核结果 loadUrl、按钮可用状态</li>
 * </ul>
 */
public class ReaderFragment extends Fragment implements WebViewMenuActions.Page, WebViewMenuActions.Host {

    private static final String TAG = "ReaderFragment";

    private WebView webView;
    private ProgressBar progress;
    private TextView emptyView;
    private View bottomControls;
    private View floatingControls;
    private Button prevButton;
    private Button nextButton;
    private ImageButton randomButton;
    private WebViewNavControls controlsController;

    private ReaderQueue queue;
    private LinkDao linkDao;
    private WebViewMenuActions menuActions;

    /** 当前页面所属的队列链接 id；用户点了页内链接后置空，避免误给别的链接打标签。 */
    private Long currentLinkId;
    private String currentLinkUrl;
    /** 本次队列实际使用的来源指纹(type|param)；用于 onResume 发现设置变更后重建队列。 */
    private String appliedSourceKey;
    private String pageTitle = "";
    /** 当前链接在数据库里的标题（标题栏优先用它 —— 你自己写的标题最准）。 */
    private String dbTitle = "";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean moving = new AtomicBoolean(false);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_reader, container, false);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 与 HomeFragment / SubjectFragment / TagsFragment 等其余 8 个 fragment 一致:
        // 必须放 onCreate,不能放 onViewCreated —— 后者在 nav_reader destination
        // 的某些时序下已经错过 ActionBar 建菜单的窗口,声明被丢弃,菜单项进不了 toolbar。
        setHasOptionsMenu(true);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        webView = view.findViewById(R.id.reader_webview);
        progress = view.findViewById(R.id.reader_progress);
        emptyView = view.findViewById(R.id.reader_empty);
        bottomControls = view.findViewById(R.id.reader_navigation_controls);
        floatingControls = view.findViewById(R.id.reader_floating_nav_controls);
        prevButton = view.findViewById(R.id.reader_button_previous);
        nextButton = view.findViewById(R.id.reader_button_next);
        randomButton = view.findViewById(R.id.reader_floating_random);

        linkDao = new LinkDao(DbConnection.get(requireContext()).writable());
        menuActions = new WebViewMenuActions(this, this);

        WebViewDefaults.apply(webView);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new RouteWebViewClient());

        prevButton.setOnClickListener(v -> step(Move.PREVIOUS));
        nextButton.setOnClickListener(v -> step(Move.NEXT));
        randomButton.setOnClickListener(v -> step(Move.RANDOM));
        View floatingPrev = view.findViewById(R.id.reader_floating_previous);
        View floatingNext = view.findViewById(R.id.reader_floating_next);
        if (floatingPrev != null) floatingPrev.setOnClickListener(v -> step(Move.PREVIOUS));
        if (floatingNext != null) floatingNext.setOnClickListener(v -> step(Move.NEXT));

        controlsController = new WebViewNavControls(bottomControls, floatingControls);
        webView.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                controlsController.onWebViewTouched(requireContext());
            }
            return false;
        });

        installBackHandling();
        loadQueue();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        // 回前台,后台保活不再需要(与 WebViewActivity 同一套 Keeper)
        if (isAdded()) {
            BackgroundAudioKeeper.release(requireContext().getApplicationContext());
        }
        reloadQueueIfSourceChanged();
    }

    /**
     * 回前台(比 onResume 更早):恢复 WebView 的 JS 计时器。
     *
     * 切后台时 WebView 的定时器会暂停,不恢复的话页面里的
     * 轮询/自动下一条会停住。
     */
    @Override
    public void onStart() {
        super.onStart();
        if (webView != null) {
            webView.resumeTimers();
        }
    }

    /**
     * 设置页改了数据来源后,切回阅读 Tab 要立刻按新来源重建队列(2.3.19.7)。
     * Fragment view 不会因为切 Tab 重建,所以只能在这里比对已应用的来源指纹。
     */
    private void reloadQueueIfSourceChanged() {
        if (!isAdded() || appliedSourceKey == null) return;
        ReaderSourceSpec spec = ReaderSourceStore.load(requireContext().getApplicationContext());
        String currentKey = spec.getType() + "|" + spec.getParam();
        if (!currentKey.equals(appliedSourceKey)) {
            loadQueue();
        }
    }

    @Override
    public void onPause() {
        // 2.4.8:切后台不再显式暂停 WebView —— 交 BackgroundAudioWebView(不吞可见性)
        // + BackgroundAudioKeeper(前台服务+WakeLock)保活,音频继续。
        // 2.8.3:保活申请挪到 onStop(见下),这里不再申请。
        super.onPause();
    }

    /**
     * 切后台:让 WebView 继续渲染 + 申请后台保活。
     *
     * <p><b>为什么放在 onStop 而不是 onPause</b>:
     * 阅读页是 Tab 内嵌的 Fragment,onPause 有两种触发 ——
     * 用户切了别的 Tab(App 还活着),或者 App 整体进了后台。
     * 前者不该启动后台保活:白费电,还会在通知栏冒一条没用的「后台播放」。
     * onStop 能区分这两种:切 Tab 时 Activity 没 stop,App 整体进后台时才 stop。
     * (顺序:Activity.onStop 方法体先跑,Fragment.onStop 后派发 → 标记读得到)
     *
     * <p><b>setWillNotDraw(false)</b>:不加这句 WebView 在后台会停止绘制,
     * 靠 canvas 动画播放的音频会跟着停 —— 这正是"切桌面音频就断"的原因之一。
     * (与 WebViewActivity.onStop 同一套做法)
     */
    @Override
    public void onStop() {
        if (webView != null) {
            webView.setWillNotDraw(false);
        }
        // 只有 App 整体进后台了才申请保活
        if (isAdded()) {
            BackgroundAudioKeeper.acquireIfAppBackgrounded(requireContext().getApplicationContext());
        }
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (webView != null) {
            webView.stopLoading();
            webView.setWebViewClient(new WebViewClient());
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.destroy();
            webView = null;
        }
        queue = null;
        currentLinkId = null;
        currentLinkUrl = null;
        if (controlsController != null) {
            controlsController.detach();
            controlsController = null;
        }
        super.onDestroyView();
    }

    // ---- 顶部菜单 ----

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        // 与 HomeFragment 一致:先清空宿主已有菜单(MainActivity 的 ActionBar 里
        // 可能有 NavigationUI 注入的项),再 inflate 自己这份,否则常驻项被挤进溢出。
        menu.clear();
        menuActions.inflate(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        // 翻页控件开关只有阅读页有(Activity 那份由 Activity 自己处理)
        if (item.getItemId() == R.id.action_wv_toggle_navigation) {
            if (controlsController != null) {
                controlsController.toggleManually(requireContext());
                requireActivity().invalidateOptionsMenu();
            }
            return true;
        }
        if (menuActions != null && menuActions.handle(item.getItemId())) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- WebViewMenuActions.Host ----

    @Override
    public android.content.Context context() {
        return requireContext();
    }

    /** detach 后 requireContext() 会抛,异步回调必须先问这个。 */
    @Override
    public boolean isAlive() {
        return isAdded();
    }

    @Override
    public void showOverrideRuleDialog(String contextUrl) {
        AddOverrideRuleDialog.showDialog(getParentFragmentManager(), contextUrl);
    }

    @Override
    public void invalidateMenu() {
        if (isAdded()) requireActivity().invalidateOptionsMenu();
    }

    // ---- WebViewMenuActions.Page ----

    @Override
    public WebView webView() {
        return webView;
    }

    @Override
    public Long linkId() {
        return currentLinkId;
    }

    @Override
    public String originalUrl() {
        if (webView != null && webView.getOriginalUrl() != null
                && !webView.getOriginalUrl().isEmpty()) {
            return webView.getOriginalUrl();
        }
        return currentLinkUrl;
    }

    @Override
    public String url() {
        if (webView != null && webView.getUrl() != null && !webView.getUrl().isEmpty()) {
            return webView.getUrl();
        }
        return currentLinkUrl;
    }

    @Override
    public String title() {
        if (pageTitle != null && !pageTitle.isEmpty()) return pageTitle;
        if (webView != null && webView.getTitle() != null) return webView.getTitle();
        return "";
    }

    /**
     * 设置标题栏标题 —— <b>DB 标题优先</b>，网页标题兜底。
     *
     * <p>为什么不用 {@code requireActivity().setTitle()}：那是给 Activity 设标题，
     * 在这个 Nav 架构里 ActionBar 标题由 NavigationUI 管；这里直接设 ActionBar 标题更直接。</p>
     *
     * @param webTitle 网页自己报告的标题（可空）
     */
    private void applyToolbarTitle(String webTitle) {
        String title = ToolbarTitle.resolve(dbTitle, webTitle);
        if (title == null || !isAdded()) return;
        Activity activity = requireActivity();
        // MainActivity 是 AppCompatActivity —— ActionBar 标题才是 toolbar 上真正显示的那个。
        if (activity instanceof AppCompatActivity) {
            androidx.appcompat.app.ActionBar bar = ((AppCompatActivity) activity).getSupportActionBar();
            if (bar != null) {
                bar.setTitle(title);
                return;
            }
        }
        activity.setTitle(title);
    }

    // ---- 队列装配 ----

    private void loadQueue() {
        showProgress(true);
        showEmpty(false);
        updateControls();
        final Context app = requireContext().getApplicationContext();
        new Thread(() -> {
            ReaderQueue loaded = null;
            Long firstId = null;
            String sourceKey = null;
            try {
                ReaderSourceSpec spec = ReaderSourceStore.load(app);
                sourceKey = spec.getType() + "|" + spec.getParam();
                ReaderSource source = ReaderSources.create(app, spec);
                loaded = new ReaderQueue(source);
                if (loaded.load()) {
                    firstId = loaded.current();
                }
            } catch (Exception e) {
                Log.e(TAG, "loadQueue failed", e);
            }
            final ReaderQueue resolvedQueue = loaded;
            final Long id = firstId;
            final String key = sourceKey;
            mainHandler.post(() -> {
                if (!isAdded()) return;
                queue = resolvedQueue;
                appliedSourceKey = key;
                if (id == null) {
                    showProgress(false);
                    showEmpty(true);
                    updateControls();
                    return;
                }
                openById(id, false);
            });
        }, "reader-load-queue").start();
    }

    /** 取 URL（后台）→ 主线程 loadUrl。所有入口都收敛到这里，避免 4 处重复。 */
    private void openById(final long linkId, final boolean releaseMovingWhenDone) {
        final Context app = requireContext().getApplicationContext();
        new Thread(() -> {
            String url = null;
            String title = null;
            try {
                LinkItem item = linkDao.getLinkById(linkId);
                if (item != null && item.getUrl() != null && !item.getUrl().trim().isEmpty()) {
                    url = item.getUrl();
                }
                if (item != null && item.getTitle() != null && !item.getTitle().trim().isEmpty()) {
                    title = item.getTitle();
                }
            } catch (Exception e) {
                Log.w(TAG, "openById lookup failed linkId=" + linkId, e);
            }
            final String targetUrl = url;
            final String targetDbTitle = title;
            mainHandler.post(() -> {
                if (releaseMovingWhenDone) moving.set(false);
                if (!isAdded() || webView == null) return;
                if (targetUrl == null) {
                    showProgress(false);
                    Toast.makeText(requireContext(), R.string.reader_link_unavailable, Toast.LENGTH_SHORT).show();
                    updateControls();
                    return;
                }
                showEmpty(false);
                currentLinkId = linkId;
                currentLinkUrl = targetUrl;
                pageTitle = "";
                dbTitle = targetDbTitle == null ? "" : targetDbTitle;
                // 标题栏：先按 DB 标题设上，别等网页加载完才显示（否则一直显示「阅读」）。
                applyToolbarTitle(null);
                WebViewCachePolicy.prepareLoad(webView, requireContext(), targetUrl);
                webView.loadUrl(targetUrl);
                updateControls();
            });
            // 记阅读历史（猜你喜欢的权重数据源）——
            // 全项目原本只有 WebViewActivity 写 links_history，阅读页不写，
            // 导致"你常读哪类"的权重在阅读页场景下永远是空的。
            recordReadHistory(linkId);
        }, "reader-open-" + linkId).start();
    }

    private enum Move { PREVIOUS, NEXT, RANDOM }

    /**
     * 记一条阅读历史（猜你喜欢的兴趣权重数据源）。
     *
     * <p>同一条内容来回翻会写多条，权重按"读了几次"累计 ——
     * 这正是设计文档里"读完 N 个重算、权重漂移"的依据。</p>
     *
     * <p>在后台线程调用（openById 已在后台线程）；失败只记日志，不打断阅读。</p>
     */
    private void recordReadHistory(long linkId) {
        try {
            LinkItem item = linkDao.getLinkById(linkId);
            if (item == null) return;
            String title = item.getTitle();
            if (title == null || title.trim().isEmpty()) {
                title = item.getUrl();
            }
            if (title == null || title.trim().isEmpty()) return;
            linkDao.insertLinkHistory(title.trim(), item.getUrl(), System.currentTimeMillis());
        } catch (Exception e) {
            Log.w(TAG, "recordReadHistory failed linkId=" + linkId, e);
        }
    }

    private void step(Move move) {
        if (queue == null || queue.isEmpty()) return;
        if (!moving.compareAndSet(false, true)) return;
        Long id;
        switch (move) {
            case PREVIOUS:
                id = queue.previous();
                break;
            case RANDOM:
                id = queue.random();
                break;
            case NEXT:
            default:
                id = queue.next();
                break;
        }
        if (id == null) {
            moving.set(false);
            updateControls();
            return;
        }
        openById(id, true);
    }

    // ---- WebView 路由（判定在内核，执行在本类）----

    private final class RouteWebViewClient extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return route(view, url);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request != null && request.getUrl() != null ? request.getUrl().toString() : null;
            return route(view, url);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            // 本次「绕过缓存」已生效,还原成基线,避免后续站内跳转继续绕过缓存
            WebViewCachePolicy.restoreBaseline(view);
            showProgress(false);
            if (view.getTitle() != null && !view.getTitle().trim().isEmpty()) {
                pageTitle = view.getTitle().trim();
            }
            // 标题栏：DB 标题优先，网页标题兜底。
            applyToolbarTitle(view.getTitle());
        }

        /**
         * 命中白名单的任何 action 都返回 true（§27.3：否则内核会尝试加载 app scheme
         * 并渲染 ERR_UNKNOWN_URL_SCHEME）；只有 http(s) 交回 WebView。
         */
        private boolean route(WebView view, String url) {
            if (url == null || url.isEmpty()) return false;
            if (UrlRoute.isHttp(url)) {
                // 页内跳转由内核直接发起,不经 loadUrl,这里补一次缓存判定(2.3.22)
                WebViewCachePolicy.prepareLoad(view, requireContext(), url);
                // 2.3.20.3:重定向/站内跳转**不改变**"正在读的那条链接"的身份。
                // 之前这里把 currentLinkId 清成 null,导致页面自动重定向后
                // "加标签/改标题"直接失效(提示 This page is not a link from the reader queue)。
                // 链接是数据库里的一个对象,页面 URL 只是它当前落的地址,不该影响归属。
                currentLinkUrl = url;
                return false;
            }

            Optional<WebViewOverrideRule> hit = WebViewOverrideRules.firstMatch(requireContext(), pageCandidates(view));
            if (hit.isPresent()) {
                WebViewOverrideRule rule = hit.get();
                String currentPageUrl = view.getUrl();
                if (currentPageUrl != null && !currentPageUrl.isEmpty()
                        && !currentPageUrl.equalsIgnoreCase(rule.getContextUrl())) {
                    WebViewOverrideRules.recordRedirectedUrl(requireContext(), rule.getContextUrl(), currentPageUrl);
                }
                execute(UrlRoute.decide(url, Optional.of(rule.getAction()), ExternalLinkOpener.currentMode(requireContext())), url);
                return true;
            }
            execute(UrlRoute.decide(url, Optional.empty(), ExternalLinkOpener.currentMode(requireContext())), url);
            return true;
        }
    }

    private List<String> pageCandidates(WebView view) {
        List<String> candidates = new ArrayList<>(2);
        String current = view.getUrl();
        String original = view.getOriginalUrl();
        if (current != null && !current.isEmpty()) candidates.add(current);
        if (original != null && !original.isEmpty()) candidates.add(original);
        return candidates;
    }

    private void execute(UrlRoute.Route route, String url) {
        switch (route) {
            case OPEN_EXTERNAL:
                ExternalLinkOpener.open(requireContext(), url);
                break;
            case ASK_USER:
                ExternalLinkOpener.confirm(requireContext(), url, null);
                break;
            case BLOCK:
            case LOAD_IN_WEBVIEW:
            default:
                break;
        }
    }

    // ---- UI ----

    private void installBackHandling() {
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        if (webView != null && webView.canGoBack()) {
                            webView.goBack();
                            return;
                        }
                        setEnabled(false);
                        requireActivity().getOnBackPressedDispatcher().onBackPressed();
                    }
                });
    }

    private void updateControls() {
        boolean available = queue != null && queue.size() > 1 && !moving.get();
        if (prevButton != null) prevButton.setEnabled(available);
        if (nextButton != null) nextButton.setEnabled(available);
        if (randomButton != null) randomButton.setEnabled(available);
        if (controlsController != null && isAdded()) {
            controlsController.setContentAvailable(requireContext(), available);
        }
    }

    private void showProgress(boolean visible) {
        if (progress == null) return;
        progress.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void showEmpty(boolean visible) {
        if (emptyView == null) return;
        emptyView.setVisibility(visible ? View.VISIBLE : View.GONE);
    }
}
