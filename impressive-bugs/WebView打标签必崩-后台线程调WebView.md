# Bug: WebView 页打标签必崩 —— 后台线程调 WebView 方法

| 版本 | versionCode | commit | 动作 |
|---|---|---|---|
| 2.8.7 | 102 | `3dd687a` | 修复前的最后正常版本（老写法不崩） |
| 2.8.8 | 103 | `f4cabd0` | **引入回归**：改成「先按 URL 校验 linkId」 |
| 2.8.9 | 104 | `7393f3f` | 加诊断弹窗（取证用，非修复） |
| 2.8.10 | 105 | `16ab682` | **修复**：主线程拍 `PageTargetSnapshot` 快照 |

**修复版本：2.8.10（versionCode 105，commit `16ab682`）**

## 现象

阅读页 / WebView 页点「添加标签」，确定后立刻弹「保存标签失败」。
链接没有入库，最新列表里也看不到它。

## 怎么发现的

改完「页内跳转后标签打到别的链接上」那个 bug 后，用户反馈**问题依旧**。
先怀疑是新判定逻辑写错了，读代码没看出问题。

转而找**服务端硬证据**（不靠猜）：
- 服务端事件流当天最后一条 `POST /events` 停在 13:26，之后只有拉流 —— 说明保存流程**在产生埋点事件之前就断了**
- 「保存标签失败」这句文案全 app 只有 `AddTagDialog.java:342` 一处 —— 锁定 WebView 加标签路径

但读代码看不出哪里错：逻辑看着是对的。此时手上只有「读代码」和「读服务端」两条路，
都拿不到「用户手机上的真实报错」。

## 怎么定位的

**给失败装一个会说话的出口**：在 `saveToDao` 的 catch 分支收集现场
（异常类名 + 完整堆栈 + `linkId/url/originalUrl/title`），失败时弹一个诊断对话框，
并把内容写进剪贴板（复用 `CrashClipboard.copyException`）。用户复现一次，
截图 / 粘贴即得真相 —— 不用连 adb、不用 logcat。

拿到的堆栈第一行就是答案：

```
java.lang.RuntimeException: A WebView method was called on thread 'add-tag-dialog'.
All WebView methods must be called on the same thread.

at android.webkit.WebView.checkThread(WebView.java:2672)
at android.webkit.WebView.getUrl(WebView.java:1275)
at person.notfresh.readingshare.ui.reader.ReaderFragment.url(ReaderFragment.java:313)
at person.notfresh.readingshare.ui.webview.AddTagDialog.lambda$saveToDao$10(...)
```

## 根因

**WebView 的方法只能在创建它的线程（主线程）上调用。**
两个宿主的 `PageTarget.url()` 实现里都读了 `webView.getUrl()`，
而打标签的落库流程跑在 IO 线程（`add-tag-dialog`）上 → 必崩。

**这是上一次改动引入的回归**，不是老 bug：
2.8.7 的老写法先取 `target.linkId()`（`currentLinkId`，不碰 WebView），
链接存在时 `target.url()` 因 `item == null` 短路**根本不会被求值** → 不崩。
我改成「先按 URL 校验 linkId」后必然要调 `target.url()` → 崩了。
这正好解释了「以前是好的」。

## 修法

新增 `ui/webview/PageTargetSnapshot.java`：在**主线程**（弹窗打开时）把
`linkId / url / originalUrl / title` 拍成不可变快照，后台线程只读快照，
不再触碰 WebView。

- `AddTagDialog`：入口处拍快照，`resolveLinkId` 及以下全部改用快照
- `EditTitleDialog`：**同病**（`:83` 同样在 IO 线程调 `target.url()`），一并修

不是「把 IO 挪回主线程」——那会阻塞 UI；也不是「让 DAO 少读点字段」——那治不了根。

## 教训

1. **WebView 对象不能跨线程用**，哪怕只是一个 getter。`PageTarget` 这层抽象把
   「主线程受限的对象」包装成了看起来纯数据的接口 —— 抽象泄漏了线程约束，
   调用方无从察觉。修法是让接口显式区分「取值线程」。
2. **失败路径要能说话**。「保存标签失败」这种千篇一律的 Toast 把异常吞了，
   逼我连续两轮靠猜（先猜「链接归属错」，再猜「数据库缺列迁移」，两次都错）。
   一个带堆栈的诊断弹窗能省掉这一整轮。
3. **回归要认**。这次的崩溃由我自己上一个 commit 引入。发现「改完还是不行」时，
   第一个念头应该是「我上次的改动是不是引入了新问题」，而不是「问题更深了」。
