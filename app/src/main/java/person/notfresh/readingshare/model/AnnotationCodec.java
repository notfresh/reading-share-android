package person.notfresh.readingshare.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 标注版本链的序列化 / 反序列化。
 *
 * 用自写的紧凑文本格式，不用 org.json：
 * - org.json 在 JVM 单测里是 stub，会抛 "not mocked"，没法单测
 * - 版本链数据量小（每个图几个版本，每版几十条笔迹），文本格式足够
 *
 * 格式（每行一条记录，\n 分隔）：
 * <pre>
 * V <版本号> <创建时间戳>
 * S <形状> <颜色> <线宽> <点1x> <点1y> [<点2x> <点2y> ...]
 * </pre>
 *
 * 解析时忽略无法识别的行（向前兼容，文件损坏不至于整个读不出来）。
 */
public final class AnnotationCodec {

    private static final String TAG_VERSION = "V";
    private static final String TAG_STROKE = "S";

    private AnnotationCodec() {
    }

    /**
     * 序列化版本链
     *
     * @param versions 版本列表，index 0 = 原图版本
     * @return 文本内容
     */
    public static String encode(List<AnnotationVersion> versions) {
        StringBuilder sb = new StringBuilder();
        for (AnnotationVersion version : versions) {
            sb.append(TAG_VERSION).append(' ')
                    .append(version.getVersionNumber()).append(' ')
                    .append(version.getCreatedAt()).append('\n');
            for (AnnotationStroke stroke : version.getStrokes()) {
                sb.append(TAG_STROKE).append(' ')
                        .append(stroke.getShape().name()).append(' ')
                        .append(stroke.getColor()).append(' ')
                        .append(formatFloat(stroke.getStrokeWidth()));
                for (float[] point : stroke.getPoints()) {
                    sb.append(' ').append(formatFloat(point[0]))
                      .append(' ').append(formatFloat(point[1]));
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * 反序列化版本链
     *
     * @param content 文本内容，可为 null / 空
     * @return 版本列表；解析不出任何版本时返回空列表
     */
    public static List<AnnotationVersion> decode(String content) {
        List<AnnotationVersion> versions = new ArrayList<>();
        if (content == null || content.trim().isEmpty()) {
            return versions;
        }

        AnnotationVersion.Builder current = null;
        for (String rawLine : content.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\s+");
            try {
                if (TAG_VERSION.equals(parts[0]) && parts.length >= 3) {
                    if (current != null) {
                        versions.add(current.build());
                    }
                    current = new AnnotationVersion.Builder(
                            Integer.parseInt(parts[1]), Long.parseLong(parts[2]));
                } else if (TAG_STROKE.equals(parts[0]) && parts.length >= 5) {
                    if (current == null) {
                        continue;
                    }
                    AnnotationStroke.Shape shape =
                            AnnotationStroke.Shape.valueOf(parts[1]);
                    int color = Integer.parseInt(parts[2]);
                    float width = Float.parseFloat(parts[3]);
                    List<float[]> points = new ArrayList<>();
                    for (int i = 4; i + 1 < parts.length; i += 2) {
                        points.add(new float[]{
                                Float.parseFloat(parts[i]),
                                Float.parseFloat(parts[i + 1])});
                    }
                    current.addStroke(new AnnotationStroke(shape, color, width, points));
                }
                // 其它行：忽略（向前兼容）
            } catch (Exception e) {
                // 单行解析失败不影响其它行
                continue;
            }
        }
        if (current != null) {
            versions.add(current.build());
        }
        return versions;
    }

    /**
     * 浮点格式化：最多 2 位小数，去掉尾随 0，减小文件体积
     */
    private static String formatFloat(float value) {
        if (value == (long) value) {
            return String.valueOf((long) value);
        }
        String s = String.format(java.util.Locale.US, "%.2f", value);
        // 去掉尾随 0 和小数点
        s = s.replaceAll("0+$", "");
        if (s.endsWith(".")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }
}
