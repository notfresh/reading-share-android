# 2.8.16

阅读页标题栏显示当前链接标题(原来恒为 nav label「阅读」)。

**根因**:`nav_reader` 的 nav label 是「阅读」,NavigationUI 导航时设进 toolbar;
`ReaderFragment` 原来只在 `webView.getTitle()` 非空时用 `requireActivity().setTitle()` 覆盖,
而不少站点标题为空/异步设置 → 覆盖不执行 → 一直显示「阅读」。

**改动**
- `util/ToolbarTitle`(新增) —— 标题取值与截断规则的**单一来源**,可测
  取值优先级:**DB 标题优先**(你自己写的标题最准),网页标题兜底;超 30 字截断加省略号
- `ui/reader/ReaderFragment`
  - `openById` 顺手取 `LinkItem.getTitle()` 存进 `dbTitle`,**立刻**设标题栏
    (不再等网页加载完才显示)
  - `onPageFinished` 改走 `applyToolbarTitle(webTitle)`
  - `applyToolbarTitle` 直接设 ActionBar 标题(`requireActivity()` 返回
    `FragmentActivity`,没有 `getSupportActionBar()`,故按 `AppCompatActivity` 判定)

**测试**:`ToolbarTitleTest` 8 个用例(DB 优先/兜底/都空返回 null/截断/边界 30 字不截断/去空白)

# 2.8.15

仅版本号修正 —— 2.8.14 出了两个不同的包(同版本号),导致装错。
内容与 2.8.14 相同,只是把版本号抬到 2.8.15 / v110 以便区分。

# 2.8.14

主题页右上角标题栏菜单新增「添加到桌面」:把**当前打开的这个主题**整体做成桌面快捷方式,
点开直达该主题。与主题列表里已有的「添加到桌面」完全同一套交互。

**改动**
- `util/SubjectShortcutHelper`(新增) —— 图标选择弹窗 + 相册选图读取的**单一来源**,
  把原先散在 `SubjectAdapter` / `SubjectListDialog` 的近复制代码收拢
- `res/menu/subject_detail_menu.xml` —— 加「添加到桌面」菜单项
- `ui/subject/SubjectFragment` —— 菜单分支 + 相册回传(当前主题 = `subject` 字段)
- `ui/subject/SubjectDetailActivity` —— 同上(当前主题 = Intent 带 id 查出的 `subject`)
- `adapter/SubjectAdapter`、`ui/subject/SubjectListDialog` —— 改为复用 `SubjectShortcutHelper`

**复用的现成能力**:`ShortcutUtil.createSubjectShortcut`、`ImageUtil.createGalleryPickerIntent` /
`uriToBitmap` / `resizeToSquareForShortcut`

**注**:2.8.14 之前的一版误把「添加到桌面」加在了主题项(单条内容)长按菜单上,
已由 `40b948d` 撤销 —— 桌面快捷方式针对的是主题本身。

# 2.8.13

agent 新增「链接 ↔ 主题」能力:添加 / 移除,单条 / 批量。

**新增工具**
- `add_link_to_subject(link_id, subject_id, copy_from_subject_id?)`
  —— 添加到主题;已在该主题则**跳过**(去重)
- `remove_link_from_subject(link_id, subject_id)`
  —— 从主题移除,**只删关系行**,链接本身完全不动
- `add_links_to_subject(link_ids[], subject_id)` —— 批量添加,**一次最多 10 条**
- `remove_links_from_subject(link_ids[], subject_id)` —— 批量移除,**一次最多 10 条**

**数据模型(这次理清的)**
- `links` 表 = 链接自己的属性(标题/URL/标签/置顶),**没有任何主题字段**
- 链接和主题的归属**只存在于关系表 `subject_items`**(一行 = 一条关联)
  - `subject_id` → FK 指向 `subjects._id`
  - `link_id` → **无 FK**(链接被删后关系行要留着,UI 显示「链接已删除」)
  - 该行还带 `remark` / `order_index` / `is_archived`
- `subject_item_images` 挂在 `subject_items` 上,一行可有多张图

所以 add / remove **只动 `subject_items` 行,绝不碰 `links` 行**。

**移动 = 添加 + 移除(组合)**
用户拍板:移动由 agent 组合两个工具完成,不做 move 工具。
关键在**顺序** —— 必须先加后删,且图片要**物理拷贝**过去:
1. 读源关系行(linkId / remark / images[])
2. **物理拷贝**图片文件 → 目标主题的新路径
3. 在目标主题建新关系行(linkId + remark + 新图片路径)
4. 删源关系行(`deleteSubjectItem` 会物理删源图片文件)

为什么必须物理拷贝:共用同一路径的话,第 4 步删源行时会把图片文件一起删掉,
目标主题就变成死链。拷贝复用 `ExportUtil.copyFile`,落到 `filesDir/subject_images/`。

**去重要查归档项**
`getSubjectItemsBySubjectId` 过滤掉了 `is_archived=1`,只查活跃项会让
归档里的链接被重复添加 —— 判重时活跃项 + 归档项都查。

**确认弹窗**
`AgentToolDetail` 泛化成「参数名 → 标题」映射:任何参数都能补一行
`<参数名>_title: 标题`,id 原值保留不变。`subject_id` 也支持了。

**主题不进同步事件流**
只有 `links` 一个 topic,主题关系是纯本地数据 —— 这几个工具不产生同步事件。

---

# 2.8.12

agent 确认弹窗:链接 id 与标题**同时**显示 —— id 保持原值,标题另起一行。

**问题**
- 2.8.11 把弹窗里的 `link_id` 直接替换成了标题,id 不见了
- id 对 LLM 有用(它是参数原值),对用户意义不大 —— 两者应该都要

**改动**
- `AgentToolDetail.describe()` 改为:`link_id` 行原样输出,紧跟其后追加
  `link_title` 行;标题查不到就不出这一行(不留空行)

---

# 2.8.11

agent 新增 `delete_link` 工具;确认弹窗里的链接显示标题。

**新增**
- `delete_link(link_id)` —— 删除一条链接,和用户手动删除走同一条路:
  `LinkDao.deleteLink(id)` + `LinkSync.recordDelete(item)`
  (delete 是 tombstone,按 URL 作 entity_id,跨端自动同步)
- `requiresConfirm=true` —— 执行前弹确认框,用户点头才真删
- 新增 `ui/agent/AgentToolDetail` —— 确认弹窗文案格式化(纯逻辑,可单测);
  JSON 解析留在弹窗层(JVM 单测里 org.json 是 stub)

---

# 2.8.10

修 WebView/阅读页打标签必崩 + 改标题必崩。

**问题**
- 打标签 / 改标题一律弹「保存标签失败」,链接也不入库
- 崩在:后台线程(`add-tag-dialog`)调 `ReaderFragment.url()` → `webView.getUrl()`
- Android 规定 WebView 方法只能在创建它的线程(主线程)上调用

**根因**
- 两个宿主的 `PageTarget.url()` 实现都读了 `webView.getUrl()`
- 2.8.8 把判定改成「先按 URL 校验 linkId」后,必然要调 `target.url()` → 崩
- 2.8.7 老写法先取 `target.linkId()`(`currentLinkId`,不碰 WebView),
  链接存在时 `target.url()` 因 `item == null` 短路**根本不会被求值** → 不崩
- 这是 2.8.8 引入的回归,不是老 bug

**改动**
- 新增 `ui/webview/PageTargetSnapshot` —— 主线程(弹窗打开时)把
  `linkId/url/originalUrl/title` 拍成不可变快照,后台线程只读快照
- `AddTagDialog` / `EditTitleDialog` 改用快照(`EditTitleDialog` 同病,一并修)

---

# 2.8.9

打标签失败时弹诊断弹窗 + 异常写剪贴板 —— 取证用,不是修复。

**背景**
- 2.8.8 改完用户反馈「还是标签保存失败」,但读代码看不出错
- 手上只有「读代码」和「读服务端」两条路,都拿不到用户手机上的真实报错

**改动**
- `AddTagDialog` 失败分支收集现场(异常类名 + 完整堆栈 + linkId/url/originalUrl/title)
- 失败时弹「保存标签失败(诊断)」对话框,内容同时写进剪贴板(`CrashClipboard`)

---

# 2.8.8

WebView/阅读页打标签:标签不再打到别的链接上,库里没有的链接会自动创建。

**问题**
- 在 A 页里点进 B 页(比如文章页里点开另一篇文章),再点「加标签」
- 标签被打到了 **A** 上,B 永远不会被创建 —— 用户以为"没存"的那条,实际记在了上一条头上
- 附带:WebView 路径打的标签**完全不产生同步事件**,另一端永远收不到

**根因**
- `AddTagDialog.saveToDao()` 无条件信任 `target.linkId()`
- 而 linkId 来自「队列里那条链接」
  (`WebViewActivity.contextIds[currentIndex]` / `ReaderFragment.currentLinkId`),
  **页内跳转后它并不会变** —— 它是队列身份,不是当前页面身份
- 于是「库里没有这条链接 → 按当前页 URL 新建」那个分支永远走不到
- 回归点:2.3.21.1(`6424f91`)把三份内联弹窗收敛成共享 `AddTagDialog` 时,
  旧内联版是「只看 URL、库里没有就 insertLink」,收敛时把「按 linkId 定位」带进来了

**改动**
- 新增 `util/PageLinkIdentity` —— 身份判定规则(纯函数,可单测):
  库里那条的 URL 必须与「当前页 URL」或「重定向前原 URL」一致才算同一页。
  两条候选的用法与 §27.4 重定向白名单一致(短链 302 时库里存短链、页面已是真页)
- `AddTagDialog.resolveLinkId()` 改为三级判定:
  ① linkId 指向的记录 URL 对得上 → 就是它
  ② linkId 无效或 URL 对不上 → 按当前页 URL 查,查不到再按原 URL 查
  ③ 都查不到 → null = 库里没有这条链接 → **按当前页 URL 新建一条**
- `saveToDao()` 补同步埋点:新建走 `LinkSync.recordCreate(item)`,
  改标签走 `LinkSync.recordUpdate(item, dao)`(带 dao 版本从库里读 pinned 真值,
  避免把「未置顶」这个假值同步出去冲掉对端置顶 —— §36 的教训)

**验证**
- 新增 `util/PageLinkIdentityTest`(7 个用例)覆盖:
  URL 完全一致 / 页内跳到另一篇 / 短链 302 匹配原 URL / 空值 / 只靠原 URL 匹配
- `clean assembleDebug` BUILD SUCCESSFUL(**47/47 tasks executed**,非 UP-TO-DATE)
- 全套 245 tests / 2 failed —— 2 个均为**既有基线失败**:
  `EventLogClientTest.paging_walks_full_stream_in_order` +
  `SyncApiClientTest.shouldEncryptRemoteAndMalformedAddresses`
  (用 `git stash` 撤掉本次改动复跑,同样失败 → 非本次引入)
- **未验证**:真机上的重定向场景(302 短链 / 页内跳文章)需实机确认

---

# 2.8.7

设置页:「阅读页数据来源」区块从页面最底部移到「选择默认启动页」下方。

**问题**
- 阅读来源(来源类型 + 具体项两个下拉)原先落在设置页最底部,要滚过十几屏才看得见
- 它跟「启动页」是一对(都是决定打开后进哪个页/读什么),却隔得很远

**根因**
- 该区块是运行时动态插入的:`ReaderSourceSectionBinder.bind()` 里
  `sectionContainer(root)` 返回的是 ScrollView 的**根容器**,
  于是 `container.addView(sectionTitle)` + 两个 `Dropdown.attach(ctx, container)`
  全都追加到了末尾 —— 位置由代码决定,布局改不了

**改动**
- `fragment_slideshow.xml`:在 `default_tab_dropdown_host` 正下方新增专用宿主
  `reader_source_host`(LinearLayout)
- `ReaderSourceSectionBinder.sectionContainer()`:改为取 `R.id.reader_source_host`,
  不再取 ScrollView 根容器 —— **位置改由布局决定,代码只管往里填**
- 区块标题的 24dp topMargin 正好作为与上方「启动页」下拉的间隔,不用额外调

**为什么不用「按索引插到第 N 个位置」**:那要把「插在哪」这种布局知识写回代码,
以后有人调整设置页顺序就会错位。专用宿主容器 = 位置归布局、代码不猜。

**验证**
- `assembleDebug` BUILD SUCCESSFUL(12 个 task 实际执行)
- `aapt2 dump xmltree` 确认进了 APK 且顺序正确:
  TextView(「选择默认启动页」) → LinearLayout(default_tab_dropdown_host)
  → LinearLayout(reader_source_host) → CheckBox
  id 值交叉核对:reader_source_host=0x7f090285,紧随 default_tab_dropdown_host=0x7f09011b 之后
- 全套 238 tests / 2 failed(2 个均为既有失败:`EventLogClientTest` / `SyncApiClientTest`)
- **未验证**:实际视觉位置与间距需真机确认

---

# 2.8.6

抽屉头部:头像旁边加「浏览历史」入口。

**问题**
- 浏览历史只能从设置页(「浏览历史」按钮)或 WebView 菜单进,抽屉里没有入口
- 抽屉是最常用的导航入口,历史却是「藏起来的」

**改动**
- `nav_header_main.xml`:头像与新增按钮包进一层横向 LinearLayout(底部对齐)
  - 按钮 = `ImageButton` 44dp,`?attr/selectableItemBackgroundBorderless` 背景(带水波纹反馈)
  - 白色 tint(抽屉头图是深蓝底 `@color/primary`)
- 新图标 `drawable/ic_browse_history.xml`:三条列表横线 + 右下角时钟角标
  - **刻意不撞 `ic_history`**(那个是「整枚时钟 + 回转箭头」,已被 AI 对话历史占用,见 `menu/agent_menu.xml`)
  - 两者主形不同:一个是横线列表,一个是整枚时钟
  - 形状用浏览器模板自检过(24/36/48/56/96px,浅底黑 icon + 深底白 icon)
- `MainActivity.java`:接线到 `LinksHistoryActivity`
  - **冒泡坑**:整块抽屉头部都挂了「跳个人主页」的点击(`MainActivity.java:138`),新增按钮必须消费自己的点击,否则点历史会同时跳个人主页。`ImageButton` 默认 `clickable=true` 会消费 DOWN/UP,父级 `onClick` 不触发
  - 沿用工程既有写法:先 `closeDrawer` 再延迟 250ms 启动 Activity(等抽屉关闭动画)
- 新增 string `nav_header_history_desc`

**验证**
- `assembleDebug` BUILD SUCCESSFUL(12 个 task 实际执行)
- `aapt2 dump xmltree` 确认进了 APK:`ImageButton` + `src=ic_browse_history` + `tint=白` + id + contentDescription 全在
- 全套 238 tests / 2 failed(2 个均为既有失败:`EventLogClientTest` / `SyncApiClientTest`,与本次改动无关)
- **未验证**:按钮的实际视觉位置与点击行为需要真机确认

---

# 2.8.5

修复:本机置顶的链接很快就被取消掉。

**问题**
- 在本机点了置顶,过一会儿就自己变回未置顶
- 服务端事件流取证:6469 条真实事件里有 **8 次**「置顶被静默清掉」

**根因(三处,互相独立)**

1. **DAO 读路径漏读 `is_pinned`**(主因)
   - `LinkDao.createLinkItemFromCursor` 没读 `is_pinned` 列,而同文件 `cursorToLinkItem` 读了
   - 它是 `getLinksPage` / `getLinkById` / `getLinkByUrl` 的共同入口
   - → 这些路径拿到的 `item.isPinned()` 恒为 `false`
   - 写路径完整、读路径漏一列 = 静默丢字段(与 2.6.x 的 `COLUMN_REMARK` 同款)

2. **埋点 payload 用了这个假值**
   - `openLink`(点开一次链接)、`addTagToLink`(加个标签)都会发 update 事件
   - payload 里 `pinned=false`(其实是假的)→ 同步出去把另一端的置顶冲掉
   - 实证:`2026-11-25T23:03:47` 那条事件的改动字段只有 `['pinned']` 自己

3. **折叠层把「远端默认值」当「权威值」**
   - 字段级 LWW 在 `old` 缺失时退化成「全字段覆盖」
   - 远端 create 事件(`old` 恒为 null)晚到 → 整条覆盖本地 → 置顶被冲掉
   - 实证:置顶后 4 分钟被对端一条 create 冲成 False

**改动**
- **A** `createLinkItemFromCursor` 补读 `is_pinned`;顺带删掉功能重复的 `cursorToLinkItem`,两个工厂合一
- **B** 新增 `links/SyncFieldPolicy` —— 折叠策略的**唯一决策处**
  - `old` 能证明变更(有该字段、值不同)→ 覆盖
  - `old` 证明不了 → 只有远端该字段**带信息量**(非默认值)且与本地不同才覆盖
  - 远端传 `pinned=false` = 「我没带这个字段的信息」,不能拿来清本地的 `pinned=true`
  - 纯 Java 不依赖 org.json → 可被普通 JUnit 覆盖
- **C** `LinkSync.recordUpdate(item, dao)` —— payload 的 `is_pinned` 从库里读真值(按 URL 查,不用调用方手上那个可能过期的对象)
  - 18 处埋点全部改传 dao
- **插件端同步同一套折叠语义**(`duxiang-ext/js/eventlog.js` 的 `resolveChangedFields`)
  - 两端口径必须一致,否则又是「同一个事件在两个端折叠结果不同」

**验证**
- 新增 24 个单测(`SyncFieldPolicyTest` 22 个 + `SyncFieldPolicyCrosscheckTest` 2 个)
- **用服务端真实事件流(6469 条)跑前后对比**:
  - 修复前 = 8 次置顶被擦除
  - 只修 B = 6 次(修掉「对端 create 晚到」那 2 次)
  - **B + C = 0 次**,且最终置顶数 6 保持不变(没把真置顶也弄丢)
- Android 侧与插件端跑同一份事件流,结论**完全一致**(实体数 3416 / 最终置顶 6 / 擦除 0)
- 全套 238 tests / 2 failed(2 个均为既有失败,`git stash` 基线同样失败)
- `clean assembleDebug` BUILD SUCCESSFUL

---

# 2.8.4

重做「猜你喜欢」:推荐会变,不再每次第一条都一样。

**问题**
- 每次进阅读页,加载的第一条内容总是固定的
- 翻过 50 条后,补页拿回的还是同一批头部内容 —— 队列里出现重复
- 库里很多链接没标签,而旧实现只按标签匹配 → 无标签链接根本进不了推荐

**改动**
- **打分改成「标签 + 标题关键词」**
  - 标签权重:近 30 天读过的链接所带标签的阅读次数
  - 标题关键词权重:近 30 天读过的标题抽关键词后的阅读次数
  - 无标签链接现在能靠标题进候选(旧实现直接把它们全排除了)
- **排序改成加权随机**(Efraimidis–Spirakis 抽样)
  - 高分内容仍偏向排在前面(保留"猜你喜欢"的推荐感)
  - 但具体谁排第几是随机的 → 第一条不再是固定的那一条
- **翻页补页不再重复**
  - 旧实现丢弃了 offset 参数,补页拿回同一批头部内容
  - 现在按 offset 在推荐快照里取,快照不够才向后扩池
- **阅读页开始记阅读历史**
  - 之前只有独立 WebView 页会记,阅读页不记
  - 导致"你常读哪类"的权重在阅读页场景下一直是空的,推荐实质是静态的
- 标签推荐(加标签弹窗的"推荐"区)的标题抽词口径,
  统一到新的 `TitleKeywords`(两处不再各写一份)

**验证**
- 16 个新单测全过(打分/排序/抽词)
- `clean assembleDebug` BUILD SUCCESSFUL

# 2.8.3

阅读页支持后台播放音频(切桌面/锁屏不断声)。

- 阅读页的 WebView 换成 `BackgroundAudioWebView` —— 拦住系统的可见性事件,
  App 切后台时 WebView 以为自己还可见,音频继续播
  (和独立 WebView 页用的是同一个类,那页早就能后台播了)
- 切后台时让 WebView 继续渲染(`setWillNotDraw(false)`),
  靠动画播放的音频不会跟着画面一起停
- 回前台时恢复页面里的定时器,轮询/自动下一条不会卡住
- **顺带修掉一个浪费**:之前只是切了个 Tab 也会启动后台保活服务,
  通知栏会冒一条没用的「后台播放」
  - 现在只有 App 整体进了后台(切桌面/锁屏)才申请保活
  - 切 Tab 时 App 还活着,不申请

# 2.8.2

修复:打开图片时看不到已画的圈注,要先进标注模式才显示。

- 原因:打开图片时只加载了版本链(给版本条用),没把笔迹画到画布上
  - 笔迹只在这三个时刻被画上去:进标注模式、切版本、退出标注
  - 所以一进页面画布是空的,得先进标注模式"刷新"一下才看得到圈
- 现在图片一加载完就把当前版本的笔迹直接画出来,不用先进标注模式
- 笔迹位置跟着图片缩放走,和之前一样

# 2.8.1

修复:「移动笔迹」一点击笔迹就瞬间飞走(看着像标记消失了)。

- 原因:拖动时每次手指移动都把位移**加**在当前笔迹上,而不是从拖动起点算绝对位置
  - 第一次移动 +5,第二次又 +5(实际已移 5)→ 变成 10,第三次 15……位移越叠越大,一碰就飞出屏幕
- 改成:拖动过程中始终以「按下那一刻的笔迹」为基准,算出绝对位置
- 新增 6 个单元测试锁住这条规则,防止再犯

# 2.8.0

图片标注:笔迹可以拖动移动、选中后可删除,椭圆能拖角点改大小。

- 工具栏多两个按钮:**移动笔迹**、**删除选中笔迹**
- 「移动」模式下:
  - 点一下某笔 → 选中(白色虚线框)
  - 拖动 → 整笔跟着手指走(圈注不再只能重画,画歪了直接挪)
  - 椭圆选中后四个角有小白方块,拖角点 → 椭圆变大变小
  - 点空白处 → 取消选中
- 「删除选中笔迹」删掉当前选中的那一笔(整笔删,不是撤一笔)
- 椭圆内部点一下也算选中(圈住的一整块都能拖),不只是描边
- 命中判定跟着图片缩放走 —— 放大后手指依然好点中,不会乱命中
- 笔迹移动/缩放后,「未保存」提示照常亮起,保存成版本就存新位置
- 工具栏按钮变多,窄屏放不下 → 工具栏改成可左右滑动

# 2.7.0

图片标注:版本只存笔迹,画质零损失 + 椭圆填充 + 未保存提示。

- **标注版本不再存合成图,只存笔迹**(矢量数据,一个版本几 KB)
  - 之前每保存一版会把笔迹烤进一张 JPEG 存下来 → 反复压缩画质掉,而且图和画布各画一份笔迹(圈注画两遍)
  - 现在图片始终是原图,笔迹由画布实时渲染 → 切版本瞬间完成,放大看也不会糊
- **椭圆圈注有半透明填充**了,圈出来的地方更醒目(描边 + 淡填充)
- **画完没保存会有「未保存」提示**,在图片右上角
  - 画了新笔、撤销过一笔都会亮起;保存成版本后自动熄灭
- **退出标注模式会先问一句**:笔迹还没存成版本的话,提示会丢,确认后才退
  - 退出去不会"凭空消失"——画面回到当前已保存版本的样子
- **导出到相册 = 原图 + 此刻画布上的笔迹实时合成**,不管这批笔迹有没有存成版本
  - 画完直接导出不丢笔迹
- 删版本后如果之前存过旧格式的合成图文件,顺手清掉

# 2.6.2

图片标注:版本条常驻 + 可删版本。

- 版本条一直显示在图片下方(不用进标注模式也能看),默认停在最新版本,当前版本高亮
- 点版本条目切换,图和笔迹一起换
- **长按**版本条目弹确认框,删掉该版本(原图不可删)
- 删的是当前版本 → 自动跳回上一个;删的不是当前版本 → 停在原来那一版
- 删完剩下的版本号重新排成连续的(0,1,2...),下次保存不会撞号

# 2.6.1

修复:标注模式下图片不能缩放了。

- 之前进入画笔模式会把图片控件整个禁用,导致双指缩放、双击放大都用不了
- 现在画笔模式下手势这样分:单指画画、双指缩放和拖动图片、双击放大/复位
- 笔迹依然跟着图片缩放,位置不会飘

# 2.6.0

图片支持圈注:自由手绘 + 椭圆圈注,标注有历史版本可切换。

- 图片查看器右上角「标注」进入画笔模式,底部工具栏切换自由画/椭圆、红黄绿三色、撤销
- 每保存一次标注产生一个新版本,底部横条列出全部版本(原图 + 各版本),点一下就切过去
- 标注默认**只存在应用私有目录,系统相册看不见**;要分享出去得点「导出到相册」,存到「Pictures/读享」
- 笔迹坐标记在图片自己的像素坐标上,放大缩小图片时笔迹跟着一起动,位置不会飘
- 画笔模式下关掉图片的拖动手势,避免画线和拖图打架
- 线宽按图片尺寸自适应,大图小图都看得清
- 删除文档时连带清掉它的标注版本文件,不留垃圾

# 2.5.1

修复「添加到桌面 → 从相册选图标」报「处理图片时出错」。

- 选完相册图片后弹「处理图片时出错: y + height must be <= bitmap.height()」,图标设不上
- 原因是裁剪成方形图标时算出的缩放尺寸比目标少 1 像素(比如要 256 算出 255),裁剪区域超出图片范围
- 尺寸计算改成整数运算,短边精确等于目标值,不再出现差 1 像素的情况
- 文档页、主题页、首页三处选图标都用同一套逻辑,一并修好

# 2.5.0

文档页支持打开图片。

- 图片格式(jpg/jpeg/png/gif/webp/bmp)导入文档页后能直接打开,之前会被当成文本、点开报错
- 新增图片查看器:全屏显示,双指缩放、双击放大、单指拖动
- 大图按屏幕尺寸采样解码,不再直接解码原图导致内存溢出
- 图片的桌面快捷方式会跳图片查看器,不是 PDF 阅读器
- 打开方式统一由一处决定(列表点击和桌面快捷方式走同一套逻辑),以后加新格式只改一处
- 图片格式是在这个版本之后才支持的,之前导入的图片在库里被记成「文本」,现已自动纠正回「图片」,不用重新导入

# 2.4.12

链接同步重构：entity_id 改为 URL + 字段级合并。

- 同步的跨端身份从本地自增 id 改成 URL——自增 id 两台设备必然碰撞,且与插件端对不上
- 字段级 LWW:手机改标题 + 插件改置顶同时发生时,两边改动都保留(旧逻辑整条覆盖会盖掉先到方的改动)
- 折叠远端事件只覆盖同步字段(title/url/timestamp/is_pinned),source_app/备注/摘要/点击数等本地独有字段不被远端空值冲掉
- 与 Chrome 插件(duxiang-ext)wire 格式逐字段对齐:tags 数组、timestamp 毫秒、pinned 布尔

# 2.4.11

加标签弹窗、保存链接弹窗新增「推荐标签」区。

- 弹窗在「最近标签」下方新增推荐标签 chips:按页面标题与已有标签的语义相似度推荐(本地 bge-micro-v2 模型,离线),复用标签向量缓存
- 打分与标签排序同口径(中文掺字符相似度);≥0.30 分才推,top 3、最高分≥0.60 放宽到 5
- 只从已有标签里推荐,不新建;没有够格的推荐时推荐区整个不显示;点击推荐 chip 填入输入框(与最近标签同交互)
- 两个入口都带:加标签弹窗(AddTagDialog)+ 保存链接弹窗(MainActivity.showSaveLinkDialog)

# 2.4.10

「关于」弹窗内嵌最近 10 版更新日志。

- 设置 → 关于:头部(应用名/版本/可点 GitHub 链接)下方新增最近 10 个版本的 release note,最新在最上,弹窗可滚动
- 日志在**构建时**从 dev-docs/release.md 自动生成(scripts/gen_release_notes.py + preBuild 钩子)——单一来源仍是 release.md,发版改完它编译即生效
- 日志文件读取失败时降级显示占位文案,不影响弹窗打开

# 2.4.9

同步删除两处漏洞修复(墓碑机制)。

- **删除墓碑**:本地 delete 后,事件流里该链接的墓碑永久有效——对端晚到的 create/update(离线期间的改动、重装后的全量灌入)不再把已删链接复活
- **级联删标签补发事件**:级联删除标签时被一并删除的链接,现在会补发 delete 事件到其它设备(此前对端永远看不到这些删除,且改链接时会把它们带回来)
- 已知不修:非级联删标签/合并标签仍不进同步(需新开 tags topic,单独立项)

# 2.4.7

WebView 页新增「Chat with AI」菜单项(Activity 与阅读页 WebView 共用)。

- 一键把当前页面作为上下文带进 AI 助手页:标题、链接、正文(尽力提取,截断 2000 字)
- 上下文**填进输入框不自动发送**,用户补自己的问题再点发送
- 正文拿不到(多媒体/爬取失败)只带标题+URL,不报错
- 实现:新建 `util/ChatContextBuilder`(组装单一来源);`WebViewMenuActions.chatWithAi()`
  后台爬取 → `MainActivity.handleNavigation()` 识别 `navigate_to=agent` →
  `AgentFragment.applyPresetContext()` 读 args 预填输入框;普通入口(无 args)零影响

# 2.4.6

阅读页数据来源新增第 5 个选项:**猜你喜欢**(For you)。

## 算法

- 核心思想:你最常读哪类,就推荐哪类里你还没读的
- 兴趣权重 = 最近 30 天阅读历史(links_history.visited_at)按标签聚合的阅读次数
- 候选打分:未读链接 score = 所属标签权重之和;无标签的链接用域名阅读次数兜底
- 已读过的链接自动剔除;读完一批(5 个)滚动重算,重进阅读页也重算
- 同分随机洗牌,每次进入的信息流都不一样

## 实现落点

- 新建 `reader/ForYouSource.java`(算法主体,实现既有 `ReaderSource` 接口)
- `LinkDao` 新增 `getForYouCandidates` / `getForYouDomainCandidates`(权重聚合在 SQL 层)
- `ReaderSourceSpec.TYPE_FOR_YOU` + `ReaderSources` 注册一行 + 设置页下拉加项(中英双语)
- 无新表、无新 SP 字段、无状态,回滚 = 单 commit revert

设计文档:`docs/261101-feature-Guess you like.md`。

# 2.4.5

AI 助手新增两个工具:**按日期查链接**、**用 WebView 直接打开链接**(都不需要确认)。

## list_links_by_date(只读)

- 参数 `date: "yyyy-MM-dd"`,不传 = 今天
- 口径 = **设备本地时区的自然日** `[00:00:00.000, 次日 00:00:00.000)`
- 返回该日创建的链接(id / 标题 / URL / HH:mm),按时间倒序;默认 20 条,上限 50
- 新增 `LinkDao.getLinksByTimeRange(startMs, endMs, limit)`,走现成 `idx_links_timestamp` 索引

## open_link(只读,直接放行)

- 参数 `link_id`(优先)或 `url`
- 用 App **内置 WebView**(`WebViewActivity` 的既有 `"url"` extra 契约)打开,不跳外部浏览器
- 工具跑在后台线程 → Intent 带 `FLAG_ACTIVITY_NEW_TASK`
- **不弹确认框**(用户明确要求:打开页面无副作用)

## 确认边界

只读 / 无副作用(打开页面)放行;改数据(加删标签、备注、置顶)仍需确认。

## 工具总数

7 读 + 4 写 + 2(本次)= 13。

# 2.4.4

AI 助手有了**对话历史**:会话落盘、可切换、按名称搜索、自动起名。

## 交互

- 工具栏两个图标:**左「历史」**、右「新对话」(`agent_menu.xml` 顺序决定左右)
- 历史弹窗 = 搜索框(按**会话名称** contains 匹配,忽略大小写)+ 列表(标题 / N 轮 · 相对时间)
- 点某条 → **载入并接着聊**(上下文、工具调用记录全恢复),不是只读归档
- 「新对话」只重置内存,第一次发消息才建文件 —— 避免点几次就多几条空会话

## 自动起名(只跑一次)

- 默认名「新对话」;当会话**超过 3 轮**且 `title_generated=false` 时,
  用**前 3 轮**内容让 LLM 起一个 ≤12 字的标题
- 起过名的会话**永不改名**(第 5、第 50 轮都不会再动)
- 起名失败保持默认名,下一轮自动重试

## 存储

`<app files>/agent/conversations/<id>.json`,字段:
`id / title / title_generated / created_at / updated_at / messages`(LLM 原生消息流)。
最近 50 段,超了删最老的;原子写(先 .tmp 再 replace)。

界面气泡不单独存 —— 从消息流推导(`conversation_store.display_messages`),单一来源。

## 验证(本地跑通,真机待验)

| 用例 | 结果 |
|---|---|
| 1 轮后不起名、不调 LLM | ✓ |
| 第 4 轮自动起名、置 title_generated | ✓ |
| 第 5 轮不再改名、LLM 调用 0 次 | ✓ |
| 按名过滤命中/不命中 | ✓ |
| 起名抛异常 → 保留默认名、下轮重试成功 | ✓ |
| 0 轮空会话不进列表 | ✓ |

# 2.4.3

三处布局修正 + 悬浮按钮组支持长按拖拽。

## 拖拽（新能力）

底部 FAB 组原来固定在角落，会挡住输入行/列表。现在长按 0.5 秒进入拖拽：
震动 + 轻微放大 → 拖到任意位置松手 → 位置落盘，重启 app 还在原处。

- 新类 `ui/FabDragLayout.java`（LinearLayout 子类），`fab_container` 只换标签名，id 全不变
- 走 `onInterceptTouchEvent`「先旁观、长按成立才拦截」：短按照常交给里面的 FAB，事件不被吞
- 位置夹在父容器内；左右手切换、展开/收起导致尺寸变化后自动重新夹紧
- 存 `settings` 的 `fab_offset_x` / `fab_offset_y`（绝对像素）

## 修正

- AI 助手页收起「切换链接/主题」槽位（`MainActivity:344` + `isOnAgentDestination()`）——它压在输入行上
- 空态提示移到 FrameLayout 里垂直居中，不再被顶到底部贴着输入框
- 输入行加 `gravity="center_vertical"`，发送按钮与输入框底部对齐

# 2.4.2

修复 Python 内核启动失败：`Python.start(new GenericPlatform())` 是桌面 JVM 的启动方式，
Android 上必须用 `AndroidPlatform`。

- `PythonAgentBridge` 构造改为接收 `Context`，启动时 `Python.start(new AndroidPlatform(appContext))`
- 调用点 `AgentFragment.java:192` 传 `requireContext()`

报错原文：`Cannot use GenericPlatform on Android. Call Python.start(new AndroidPlatform(context)) ...`

# 2.4.1

修复 AI 助手页启动即崩（`InflateException: Error inflating class TextView` /
`Failed to resolve attribute at index 13`）。

根因：布局用了 Material 3 的主题属性，但项目主题是 M2 的 `Theme.MaterialComponents`，
这些属性在主题里不存在 → 解析失败。共 9 处：

| 用的（M3，不存在） | 换成（M2，项目既有） |
|---|---|
| `colorPrimaryContainer` | `colorPrimary` |
| `colorOnPrimaryContainer` | `colorOnPrimary` |
| `colorSurfaceVariant` | `colorSurface` |
| `colorOnSurfaceVariant` | `colorOnSurface` |

涉及 `fragment_agent.xml` / `item_agent_message.xml` / `dialog_agent_confirm.xml`。

# 2.4.0

新增「AI 助手」——抽屉入口，用自然语言操作读享。

## 架构

- **Java 侧**：`agent/bridge/`（`PythonAgentBridge` 启动与调度、`AgentBridgeHost` 能力宿主、
  `AgentTools` 工具实现、`MainThreadConfirmGate` 写操作确认门）
- **Python 侧**：`app/src/main/python/`（minimal-agent-v2 的 agent 内核 7 个模块 + `agent_bridge.py`）
- 跨语言调用走 Chaquopy 17.2.0，Python 3.11 跑在 app 进程内

## 能力

- 只读工具：按标签/主题/置顶查链接、全文搜索
- 写工具：打标签、加备注等 —— **必须经确认弹窗**，取消即不执行

## 体积取舍

- `ndk { abiFilters "arm64-v8a" }`：4 ABI 全带 APK 137MB，只留 arm64 后 54.9MB
- 代价：只能装 arm64 设备（2018 年后主流真机），发布给大众时需改回

## 验证状态（真机 2.4.2）

- 多轮对话 ✓
- 工具调用（只读）✓
- 写操作确认弹窗 + 取消不落库 ✓

# 2.3.27

新增「标题优化规则一」：抖音分享文案的广告前缀清洗。

## 问题

抖音「复制链接」分享出来的文案，前面总是一段固定模板广告话术：

```
1.00 复制打开抖音，看看【南巷旧人的作品】# 格斗魅力 # 暴力美学 # 硬帅天花板 https://v.douyin.com/lq35T16GunU/ :5pm xsE:/ 03/08 s@E.ho
```

直接拿这段当标题,用户看到的是一坨广告。

## 规则

从字符串**开头**一路切到「看看」两个字**之后**为止，剩下的原样保留。
详见 `dev-docs/title-optimization-rules.md`。

三个真实样本的实测结果（单测 `DouyinTitleCleanerTest` 覆盖）：

| 原始 | 切完剩什么 |
|---|---|
| `1.00 复制打开抖音，看看【南巷旧人的作品】# 格斗魅力 ...` | `【南巷旧人的作品】# 格斗魅力 # 暴力美学 # 硬帅天花板` |
| `5.10 复制打开抖音，看看【姜胡说的作品】新手入门就五步 ...` | `【姜胡说的作品】新手入门就五步 新手拍短视频想快点出成绩，五步，一...` |
| `6.92 复制打开抖音，看看【安宇sensei（起号版）的作品】...` | `【安宇sensei（起号版）的作品】坚持日更一定会越来越好的# 个人成长 # 坚持发抖...` |

## 实现

- `util/TitleCleaner.java` —— 切入口 + 规则注册表（加新规则 = 写一个实现类 + 注册表加一行）
- `util/DouyinTitleCleaner.java` —— 抖音规则（纯 Java，无 Android 依赖，可跑 JUnit 单测）
- 接入点：`MainActivity` 两个入口（系统分享 `handleIntent` / 剪切板检测 `handleClipboardText`）
  —— 都在建 link 之前清洗，规则不命中则保留原标题
- 规则全文见 `dev-docs/title-optimization-rules.md`（后续加「优化规则二」往这里追加）

## 刻意不做

- 不拆 `【】`、不拆 `#` 话题标签、不砍尾部 `...` —— 用户原话是「从开始到 看看两个字，把这些截掉就行」
- 不写死「复制打开抖音」这个话术 —— 锚点只用「看看」，抖音改模板时规则依然生效
- 没有「看看」的另一种抖音模板（`长按复制此条消息，打开抖音搜索，观看视频！`）本规则不命中，留作「优化规则二」

## 构建

`41 actionable tasks: 41 executed` → BUILD SUCCESSFUL
单测 13 个用例全绿（`DouyinTitleCleanerTest`）

> 注：`EventLogClientTest` / `SyncApiClientTest` 有 2 个失败用例 —— **改动前就存在**（已 stash 到基线复跑确认），与本次改动无关。

# 2.3.26

修复「标签合并」二次确认后秒退（2.3.25 崩溃栈定位）。

## 根因：AlertDialog 按钮点击自动 dismiss → DialogFragment 被 detach

`MergeTagDialog` 要弹「二次确认」，而二次确认是独立的 `AlertDialog`。原先确认/
取消用 `setPositiveButton` / `setNegativeButton` —— **AlertDialog 的按钮一旦点击，
弹窗立即 dismiss**。dismiss 会让 DialogFragment 被移除、detach：

1. 点第一个弹窗的「合并」→ `AlertDialog` 自动 dismiss
2. dismiss → `DialogFragment.onDismiss` → Fragment 被移除、detach
3. 二次确认框（独立 AlertDialog，不受 fragment 生命周期管）还活着
4. 点确认 → `doMerge` → `linkDao` 已在 `onDetach` 置 null → NPE
5. 进 catch → catch 里调 `requireContext()` → fragment 已 detach →
   `IllegalStateException: Fragment ... not attached to a context` → 秒退

栈顶落在 `doMerge` 的 catch 块上（`requireContext()` 自身抛的），把第 4 步的
原始 NPE 掩盖了 —— 所以第一眼看到的是「not attached」，真正的问题在前面。

## 修法

- **确认/取消按钮挪进布局**（`button_merge_confirm` / `button_merge_cancel`），
  不用 `AlertDialog` 的 setPositiveButton / setNegativeButton —— 自定义按钮点击
  不会自动 dismiss，fragment 全程 attached。
- **回调里一律用缓存 context**（新增 `safeContext()`）：优先 `requireContext()`，
  拿不到就用 `onAttach` 缓存的 application context。
- **`onDetach` 不再把 `linkDao` 置 null**：二次确认回调可能发生在 detach 之后。
- `doMergeInternal` 开头显式检查 `linkDao == null` 并抛带说明的
  `IllegalStateException`，不再让 NPE 裸奔。

## 通用教训

**DialogFragment 里弹「第二层确认框」时，第一层不能用 AlertDialog 的默认按钮**
—— 默认按钮点击即 dismiss，fragment 当场 detach，第二层回调回来就炸。
要么用布局里的自定义按钮，要么让第二层确认做成 fragment 内部的状态切换。

# 2.3.25

修复「标签合并」点击后秒退（2.3.24 实测崩溃）。

## 做了什么

- **异常拦截**：合并流程四段全部兜住，任何一段抛异常都不再让 app 挂掉，
  并且把栈 + 断点位置复制到剪贴板（用户粘一下就能看出断在哪）：
  - `mergeTag:onCreateDialog`（弹窗构建）
  - `mergeTag:onMergeButton`（点「合并」按钮）
  - `mergeTag:<源>-><目标>`（合并主体）
  - `mergeTag:eventLog`（事件日志写入）
- **`CrashClipboard.copyException(ctx, label, throwable)`**（新 API）：业务异常手动
  复制栈到剪贴板，与「崩溃即复制」的全局 handler 共用同一套写入逻辑。

## 顺手修掉的三个问题

- **FragmentManager 不一致（确定 bug）**：`HomeFragment` show 合并弹窗用
  `getParentFragmentManager()`，而同文件的 `PinnedTagsPickerDialog` 用
  `getChildFragmentManager()`。前者会让 `DialogFragment.getParentFragment()`
  返回 null → `onTagMerged` 回调收不到 → 合并后 UI 不刷新。已统一为
  `getChildFragmentManager()`。
- **AlertDialog 实现**：`android.app.AlertDialog` → `androidx.appcompat.app.AlertDialog`。
  下拉是 `MaterialAutoCompleteTextView`（ExposedDropdownMenu），在非 appcompat 的
  Dialog 里 theme / 测量容易炸。
- **事件日志单独兜底**：`EventLogClient.get()` 在未 init 时抛
  `EventLogException`，不该让合并回滚。

# 2.3.24

新增「标签合并」功能：长按任意标签 → 选「合并到其他标签」→ 选目标标签 →
源标签下的全部链接挂到目标标签下，源标签本身被删除。

## 做了什么

- `LinkDao.mergeTag(source, target)` —— 单事务完成：目标标签不存在则创建 →
  `INSERT OR IGNORE ... SELECT` 搬移 `link_tags` 关联（主键是
  `(link_id, tag_id_ref)`，已同时挂目标标签的链接自动跳过，不产生重复关联）→
  删掉源标签的关联行 → 删掉源标签本身。
- `ui/tag/MergeTagDialog.java` —— 选目标标签（带链接计数）+ 二次确认（显示
  源/目标/链接条数）。
- `util/TagMergeCleanup.java` —— 合并后同步 5 处「按标签名索引」的本地状态，
  漏掉任何一处都会留脏数据：置顶标签、高亮标签、选中标签、最近标签、标签排序
  （`tag_order` 存的是 tag_id，源标签的位置由目标标签继承）。
- **事件日志**：每条受影响的 link 写一条 `links` topic 的 update 事件，payload
  带合并后的新标签集，`old` 快照由 SDK 自动从本地事件流推导。这是后续「联机
  同步」模块的接口 —— 本版只做单机合并，但日志已经写好，将来直接接。

## 没做的

跨设备同步的标签级事件（新增 `tags` topic + `TagEventApplier` + 服务端协议）
留到联机模块单独做。

# 2.3.22

WebView 缓存治理：本地缓存最多 1 小时 + 新增「强制刷新（绕过缓存）」菜单项。

## 背景：原来的缓存模式让「1 小时上限」无从谈起

2.3.20 起基线是 `WebSettings.LOAD_CACHE_ELSE_NETWORK`。Chromium 把它映射成
`net::LOAD_SKIP_CACHE_VALIDATION`（见 chromium
`android_webview/browser/network_service/net_helpers.cc` 的 `GetCacheModeForClient`）：

```
case LOAD_CACHE_ELSE_NETWORK:
  // If the resource is in the cache (even if expired), load from cache.
  return net::LOAD_SKIP_CACHE_VALIDATION;
```

**过期也不校验，直接吃本地副本。** 同一层里 `UpdateCacheControlFlags` 会先清掉再覆盖
所有 cache 相关 flag，所以普通 `webView.reload()`（normal reload）在这种模式下
**依然不校验缓存** —— 这就是「刷新没反应」的根因。

## 改动

- 新增 `util/WebViewCachePolicy.java` —— 缓存策略唯一来源
  - `apply` / `restoreBaseline`：基线改 `LOAD_DEFAULT`（按服务器缓存头决定，过期会回源）
  - `prepareLoad`：加载前判断该 URL 本地副本是否超过 `MAX_CACHE_AGE_MS`（1 小时），
    超了就切 `LOAD_NO_CACHE` 绕过缓存重取；未超期走 `LOAD_DEFAULT`
  - `forceReload`：强制刷新当前页（`LOAD_NO_CACHE` + reload）
  - 记账用 `SharedPreferences("webview_cache_policy")` 存 JSON 数组 [url, 时间戳]，最多 200 条 FIFO
- `util/WebViewDefaults.java`：删掉 `LOAD_CACHE_ELSE_NETWORK`，改调 `WebViewCachePolicy.apply`
- `WebViewActivity.java` / `ReaderFragment.java`：3 + 1 个 `loadUrl` 站点各接一次
  `prepareLoad`；两个宿主的 `onPageFinished` 各接一次 `restoreBaseline`
- 两个宿主的 `shouldOverrideUrlLoading`（页内跳转走内核直接发起，不经 `loadUrl`）
  各补一次 `prepareLoad`
- `res/menu/webview_menu.xml`：新增 `action_wv_force_refresh`，紧跟「刷新」之后
- `ui/webview/WebViewMenuActions.java`：新增 `forceRefresh()` 分支
- 中英双语文案 `action_force_refresh`
- 版本 2.3.21.10 → 2.3.22（versionCode 68 → 69）

菜单资源 `webview_menu.xml` 两宿主共用，所以 **WebView 页和阅读页都有「强制刷新」**。

## 三个容易踩的点

1. **缓存模式是 WebView 级持久状态**，不是「这一次请求」的属性 —— 设成
   `LOAD_NO_CACHE` 后，站内跳转也会继续绕过缓存。所以 `onPageFinished` 里必须
   `restoreBaseline` 还原，否则「绕过缓存」会泄漏到后续导航。
2. **缓存命中时不能记账** —— 记账只在「绕过缓存重取」时发生。本地副本没变，
   账被刷新的话一小时窗口会被滑动，频繁打开的页面永远命中旧副本。
3. **页内跳转不经 `loadUrl`** —— `shouldOverrideUrlLoading` 返回 false 后由内核直接
   发起请求，只在 `loadUrl` 处设缓存模式会漏掉这条路。

## 教训

- **「缓存多久」不是客户端能定的**：HTTP 缓存有效期由服务器的 `Cache-Control` 决定
  （实测掘金/知乎 `no-store`、维基 `max-age=0`、jsdelivr 静态资源 `max-age=31536000`），
  客户端唯一能做的是**决定要不要信本地副本**。`LOAD_CACHE_ELSE_NETWORK` 是
  「无条件信」，`LOAD_DEFAULT` 才是「按缓存头 + 自己加上限」。
- **Chromium 的 cacheMode → LoadFlags 映射在 `net_helpers.cc`**，不在 Android SDK 文档里。
  SDK 文档只说 `LOAD_CACHE_ELSE_NETWORK` = "Use cached resources when they are available,
  even if they have expired"，但「expired 也用」是 Chromium 实现细节 —— 查源码才看得见。

# 2.3.21.10

修复：阅读页 toolbar 的三个常驻按钮（加标签 / 改标题 / 切换拦截）仍不显示，只剩 ⋮。
2.3.21.7 / 2.3.21.9 两次都修错了地方。

## 真根因：inflater 类型不对，不是 setHasOptionsMenu 位置

`WebViewMenuActions.inflate()` 用的是**平台** `android.view.MenuInflater`：

```java
new MenuInflater(host.context()).inflate(R.menu.webview_menu, menu);
```

`webview_menu.xml` 三项写的是 `app:showAsAction="always"`，而平台
`MenuInflater` 只读 `android:showAsAction`（框架内部 attr），**不认 `app:` 命名空间**
→ 三项 showAsAction 落到默认 0 = NEVER → 全进溢出菜单。

项目内其余 8 个 fragment 用宿主注入的 `inflater.inflate(...)`（AppCompatActivity 传的
是 `SupportMenuInflater`，它读 `app:showAsAction`），所以只有走
`WebViewMenuActions` 的阅读页翻车。WebViewActivity 自己 `getMenuInflater()`
拿到的也是 SupportMenuInflater，因此那条路一直是对的。

## 改动

- `WebViewMenuActions.inflate()`：`new MenuInflater` → `new SupportMenuInflater`
- 版本 2.3.21.9 → 2.3.21.10（versionCode 67 → 68）

## 教训

- **两次错误修复的共同点**：都在"宿主时序 / 菜单合并顺序"这条路上找，
  因为症状（按钮不见了）确实像时序问题。真正该先验证的是
  **"这个 XML 属性到底被谁读、读到没有"** —— 症状是"属性没生效"时，
  先查消费方用什么 API 解析，比查声明时机便宜得多。
  验证手段：`javap` 解 framework/appcompat 的 `MenuInflater$MenuState`，
  看它 `getstatic R$styleable.MenuItem_showAsAction` —— SupportMenuInflater 读
  `app:` 那份，平台那个读不到同名 attr。
- 判别速查：项目内**只有一处** `new MenuInflater(...)`（其余全用注入的
  `inflater.inflate`）——这种"同 app 内两种 inflater 混用"就是本题的特征指纹。
- aapt2 dump XML 只能证明**资源编对了**，证明不了**运行时有没有被读**。
  2.3.21.9 的排查正是被这条误导的。

## 验证

- `./gradlew clean assembleDebug` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL
- APK sha256 `d36d1c7697b3fe6ea4b0437cf2efbb6799d56c1e6f28438924f309ad966f9ede`
- dex 反查：`classes14.dex` 里 `WebViewMenuActions` 段含 `SupportMenuInflater` 引用
  （改前只有平台 `MenuInflater`）

# 2.3.21.9

修复：阅读页 toolbar 的三个常驻按钮（加标签 / 改标题 / 切换拦截）仍不显示，只剩 ⋮。

## 排查过程（都排除了）

1. 菜单资源已验证正确 —— 用 `aapt2 dump xmltree` 解 APK，三项都是
   `showAsAction=0x2`(ALWAYS) 且 `icon` 指向真实存在的 drawable 资源
2. 2.3.21.7 加的 `menu.clear()`（照抄 HomeFragment）无效
3. 图标已存在（2.3.21.5 加的 `ic_tag` / `ic_edit_title`），不是"没图标所以折叠"

## 真根因

**`setHasOptionsMenu(true)` 的调用位置错了。**

- `HomeFragment` 等其余 8 个 fragment：都在 `onCreate()` 里调
- `ReaderFragment`：放在 `onViewCreated()` 里

`nav_reader` 这个 destination 的 view 时序下，`onViewCreated` 已经错过 ActionBar
建立菜单的窗口期，声明被丢弃 → 菜单项根本没进宿主 ActionBar。
这也解释了为什么 `menu.clear()` 无效：不是被挤，是压根没进来。

## 改动

- `ReaderFragment`：新增 `onCreate()`，`setHasOptionsMenu(true)` 从 `onViewCreated` 挪进来
- 顺带 `ic_external_block` 36dp → 24dp（toolbar action icon 标准尺寸，
  原来比同排另两个图标大 50%）

## 教训

**这个题我连错三次**：「没图标所以折叠」→「toolbar 放不下」→「menu.clear 就能解决」。
三次都在没拿到实际证据的情况下下结论。第三次才学会用 `aapt2 dump xmltree` 去解 APK
确认资源是否真的编译进去了 —— 这个手段应该在第一次就用。
**涉及 UI 呈现：先取证（dump APK / 看截图 / 查数据源在哪），再下结论。**

## 验证

`./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL

# 2.3.21.8

修复：WebViewActivity 的「添加标签」弹窗不显示该链接已有的标签（整块「当前标签」缺失）。

## 根因

`WebViewActivity.linkId()` 在 2.3.21.3 收敛菜单时被写死成 `return null`，
理由是「Activity 没有队列链接概念」。**这个前提是错的。**

Activity 启动时 Intent 里就带了 `context_ids` / `context_index`（`SubjectDetailActivity`
用它们做上下页导航），这正是「当前读的是队列里第几条链接」—— 唯一可靠的身份来源。
写死 null 之后，`AddTagDialog.resolveLinkId()` 只能拿 `webView.getUrl()`（302 之后的真页）
去精确匹配 `WHERE url = ?`，短链/重定向场景查不到 → 已有标签为空 → 整块不显示。

## 改动

`WebViewActivity.linkId()` 改为返回 `contextIds[currentIndex]`（`> 0` 才返回）。
翻页时 `loadByContextIndex` 已维护 `currentIndex = index`，所以翻页后自动跟着变。
无上下文（外部打开 / 单条链接）时仍返回 null，退回按 URL 解析（弹窗内部还会试 originalUrl）。

## 教训

- **收敛共享类时，"某个 caller 没有 X" 要先查清它真的没有，还是我没查。**
  我看到 `linkId()` 恒 null 就当成「Activity 没这个概念」写进注释，
  实际是 Activity 手上有 `contextIds` 只是没接。错误的注释比没有注释更糟 ——
  后人（或我自己）会拿它当依据。
- 判别：某个字段/能力在某 caller 里"没有"，先 `rg` 全工程该 caller 有没有相关数据源，
  再决定是「真没有」还是「没接线」。

## 验证

`./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL

# 2.3.21.7

修复：阅读页 toolbar 的「加标签 / 改标题 / 切换拦截模式」明明配了 `showAsAction="always"`
且都有图标，却被挤进 ⋮ 溢出菜单（WebViewActivity 同一份菜单正常显示）。

## 根因

Fragment 的 `onCreateOptionsMenu(Menu, MenuInflater)` 是 deprecated 老 API，菜单是**合并进**
宿主 Activity 的 ActionBar。`MainActivity` 的 ActionBar 里已有 `NavigationUI.setupActionBarWithNavController`
注入的项，`ReaderFragment` 只调了 `super.onCreateOptionsMenu(menu, inflater)` 没清空，
宿主那份叠在前面把自己的项挤进溢出。

`HomeFragment` 同一套老 API 但第一行就 `menu.clear()`（`HomeFragment.java:201`），所以正常。
照抄那一行即可。

## 改动

`ReaderFragment.onCreateOptionsMenu` 加 `menu.clear()`（放在 `super` 之后、`menuActions.inflate` 之前）。

## 教训

- **同一份菜单资源 + 同一个动作类，两个宿主行为不同 → 差异必在宿主侧**，
  不要再往菜单资源 / 图标上找原因。
- 我连续两次在阅读页这题上给出未验证的结论（先说"没图标所以折叠"、又说"toolbar 放不下"），
  两次都被用户截图否掉。**涉及 UI 呈现的问题，先看用户截图/实际渲染，不要靠代码推测下结论。**

## 验证

`./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL

# 2.3.21.6

重构：「给链接打标签」弹窗收敛成全 app 唯一实现；同时修掉 WebView 页重定向后「当前标签」不显示。

## 1. 三份重复 UI 收敛成一份

这个弹窗历史上被复制了三份，**同 layout、同联想 helper、同 recent 逻辑、同「当前标签点击删除」**，
只差两件事：「已有标签从哪来」和「保存走谁」：

| 位置 | 已有标签来源 | 保存路径 |
|---|---|---|
| WebViewActivity 内联版（已删，2.3.21.1） | `getAllLinks()` 线性扫 3000 条 | DAO |
| ReaderMenuActions 版（已删，2.3.21.3） | DAO | DAO |
| LinksAdapter 内联版（本次删） | 内存 `item.getTags()` | `addTagsToLink` |

现在统一到 `ui/webview/AddTagDialog`，两个入口：

- `show(ctx, target)` —— WebView 两页，已有标签与保存都走 DAO
- `show(ctx, target, existingTags, onSaved)` —— 列表页，已有标签由 caller 给
  （本来就在内存 LinkItem 上，不必回查），保存走 caller 回调（它还要 notify + 事件日志）

`LinksAdapter.showAddTagDialog` 86 行 → 29 行（−57 行）。

## 2. 修 WebView 页重定向后「当前标签」不显示

`AddTagDialog` 解析 linkId 时只查 `target.url()`（= `webView.getUrl()`，302 之后的真页），
短链场景库里存的是短链、精确匹配 `WHERE url = ?` 查不到 → linkId 为 null → 已有标签为空
→「当前标签」区块整块不显示。

新增 `resolveLinkId()`：当前 URL 查不到就退回 `target.originalUrl()`（重定向前原 URL）再查，
与 `EditTitleDialog` 同一条规则。加载路径和保存路径都走它。

## 教训

- **抄字段没用全**：`PageTarget.originalUrl()` 早就有、`EditTitleDialog` 也用了，
  `AddTagDialog` 却漏了。和 2.3.21.4 的 `isAdded()` 同类：字段/契约在，某个 caller 没用。
- **`BUILD SUCCESSFUL` 只覆盖主源码树**：`assembleDebugUnitTest` 单独跑才看得见测试源码。

## 验证

- `./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL
- `./gradlew testDebugUnitTest` → 86 tests completed, 2 failed（与 2.3.21.4 确认过的
  两个历史遗留失败完全一致，本刀未引入新失败）

# 2.3.21.5

改动：阅读页「修改标题 / 添加标签 / 切换拦截模式」三项常驻 toolbar，不再折叠进 ⋮ 溢出菜单。

## 根因

这三项在共享菜单 `webview_menu.xml` 里**本来就是 `app:showAsAction="always"`**，
但 `add_tag` 和 `edit_title` **没有 android:icon**。没有图标的 `always` 项只能以文字形式
渲染，toolbar 一挤就被推进溢出菜单 —— 表现就是"配了 always 却还是看不见"。
`toggle_block` 有 `ic_external_block` 所以能常驻，这也印证了判断。

## 改动

- 新增 `res/drawable/ic_tag.xml`（标签挂绳 + 标签牌，Material 标签图标路径）
- 新增 `res/drawable/ic_edit_title.xml`（铅笔，Material edit 图标路径）
- `webview_menu.xml` 给 `action_wv_add_tag` / `action_wv_edit_title` 挂上这两个图标

## 教训

**`showAsAction="always"` 不等于一定显示 —— 没有 icon 的项会退化成文字，宽度不够就进溢出菜单。**
判别：想让某个菜单项常驻，`always` + **有图标**两个条件缺一不可。只改 `showAsAction`
发现"没生效"时，先看那一项有没有 `android:icon`。

## 验证

`./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL

# 2.3.21.4

修复：删除「折叠 mini 播放器」时漏删测试导致单测源码树编译失败；补回异步回调的宿主存活守卫。

## 1. 单测源码树从 2.3.21 起就是坏的

2.3.21(`c1a45b6`)删了 `CollapsedPlaybackSession`，但没删它的测试
`CollapsedPlaybackSessionTest.java`，导致 `./gradlew compileDebugUnitTestJavaWithJavac`
报 7 处 `package CollapsedPlaybackSession does not exist`。
`assembleDebug` 不编译测试，所以一直没暴露。测试 3 个用例全是 activate/clear
该已删除类的行为，无可移植逻辑，随类一并删除。

## 2. 补回 `isAdded()` 守卫（2.3.21.3 引入的崩溃洞）

合并菜单动作时，`extractContent()` 的异步 post 回调漏抄了旧版
`ReaderMenuActions` 的 `if (!host.isAdded()) return`（旧 `HEAD~1:182`）。
场景：点「提取正文」→ 立刻离开阅读页 → 后台线程爬完 → post 回来 →
`host.context()` 调 `requireContext()` → Fragment detach 后**抛**
IllegalStateException → 崩溃。

- `WebViewMenuActions.Host` 新增 `isAlive()`
- `toast()` 判 `isAlive()` 而不是 `context() != null`（requireContext 是抛异常不是返回 null）
- `extractContent()` 的 post 回调首行加 `if (!host.isAlive()) return`
- `WebViewActivity.isAlive()` = `!isFinishing() && !isDestroyed()`；
  `ReaderFragment.isAlive()` = `isAdded()`

## 验证

- `./gradlew clean assembleDebug assembleDebugUnitTest` → 36 actionable tasks: 36 executed，BUILD SUCCESSFUL
- `./gradlew testDebugUnitTest` → 86 tests completed, 2 failed
  - 失败项 `EventLogClientTest.paging_walks_full_stream_in_order` 与
    `SyncApiClientTest.shouldEncryptRemoteAndMalformedAddresses`
  - **已用 `git checkout 9a43cbd`(本次全部改动之前)跑基线确认:同样这 2 个失败**
    → 本次改动未引入新失败，属历史遗留

# 2.3.21 ~ 2.3.21.3

重构：WebView 页（`WebViewActivity`）与阅读页（`ReaderFragment`）三处重复实现收敛，
删掉「折叠成 mini 播放器」功能。四个版本一个批次，共 4 个 commit。

## 2.3.21 — 删折叠成 mini 播放器（`c1a45b6`，−450 行）

- 删除 `CollapsedPlaybackSession`(57) / `FloatingMiniPlayerView`(146) / `CollapsedWebViewHolder`(44)
- `WebViewBackgroundService` 237 → 90 行（只留前台通知 + WakeLock 保活，不再管折叠态）
- 菜单「折叠」项删除

## 2.3.21.1 — 加标签/改标题弹窗收敛成共享实现（`6424f91`，−190 行）

- 新增 `ui/webview/AddTagDialog`(207) / `EditTitleDialog`(103) / `PageTarget`(22)
- `WebViewActivity` 删掉硬编码中文弹窗和 `getAllLinks()` 线性查找
- 顺带修掉实质问题：加标签不再 `getAllLinks()` 线性扫 3000 条，
  改走新增的 `LinkDao.getLinkIdByUrl`（命中 url 索引）

## 2.3.21.2 — 翻页控件显隐策略收敛（`c896cfa`，−151 行）

- `ReaderControlsController` → `ui/webview/WebViewNavControls`
- Activity 里 151 行显隐策略删除，改委托同一份

## 2.3.21.3 — 菜单统一（目标2 第4步）

- `webview_menu.xml` 成为 WebView 页唯一菜单资源，id 统一 `action_wv_*` 前缀
  （原先两套：`action_*` 10 项 / `action_reader_*` 10 项）
- 新增 `ui/webview/WebViewMenuActions` 一份实现，替换 `ReaderMenuActions`（459 → 299 行）
- 两个宿主各自只提供 `Host`（context / 弹对话框 / 刷菜单）+ `Page`（webview / linkId /
  url / originalUrl / title）事实，动作本身不再关心自己是 Activity 还是 Fragment
- `WebViewActivity` 1161 → 1015 行，`ReaderMenuActions` 整类删除

### 两个必须记住的实现约束

1. **菜单 id 不能用 `switch (itemId) { case R.id.xxx: }`** —— 本项目 R 字段不是
   `final`（解 `R.jar` 确认 `public static int action_wv_refresh = ...`），编译报
   `constant expression required`。项目内既有 8 个 Activity/Fragment 也全是
   `getItemId() ==` 写法，跟随既有约定。
2. **`Context` 没有 `getMenuInflater()`** —— `WebViewMenuActions` 拿的是宿主 Context，
   要 `new MenuInflater(host.context())`。

### 影响面

- Activity 的加标签/改标题从硬编码中文变成中英双语（走共享弹窗）
- 「配置跳转规则」dialog 的 contextUrl 仍是「重定向前原 URL 优先」（§27.4 不变）
- 行为等价，菜单项集合 = 原两份的并集（10 项，无删减）
# 2.3.20.3
修复：阅读页翻页后页面自动重定向，导致「加标签 / 改标题」失效（提示 This page is not a link from the reader queue）。

## 根因
`ReaderFragment.route()` 在 `shouldOverrideUrlLoading` 里，只要目标是 http(s) 就把
`currentLinkId` 清成 null（原意是防止"页内跳到别的文章后误打标签"）。
但页面**自动重定向**（`m.weixin`→`mp.weixin`、JS `location.href`、`<meta refresh>`）同样走
`shouldOverrideUrlLoading` —— 于是点「下一页」之后，文章自己跳了一下，链接身份就丢了。

判定错在概念上：**链接是数据库里的一个对象（有 id），页面 URL 只是它此刻落到的地址**。
重定向不改变"我正在读的是哪条链接"，不该影响标签/标题的归属。

## 改动
- `ReaderFragment.route()`：不再清 `currentLinkId`，只更新 `currentLinkUrl`（注释写明原因）
- `LinkDao` 新增 `updateLinkTitleById(long, String)`：按主键改标题，不依赖 URL
- `ReaderMenuActions.showEditTitleDialog/updateTitle`：有 linkId 时按 id 更新，没有才退回按 URL
- 「加标签」逻辑不变（linkId 不再被清空，自然恢复可用）

## 影响面
- 现在"加标签 / 改标题"永远作用于**队列里那条链接**，即使页面已经跳到别处
- 若用户从队列链接点进站内另一篇文章并想给它打标签，仍会打到原链接上 —— 这是刻意的取舍：
  阅读页是"读队列里的文章"，不是自由浏览器
- `WebViewActivity` 不受影响（它本来就按 URL 走）

# 2.3.20.2
回退 2.3.20.1 的弹窗改动：样式保持原样（三个按钮），只缩短英文文案。

## 背景
2.3.20.1 把「打开外部应用」确认弹窗改成"两按钮 + 勾选框"，用户明确不要这种样式改动。
本版恢复 `setNegativeButton + setNeutralButton + setPositiveButton` 三按钮原样。

## 真正的原因与修法
按钮竖排不是样式问题，是**文案超宽**：英文原来写的是
`Stay on page` / `Deny and stop asking` / `Open`，三个加起来超过屏幕宽度，
Android 的 button bar 就自动改成竖排。修法是缩短文案，不动布局：

| key | 中文 | 英文（新） | 英文（旧） |
|---|---|---|---|
| `reader_external_confirm_stay` | 留在网页 | Stay | Stay on page |
| `reader_external_confirm_forbid` | 拒绝并禁止弹窗 | Never ask | Deny and stop asking |
| `reader_external_confirm_open` | 继续打开 | Open | Open |

中文文案完全不变。

## 保留（非样式改动）
`WebViewActivity.showExternalOpenConfirmDialog` 仍调用共享实现
`ExternalLinkOpener.confirm`，不再保留自己那份硬编码中文弹窗 —— 否则英文界面下这里还是弹中文。

## 为什么不"强制设宽度"
AlertDialog 的 button bar 是 LinearLayout，超宽就竖排；要强行横排只能自定义布局或
`setView` 手撸视图，属于侵入式改动、且以后文案再长又会挤。
缩短文案是零布局风险的做法。

# 2.3.20.1
修复：切英文后「打开外部应用」确认弹窗的三个按钮挤不开，系统把按钮竖排、样式变形。

## 根因
弹窗用了 `setNegativeButton + setNeutralButton + setPositiveButton` 三个平级按钮。
中文「留在网页 / 拒绝并禁止弹窗 / 继续打开」勉强一行放得下；
英文「Stay on page / Deny and stop asking / Open」超宽 → Android 的 button bar 自动改成竖排，
看起来就是"样式变了"。

## 改动
- `ExternalLinkOpener.confirm`：三个按钮 → **两个按钮 + 一个勾选框**
  - 负向「留在网页」、正向「继续打开」
  - 勾选框「以后都留在网页」（勾了再点留下 = 原来的"拒绝并禁止弹窗"，写死全局静默拦截）
  - 理由：「以后别再问」本质是对"留在网页"的修饰，不是平级动作，不该占第三个按钮位
- `WebViewActivity.showExternalOpenConfirmDialog`：删掉自己那份硬编码中文弹窗，改为调
  `ExternalLinkOpener.confirm(this, url, ...)` —— 与阅读页共用一份，顺带获得英文支持
  （原来英文界面下这里仍弹中文）
- 文案：`reader_external_confirm_forbid` 由「拒绝并禁止弹窗 / Deny and stop asking」
  改为「以后都留在网页 / Always stay on page」

## 验证
`./gradlew clean assembleDebug` BUILD SUCCESSFUL，36/36 executed。

# 2.3.20
简化 WebView 缓存：删掉「寄存页面实例」，换成「系统缓存 + 记住读到哪」。

## 为什么删
`WebViewManager` 那套 URL → WebView 实例寄存有 5 个硬伤：
1. 命中后不重建 WebViewClient/WebChromeClient/JS 接口 → 回调全绑在已销毁的 Activity
2. 命中的实例没从 Map 摘掉 → 同 URL 第三次打开可能拿到正在用/已销毁的实例
3. WebView 持有 Activity Context → 最多泄漏 5 个 Activity 及其 View 树
4. 只有「存档返回」一条入口能进缓存，「强制返回」/普通返回一律清，命中率极低
5. 淘汰是 FIFO 不是 LRU；同 URL 重复 store 会覆盖且不 destroy 旧实例

## 改动
- **删除** `WebViewManager.java`(92 行) 及其 3 处调用、`preserveCache` 字段与相关分支、
  `WebViewActivity.finish()` 覆写、`import static`
- **菜单**：删除「强制返回」「存档返回」两项（`webview_menu.xml` + 两个 handler 分支 +
  中英文案 `force_back`/`archive_back`）。合并后无差别，统一用系统返回键/手势
- **缓存策略**：`WebViewDefaults.apply` 增加 `LOAD_CACHE_ELSE_NETWORK`（Activity 与阅读页共用一份，
  `setupWebView` 的 6 行 settings 改为调它）；`WebViewActivity.onDestroy` **不再** `clearCache(true)`
  —— 那是"下次打开快"的唯一来源
- **去掉主动绕缓存**：`CrawlUtil` 不再发 `Cache-Control: max-age=0`（`Config.Headers.CACHE_CONTROL` 一并删除）
- **新增** `util/ReadingPositionStore`(约 130 行)：URL → 滚动比例，SharedPreferences 里存最近 50 条（FIFO）。
  `onPause` 记录，`onPageFinished` 恢复 —— 跨杀进程有效
- `WebViewDesc.md` 顶部标注旧实现已废弃

## 效果边界
- 秒开程度取决于站点缓存头，不再有"寄存实例"那种零加载，但也不会再出现坏页面/泄漏
- 离线正文仍然做不到（那需要另存 HTML/文本，是另一件事）
- 音频清理逻辑原本就在 `onDestroy`，「存档返回」里那段是重复代码，随分支一起删掉

# 2.3.19.9
FAB 空槽位接上阅读页 + 阅读图标重绘。

## 改动
- `fab_slot_2`(原预留空槽,`gone`)→「打开阅读」:图标 `ic_reader`,点击 `navigateTo(nav_reader)`;
  已在阅读页时该槽位自动收起、重复点击不压栈
- 新增 `drawable/ic_reader.xml`:摊开的书 + 右上角翻起的一页(半透明)。
  轮廓是"打开的书",与 `ic_switch_page`(来回箭头,槽位 1 用)完全不同,不再撞脸
- 抽屉菜单「阅读」的 icon 从 `ic_switch_page` 换成 `ic_reader`
- 新增文案 `fab_open_reader`(打开阅读 / Open reader),中英同步

## 槽位语义(未变)
- `fab_slot_1` 恒显示(切换 链接/主题)
- `fab_slot_2` 随 `isFabExpanded` 显隐;`isFabExpanded` 由 `fab_expand_toggle` 切换,
  而该 toggle 只在 首页/主题 页出现(主随机 fab 同进退),所以在其它 Tab 下展不开属预期

## 验证
图标用 SVG 复渲染核对 24/36/48/56px 与深色、白底两种情况,24dp 下仍可辨识;
`./gradlew clean assembleDebug` BUILD SUCCESSFUL,36/36 executed

# 2.3.19.8
设置页下拉风格统一：默认Tab / 最近标签窗口 从裸 Spinner 换成 Material exposed dropdown。

## 改动
- `fragment_slideshow.xml`：两个 `<Spinner>` 换成空宿主 `LinearLayout`
  (`default_tab_dropdown_host` / `recent_tags_window_dropdown_host`)
- `SettingFragment`：改用 `SettingDropdown`(与「阅读页数据来源」同一实例类型),
  选项走 `R.array.default_tabs_array` / `recent_tags_window_array`
- 新增 hint:`setting_default_tab_hint`(启动页 / Start page)、
  `setting_recent_tags_window_hint`(窗口大小 / Window size),中英同步
- `default_tab` 的索引迁移逻辑(旧 1=标签废弃 → 迁移、新索引↔旧索引映射)原样保留,行为不变
- 删掉 `SettingFragment` 里不再使用的 `Spinner`/`ArrayAdapter`/`AdapterView` import

## 注意
`SettingDropdown` 只在用户真的点选时回调(程序化 setOptions 不触发),
首次进入设置页不会因为"恢复显示"而意外改写 `default_tab` / 窗口大小。

# 2.3.19.7
修复:设置页数据来源下拉"选了没反应"(表现为选「某个标签」后没有任何标签可选)。

## 根因
`SettingDropdown.suppress` 初值写成了 `true`,只有程序化 `setText` 时才置位、之后恢复成"上一个值",
等于从启动到大永远为 true → `OnItemClickListener` 里第一行 `if (suppress) return` 把用户点选全部吞掉:
- 类型下拉的回调不触发 → 新类型不落盘,二级参数下拉也就永远不重填
- 所以「置顶链接」时参数框不隐藏、「某个标签」时看不到标签列表
改为初值 `false`,`showSelection` 里临时置位后恢复。

## 其他
- 类型下没有任何可选项(没标签/没主题)时不再"界面显示标签、实际存全部":回滚类型下拉并 Toast 提示
  (`reader_source_no_options`,中英同步)
- 参数下拉在「全部链接 / 置顶链接」时整块隐藏(不摆占位项),这一点原本就是这样,这次只是让点选真的能触发
- 阅读页 `onResume` 比对来源指纹(`type|param`),设置页改完切回 Tab 立即按新来源重建队列,
  不用杀进程重开

# 2.3.19.6
修复:进阅读页必崩(表现为"打开秒退",当默认Tab=阅读时就是冷启动崩溃)。

## 根因
2.3.19.2 把底部三按钮换成 WebViewActivity 那套"底部 2 个 Button + 右侧 3 个 ImageButton"时,
`ReaderFragment.randomButton` 字段类型仍是 `Button`,而 `reader_floating_random` 实际是 `ImageButton`
→ `findViewById` 泛型推断到 `Button`,运行时 `ClassCastException`,且发生在 `onViewCreated`,必崩。

## 改动
- `ReaderFragment.randomButton` 类型改 `ImageButton`(本机修复,commit 2ca1e76)
- `DbConnection.checkpoint()`:补 `moveToFirst()` 读游标 —— `PRAGMA wal_checkpoint` 不读游标不执行,
  之前 WAL 从未真正刷回主库(本机修复,commit fef2663)
- `App.java` 生命周期日志加 `BuildConfig.DEBUG` 门;`build.gradle` 打开 `buildConfig true`,
  release 构建不再输出 `AppLifecycle` 日志
- 移除 2.3.19.5 临时加的 `util/CrashRecorder.java` 与其两处调用(根因已定位,排障脚手架撤掉)
- 新增 `util/CrashClipboard.java`:未捕获异常**当场**把错误栈写进剪贴板(不是等下次启动)——
  崩溃时界面打不开,用户没有第二次机会看到提示,重开聊天窗口直接粘贴即可;不联网、不上报、不加权限

## 教训
布局里换控件类型(Button → ImageButton)时,`findViewById` 的泛型形参跟着字段走,
字段类型不改 = 运行时 ClassCastException,而编译器完全不会报。改这类"同 id 换实现类"的布局,
必须同时扫一遍所有 `findViewById(R.id.<该 id>)` 的接收字段类型。

# 2.3.19.4
优化:阅读页数据来源的两个下拉换成 Material exposed dropdown(原 Spinner 是 Holo 观感,丑)。

## 改动
- 新增 `ui/settings/SettingDropdown.java`:Material 填充框 + 展开菜单,封装成"挂上去就能用"的小件;
  只在用户选中时回调,程序化 setText 不触发(内部 suppress),避免联动死循环
- 新增 `res/layout/view_setting_dropdown.xml`(FilledBox.ExposedDropdownMenu) +
  `res/layout/item_dropdown_option.xml`(统一 16dp 内边距、16sp)
- 阅读页数据来源区块:类型 / 参数两个下拉都用它,hint 分别为「来源类型」「具体项」
- 参数下拉在「全部链接 / 置顶链接」时整块隐藏,不再摆「（无需选择）」这种占位项
- 与项目既有 TextInputLayout 输入框同一套视觉(填充框),不引入新风格

# 2.3.19.3
修复:阅读页选「某个主题」来源时显示「该来源暂无链接」,即使该主题里确有链接。

## 根因
`reader/SubjectSource.java` 用了 `new SubjectDao(Context)` —— 这是 @Deprecated 构造,
`database` 字段要等 `open()` 之后才有值。ReaderSource 的 `loadPage` 在后台线程直接
`database.query(...)` → NPE,被 SubjectSource 自己的 catch 吞掉 → 快照为空 → 阅读页判定无内容。
其他三个来源(全部/置顶/标签)都走 `DbConnection.get(ctx).writable()`,所以只有"主题"坏。

## 修法
- 改成 `new SubjectDao(DbConnection.get(ctx).writable())`,与其他来源一致
- 快照成功时补一条 `Log.d("SubjectSource", "subject snapshot subjectId=X links=N")`,
  下次出问题能一眼分清"主题项为空"还是"被过滤掉"

## 教训
`@Deprecated` 的 `XxxDao(Context)` 构造不会给 `database` 赋值 —— 把它当"兼容旧代码"用是陷阱:
没有 `open()` 就查询 = NPE,而 NPE 在 catch 里静默降级成"空数据",UI 只表现为"没内容"。
# 2.3.19.2
特性:阅读页体验对齐 WebViewActivity(第二轮反馈:页面布局 / 导航条 / 弹窗按钮要一致)。

## 导航控件(先复制同款,第二刀与 Activity 合并成同一份 include)
- 底部条:半透明黑底 `#66000000` + padding 12dp + 「上一篇 / 下一篇」,按钮 `backgroundTint=darker_gray`
- 悬浮层:右侧竖排 3 个 48dp 图标按钮(`floating_arrow_bg` + ic_expand_less/more/random)
- 显隐策略逐条对齐:`reading_mode=normal` 不显示;`smooth` 按 `nav_button_style`(bottom/floating/both) 显示;
  显示后 3 秒自动隐藏;触摸网页临时唤起;手动隐藏持久化到 `settings/nav_controls_hidden`
- 菜单项「显示/隐藏导航控件」仅丝滑模式可见(同 Activity)
- 新增 `ui/reader/ReaderControlsController.java`,注释标明"Activity 的复制版,第二刀合并"

## 弹窗与文案对齐
- 加标签:补「当前标签」(点删) + 「最近标签」(点击填入),保存时整体替换,并把新增标签写入最近标签
- 改标题:弹窗标题改回「修改标题」(`edit_title`),与 Activity 一致
- 提取正文 toast 改为 Activity 原文「提取Web内容完成，已经写入剪切板」
- 导航按钮文案改「上一篇 / 下一篇 / 随机跳转」

## toolbar
- 页面标题跟随时更新(与 WebViewActivity 一致);离开阅读页由 NavigationUI 恢复各页 label

# 2.3.19.1
特性:阅读页补上顶部菜单(对齐 WebViewActivity 的 webview_menu,刻意去掉 Activity 专属项)。

## 菜单项(9 个)
- 刷新 / 浏览器打开 / 分享 / 提取正文到剪贴板 / 配置跳转规则 / 链接历史
- 加标签(复用 dialog_add_tag + TagSuggestionHelper 联想)
- 改标题(按当前 URL 更新 links 表)
- 拦截模式切换(0 弹窗 → 2 拦截 → 1 跳转,循环;图标红/白/灰染色与 Activity 一致)

## 刻意不做
- 强制返回 / 存档返回(Activity finish 语义,Fragment 无对应)
- 折叠 mini player、丝滑模式的导航控件开关(阅读页已有固定底部控件)

## 实现
- `ui/reader/ReaderMenuActions.java`:9 个动作各自命名方法;ReaderFragment 只实现 `Page`
  接口(webView/linkId/url/title)并委托,不再往 Fragment 里堆 if-else
- `res/menu/reader_menu.xml`:独立菜单,不动 `webview_menu.xml`
- 加标签/改标题只对"队列链接"生效:用户点进页内别的链接后 `linkId` 置空,
  避免把标签打到错误的链接上(Activity 那版是 URL 全表线性查找,这里按 id 直取)
- 新增 14 条中英文案

# 2.3.19
特性:新增「阅读」Tab —— 内嵌 WebView 的阅读页,按可配置数据来源成队列,支持上一条 / 下一条 / 随机。

## 数据来源(单选项,设置页「阅读页数据来源」)
- 全部链接(`getLinksPage` 分页,不碰全表)
- 置顶链接(`getPinnedLinks`)
- 某个标签(`getLinksByTag`)
- 某个主题(`subject_items` 里 linkId 非空、未删、未归档)

## 行为
- 进页加载队列第一条;上一条 / 下一条环形走已加载窗口;随机不复当前项
- 页面内 http(s) 由 WebView 加载;app scheme 走既有白名单规则(`WebViewOverrideRules`)+ 全局 external_link_mode 三档
- 返回键:能回退先回退网页,否则交还 Navigation

## 架构(为下一刀铺路)
- `core/reader/ReaderSource` + `ReaderQueue` + `UrlRoute` 纯内核,无 Android 依赖,带单测
- `reader/ReaderSources` 注册表:新增来源 = 一个实现类 + 一行注册
- `util/WebViewDefaults` / `util/ExternalLinkOpener` 共享单元
- **本次不改 `WebViewActivity`**;下一刀把它也收到这些单元上(预计净减约 200 行)

## B

# 2.3.18.2
特性:全局关掉 Material Button 默认 ALL CAPS(2.3.18.1 patch 反馈:英文版按钮显示成 "BROWSE HISTORY" / "EXPORT ALL LINKS" / "+ ADD RULE" / "ABOUT" 等全大写,不符合 sentence case 美学)。

## 改动
- `values/themes.xml` + `values-night/themes.xml` Theme.MyApplication 加 `<item name="textAllCaps">false</item>`
- 影响范围:整个 app 所有 MaterialButton(普通 Button / OutlinedButton / TextButton / icon button 等)
- 不影响 RadioButton/Switch(各自有样式)
- 中文 button 文字不变(中文无大小写概念,纯是渲染行为变化)

## 设计原因
- Android Material Components 默认 button textAllCaps=true → 英文按钮强制大写
- Material Design 当前推荐 sentence case(只句首大写),与代码现状(string 已全部是 sentence case)对齐
- 集中改 theme 不动 layout:避免给每个 Button 加 `android:textAllCaps="false"` 这种重复 boilerplate

# 2.3.18.1
特性:补完 Home 弹窗 / 设置页 中英双语(2.3.18 后续 patch,用户反馈添加弹窗内控件仍有中文)。

## 范围
- `dialog_add_tag.xml` 4 处 hint/label 外提(`home_dialog_add_tag_*`)
- `dialog_add_remark.xml` 1 处 hint 外提(`home_dialog_add_remark_hint`)
- `item_link.xml` 5 处:阅读 0 次默认 / 显示更多 / 添加标签按钮 / 备注按钮 / 查看完整备注
  - "添加标签" → `link_button_add_tag`("Add tag")
  - "备注" → `link_button_add_remark`("Note")
  - "阅读 0 次" → `link_click_count_zero`("0 reads")
  - "显示更多" / "查看完整备注" 复用 2.3.18 已有的 `link_show_more` / `link_view_full_remark`
- `fragment_slideshow.xml`(设置页)32 处全部外提,新增 `setting_*` 30+ 个 string
- `SettingFragment.java` 运行时 dialog/toast 全部外提:
  - Snackbar "已保存：保留 N 条历史"
  - 同步状态文本:正在同步 / 同步成功 / 同步失败
  - 文件选择器 / 导入对话框 / 导出对话框的 title + 确定/取消 + 去重 checkbox + 导入结果摘要

## 命名约定补充
- `home_dialog_add_tag_*` — 添加标签 dialog 内部
- `home_dialog_add_remark_hint` — 添加备注 dialog 内部
- `link_button_*` — 列表项内按钮文字(独立于 `link_menu_*` / `link_dialog_*`)
- `link_click_count_zero` — 布局默认 "0 reads"(运行时真实值走 `link_click_count` + `%1$d`)
- `setting_*` — 设置页区块
- `setting_import_summary` 占位:`%1$s`=格式(CSV/JSON)、`%2$d`=导入成功、`%3$d`=跳过重复、`%4$d`=失败

# 2.3.18
特性:HomeFragment 中英双语 + 设置页语言切换(跟随系统 / 中文 / English)。

## 范围
- HomeFragment.java(57 处硬编码中文外提为 string resource)
- LinksAdapter.java(80 处硬编码中文外提 — 只服务于 HomeFragment 列表)
- fragment_home.xml + home_menu.xml(layout/menu 硬编码 → @string/)
- values/strings.xml + values-en/strings.xml(新增 110+ 条双语条目)
- SettingFragment.java — 新增语言切换区块(动态 inflate,不动 layout)

## 切换机制
- 用 androidx AppCompatDelegate.setApplicationLocales() —— 无自建 LocaleManager、无 attachBaseContext 改造
- API 33+ 写系统设置;老版本由 androidx 1.6.1 自己持久化
- 用户在设置页点选后,系统自动 recreate Activity

## 字符串命名约定
- `home_*` — HomeFragment 动态文案(toast/title/snackbar/dialog)
- `home_action_*` — home_menu.xml 菜单项 title
- `link_*` — LinksAdapter 显示相关(列表行 / dialog / popup)
- `tag_op_*` — HomeFragment 标签操作 dialog 选项
- `language_*` — 设置页语言区块

# 2.3.17.5
特性:WebView 跳转白名单模式 —— 针对个别网址配置单独的跳转策略。

## 数据模型
- 新增 `model/WebViewOverrideRule.java`(不可变 record-like,JSON 序列化适配老数据)
- 新增 `model/OverrideAction.java` 枚举 ASK / OPEN / BLOCK(与既有 externalLinkMode 三档一一对应)
- 新增 `util/WebViewOverrideRules.java` 数据层(`loadAll` / `firstMatch` / `add` / `update` / `remove` / `recordRedirectedUrl`)
  - 单一真相源:SharedPreferences("settings") / `override_rules_json`
  - 复合字段(2.3.17.5 后):`contextUrl`(用户手填的原始 URL) + `redirectedUrl`(系统自动记录的重定向后 URL) + `action`
- 兼容:老 2.3.17 之前的 pattern 字段在 `fromJson` 自动映射到新 contextUrl

## 匹配语义(2.3.17.5 最终版,合并初版与 5 刀修复)
- 候选 URL:`webView.getUrl()`(重定向后当前页) + `webView.getOriginalUrl()`(302 前的原始链)
- 命中条件:任一 candidate 被规则的 `contextUrl` 或 `redirectedUrl` 子串包含(忽略大小写)即胜出
- 首次命中且 `redirectedUrl` 为空 + 已发生重定向(候选 URL ≠ contextUrl) → 系统自动写 `redirectedUrl` 到 SP
- 这样无论用户配的是原始短链(`xhslink.cn`)还是重定向后的真页(`xiaohongshu.com`),规则都能正确命中

## UI 配置入口(两处共用一个 DialogFragment)
1. **设置抽屉**(fragment_slideshow.xml)「拦截名单」区块:RecyclerView + 每行(`pattern + 3 选 1 + 删除`) + 底部「+」按钮 + 空态提示
2. **WebView toolbar**:菜单项「配置本页跳转」(`action_configure_override_rule`);弹 dialog 时 `pattern` 预填 `webView.getOriginalUrl()`(若空回退 `getUrl()`,再回退 `currentUrl`)
3. row 点击 TextView 区域 → 弹只读详情 dialog 显示完整 contextUrl + redirectedUrl + action
4. item layout 重新设计(垂直 LinearLayout 包两层:主行 + 副 redirectedUrl 行);副行存在时显示,空时整行隐藏

## WebView 拦截接入
- `WebViewActivity.handleUrlOverride` 入口先 white-list 命中检查,命中走 `applyRuleAction(url, action)`,未命中走既有全局 mode 0/1/2 逻辑
- 命中后**永远 return true** —— 避免 chrome 内核对 `xhsdiscover://` 等 scheme 触发 ERR_UNKNOWN_URL_SCHEME 渲染错误页
- 三个 action 复用既有方法:
  - ASK → `showExternalOpenConfirmDialog`
  - OPEN → `openExternalUri`
  - BLOCK → return true(静默不处理)

## 踩坑记录(关键)
1. **白名单匹配语义走错关键两步**(2.3.17.2/.3 反复纠偏):
   - 初版用「跳出来的 url」子串匹配 → xhsdiscover:// 不含 xiaohongshu.com,误判
   - 改用「webview 当前页 url」匹配 → 但 dialog 预填 currentUrl 变量是短链,与重定向后 webview 不符
   - 最终用「webview 原 URL」+「webview 当前 URL」两条候选,匹配时一并查
2. **shouldOverrideUrlLoading 应永远 return true**(2.3.17.4)
   - 之前 return `action == ASK` 仅在 ASK 时返 true,OPEN/BLOCK 命中时 webview 仍尝试加载 scheme,ERR 错误页出现
3. **row 点击区不传透 RadioGroup / 删除按钮**(2.3.17.5)
   - 把 contextUrl 与 redirectedUrl 包成单独的 LinearLayout 给 click listener,RadioGroup / 删除按钮的 click 不触发

## 数据与回滚
- 老 2.3.17 之前 SP 里的 `pattern` 字段,反序列化时自动映射到 `contextUrl`(读优先读新字段,缺时回退老字段)
- 回滚成本:单 commit revert,不改 schema 表结构,不引入新依赖
- versionCode 36 → 40,versionName 2.3.17 → 2.3.17.5

# 2.3.17
特性:WebView 跳转白名单模式 —— 初版,简化版。详见后续修复 commit。
- 初版字段命名 `pattern`(子串匹配,命中 web 跳出来的 url),后续发现「网页 JS 触发 scheme 跳转不命中问题」,后续 commit 改字段为 contextUrl + 加 redirectedUrl。

# 2.3.16
修复:数据库在「多任务一键全部关闭」(SIGKILL) 后出现"主库空 + journal 残留"的丢数据现象。
- 根因:之前用 SQLite 默认 DELETE journal 模式,长连接(`SQLiteOpenHelper` 进程级持有)下,SIGKILL 会让 `links.db-journal` 残留成"未完成事务",下次启动 SQLite 走回滚 → 看起来"丢数据"。高频写入字段(`click_count`、追加型字段如 `remark`)受影响最明显,创建型字段(`title`/`url`/`timestamp`)相对稳定。
- 修法 1:`LinkDbHelper` 启用 **WAL 模式** —— 构造器 `setWriteAheadLoggingEnabled(true)` + `onConfigure` 强制 `PRAGMA journal_mode = WAL` + `synchronous = NORMAL`。WAL 文件是数据库的正常部分,SQLite 启动不会因为 WAL 存在就回滚,SIGKILL 留下的也只是"已 commit 但未 checkpoint"的最近几笔写入(毫秒级窗口),不会触发整体回滚。
- 修法 2:`DbConnection` 新增 `checkpoint()` 方法,执行 `PRAGMA wal_checkpoint(TRUNCATE)`;`App.onCreate` 注册 `ActivityLifecycleCallbacks`,最后一个 Activity `onStop` 时自动调 checkpoint,把 WAL 页面刷回主库 —— 覆盖"上滑退出 / 返回键退出 / 系统内存杀"路径。
- 修法 3:从 `links.db-journal` 还原了 3105 条链接 + 197 标签 + 3463 events + 176 tag_embeddings + 294 history + 10 subject_items + 2 subjects,数据已写回设备。
- 不覆盖:多任务面板"全部关闭"(SIGKILL)那一刻"已 commit 但未 checkpoint"的最近写入仍可能丢(毫秒级);其它退出路径全部安全。
- 数据库 schema 不变(versionCode 35→36,版本名 2.3.15.9→2.3.16;`DATABASE_VERSION` 字段未升级,无迁移)。
- 影响:覆盖范围包括 title/url/timestamp(创建型)、remark(追加型)、click_count(累加型)三类写入路径。

# 2.3.15.9
调整:恢复「当前标签」面板 —— 显示该链接已打的 tag。
- 2.3.15.8 把 currentTagsContainer 删了,实测用户希望显示(能看到+可点删除),但仍希望联想按打字触发。
- 改:输入框 + 最近标签 + 当前标签(链接已打 tag,点击删除)+ 联想(打字才出现);excluded 集合随当前标签删除列表更新。

# 2.3.15.8
调整:添加标签对话框中,「当前标签」面板与「已有标签(输入即联想)」初始可见列表**全部默认不展示**,只保留输入框 + 最近标签 + 打字时的子串自动联想。
- 之前 2.3.15.6/2.3.15.7 尝试展示,实测用户期望「自动联想」即可,不主动铺所有 tag。
- 删:`LinksAdapter.showAddTagDialog` 里 currentTagsContainer 的渲染 / 点击删除逻辑;`TagSuggestionHelper.applyFilter` 空 query 路径回到「整块隐藏」。
- 留:输入框 + 最近标签 + suggestion(打字出现,清空又消失);excluded 集合(当前 link 已有的 tag 不参与联想)仍生效。

# 2.3.15.7
修复:`LinksAdapter.showAddTagDialog` 入口漏处理「当前标签」面板(链接已打的 tag)。
- 根因:HomeFragment 列表项长按「添加标签」走 `LinksAdapter:1408`,该函数只接联想 + 最近标签,**完全没读 item.getTags() 填充 `current_tags_container`**。
- WebViewActivity:895 入口的 showAddTagDialog 处理过这块。
- 修:对齐 WebViewActivity 的实现,在 LinksAdapter 里 findViewById 拿 `current_tags_container` / `current_tags_label`,遍历 item.getTags() 渲染 chip;点击删除时同时从 existingTags 与 suggestionExcluded 移除(让刚删的 tag 立即在联想里出现)。

# 2.3.15.6
修复:添加标签对话框打开时,联想区(标题"已有标签(输入即联想)")不显示任何已有标签。
- 根因:`TagSuggestionHelper.SuggestionAdapter.applyFilter` 在 query 为空时直接 return 清空 filtered,导致标题和 RecyclerView 都被 hide。
- 修:空 query 时改为「展示全量已有标签(排除 exclude 项)」,只对 exclude 集合内的 tag 过滤;非空 query 时按子串 contains 过滤。
- 用户体验:刚打开添加标签 dialog → 立刻看到所有已有 tag;开始打字 → 按子串过滤缩窄。

# 2.3.15.5
修复:备注数据库写入有,但 `createLinkItemFromCursor` 不读,列表里永远只显示 URL 抽出的空备注。
- 根因:`LinkDao.insertLink` / `updateLink` / `updateLinkRemark` 都正确写 `COLUMN_REMARK`,但 `createLinkItemFromCursor` 把这一列漏掉了。
- 修:在 `LinkDao.createLinkItemFromCursor` 加 `cursor.getString(COLUMN_REMARK)` + `item.setRemark(remark)`。
- 影响面:`getLinksPage` / `searchLinks` / `getLinkById` / `getLinksWithoutTags` / `getLinksByTag` 等所有走 `createLinkItemFromCursor` 的查询 → 现在都能正确带出备注。

# 2.3.15.4
调整:备注显示上限从 2 行改为 5 行 + 触发条件 lineCount >= 5。
- 2.3.15.3 上线后实测:2 行太短,长备注信息不完整;`getLineCount() > 2` 偶发 layout 时机问题导致"查看完整备注"链接不出现。
- 现在 maxLines=5,只触发条件改为 `>= 5`(达到上限必被截断,稳定),展示更友好。

# 2.3.15.3
优化:链接列表备注显示。
- 列表始终只显示 2 行(原先用 countLines 测换行符数,对大段连续文字判定失效 → 长备注撑爆屏幕)。
- 改用 `TextView.getLineCount()` 测量实际行数;超过 2 行 → 显示「查看完整备注」链接。
- 点击链接 → 弹 AlertDialog(ScrollView + TextView)展示完整备注文本,可滚动、`setTextIsSelectable(true)` 长按可选中复制。
- 移除旧的"展开/收起"模式(展开后 maxLines=MAX_VALUE 会撑爆列表项)。

# 2.3.15.2
调整:小红书域名识别扩展到主域 `xiaohongshu.com`。
- 之前只识别 `xhslink.cn` / `xshlink.cn` / `xhslink.com` 短链系列 → 现加入 `xiaohongshu.com` 主域及子域。
- 抽公共方法 `XiaohongshuSkipStrategy.isXiaohongshuUrl(String url)` 作为单一判断入口,`XiaohongshuSkipStrategy.matches()` 与 `WebViewActivity.isXshlinkUrl()` 均调它,后续新增小红书域名只改一处。
- 影响:`XiaohongshuSkipStrategy` 剪贴板检测 SKIP 策略覆盖主域(避免后台抓取被官方推广文案污染);`WebViewActivity.recordLinkHistory` 标题优先用 DB 历史标题的保护覆盖主域。

# 2.3.15.1
修复:置顶标签对话框滑动 RecyclerView 时 CheckBox 状态丢失/被误取消。
- 根因:`onBindViewHolder` 里 `setChecked(current.contains(...))` 会触发 ViewHolder 复用前残留的 listener,把状态写回 manager。
- 修复:`Adapter.setHasStableIds(true)` + `getItemId(hashCode)`;新增 `TagRow.checked` 作为主真相源(不读 manager);`onBindViewHolder` 先 `setOnCheckedChangeListener(null)` 再 setChecked;`onCheckedChange` 先更新 row 再写 manager,达到上限时 rollback row.checked。

# 2.3.15
新增:置顶标签(最多 3 个,写死上限),用户配置的 tag 永远排在最前,不会被任何重排打乱。
- 入口:HomeFragment 顶栏菜单"置顶标签"(原 `action_pinned_tags`)。
- 弹 dialog 复选框:已置顶(按顺序)在前,未置顶(按字母)在后,3 个上限,达到上限再勾 → toast 提示。
- 持久化:SharedPreferences `pinned_tags_prefs` / `pinned_tags`,封装在 `util/PinnedTagsManager.java`(`MAX_PINNED = 3` 写死)。
- 数据层:`LinkDao.getTagsWithCount(Set<String> pinnedTagNames)` 重载 —— 第一步按 pinned 顺序输出,第二步按 `tag_order`,第三步按 id 升序。
- AI 重排:`TagEmbeddingManager.sortTagsBySimilarity` 算法不变,排序完成后按 pinned 顺序 prepend 结果,删除原位置(用户原话:"把置顶的拎到最前面,做一个插入,把选中的从原位置删掉")。
- 触发刷新:HomeFragment implements `PinnedTagsPickerDialog.OnPinnedChangedListener`,保存 → `loadTags()` 重排 tag 区。
- 不动 UI:置顶 tag 在 tag 区不特殊显示(用户要求"不做任何特殊显示处理")。

# 2.3.14
新增:HomeFragment 多选模式支持批量删除。
- 顶栏菜单新增「批量删除」图标(`@android:drawable/ic_menu_delete`),仅在选模式时显示,退出选模式自动隐藏。
- 空选择时直接 toast 提示;选中时弹 AlertDialog 二次确认("确认删除选中的 N 条链接?此操作不可撤销"),确定后才执行。
- 抽出公共方法 `deleteSelectedLinks(List<LinkItem> items)`,复用现有「分享后删除」路径的循环,两处都走同一份写事件日志 + 删 + 刷列表。
- 行为契约:跟 `shareAsFile` 内的「分享后删除」保持一致(写 delete 事件 + adapter.removeLinkItem + refreshLinksList)。

# 2.3.13.1
调整:标签联想点击行为 —— 从"追加"改为"替换最后一个逗号段"。
- 用户反馈:"要用联想的词替换原始词语,而不是两个词"。
- helper `TagSuggestionHelper.replaceLastSegment()`:输入框里找到最后一个英文/中文逗号的位置,保留前半段和逗号,用候选 tag 替换其后的片段。无逗号则整段替换。
- 与「最近使用」面板的 append 行为有意不同,更符合"用联想词替换原始词"的直觉。

# 2.3.13
新增:打标签对话框联想功能 —— 在输入框下方加 suggestion RecyclerView,每字符(150ms)根据输入最后一个逗号段做子串 contains 过滤已有标签。
- 复用现有 `item_recent_tag` chip 样式失败(行高+占满宽度冲突),新建 `item_tag_suggestion.xml` —— 白底 selectableItemBackground,占满宽度,可点。
- 抽公共 helper `util/TagSuggestionHelper.java`,两个入口共用(LinksAdapter 列表项的「添加标签」+ WebViewActivity 顶栏的「添加标签」)。
- 排除当前 link 已有的 tag(LinksAdapter 读 item.getTags();WebViewActivity 用 mutable HashSet 引用,后续 existingTags 填充后下次筛选生效)。
- 无匹配整块隐藏(title + recycler 都 GONE)。
- 点击候选 → 替换输入框最后一个逗号段(逗号之前的保留,逗号也保留;无逗号则整段替换),与"最近使用"面板的 append 行为不同,更符合"用联想词替换原始词"的直觉。

# 2.3.12.1
新增：设置页底部加「关于」按钮，弹出关于弹窗。
- 弹窗内容:app 名(加粗) + 版本号(BuildConfig.VERSION_NAME 动态读) + GitHub 项目地址(下划线 + 可点击跳转)。
- 链接样式仿 EventLogActivity.makeClickableHint:SpannableString + URLSpan,样式与项目内已有下划线链接一致。
- 弹窗只显示 versionName,不显示 versionCode(主流 app 做法,versionCode 是给系统的,用户不需要看到)。

# 2.3.12
新增：主按钮(fab_random)在 SubjectFragment 也显示，点击 = 随机切换主题（与顶部 action_random_subject 完全等价）。
- HomeFragment：fab_random = 洗牌链接（原有行为）。
- SubjectFragment：fab_random = 随机切换主题（新增）。
- 其他 fragment：不显示 fab_random（原有行为）。
- SubjectFragment 自己暴露 `public static volatile activeInstance` + `onRandomSubjectFabClicked()`，完全照搬 HomeFragment 已验证的模式。

# 2.3.11
修复：左手模式 fab 区域贴边(没 margin),与右手模式不对称。
根因:applyFabSide() 只改了 gravity,没镜像 margin —— Android 在 gravity=START 时 marginEnd 自动无效化,导致左手模式 leftMargin=0,贴左边。
修法:运行时读 @dimen/fab_margin 的实际像素值,左手=leftMargin=fab_margin,右手=rightMargin=fab_margin,两端完全对称。

# 2.3.10
调整：fab_slot_1 改为「切换链接/主题」入口(跨 fragment 一直显示)。
- 点击 = 跳到对面:HomeFragment 时跳 nav_subject,其他时跳 nav_home。
- 跨 fragment 始终 visible(不受折叠态影响)。
- 图标复用项目里已有的 @drawable/ic_switch_page(与 home_menu / subject_detail_menu 里的切换菜单项一致)。
- HomeFragment.toggleSelectionMode() 改回 private(2.3.9 临时公开的多选入口不再需要)。

# 2.3.9
新增：展开态 fab_slot_1 槽位填入「多选」入口(完全照搬顶部 action_enter_selection 的行为)。
- 点 fab_slot_1 = 进入/退出选择模式,与顶部栏多选菜单项完全等价。
- 默认折叠态不可见,点 fab_expand_toggle 后才出现。
- 与 fab_random(随机)位置互不影响。
- 图标复用项目里已有的 @drawable/ic_select_all(与顶部多选菜单项一致)。

# 2.3.8
新增：设置页「FAB 区域位置」RadioGroup(左手模式 / 右手模式)。
- 右手模式(默认):fab 区域在右下角(2.3.7 行为)。
- 左手模式:fab 区域整体跑到左下角,镜像布局。
- 通过运行时改 `fabContainer` 的 CoordinatorLayout.LayoutParams.gravity,不动 xml。
- 整套 fab 区域(邮件 + 随机 + 展开/折叠 + 预留槽位)一起切换位置。

# 2.3.7
新增：右下角 FAB 区域支持「折叠 / 展开」两种形态（横向锚定在右下角竖条区域）。
- 折叠态：邮件 fab + 随机 fab + 展开/折叠 toggle(共 3 个可见 fab)。
- 展开态：在 toggle 上方预留 2 个空槽位（fab_slot_1 / fab_slot_2），后续按需填入次级功能。
- 所有 fab 半透明（alpha=0.5），便于不遮挡链接列表。
- 主按钮（随机 fab）位置锚定不变；切换展开/折叠只影响预留槽位显隐。
后续：将根据用户反馈把具体次级功能填入预留槽位（添加链接 / 回到顶部 / 跳到当前 WebView 链接等）。

# 2.3.6.3
修复：2.3.6.2 在主页点击「随机」FAB 仍弹「请在主页使用随机功能」。
根因：通过 NavHostFragment 反查 HomeFragment 时机不对（NavHostFragment 在 commit 期间会将自己 attach 到 nav_host_fragment_content_main 这个 id）。
修法：HomeFragment 自己声明 `public static volatile HomeFragment activeInstance`,onResume 设、onPause 清,生命周期完全对齐,MainActivity 点击 FAB 直接读这个静态引用 —— 不依赖任何 Navigation 内部时序。

# 2.3.6.2
修复：2.3.6.1 在主页点击「随机」FAB 弹「请在主页使用随机功能」（其实就在主页）。根因：onClick 用 `findFragmentById(nav_host_fragment_content_main)` 拿到的是 NavHostFragment 而非 HomeFragment。改为 NavDestination 监听器缓存 `currentHomeFragment`，点击直接用缓存引用。

# 2.3.6.1
修复：2.3.6 中设置页勾选「显示随机入口」后，右下角随机 FAB 仍不显示。
根因：fab_random 显隐依赖 `navController.getCurrentDestination()`，onCreate 调用时 navController 尚未 ready 导致永远 isHome=false。改为 NavDestination 监听器驱动 + 兜底调用。

# 2.3.6
新增：设置页「显示随机入口」开关 + 右下角浮动「随机」按钮（与顶部栏随机按钮行为一致：未在洗牌模式则进入并洗牌，已在则重新洗牌；仅在主页显示）。默认开启。

# 2.3.5
修复：打开「事件日志」页面崩溃（列表第一页的游标为空时被直接塞进了 SQL 参数）。2.3.1 ~ 2.3.4 均受影响，建议升级。

# 2.3.4
新增：事件日志「详情」弹窗可看字段级差异（old → data）——每条 update / delete 事件现在都带「变更前」快照（old），删除也留底。
（配套的同步服务端已同步升级；客户端向下兼容旧服务端。）

# 2.3.3
新增：本地一产生事件就自动推送（防抖合并 1.5 秒）——A 设备改完，B 设备点一下同步就能看到，不用等 A 手动点同步。

# 2.3.2
设置页「阅读模式」给「常规」补上说明：常规（不显示控制层）。

# 2.3.1
事件日志列表改为按 process_time（写入时刻）排序，不再忽新忽旧。

# 2.3
修复：删除一条链接并同步后，事件日志里会多冒出一条 CREATE（事件 id 的大小写与服务端不一致，导致远程拉取时按 id 去重失效）。
新增：置顶（is_pinned）纳入同步——任一设备置顶后，其他设备拉取即可恢复置顶状态；CSV/JSON 导入的置顶状态不再被丢掉。

# 1.5.2
修复了按URL全部删除的缺陷。实现了单个删除

# 1.5.1
首页增加了日历查看的功能，非常满意！

# 1.5.0
增加了分享到duxiang.ai的功能

## Bug List
下滑的时候，多选模式会自动取消。

# 1.4.2
实现了微信公众号文章的标题解析。

# v1.4

1. 增加rss的解析

> 其中rss的实现全靠基本手搓，不用Rome库
