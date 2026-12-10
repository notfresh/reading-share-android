package person.notfresh.readingshare;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Menu;
import android.view.MenuItem;
import android.content.Intent;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import android.util.Log;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.google.android.flexbox.FlexboxLayout;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.navigation.NavigationView;

import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import person.notfresh.readingshare.databinding.ActivityMainBinding;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.LinkDao;

import person.notfresh.readingshare.model.LinkItem;
import person.notfresh.readingshare.ui.agent.AgentFragment;
import person.notfresh.readingshare.ui.home.HomeFragment;
import person.notfresh.readingshare.ui.subject.SubjectFragment;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.app.AlertDialog;
import android.widget.EditText;
import android.text.TextUtils;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.content.Context;
import android.Manifest;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import android.app.ActivityManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.net.URLConnection;
import android.content.SharedPreferences;
import androidx.core.view.GravityCompat;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import android.view.Gravity;
import person.notfresh.readingshare.util.BilibiliUrlConverter;
import person.notfresh.readingshare.util.BackgroundAudioKeeper;
import person.notfresh.readingshare.util.CrawlUtil;
import person.notfresh.readingshare.util.RecentTagsManager;
import person.notfresh.readingshare.util.TagRecommender;
import person.notfresh.readingshare.util.StringUtil;
import person.notfresh.readingshare.util.TitleCleaner;

import java.io.IOException;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import java.io.File;
import person.notfresh.readingshare.util.SubjectUtil;
import person.notfresh.readingshare.db.SubjectDao;
import person.notfresh.readingshare.core.model.Subject;
import person.notfresh.readingshare.links.strategy.LinkProcessStrategy;
import person.notfresh.readingshare.links.strategy.LinkStrategies;
import person.notfresh.readingshare.links.LinkSync;

public class MainActivity extends AppCompatActivity {

    /** 「Chat with AI」:Intent extra,值 = ChatContextBuilder.toJson 的上下文 JSON。 */
    public static final String EXTRA_OPEN_AGENT_WITH_CONTEXT = "open_agent_with_context";

    private AppBarConfiguration mAppBarConfiguration;
    private ActivityMainBinding binding;
    private LinkDao linkDao;
    private boolean hasFocus = false;
    private String lastClipboardText = "";  // 添加这个变量来记录上次处理的剪贴板内容
    private NavController navController;  // 将 navController 声明为类成员变量
    private boolean isFabExpanded = false;  // fab 区域是否展开

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            binding = ActivityMainBinding.inflate(getLayoutInflater());
            setContentView(binding.getRoot());

            linkDao = new LinkDao(DbConnection.get(this).writable());
            linkDao.open();

            setSupportActionBar(binding.appBarMain.toolbar);
            
            DrawerLayout drawer = binding.drawerLayout;
            NavigationView navigationView = binding.navView;
            
            // 先设置导航控制器
            navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
            
            // 处理导航（包括从DocumentViewerActivity返回的情况）
            handleNavigation(getIntent());
            
            // 然后设置 AppBarConfiguration
            // 注意：nav_tags已废弃，功能已合并到nav_home
            mAppBarConfiguration = new AppBarConfiguration.Builder(
                    R.id.nav_home, R.id.nav_slideshow, R.id.nav_rss, R.id.nav_archive, R.id.nav_documents,
                    R.id.nav_subject, R.id.nav_reader)
                    .setOpenableLayout(drawer)
                    .build();

            NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
            NavigationUI.setupWithNavController(navigationView, navController);

            // 设置导航头部点击事件
            View headerView = navigationView.getHeaderView(0);
            headerView.setOnClickListener(v -> {
                drawer.closeDrawer(GravityCompat.START);
                new Handler().postDelayed(() -> {
                    Intent intent = new Intent(this, UserProfileActivity.class);
                    startActivity(intent);
                }, 250);
            });

            // 头像旁的「浏览历史」入口(2.8.6)
            // 注意:整块头部都挂了「跳个人主页」的点击,这里要拦掉冒泡,
            // 否则点历史按钮会同时跳个人主页。
            View historyButton = headerView.findViewById(R.id.nav_header_history);
            if (historyButton != null) {
                historyButton.setOnClickListener(v -> {
                    drawer.closeDrawer(GravityCompat.START);
                    new Handler().postDelayed(() -> {
                        startActivity(new Intent(this, LinksHistoryActivity.class));
                    }, 250);
                });
            }

            // 处理分享意图
            handleIntent(getIntent());

            // 设置导航项点击事件
            navigationView.setNavigationItemSelectedListener(item -> {
                int id = item.getItemId();
                drawer.closeDrawer(GravityCompat.START);

                // 延迟导航，确保抽屉关闭动画完成
                new Handler().postDelayed(() -> {
                    navigateTo(id);
                }, 250);

                return true;
            });

            // 剪贴板监听延迟到 onResume,避免启动 500ms 后弹保存对话框打断用户
            // checkClipboardPermission();
            
            // 设置FAB点击事件
            binding.appBarMain.fab.setOnClickListener(view -> {
                try {
                    // 直接打开腾讯邮箱的“写邮件”界面，避免出现“记事本”选项
                    Intent qqMailIntent = new Intent(Intent.ACTION_SENDTO);
                    qqMailIntent.setPackage("com.tencent.androidqqmail");
                    qqMailIntent.setClassName(
                            "com.tencent.androidqqmail",
                            "com.tencent.qqmail.launcher.third.LaunchComposeMail"
                    );
                    qqMailIntent.setData(Uri.parse("mailto:notfresh@foxmail.com"));
                    qqMailIntent.putExtra(Intent.EXTRA_SUBJECT, "读享反馈");
                    qqMailIntent.putExtra(Intent.EXTRA_TEXT, "请在此处输入您的反馈内容...");

                    try {
                        startActivity(qqMailIntent);
                    } catch (Exception e) {
                        // 回退到通用的邮件撰写
                        Intent emailIntent = new Intent(Intent.ACTION_SENDTO);
                        emailIntent.setData(Uri.parse("mailto:notfresh@foxmail.com"));
                        emailIntent.putExtra(Intent.EXTRA_SUBJECT, "读享反馈");
                        emailIntent.putExtra(Intent.EXTRA_TEXT, "请在此处输入您的反馈内容...");
                        startActivity(emailIntent);
                    }
                } catch (Exception e) {
                    Log.e("MainActivity", "Error opening email app", e);
                    Toast.makeText(this, "打开邮件应用失败", Toast.LENGTH_SHORT).show();
                }
            });
            updateMailFabVisibility();

            // 随机入口 FAB(HomeFragment = 洗牌链接,SubjectFragment = 随机切换主题)
            binding.appBarMain.fabRandom.setOnClickListener(view -> {
                if (navController == null) return;
                NavDestination dest = navController.getCurrentDestination();
                if (dest == null) return;
                if (dest.getId() == R.id.nav_home) {
                    if (HomeFragment.activeInstance != null) {
                        HomeFragment.activeInstance.onShuffleFabClicked();
                    } else {
                        Toast.makeText(this, "请在主页使用随机功能", Toast.LENGTH_SHORT).show();
                    }
                } else if (dest.getId() == R.id.nav_subject) {
                    if (SubjectFragment.activeInstance != null) {
                        SubjectFragment.activeInstance.onRandomSubjectFabClicked();
                    } else {
                        Toast.makeText(this, "请在主题页使用随机切换", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Toast.makeText(this, "当前页面不支持随机功能", Toast.LENGTH_SHORT).show();
                }
            });

            // 展开/折叠 toggle:控制槽位显隐(无动画,简洁)
            binding.appBarMain.fabExpandToggle.setOnClickListener(view -> {
                isFabExpanded = !isFabExpanded;
                updateFabExpandState();
            });

            // 槽位 2:打开阅读页(2.3.19.9)。已在阅读页则不再压栈
            binding.appBarMain.fabSlot2.setOnClickListener(view -> {
                if (navController == null) return;
                NavDestination dest = navController.getCurrentDestination();
                if (dest != null && dest.getId() == R.id.nav_reader) return;
                navigateTo(R.id.nav_reader);
            });

            // 槽位 1:切换 链接/主题(跨 fragment 一直显示)
            binding.appBarMain.fabSlot1.setOnClickListener(view -> {
                if (navController == null) return;
                NavDestination dest = navController.getCurrentDestination();
                if (dest == null) return;
                int targetId = (dest.getId() == R.id.nav_home) ? R.id.nav_subject : R.id.nav_home;
                navigateTo(targetId);
            });

            // destination 变化时同步 fab_random 显隐 + 槽位 2(打开阅读)显隐
            navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
                updateRandomFabVisibility();
                updateFabExpandState();
            });

            updateRandomFabVisibility();
            applyFabSide();

        } catch (Exception e) {
            Log.e("MainActivity", "onCreate failed", e);
            Toast.makeText(this, "应用启动失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    public void navigateTo(int destinationId) {
        try {
            navController.navigate(destinationId);
        } catch (Exception e) {
            Log.e("MainActivity", "Navigation failed", e);
            Toast.makeText(this, "导航失败", Toast.LENGTH_SHORT).show();
        }
    }
    
    @Override 
    public void onWindowFocusChanged(boolean hasFocus) { //@mark
        super.onWindowFocusChanged(hasFocus);
        this.hasFocus = hasFocus;
        
        if (hasFocus) {
            // 当窗口真正获得焦点时检查剪贴板
            checkClipboard(); //@Def Line300
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // 让 Fragment 处理菜单
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 上报「App 有前台 Activity」——阅读页据此判断是不是真的进了后台
        // (切 Tab 时 App 还活着,不该启动后台保活服务)
        BackgroundAudioKeeper.onAppForeground();
    }

    @Override
    protected void onStop() {
        // 注意顺序:Activity.onStop 的方法体先执行,
        // Fragment.onStop 之后才派发 → 阅读页读到的标记已经是"已进后台"
        BackgroundAudioKeeper.onAppBackground();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateNavHeader();
        updateMailFabVisibility();
        updateRandomFabVisibility();
    }

    public void updateMailFabVisibility() {
        if (binding != null && binding.appBarMain != null && binding.appBarMain.fab != null) {
            boolean showMailFab = getSharedPreferences("settings", MODE_PRIVATE)
                    .getBoolean("show_mail_fab", false);
            binding.appBarMain.fab.setVisibility(showMailFab ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 随机入口 FAB 显隐:
     *   - 用户开关(show_random_fab)开
     *   - 当前 fragment 是 nav_home 或 nav_subject(其他 fragment 没意义)
     * 由 NavDestination 变化驱动 + onCreate / onResume 兜底,避免 navController
     * 尚未 ready 时 getCurrentDestination 返回 null 导致 fab 永远不显示
     */
    private boolean isRandomFabDestination() {
        if (navController == null) return false;
        NavDestination dest = navController.getCurrentDestination();
        if (dest == null) return false;
        int id = dest.getId();
        return id == R.id.nav_home || id == R.id.nav_subject;
    }

    /** 当前是否在 AI 助手页(聊天页没有链接上下文,悬浮槽位要收起)。 */
    private boolean isOnAgentDestination() {
        if (navController == null) return false;
        NavDestination dest = navController.getCurrentDestination();
        return dest != null && dest.getId() == R.id.nav_agent;
    }

    /** 当前是否已经在阅读页(用于收起"打开阅读"槽位)。 */
    private boolean isOnReaderDestination() {
        if (navController == null) return false;
        NavDestination dest = navController.getCurrentDestination();
        return dest != null && dest.getId() == R.id.nav_reader;
    }

    public void updateRandomFabVisibility() {
        if (binding == null || binding.appBarMain == null || binding.appBarMain.fabRandom == null) {
            return;
        }
        boolean userEnabled = getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean("show_random_fab", true);
        boolean showable = userEnabled && isRandomFabDestination();
        binding.appBarMain.fabRandom.setVisibility(showable ? View.VISIBLE : View.GONE);
        // 展开/折叠 toggle 跟主按钮同进退(没主按钮没展开的意义)
        if (binding.appBarMain.fabExpandToggle != null) {
            binding.appBarMain.fabExpandToggle.setVisibility(showable ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 槽位显隐:fab_slot_1(切换链接/主题)一直显示,不受折叠影响;
     * fab_slot_2 仅在 isFabExpanded=true 时显示。
     * 主 fab_random / fab_expand_toggle / fab(邮件) 不受影响。
     */
    private void updateFabExpandState() {
        if (binding == null || binding.appBarMain == null) return;
        // 槽位 1(切换链接/主题)在 AI 助手页没有意义,且会压在输入行上 → 收起
        binding.appBarMain.fabSlot1.setVisibility(isOnAgentDestination() ? View.GONE : View.VISIBLE);
        // 槽位 2 = 打开阅读;已经在阅读页就没有意义,直接收起
        int vis = (isFabExpanded && !isOnReaderDestination()) ? View.VISIBLE : View.GONE;
        binding.appBarMain.fabSlot2.setVisibility(vis);
    }

    /**
     * 左手/右手模式:左手模式把 fab_container 从 right 切到 left,并镜像 margin。
     * 通过运行时改 layoutParams(不动 xml)。
     */
    public void applyFabSide() {
        if (binding == null || binding.appBarMain == null) return;
        boolean isLeft = getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean("fab_side_left", false);
        CoordinatorLayout.LayoutParams lp =
                (CoordinatorLayout.LayoutParams) binding.appBarMain.fabContainer.getLayoutParams();
        // 从 dimens.xml 读 fab_margin 的实际像素值(对称)
        int margin = (int) getResources().getDimension(R.dimen.fab_margin);
        if (isLeft) {
            lp.gravity = GravityCompat.START | Gravity.BOTTOM;
            lp.leftMargin = margin;
            lp.rightMargin = 0;
        } else {
            lp.gravity = GravityCompat.END | Gravity.BOTTOM;
            lp.rightMargin = margin;
            lp.leftMargin = 0;
        }
        binding.appBarMain.fabContainer.setLayoutParams(lp);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // linkDao 共享 DbConnection 连接,不关闭(由进程结束统一回收)
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // 先让 Fragment 处理菜单项点击
        Fragment currentFragment = getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_content_main);
        if (currentFragment != null && currentFragment.onOptionsItemSelected(item)) {
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onSupportNavigateUp() {
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }


    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // 处理导航（从DocumentViewerActivity返回时）
        if (navController != null) {
            handleNavigation(intent);
        }
        handleIntent(intent);
    }

    /**
     * 处理导航逻辑
     */
    private void handleNavigation(Intent intent) {
        if (intent == null || navController == null) {
            return;
        }
        
        String navigateTo = intent.getStringExtra("navigate_to");
        int destinationId;
        
        if ("agent".equals(navigateTo)) {
            // 「Chat with AI」入口:跳 AI 助手页并带上预置上下文(WebView 菜单用)
            destinationId = R.id.nav_agent;
            String contextJson = intent.getStringExtra(EXTRA_OPEN_AGENT_WITH_CONTEXT);
            if (contextJson != null && !contextJson.isEmpty()) {
                Bundle args = new Bundle();
                args.putString(AgentFragment.ARG_CHAT_CONTEXT, contextJson);
                navController.navigate(R.id.nav_agent, args);
                return;
            }
        } else if ("documents".equals(navigateTo)) {
            // 从外部打开PDF后返回，导航到文档列表
            destinationId = R.id.nav_documents;
        } else if ("home".equals(navigateTo)) {
            // 从外部打开WebView后返回，导航到首页
            destinationId = R.id.nav_home;
        } else {
            // 读取默认Tab设置并导航
            SharedPreferences prefs = getPreferences(Context.MODE_PRIVATE);
            int defaultTab = prefs.getInt("default_tab", 0); // 0=主题, 2=链接, 3=RSS, 4=随机
            
            // 根据设置选择目标页面ID
            switch (defaultTab) {
                case 0: // 主题
                    destinationId = R.id.nav_subject;
                    break;
                case 2: // 链接
                    destinationId = R.id.nav_home;
                    break;
                case 3: // RSS
                    destinationId = R.id.nav_rss;
                    break;
                case 5: // 阅读
                    destinationId = R.id.nav_reader;
                    break;
                case 4: { // 随机：主题/链接/RSS
                    int r = (int) (Math.random() * 3);
                    destinationId = (r == 0)
                        ? R.id.nav_subject
                        : (r == 1 ? R.id.nav_home : R.id.nav_rss);
                    break;
                }
                default: // 默认主题（含已废弃的索引值）
                    destinationId = R.id.nav_subject;
                    break;
            }
        }
        
        // 导航到目标页面
        try {
            navController.navigate(destinationId);
        } catch (Exception e) {
            Log.e("MainActivity", "导航失败", e);
        }
    }

    private void handleIntent(Intent intent) {
        String action = intent.getAction();
        String type = intent.getType();

        if (Intent.ACTION_SEND.equals(action) && type != null) {
            if ("text/plain".equals(type)) {
                String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
                String title = intent.getStringExtra(Intent.EXTRA_SUBJECT);
                
                // 打印Intent信息，帮助调试
                Log.d("ShareIntent", "Action: " + action);
                Log.d("ShareIntent", "Type: " + type);
                Log.d("ShareIntent", "Text: " + sharedText);
                Log.d("ShareIntent", "Subject: " + title);
                if (intent.getComponent() != null) {
                    Log.d("ShareIntent", "Package: " + intent.getComponent().getPackageName());
                }
                Log.d("ShareIntent", "Data: " + intent.getDataString());
                Bundle extras = intent.getExtras();
                if (extras != null) {
                    for (String key : extras.keySet()) {
                        Log.d("ShareIntent", "Extra: " + key + " = " + extras.get(key));
                    }
                }
                
                // 打印更详细的Intent信息
                Log.d("ShareIntent", "=== 分享详细信息 ===");
                Log.d("ShareIntent", "Intent: " + intent.toString());
                Log.d("ShareIntent", "Categories: " + intent.getCategories());
                Log.d("ShareIntent", "Flags: " + Integer.toHexString(intent.getFlags()));
                Log.d("ShareIntent", "Scheme: " + intent.getScheme());
                
                if (intent.getComponent() != null) {
                    Log.d("ShareIntent", "Component: " + intent.getComponent().flattenToString());
                }
                
                // 打印所有可以处理这个Intent的应用
                PackageManager pm = getPackageManager();
                List<ResolveInfo> activities = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo info : activities) {
                    Log.d("ShareIntent", "可处理的应用: " + info.activityInfo.packageName);
                    Log.d("ShareIntent", "Activity: " + info.activityInfo.name);
                }
                
                if (sharedText != null) {
                    // 获取分享来源的应用包名
                    String sourceApp = "";
                    if (intent.getComponent() != null) {
                        sourceApp = intent.getComponent().getPackageName();
                    }

                    // 准备标题
                    String initialTitle = (title == null || title.isEmpty())
                            ? StringUtil.extractTitle(sharedText) : title;

                    // 站点特化标题清洗(标题优化规则):抖音等平台的分享文案带一段
                    // 广告话术前缀，切掉。详见 dev-docs/title-optimization-rules.md
                    // 注意：只清洗从分享文本里提取的标题 —— EXTRA_SUBJECT 是调用方
                    // 自己给的主题，不该被改。
                    if (title == null || title.isEmpty()) {
                        String cleanedTitle = TitleCleaner.clean(sharedText);
                        if (cleanedTitle != null) {
                            initialTitle = cleanedTitle;
                        }
                    }

                    // 收集目标 Activity 信息，供保存时使用
                    StringBuilder targetActivityInfo = new StringBuilder();
                    for (ResolveInfo info : activities) {
                        targetActivityInfo.append(info.activityInfo.packageName)
                                         .append("/")
                                         .append(info.activityInfo.name)
                                         .append(";");
                    }

                    // 弹窗自定义保存（与剪切板流程一致，但不清除剪切板）
                    showSaveLinkDialog(
                            sharedText,
                            initialTitle,
                            sourceApp,
                            intent.toString(),
                            targetActivityInfo.toString(),
                            false
                    );
                }
            }
        }
    }

    private void checkClipboardPermission() {
        // 直接检查剪贴板，不需要请求权限
        checkClipboard();
    }

    private void checkClipboard() {
        try {
            // 确保应用真正在前台并且有焦点
            if (!hasFocus || !isAppInForeground()) {
                Log.d("Clipboard", "App is not in focus or foreground");
                return;
            }

            // 添加短暂延迟，确保应用完全获得焦点
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Log.d("Clipboard", "Checking clipboard...");
                    ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard == null || !clipboard.hasPrimaryClip()) {
                        return;
                    }
                    ClipData clipData = clipboard.getPrimaryClip();
                    if (clipData == null || clipData.getItemCount() == 0) {
                        return;
                    }
                    CharSequence clipTextSequence = clipData.getItemAt(0).getText();
                    if (clipTextSequence == null) {
                        return;
                    }
                    SharedPreferences prefs = getSharedPreferences("clipboard_prefs", MODE_PRIVATE);
                    String savedText = prefs.getString("last_clipboard_text", "");
                    if (!clipTextSequence.toString().equals(savedText)) {
                        lastClipboardText = clipTextSequence.toString();
                        handleClipboardText(lastClipboardText); //@Def Line376
                    }
                    prefs.edit().putString("last_clipboard_text", clipTextSequence.toString()).apply();

                } catch (Exception e) {
                    Log.e("Clipboard", "Error checking clipboard", e);
                    e.printStackTrace();
                }
            }, 500);

        } catch (Exception e) {
            Log.e("Clipboard", "Error in checkClipboard", e);
            e.printStackTrace();
        }
    }

    private boolean isAppInForeground() {
        ActivityManager activityManager = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> appProcesses = activityManager.getRunningAppProcesses();
        if (appProcesses == null) return false;

        String packageName = getPackageName();
        for (ActivityManager.RunningAppProcessInfo appProcess : appProcesses) {
            if (appProcess.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                    && appProcess.processName.equals(packageName)) {
                return true;
            }
        }
        return false;
    }

    private void handleClipboardText(String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }

        Log.d("LinkParser", "Processing text: " + text);
        
        // 查找第一个 http(s) URL
        Pattern urlPattern = Pattern.compile("https?://[^\\s,，]+");
        Matcher urlMatcher = urlPattern.matcher(text);
        
        if (urlMatcher.find()) {
            // 获取URL
            String url = urlMatcher.group(0);
            // 移除URL中可能的查询参数
            String cleanUrl = url.split("\\?")[0];
            // 检查是否以.xml结尾（忽略大小写）
            if (cleanUrl.toLowerCase().endsWith(".xml")) {
                return;
            }
            
            // 获取URL之前的内容作为标题
            String title = text.substring(0, urlMatcher.start()).trim();

            // 站点特化标题清洗(标题优化规则):抖音等平台的分享文案带一段
            // 广告话术前缀，切掉。详见 dev-docs/title-optimization-rules.md
            String cleanedTitle = TitleCleaner.clean(text);
            if (cleanedTitle != null) {
                title = cleanedTitle;
            }

            // 如果标题为空或者太长，进行处理
            if (TextUtils.isEmpty(title)) {
                title = "新链接";
            } else if (title.length() > 20) {
                title = title.substring(0, 20) + "...";
            }
            
            Log.d("LinkParser", "Extracted title: " + title);
            Log.d("LinkParser", "Extracted URL: " + url);

            // 显示保存对话框
            final String finalTitle = title;
            final String finalUrl = url;
            new Handler(Looper.getMainLooper()).post(() -> {
                showSaveLinkDialog(finalUrl, finalTitle);
            });
        }
    }

    /** 剪切板检测到链接时调用：弹窗自定义保存，保存后清除剪切板 */
    private void showSaveLinkDialog(String url, String initialTitle) {
        showSaveLinkDialog(url, initialTitle, "clipboard", "clipboard", "", true);
    }

    /**
     * 弹窗保存链接，支持自定义标题、链接、标签、主题。
     * @param clearClipboardOnSave 仅剪切板流程为 true，保存后清除剪切板；分享流程为 false
     */
    private void showSaveLinkDialog(String url, String initialTitle,
            String sourceApp, String originalIntent, String targetActivity,
            boolean clearClipboardOnSave) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_save_link, null);
        EditText titleInput = dialogView.findViewById(R.id.edit_title);
        EditText urlInput = dialogView.findViewById(R.id.edit_url);
        EditText tagsInput = dialogView.findViewById(R.id.edit_tags);
        FlexboxLayout recentTagsContainer = dialogView.findViewById(R.id.recent_tags_container);
        Spinner subjectSpinner = dialogView.findViewById(R.id.spinner_save_to_subject);

        // 设置初始值和提示
        titleInput.setHint(initialTitle);  // 使用 hint 显示灰色提示文字
        urlInput.setText(url);

        // 让标题输入框获得焦点
        titleInput.requestFocus();

        // 填充「保存到主题」下拉框：首项为「不添加到主题」，其余为现有主题
        final List<Subject> subjectList = new ArrayList<>();
        List<String> subjectLabels = new ArrayList<>();
        subjectLabels.add("不添加到主题");
        SubjectDao subjectDao = new SubjectDao(this);
        subjectDao.open();
        try {
            List<Subject> all = subjectDao.getAllSubjects();
            for (Subject s : all) {
                subjectList.add(s);
                subjectLabels.add(s.getTitle());
            }
        } finally {
            subjectDao.close();
        }
        ArrayAdapter<String> subjectAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, subjectLabels);
        subjectAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        subjectSpinner.setAdapter(subjectAdapter);

        // 获取并显示最近标签
        Context context = this;
        List<String> recentTags = RecentTagsManager.getRecentTags(context);
        if (!recentTags.isEmpty()) {
            TextView recentTagsLabel = dialogView.findViewById(R.id.text_recent_tags_label);
            recentTagsLabel.setVisibility(View.VISIBLE);

            for (String tag : recentTags) {
                TextView tagView = (TextView) LayoutInflater.from(context)
                        .inflate(R.layout.item_recent_tag, recentTagsContainer, false);
                tagView.setText(tag);
                tagView.setOnClickListener(v -> {
                    String currentText = tagsInput.getText().toString().trim();
                    // 如果输入框不为空且不以逗号结尾，添加逗号分隔符
                    if (!currentText.isEmpty() && !currentText.endsWith(",") && !currentText.endsWith("，")) {
                        tagsInput.setText(currentText + "，" + tag);
                    } else {
                        // 如果为空或以逗号结尾，直接添加标签
                        tagsInput.setText(currentText + tag);
                    }
                    // 将光标移到末尾
                    tagsInput.setSelection(tagsInput.getText().length());
                });
                recentTagsContainer.addView(tagView);
            }
        }

        // 推荐标签：按标题语义，点击填入标签输入框
        TextView recommendTagsLabel = dialogView.findViewById(R.id.text_recommend_tags_label);
        FlexboxLayout recommendTagsContainer = dialogView.findViewById(R.id.recommend_tags_container);
        String recommendTitle = titleInput.getHint() != null ? titleInput.getHint().toString() : "";
        TagRecommender.recommend(context, recommendTitle, null, recommendedTags -> {
            if (recommendedTags.isEmpty() || recommendTagsLabel == null || recommendTagsContainer == null) {
                return;
            }
            recommendTagsLabel.setVisibility(View.VISIBLE);
            for (String tag : recommendedTags) {
                TextView tagView = (TextView) LayoutInflater.from(context)
                        .inflate(R.layout.item_recent_tag, recommendTagsContainer, false);
                tagView.setText(tag);
                tagView.setOnClickListener(v -> {
                    String currentText = tagsInput.getText().toString().trim();
                    if (!currentText.isEmpty() && !currentText.endsWith(",") && !currentText.endsWith("，")) {
                        tagsInput.setText(currentText + "，" + tag);
                    } else {
                        tagsInput.setText(currentText + tag);
                    }
                    tagsInput.setSelection(tagsInput.getText().length());
                });
                recommendTagsContainer.addView(tagView);
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("保存链接")
                .setView(dialogView)
                .setPositiveButton("保存", (d, which) -> {
                    // 如果用户没有输入，使用 hint 中的默认值
                    String title = titleInput.getText().toString();
                    if (TextUtils.isEmpty(title)) {
                        title = initialTitle;
                    }
                    String finalUrl = urlInput.getText().toString();
                    
                    if (!TextUtils.isEmpty(title) && !TextUtils.isEmpty(finalUrl)) {
                        LinkItem newLink = new LinkItem(
                            title,
                            finalUrl,
                            sourceApp,
                            originalIntent,
                            targetActivity
                        );
                        String[] tags = tagsInput.getText().toString().split("[,，]");
                        List<String> tagList = new ArrayList<>();
                        for (String tag : tags) {
                            String trimmedTag = tag.trim();
                            if (!trimmedTag.isEmpty()) {
                                tagList.add(trimmedTag);
                            }
                        }
                        newLink.setTags(tagList);
                        linkDao.insertLink(newLink);
                        LinkSync.recordCreate(newLink);

                        // 若在下拉框中选了某个主题，则添加到该主题
                        int subjectPos = subjectSpinner.getSelectedItemPosition();
                        if (subjectPos > 0 && subjectPos <= subjectList.size()) {
                            Subject chosen = subjectList.get(subjectPos - 1);
                            SubjectUtil.addLinkToSubjectById(this, chosen.getId(), newLink.getId());
                        }

                        // 仅剪切板流程保存后清除剪贴板，分享流程不清除
                        if (clearClipboardOnSave) {
                            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
                        }

                        Snackbar.make(binding.getRoot(), "已保存：" + title, 
                                Snackbar.LENGTH_LONG).show();

                        NavController navController = Navigation.findNavController(this,
                                R.id.nav_host_fragment_content_main);
                        navController.navigate(R.id.nav_home);

                        // 通知 HomeFragment 记录添加链接的时间（用于洗牌模式判断）
                        navController.addOnDestinationChangedListener(new NavController.OnDestinationChangedListener() {
                            @Override
                            public void onDestinationChanged(@NonNull NavController controller,
                                                            @NonNull NavDestination destination,
                                                            @Nullable Bundle arguments) {
                                if (destination.getId() == R.id.nav_home) {
                                    // 找到 HomeFragment 并记录添加链接的时间
                                    Fragment fragment = getSupportFragmentManager()
                                            .findFragmentById(R.id.nav_host_fragment_content_main);
                                    if (fragment instanceof HomeFragment) {
                                        ((HomeFragment) fragment).recordLinkAddTime();
                                    }
                                    navController.removeOnDestinationChangedListener(this);
                                }
                            }
                        });
                    }
                })
                .setNegativeButton("取消", (dialog1, which) -> {
                    // 用户取消时也清除剪贴板，避免再次触发
                    // ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    // clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
                })
                .create();

        // 添加对话框关闭监听
        dialog.setOnDismissListener(dialogInterface -> {
            // 对话框关闭时（包括点击外部区域）也清除剪贴板
            // ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            // clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
        });

        dialog.show();

        // 在后台获取网页标题
        fetchTitleFromUrl(url, titleInput);
    }

    private void fetchTitleFromUrl(String url, EditText titleInput) {
        // 策略拦截：命中 SKIP 策略的平台直接退出后台抓取，保留原始链接
        java.util.Optional<LinkProcessStrategy> hit = LinkStrategies.match(url);
        if (hit.isPresent() && hit.get().action() == LinkProcessStrategy.Action.SKIP) {
            Log.d("FetchTitle", "Skipped by strategy: " + hit.get().getName() + " url=" + url);
            return;
        }

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler handler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            
            String title = "";
            try {
                if (url.contains("weixin.qq.com")) {
                    title = CrawlUtil.getWeixinArticleTitle(url);
                } else {
                    title = CrawlUtil.fetchTitleCommon(url);
                }
            } catch (Exception e) {
                Log.e("FetchTitle", "Error fetching title", e);
            }

            final String finalTitle = title;
            handler.post(() -> {
                if (!TextUtils.isEmpty(finalTitle)) {
                    titleInput.setText(finalTitle);
                }
            });
        });
    }

    @SuppressLint("ResourceType")
    private void updateNavHeader() {
        try {
            NavigationView navigationView = binding.navView;
            View headerView = navigationView.getHeaderView(0);
            ImageView profileImage = headerView.findViewById(R.id.nav_header_image);
            TextView usernameText = headerView.findViewById(R.id.nav_header_username);
            TextView emailText = headerView.findViewById(R.id.nav_header_email);

            SharedPreferences prefs = getSharedPreferences("UserProfile", MODE_PRIVATE);
            String username = prefs.getString("username", getString(R.string.nav_header_title));
            String email = prefs.getString("email", getString(R.string.nav_header_subtitle));
            String imageUri = prefs.getString("profile_image", "");

            usernameText.setText(username);
            emailText.setText(email);

            // 检查是否有自定义头像
            if (!TextUtils.isEmpty(imageUri)) {
                try {
                    Uri uri = Uri.parse(imageUri);
                    if (uri.getPath() != null && new File(uri.getPath()).exists()) {
                        profileImage.setImageURI(null); // 清除之前的图片
                        profileImage.setImageURI(uri);
                    } else {
                        // 如果自定义头像文件不存在，清除URI并使用默认logo
                        prefs.edit().remove("profile_image").apply();
                        profileImage.setImageResource(R.mipmap.ic_launcher);
                    }
                } catch (Exception e) {
                    Log.e("MainActivity", "Error loading profile image", e);
                    profileImage.setImageResource(R.mipmap.ic_launcher);
                }
            }
            // 如果没有设置自定义头像，保持使用默认的ic_launcher（在XML中已设置）
        } catch (Exception e) {
            Log.e("MainActivity", "Error updating nav header", e);
        }
    }

}