package person.notfresh.readingshare.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 笔迹的几何变换：平移、改椭圆端点。
 *
 * 抽成纯函数（不依赖 Android）的原因：
 * 这两个动作是「移动」功能的核心，改坏了（平移算错坐标、
 * 椭圆缩放后包围盒翻转）只靠肉眼看画布很难发现，
 * 纯函数可以直接单测锁住。
 *
 * 注意 {@link AnnotationStroke} 是**不可变**的 —— 变换的结果是**新对象**，
 * 调用方要把它替换回列表里。
 */
public final class AnnotationStrokeTransform {

    private AnnotationStrokeTransform() {
    }

    /**
     * 整条笔迹平移。
     *
     * @param stroke 原笔迹
     * @param dx    x 方向偏移（原图像素）
     * @param dy    y 方向偏移（原图像素）
     * @return 平移后的新笔迹；入参非法时原样返回
     */
    public static AnnotationStroke translate(AnnotationStroke stroke, float dx, float dy) {
        if (stroke == null) {
            return null;
        }
        if (dx == 0f && dy == 0f) {
            return stroke;
        }
        List<float[]> moved = new ArrayList<>(stroke.getPoints().size());
        for (float[] p : stroke.getPoints()) {
            moved.add(new float[]{p[0] + dx, p[1] + dy});
        }
        return new AnnotationStroke(
                stroke.getShape(), stroke.getColor(), stroke.getStrokeWidth(), moved);
    }

    /**
     * 改椭圆的个对角点（= 改包围盒），椭圆跟着变大/变小/挪位置。
     *
     * 只对 ELLIPSE 有意义；其他形状原样返回。
     *
     * @param stroke 原笔迹
     * @param a      新的第一个对角点
     * @param b      新的第二个对角点
     * @return 新的椭圆笔迹
     */
    public static AnnotationStroke withEndpoints(AnnotationStroke stroke, float[] a, float[] b) {
        if (stroke == null || stroke.getShape() != AnnotationStroke.Shape.ELLIPSE) {
            return stroke;
        }
        if (a == null || b == null || a.length < 2 || b.length < 2) {
            return stroke;
        }
        List<float[]> points = new ArrayList<>(2);
        points.add(new float[]{a[0], a[1]});
        points.add(new float[]{b[0], b[1]});
        return new AnnotationStroke(
                stroke.getShape(), stroke.getColor(), stroke.getStrokeWidth(), points);
    }

    /**
     * 笔迹的包围盒（用于画选中框）。
     *
     * @param stroke 笔迹
     * @return {left, top, right, bottom}；无有效点时返回 null
     */
    public static float[] bounds(AnnotationStroke stroke) {
        if (stroke == null) {
            return null;
        }
        List<float[]> points = stroke.getPoints();
        if (points.isEmpty()) {
            return null;
        }
        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (float[] p : points) {
            if (p == null || p.length < 2) {
                continue;
            }
            left = Math.min(left, p[0]);
            top = Math.min(top, p[1]);
            right = Math.max(right, p[0]);
            bottom = Math.max(bottom, p[1]);
        }
        if (left > right) {
            return null;
        }
        return new float[]{left, top, right, bottom};
    }
}
