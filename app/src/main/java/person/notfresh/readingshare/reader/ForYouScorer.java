package person.notfresh.readingshare.reader;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import person.notfresh.readingshare.util.TitleKeywords;

/**
 * 猜你喜欢打分器（纯 Java，可单测）。
 *
 * <p><b>公式</b>：{@code score = Σ w(tag) + Σ w(keyword)}
 * <ul>
 *   <li>{@code w(tag)} —— 近 30 天阅读历史里，该标签被读过的次数；</li>
 *   <li>{@code w(keyword)} —— 近 30 天阅读历史里，该标题关键词被读过的次数。</li>
 * </ul>
 *
 * <p><b>为什么加标题关键词</b>：库里大量链接没有标签，
 * 而旧实现（只按标签 join）把无标签链接整个排除在推荐之外 ——
 * 加上标题关键词后，无标签链接也能凭"你常读这类标题"进候选池。</p>
 *
 * <p><b>为什么关键词取自 history 而不是 links</b>：
 * {@code links_history} 自带 title 列（{@code LinkDbHelper.java:108}），
 * 关键词权重可直接从历史标题聚合，不用 join 任何表。</p>
 *
 * <p>权重为 0 的标签/关键词不贡献分数，也不进命中集合。</p>
 */
final class ForYouScorer {

    /** 标签权重与关键词权重的相对倍数：标签是显式分类，更可信。 */
    private static final double TAG_WEIGHT_FACTOR = 1.0;
    /** 关键词权重倍数：标题是弱信号，压低以免淹没标签。 */
    private static final double KEYWORD_WEIGHT_FACTOR = 0.6;

    private final Map<String, Double> tagWeights;
    private final Map<String, Double> keywordWeights;

    ForYouScorer(Map<String, Double> tagWeights, Map<String, Double> keywordWeights) {
        this.tagWeights = tagWeights == null ? new HashMap<>() : tagWeights;
        this.keywordWeights = keywordWeights == null ? new HashMap<>() : keywordWeights;
    }

    /**
     * 给一条候选打分。
     *
     * @param tags 该链接的标签（可为空）
     * @param title 该链接的标题（可为 null）
     * @return 分数；无任何命中时返回 0
     */
    double score(Iterable<String> tags, String title) {
        double total = 0;
        if (tags != null) {
            for (String tag : tags) {
                Double w = tagWeights.get(tag);
                if (w != null && w > 0) {
                    total += w * TAG_WEIGHT_FACTOR;
                }
            }
        }
        if (title != null && !title.trim().isEmpty()) {
            for (String kw : TitleKeywords.extract(title)) {
                Double w = keywordWeights.get(kw);
                if (w != null && w > 0) {
                    total += w * KEYWORD_WEIGHT_FACTOR;
                }
            }
        }
        return total;
    }

    /**
     * 这条候选命中了哪些标签/关键词（用于日志与可解释性，不参与分数）。
     */
    Set<String> hits(Iterable<String> tags, String title) {
        Set<String> out = new HashSet<>();
        if (tags != null) {
            for (String tag : tags) {
                if (tagWeights.containsKey(tag)) {
                    out.add("tag:" + tag);
                }
            }
        }
        if (title != null && !title.trim().isEmpty()) {
            for (String kw : TitleKeywords.extract(title)) {
                if (keywordWeights.containsKey(kw)) {
                    out.add("kw:" + kw);
                }
            }
        }
        return out;
    }

    /** 标签权重快照（只读）。 */
    Map<String, Double> tagWeights() {
        return tagWeights;
    }

    /** 关键词权重快照（只读）。 */
    Map<String, Double> keywordWeights() {
        return keywordWeights;
    }
}
