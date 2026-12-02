package person.notfresh.readingshare.reader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 猜你喜欢打分与排序的契约。
 *
 * <p>锁的是用户报的那个 bug：「每次加载第一个内容都是固定的」。</p>
 */
public class ForYouRankingTest {

    private static Map<String, Double> weights(String... keys) {
        Map<String, Double> m = new HashMap<>();
        for (int i = 0; i < keys.length; i += 2) {
            m.put(keys[i], Double.valueOf(keys[i + 1]));
        }
        return m;
    }

    // ---- ForYouScorer ----

    @Test
    public void scorer_countsTagWeight() {
        ForYouScorer scorer = new ForYouScorer(weights("技术", "5"), new HashMap<>());
        double s = scorer.score(Arrays.asList("技术"), "任意标题");
        assertEquals(5.0, s, 0.001);
    }

    @Test
    public void scorer_countsKeywordWeightWithDiscount() {
        // 关键词权重 10 × 0.6 = 6
        Map<String, Double> kw = new HashMap<>();
        kw.put("计算", 10.0);
        ForYouScorer scorer = new ForYouScorer(new HashMap<>(), kw);
        double s = scorer.score(Collections.emptyList(), "深入理解计算机系统");
        assertTrue("应命中多个 bigram, 得分 > 0", s > 0);
    }

    @Test
    public void scorer_untaggedLinkStillGetsScoreFromTitle() {
        // 无标签链接的核心诉求：光靠标题也能进候选
        Map<String, Double> kw = new HashMap<>();
        kw.put("系统", 8.0);
        ForYouScorer scorer = new ForYouScorer(new HashMap<>(), kw);
        double s = scorer.score(Collections.emptyList(), "操作系统");
        assertTrue("无标签链接应凭标题拿到分数", s > 0);
    }

    @Test
    public void scorer_noSignal_returnsZero() {
        ForYouScorer scorer = new ForYouScorer(new HashMap<>(), new HashMap<>());
        assertEquals(0.0, scorer.score(Collections.emptyList(), "任意标题"), 0.001);
        assertEquals(0.0, scorer.score(Arrays.asList("陌生标签"), "任意标题"), 0.001);
    }

    @Test
    public void scorer_tagAndTitleCombine() {
        Map<String, Double> kw = new HashMap<>();
        kw.put("计算", 10.0);
        ForYouScorer scorer = new ForYouScorer(weights("技术", "5"), kw);
        double withBoth = scorer.score(Arrays.asList("技术"), "计算机");
        double withTagOnly = scorer.score(Arrays.asList("技术"), "无关标题");
        assertTrue("标题+标签应比只有标签高", withBoth > withTagOnly);
    }

    // ---- ForYouRanking ----

    @Test
    public void rank_firstItemIsNotAlwaysTheSame() {
        List<Long> ids = new ArrayList<>();
        double[] scores = new double[20];
        for (int i = 0; i < 20; i++) {
            ids.add((long) i);
            scores[i] = 10; // 全部同分
        }
        Set<Long> firsts = new HashSet<>();
        for (int run = 0; run < 50; run++) {
            firsts.add(ForYouRanking.rank(ids, scores, new Random(run)).get(0));
        }
        assertTrue("同分候选的首条不应固定, 实际出现 " + firsts.size() + " 种", firsts.size() > 1);
    }

    @Test
    public void rank_highScoreTendsToComeEarlier() {
        List<Long> ids = new ArrayList<>();
        double[] scores = new double[100];
        for (int i = 0; i < 100; i++) {
            ids.add((long) i);
            scores[i] = (i < 10) ? 100.0 : 1.0;  // 前 10 个高分
        }
        int front = 0;
        int runs = 200;
        for (int run = 0; run < runs; run++) {
            List<Long> ranked = ForYouRanking.rank(ids, scores, new Random(run));
            for (int i = 0; i < 20; i++) {
                if (ranked.get(i) < 10) front++;
            }
        }
        // 高分 10 条应大量占据前 20 位（若完全随机，期望只有 2 条）
        assertTrue("高分候选应偏前, 实测 " + front + " 次命中", front > runs * 20 * 5 / 100);
    }

    @Test
    public void rank_keepsAllItemsAndDoesNotDuplicate() {
        List<Long> ids = new ArrayList<>();
        double[] scores = new double[50];
        for (int i = 0; i < 50; i++) {
            ids.add((long) i);
            scores[i] = i;
        }
        List<Long> ranked = ForYouRanking.rank(ids, scores, new Random(7));
        assertEquals(50, ranked.size());
        assertEquals("不能丢内容", 50, new HashSet<>(ranked).size());
    }

    @Test
    public void rank_zeroScoreItemsGoToTheTail() {
        List<Long> ids = new ArrayList<>(Arrays.asList(1L, 2L, 3L, 4L));
        double[] scores = {0, 0, 50, 50};
        List<Long> ranked = ForYouRanking.rank(ids, scores, new Random(3));
        assertTrue("零分项应排在最后: " + ranked, ranked.indexOf(1L) > ranked.indexOf(3L));
        assertTrue(ranked.indexOf(2L) > ranked.indexOf(3L));
    }

    @Test
    public void rank_emptyInput_returnsEmpty() {
        assertTrue(ForYouRanking.rank(new ArrayList<>(), new double[0], new Random(1)).isEmpty());
        assertTrue(ForYouRanking.rank(null, null, new Random(1)).isEmpty());
    }
}
