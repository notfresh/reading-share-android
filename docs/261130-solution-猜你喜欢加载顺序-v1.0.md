# 猜你喜欢加载顺序 — 解决办法 1.0

> 2026-11-30 · 讨论定稿 → **已实施（2.8.4）**。实施结果见文末「实施结果」。

## 一、问题现象

阅读页数据来源选「猜你喜欢」时，**每次进入阅读页加载的第一条内容总是固定的**。

## 二、根因（已核实到行号）

### 2.1 实际是"一次算 50 个"，不是"每批 5 个"

- `ReaderQueue.java:20` — `PAGE_SIZE = 50`
- `ReaderQueue.java:53` — `load()` 调 `source.loadPage(0, PAGE_SIZE)`
- `ForYouSource.java:39` — `BATCH = 5` 定义了但**代码里从未被引用**（死常量）

→ `docs/261101-feature-Guess you like.md` 里写的"每消费完一批（5 个）就重算一次权重"**从未落地**。
实际是每翻满 50 条才重算一次，且首条在进入阅读页时就已定死。

### 2.2 首条被"钉死"：随机池只有 1~3 条

`ForYouSource.java:90` `shuffleWithinScore()` —— 候选池（`POOL_LIMIT = 100`，`ForYouSource.java:41`）
按 score 降序取回后，**只在同分段内洗牌**，跨分段顺序不动。

- 最高分那一段若只有 1 条 → 首条 **100% 固定**
- 即使同分有 5 条 → 首条也只是**从那 5 条里随机**，仍是固定小池

→ 这是用户看到的"第一条总是固定"的直接原因。

### 2.3 offset 被完全忽略 → 补页拿回重复内容

`ForYouSource.java:55` `loadPage(offset, limit)` —— **offset 参数直接被扔掉**，
每次都从头重跑同一条 SQL 取头部 N 条。

而 `ReaderQueue.java:87` `next()` 到末尾时调
`source.loadPage(windowStart + ids.size(), PAGE_SIZE)`，正是靠 offset 取新内容
→ 拿回的仍是同一批头部内容 → **塞进队列尾部当"新内容"，内容重复**。

`ReaderQueue.java:103` `previous()` 同理，往回翻也拿不到旧内容。

### 2.4 兜底路径是固定顺序（次要）

`ForYouSource.java:117` `collectByDomainWeight()` —— 无标签兜底**没有按 score 降序**，
且 `shuffleWithinScore` 只作用于标签路径 → 标签候选不足时，兜底部分是固定顺序追加在后面的。

### 2.5 兴趣权重在阅读页场景下永不漂移（最严重）

`links_history` **只在 `WebViewActivity.java:577` 写入**。
阅读页（Tab 内嵌 `ReaderFragment`）**完全不写历史** —— 已 grep 确认：
`insertLinkHistory` 在 `app/src/main/` 下只有 `LinkDao.java:307`（定义）与
`WebViewActivity.java:577`（调用）两处。

→ "读完 N 个重算、权重随兴趣漂移"的设计在阅读页**从来没生效过**，
猜你喜欢每次算出的权重完全一样，首条自然一样。
→ 这意味着 2.1~2.4 全是症状，**2.5 才是"推荐结果实质静态"的根因**。

## 三、解决办法 1.0（四刀）

| 刀 | 目标 | 落点 | 性质 |
|---|---|---|---|
| **A** | 首条随机化 | `ForYouSource.java:90` `shuffleWithinScore` | 算法改 |
| **B** | offset 真正生效 | `ForYouSource.java:55` `loadPage` | 算法改 + 需内部状态 |
| **C** | `BATCH=5` 落地成真滚动 | `ForYouSource.java:39` + `ForYouSource.java:55` | 语义对齐文档 |
| **D** | 阅读页补记 `links_history` | `ReaderFragment`（新增写入点） | **新数据写入路径，影响面最大** |

### A — 首条随机化

保留"高分优先"的意图，但改为**分档 + 档内全洗 + 档间随机起点**：

- 候选池（100 条）按 score 分档
- 档内全洗（不再只洗同分段）
- **档间随机起点**（这是关键：首条不再永远是最高分那档的第一条）
- 首条候选池从 1~3 条扩到整个候选池

### B — offset 真正生效

`ForYouSource` 内部维护**段列表**（每段 = 一次算权重的候选批次）：

- `offset` = 全局位置，不再忽略
- 池尾用完 → 再查库续新段
- 往回翻 → 从已有段里取回旧内容（不能只靠 SQL 重新查，否则权重已变、内容会漂）

### C — BATCH=5 落地

- 每消费完 5 个 → 重算一次权重 → 续下一段
- 与 `docs/261101-feature-Guess you like.md` 的设计文档对齐

### D — 阅读页补记 links_history

阅读页每次真正加载一条内容时，写一条 `links_history`（复用 `LinkDao.java:307` `insertLinkHistory`）。

→ 这样 C 的"权重漂移"才有真实数据来源，否则 C 只是空转。

## 四、待拍板的决策点

1. **随机化后"高分优先"还保留吗？**
   - 保留 · 分档随机（推荐）：档内全洗 + 档间随机起点，整体仍偏高分内容
   - 彻底随机：候选池整体洗牌，多样性最好但推荐相关性下降
   - 只修首条：保留现有段内洗，只把第一段的位置随机起点（改动最小）

2. **D 要不要和 A/B/C 一起做？**
   D 涉及新数据写入路径，影响面比前三刀大。

## 五、验证口径（实施时照此）

- 首条随机性：连续多次重进阅读页，首条应出现多个不同 id（不只 1~3 个）
- offset 生效：翻过 50 条后补页，新内容**不与前面重复**
- 权重漂移：读满 5 个后，候选集应发生变化
- 编译：`./gradlew clean assembleDebug` 实测 + 贴 tail
- 单测：`ForYouSource` 的洗牌/分段逻辑应可纯 Java 单测

---

## 六、实施结果（2.8.4）

### 拍板结论
- 随机化**保留**「高分优先」——用加权随机（Efraimidis–Spirakis 抽样），
  高分仍偏前，但谁排第几随机 → 第一条不再固定
- 候选圈法：**全库未读分页扫 + 精排**（用户拍板"用推荐的"）

### 落地的类
| 文件 | 职责 |
|---|---|
| `util/TitleKeywords.java`（新） | 标题关键词抽取（bigram + 英文词），**单一来源** |
| `reader/ForYouScorer.java`（新） | `score = Σw(tag) + Σw(keyword)` |
| `reader/ForYouRanking.java`（新） | 加权随机排列 |
| `reader/ForYouSource.java`（改） | 持有推荐快照，offset 真正生效 |
| `db/LinkDao.java`（改） | 新增 4 个查询，删被取代的 2 个旧查询 |
| `util/TagRecommender.java`（改） | 删私有 bigram，改调 `TitleKeywords` |
| `ui/reader/ReaderFragment.java`（改） | 新增 `recordReadHistory()` |

### 关键实现决策
- **快照前缀稳定**：扩池只把**新扫到**的候选排好后追加到快照末尾，
  已排好的前缀不动 —— 否则老候选重新洗牌会换位置，队列里同一条内容会出现两次
- **评分顺序**：先打分再排序（`ForYouScorer` → `ForYouRanking`），
  不用 SQL 侧 ORDER BY —— 排序口径要跟随机化统一
- **无标签链接**：靠标题关键词进候选，不再走"域名兜底"那条歪路
  （域名权重大面积为 0，旧实现实际退化成"按保存时间倒序的最近链接"）
- **零分候选不丢弃**：给极小权重（`MIN_WEIGHT=0.01`）自然沉到尾部，
  全库无信号时退化为"随机未读"，是诚实的降级

### 验证
- 16 个新单测全过（`ForYouRankingTest` 10 + `TitleKeywordsTest` 6）
  - 含「同分候选的首条不应固定」（50 次跑出多个不同首条）
  - 含「高分候选应偏前」（200 轮统计）
  - 含「无标签链接应凭标题拿到分数」
- `./gradlew clean assembleDebug` → BUILD SUCCESSFUL, 47/47 executed
- 全量单测 198+16 中 2 个失败，仍是改动前既存的基线失败
  （`EventLogClientTest.paging_walks_full_stream_in_order` /
  `SyncApiClientTest.shouldEncryptRemoteAndMalformedAddresses`）

### 已知未做（留作后续）
- 标题关键词的权重目前**只在阅读页开始记历史之后**才有数据；
  老用户的历史里没有阅读页记录，权重需要积累几天才会准
- 关键词权重没有做"词频衰减"—— 三个月前读过的和昨天读的权重相同
