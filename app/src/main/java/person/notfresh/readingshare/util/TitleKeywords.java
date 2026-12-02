package person.notfresh.readingshare.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 标题关键词抽取（单一来源）。
 *
 * <p>两处用同一套口径：
 * <ul>
 *   <li>{@link TagRecommender} —— 标签推荐时算标题与标签名的字面相似度；</li>
 *   <li>猜你喜欢 —— 无标签链接按「标题关键词」算兴趣权重。</li>
 * </ul>
 *
 * <p><b>口径</b>：中文按字符 bigram，英文/数字按单词。
 * 不用分词器（不引新依赖、不建词库），bigram 对短标题够用：
 * "深入理解计算机系统" → {"深入","深理","理解","理计","计算","算机","机系","系统"}。
 *
 * <p>纯 Java，不依赖 Android，可单测。</p>
 */
public final class TitleKeywords {

    /** 英文/数字词的最小长度：更短的多是噪声（"a"、"3"）。 */
    private static final int MIN_WORD_LEN = 2;
    /** 停用词：出现频率高但无区分度，参与打分只会稀释权重。 */
    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "the", "a", "an", "of", "to", "in", "on", "for", "and", "or", "is", "are",
            "with", "how", "why", "what", "we", "you", "it", "this", "that",
            "的", "了", "是", "在", "和", "与", "及", "或", "我", "你", "他"));

    private TitleKeywords() {
        // utility class
    }

    /**
     * 抽关键词集合（去重）。
     *
     * @param title 标题，可为 null
     * @return 关键词集合；标题为空时返回空集合
     */
    public static Set<String> extract(String title) {
        Set<String> out = new HashSet<>();
        if (title == null) return out;
        String text = title.trim();
        if (text.isEmpty()) return out;

        for (String word : splitWords(text)) {
            if (word.length() >= MIN_WORD_LEN && !STOP_WORDS.contains(word)) {
                out.add(word);
            }
        }
        for (String bigram : bigrams(text)) {
            if (!STOP_WORDS.contains(bigram)) {
                out.add(bigram);
            }
        }
        return out;
    }

    /**
     * 词列表：小写化的英文/数字词 + 中文字符。
     * 英文按非字母数字切分，中文按字符保留（bigram 在 {@link #bigrams} 里做）。
     */
    private static List<String> splitWords(String text) {
        List<String> words = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) && c < 128) {
                buf.append(c);
            } else {
                flush(buf, words);
            }
        }
        flush(buf, words);
        return words;
    }

    private static void flush(StringBuilder buf, List<String> words) {
        if (buf.length() == 0) return;
        words.add(buf.toString().toLowerCase(Locale.ROOT));
        buf.setLength(0);
    }

    /**
     * 字符 bigram：对中英混排的标题都能用。
     * 中文标题的 bigram 即"词"；英文标题的 bigram 噪声大，由 {@link #splitWords} 兜。
     */
    private static List<String> bigrams(String text) {
        List<String> chars = new ArrayList<>();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            chars.add(new String(Character.toChars(cp)));
            i += Character.charCount(cp);
        }
        List<String> out = new ArrayList<>();
        if (chars.size() <= 1) {
            if (chars.size() == 1) out.add(chars.get(0));
            return out;
        }
        for (int i = 0; i < chars.size() - 1; i++) {
            out.add(chars.get(i) + chars.get(i + 1));
        }
        return out;
    }
}
