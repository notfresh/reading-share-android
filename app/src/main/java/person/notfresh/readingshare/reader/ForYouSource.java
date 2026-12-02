package person.notfresh.readingshare.reader;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import person.notfresh.readingshare.core.reader.ReaderSource;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.LinkDao;
import person.notfresh.readingshare.model.ReaderSourceSpec;
import person.notfresh.readingshare.util.TitleKeywords;

/**
 * 来源：猜你喜欢（2026-11-30 重做，docs/261130-solution-猜你喜欢加载顺序-v1.0.md）。
 *
 * <p><b>算法</b>：你最常读哪类，就推荐哪类里你还没读的。
 * <ol>
 *   <li>兴趣权重：近 30 天阅读历史按标签聚合 → w(tag)；</li>
 *   <li>关键词权重：近 30 天阅读历史的标题抽关键词 → w(keyword)；</li>
 *   <li>候选打分：未读链接 score = Σ w(tag) + Σ w(keyword)（标题结合标签）；</li>
 *   <li>排序：加权随机排列（{@link ForYouRanking}）——高分仍偏前，但第一条不再固定；</li>
 *   <li>过滤：links_history 里出现过的链接剔除。</li>
 * </ol>
 *
 * <p><b>offset 现在真正生效</b>：本类持有一次算好的推荐快照（有序 id 列表），
 * {@link #loadPage(int, int)} 按下标切片；快照不够时向后扩池续接。
 * 旧实现直接丢弃 offset，导致补页拿回同一批头部内容、在队列里重复。</p>
 *
 * <p><b>快照前缀稳定</b>：扩池只把<b>新扫到</b>的候选排好后追加到快照末尾，
 * 已排好的前缀不动 —— 否则老候选会因重新洗牌而换位置，
 * 队列里就会出现同一条内容出现两次。</p>
 *
 * <p><b>无标签链接</b>：靠标题关键词进候选（旧实现只 JOIN 标签，把它们全排除了）。</p>
 */
final class ForYouSource implements ReaderSource {

    private static final String TAG = "ForYouSource";
    /** 兴趣回看窗口（毫秒）：30 天。 */
    private static final long WINDOW_MS = 30L * 24 * 60 * 60 * 1000;
    /** 一次扫多少条未读链接（一批）。一批 ≥ ReaderQueue 窗口，够翻一阵。 */
    private static final int SCAN_BATCH = 300;
    /** 历史标题聚合上限：防止历史表巨大时全量进内存。 */
    private static final int HISTORY_TITLE_LIMIT = 500;

    private final LinkDao linkDao;
    private final Random random = new Random();

    /** 推荐快照：已排好序的候选 id（offset 即下标）。 */
    private final List<Long> snapshot = new ArrayList<>();
    /** 已扫过的未读链接数量（下次扩池从这里继续往后扫）。 */
    private int scannedCount = 0;
    /** 是否已扫完全部未读链接。 */
    private boolean exhausted = false;

    ForYouSource(Context ctx) {
        this.linkDao = new LinkDao(DbConnection.get(ctx).writable());
    }

    @Override
    public String type() {
        return ReaderSourceSpec.TYPE_FOR_YOU;
    }

    @Override
    public List<Long> loadPage(int offset, int limit) {
        List<Long> out = new ArrayList<>();
        if (limit <= 0 || offset < 0) return out;
        try {
            ensureSnapshot(offset + limit);
        } catch (Exception e) {
            Log.e(TAG, "loadPage failed offset=" + offset + " limit=" + limit, e);
        }
        int from = Math.min(offset, snapshot.size());
        int to = Math.min(offset + limit, snapshot.size());
        for (int i = from; i < to; i++) {
            out.add(snapshot.get(i));
        }
        return out;
    }

    /**
     * 保证快照至少有 minSize 条；不够就向后扩池续接。
     *
     * <p>已排好的前缀不动 —— 扩池只追加新扫到的候选。</p>
     */
    private void ensureSnapshot(int minSize) {
        while (snapshot.size() < minSize && !exhausted) {
            appendScannedBatch();
        }
    }

    /** 扫一批未读链接 → 打分 → 加权随机排序 → 追加到快照末尾。 */
    private void appendScannedBatch() {
        List<Candidate> batch = scanUnreadBatch();
        if (batch.isEmpty()) {
            exhausted = true;
            return;
        }
        ForYouScorer scorer = buildScorer();
        scoreBatch(batch, scorer);
        List<Long> ranked = ForYouRanking.rank(idsOf(batch), scoresOf(batch), random);
        snapshot.addAll(ranked);
        Log.d(TAG, "快照扩池: 新增 " + ranked.size() + " 条, 快照共 " + snapshot.size()
                + " 条, 已扫 " + scannedCount);
    }

    /** 算兴趣权重：标签权重 + 标题关键词权重。 */
    private ForYouScorer buildScorer() {
        long since = System.currentTimeMillis() - WINDOW_MS;

        Map<String, Double> tagWeights = new HashMap<>();
        for (Map.Entry<String, Integer> e : linkDao.getForYouTagWeights(since).entrySet()) {
            tagWeights.put(e.getKey(), e.getValue().doubleValue());
        }

        Map<String, Double> keywordWeights = new HashMap<>();
        for (Map.Entry<String, Integer> e
                : linkDao.getForYouHistoryTitleCounts(since, HISTORY_TITLE_LIMIT).entrySet()) {
            int count = e.getValue();
            for (String kw : TitleKeywords.extract(e.getKey())) {
                Double old = keywordWeights.get(kw);
                keywordWeights.put(kw, (old == null ? 0 : old) + count);
            }
        }
        return new ForYouScorer(tagWeights, keywordWeights);
    }

    /** 扫一批未读链接（id + 标题）。 */
    private List<Candidate> scanUnreadBatch() {
        List<Candidate> candidates = new ArrayList<>();
        Cursor cursor = null;
        try {
            cursor = linkDao.getUnreadLinksPage(scannedCount, SCAN_BATCH);
            if (cursor == null) return candidates;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String title = cursor.isNull(1) ? null : cursor.getString(1);
                candidates.add(new Candidate(id, title));
            }
            scannedCount += candidates.size();
            if (candidates.size() < SCAN_BATCH) {
                exhausted = true;
            }
        } catch (Exception e) {
            Log.e(TAG, "scanUnreadBatch failed", e);
        } finally {
            if (cursor != null) cursor.close();
        }
        return candidates;
    }

    /** 批量取标签（避免 N+1）并给每个候选打分。 */
    private void scoreBatch(List<Candidate> batch, ForYouScorer scorer) {
        Set<Long> ids = new HashSet<>();
        for (Candidate c : batch) {
            ids.add(c.id);
        }
        Map<Long, List<String>> tagsByLink = linkDao.getTagsByLinkIds(ids);
        for (Candidate c : batch) {
            c.score = scorer.score(tagsByLink.get(c.id), c.title);
        }
    }

    private static List<Long> idsOf(List<Candidate> candidates) {
        List<Long> out = new ArrayList<>(candidates.size());
        for (Candidate c : candidates) {
            out.add(c.id);
        }
        return out;
    }

    private static double[] scoresOf(List<Candidate> candidates) {
        double[] out = new double[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            out[i] = candidates.get(i).score;
        }
        return out;
    }

    /** 候选：id + 标题 + 分数。 */
    private static final class Candidate {
        final long id;
        final String title;
        double score;

        Candidate(long id, String title) {
            this.id = id;
            this.title = title;
        }
    }
}
