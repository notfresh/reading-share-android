package person.notfresh.readingshare.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一条笔迹。
 *
 * 坐标一律存在**原图像素坐标系**里（不是屏幕坐标），
 * 这样缩放/平移时笔迹自动跟着图片走，不需要重算。
 *
 * 纯 Java，不依赖 Android —— 便于单测。
 */
public class AnnotationStroke {

    /**
     * 椭圆填充的透明度（约 30%）。
     *
     * 放在这里是因为它属于「笔迹长什么样」的规则 ——
     * 画布渲染（AnnotationCanvasView）和合成导出（AnnotationExporter）
     * 必须用同一个值，否则屏幕上看到的和导出的不一样。
     */
    public static final int ELLIPSE_FILL_ALPHA = 0x4D;

    public enum Shape {
        /** 自由手绘：一串折线点 */
        FREE,
        /** 椭圆圈注：两个对角点决定的矩形里的内切椭圆 */
        ELLIPSE
    }

    private final Shape shape;
    private final int color;
    private final float strokeWidth;
    private final List<float[]> points;

    public AnnotationStroke(Shape shape, int color, float strokeWidth, List<float[]> points) {
        this.shape = shape;
        this.color = color;
        this.strokeWidth = strokeWidth;
        this.points = points == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(points));
    }

    public Shape getShape() {
        return shape;
    }

    public int getColor() {
        return color;
    }

    public float getStrokeWidth() {
        return strokeWidth;
    }

    /**
     * 笔迹点列表。每个元素是 {x, y}，单位 = 原图像素。
     * FREE 的点数 >= 1；ELLIPSE 的点数固定为 2（两个对角点）。
     */
    public List<float[]> getPoints() {
        return points;
    }

    /**
     * 笔迹是否有效（能画出东西来）
     */
    public boolean isValid() {
        if (shape == Shape.ELLIPSE) {
            if (points.size() < 2) {
                return false;
            }
            float[] a = points.get(0);
            float[] b = points.get(1);
            // 太小的框等于没画
            return Math.abs(b[0] - a[0]) > 1f && Math.abs(b[1] - a[1]) > 1f;
        }
        if (points.isEmpty()) {
            return false;
        }
        // 单点也算一笔（点一下）
        return true;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AnnotationStroke)) {
            return false;
        }
        AnnotationStroke other = (AnnotationStroke) o;
        if (color != other.color
                || Float.compare(strokeWidth, other.strokeWidth) != 0
                || shape != other.shape
                || points.size() != other.points.size()) {
            return false;
        }
        for (int i = 0; i < points.size(); i++) {
            float[] a = points.get(i);
            float[] b = other.points.get(i);
            if (Float.compare(a[0], b[0]) != 0 || Float.compare(a[1], b[1]) != 0) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        int result = shape.hashCode();
        result = 31 * result + color;
        result = 31 * result + Float.floatToIntBits(strokeWidth);
        result = 31 * result + points.size();
        for (float[] point : points) {
            result = 31 * result + Float.floatToIntBits(point[0]);
            result = 31 * result + Float.floatToIntBits(point[1]);
        }
        return result;
    }
}
