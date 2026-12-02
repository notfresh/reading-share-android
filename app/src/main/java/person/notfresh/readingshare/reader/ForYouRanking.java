package person.notfresh.readingshare.reader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * 猜你喜欢排序器：把候选按分数排成一个**加权随机**的顺序（纯 Java，可单测）。
 *
 * <p><b>为什么不用纯分数降序</b>：旧实现按 score 降序 + 同分内洗牌，
 * 最高分那一档通常只有 1 条 → <b>每次加载的第一条都是它</b>（用户报的 bug）。</p>
 *
 * <p><b>为什么不用全随机</b>：全随机会让推荐跟"猜你喜欢"没关系。</p>
 *
 * <p><b>本实现</b>：加权随机排列（Efraimidis–Spirakis 蓄水池抽样）。
 * 给每条候选算一个随机键 {@code key = -ln(u) / weight}，按 key 升序排列：
 * <ul>
 *   <li>分数高的候选，key 期望更小 → 整体仍偏前（保留"高分优先"）；</li>
 *   <li>但具体谁排第几是随机的 → <b>第一条不再是固定的</b>。</li>
 * </ul>
 * 同一批候选每次排出的顺序不同，正是"猜你喜欢"该有的多样性与不可预测。</p>
 *
 * <p><b>零分候选</b>（没命中任何标签/关键词）：给一个极小的权重，
 * 自然沉到列表尾部；不丢弃 —— 全库无信号时用户仍能有内容可读，
 * 那时退化为"随机未读"，是诚实的降级而不是假装有推荐。</p>
 */
final class ForYouRanking {

    /** 零分候选的兜底权重：足够小 → key 很大 → 排到最后。 */
    static final double MIN_WEIGHT = 0.01;

    private ForYouRanking() {
        // utility class
    }

    /**
     * 加权随机排列。
     *
     * @param ids    候选 id（与 scores 一一对应）
     * @param scores 每个候选的分数
     * @param rnd    随机源（注入以便可测）
     * @return 排好序的 id 列表（入参不变）
     */
    static List<Long> rank(List<Long> ids, double[] scores, Random rnd) {
        if (ids == null || ids.isEmpty()) {
            return new ArrayList<>();
        }
        Random random = rnd == null ? new Random() : rnd;
        int n = ids.size();
        double[] scoresSafe = scores == null ? new double[0] : scores;

        List<Keyed> keyed = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double score = i < scoresSafe.length ? scoresSafe[i] : 0;
            double weight = Math.max(score, MIN_WEIGHT);
            // u ∈ (0,1]，取不到 0，避免 ln(0) = -Infinity
            double u = 1.0 - random.nextDouble();
            if (u <= 0) u = Double.MIN_VALUE;
            double key = -Math.log(u) / weight;
            keyed.add(new Keyed(ids.get(i), key, i));
        }
        // key 升序；key 相同（几乎不可能）时按原下标保持稳定
        Collections.sort(keyed, new Comparator<Keyed>() {
            @Override
            public int compare(Keyed a, Keyed b) {
                int c = Double.compare(a.key, b.key);
                return c != 0 ? c : Integer.compare(a.order, b.order);
            }
        });

        List<Long> out = new ArrayList<>(n);
        for (Keyed k : keyed) {
            out.add(k.id);
        }
        return out;
    }

    private static final class Keyed {
        final Long id;
        final double key;
        final int order;

        Keyed(Long id, double key, int order) {
            this.id = id;
            this.key = key;
            this.order = order;
        }
    }
}
