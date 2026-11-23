package person.notfresh.readingshare.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一个标注版本 —— 一张图 + 一组笔迹。
 *
 * 版本 0 = 原图（没有笔迹），用户每保存一次标注就产生一个新版本。
 * 纯 Java，不依赖 Android。
 */
public class AnnotationVersion {

    private final int versionNumber;
    private final long createdAt;
    private final List<AnnotationStroke> strokes;

    public AnnotationVersion(int versionNumber, long createdAt, List<AnnotationStroke> strokes) {
        this.versionNumber = versionNumber;
        this.createdAt = createdAt;
        this.strokes = strokes == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(strokes));
    }

    public int getVersionNumber() {
        return versionNumber;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public List<AnnotationStroke> getStrokes() {
        return strokes;
    }

    /**
     * 是否是原图版本（无笔迹）
     */
    public boolean isOriginal() {
        return strokes.isEmpty();
    }

    /**
     * 构造器 —— 供反序列化时逐条收集笔迹用
     */
    public static class Builder {
        private final int versionNumber;
        private final long createdAt;
        private final List<AnnotationStroke> strokes = new ArrayList<>();

        public Builder(int versionNumber, long createdAt) {
            this.versionNumber = versionNumber;
            this.createdAt = createdAt;
        }

        public void addStroke(AnnotationStroke stroke) {
            if (stroke != null) {
                strokes.add(stroke);
            }
        }

        public AnnotationVersion build() {
            return new AnnotationVersion(versionNumber, createdAt, strokes);
        }
    }
}
