package person.notfresh.readingshare.model;

import java.util.List;

/**
 * 笔迹命中检测：判断手指点在了哪一笔上。
 *
 * 纯函数（不依赖 Android）—— 命中规则最容易出隐蔽 bug
 * （点到椭圆边上没命中、点在线段中间没命中），必须能单测。
 *
 * 坐标一律在**原图像素坐标系**里比较；调用方负责把手指位置
 * 换算到原图坐标，并把屏幕上的"手指粗细"换算成原图单位。
 */
public final class AnnotationHitTest {

    private AnnotationHitTest() {
    }

    /**
     * 找出手下压着的笔迹。
     *
     * @param strokes   全部笔迹
     * @param x         触点 x（原图像素）
     * @param y         触点 y（原图像素）
     * @param tolerance 容差（原图像素）。点到笔迹的距离小于它就算命中。
     * @return 命中的笔迹下标；没命中返回 -1
     */
    public static int hitTest(List<AnnotationStroke> strokes, float x, float y, float tolerance) {
        if (strokes == null || strokes.isEmpty()) {
            return -1;
        }
        float tol = Math.max(0f, tolerance);
        // 从后往前找 —— 后画的在上面，优先命中用户看得见的那一笔
        for (int i = strokes.size() - 1; i >= 0; i--) {
            AnnotationStroke stroke = strokes.get(i);
            if (stroke == null || !stroke.isValid()) {
                continue;
            }
            if (contains(stroke, x, y, tol)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 触点是否落在这一笔上。
     */
    public static boolean contains(AnnotationStroke stroke, float x, float y, float tolerance) {
        if (stroke == null) {
            return false;
        }
        if (stroke.getShape() == AnnotationStroke.Shape.ELLIPSE) {
            return ellipseContains(stroke, x, y, tolerance);
        }
        return freePathContains(stroke, x, y, tolerance);
    }

    /**
     * 椭圆命中：
     * - 在椭圆**内部** → 命中（圈住的东西整体可点）
     * 在轮廓附近（距离 < 容差）→ 命中
     */
    private static boolean ellipseContains(AnnotationStroke stroke, float x, float y, float tolerance) {
        List<float[]> points = stroke.getPoints();
        if (points.size() < 2) {
            return false;
        }
        float[] a = points.get(0);
        float[] b = points.get(1);
        float left = Math.min(a[0], b[0]);
        float right = Math.max(a[0], b[0]);
        float top = Math.min(a[1], b[1]);
        float bottom = Math.max(a[1], b[1]);
        float rx = (right - left) / 2f;
        float ry = (bottom - top) / 2f;
        if (rx <= 0f || ry <= 0f) {
            return false;
        }
        float cx = (left + right) / 2f;
        float cy = (top + bottom) / 2f;

        // 归一化到单位圆：<= 1 表示在椭圆内
        float nx = (x - cx) / rx;
        float ny = (y - cy) / ry;
        if (nx * nx + ny * ny <= 1f) {
            return true;
        }

        // 不在内部 → 看离轮廓近不近
        // 近似：把容差换算到归一化空间
        float normTol = tolerance / Math.min(rx, ry);
        float dist = (float) Math.sqrt(nx * nx + ny * ny);
        return dist - 1f <= normTol;
    }

    /**
     * 自由线命中：到任意线段的距离小于容差就算命中。
     */
    private static boolean freePathContains(AnnotationStroke stroke, float x, float y, float tolerance) {
        List<float[]> points = stroke.getPoints();
        if (points.isEmpty()) {
            return false;
        }
        if (points.size() == 1) {
            float[] p = points.get(0);
            return distance(x, y, p[0], p[1]) <= tolerance;
        }
        for (int i = 0; i < points.size() - 1; i++) {
            float[] p1 = points.get(i);
            float[] p2 = points.get(i + 1);
            if (distanceToSegment(x, y, p1[0], p1[1], p2[0], p2[1]) <= tolerance) {
                return true;
            }
        }
        return false;
    }

    private static float distance(float x1, float y1, float x2, float y2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /**
     * 点到线段的最短距离。
     */
    private static float distanceToSegment(float px, float py,
                                          float x1, float y1, float x2, float y2) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float lenSq = dx * dx + dy * dy;
        if (lenSq == 0f) {
            return distance(px, py, x1, y1);
        }
        // 投影参数 t，夹到 [0,1]
        float t = ((px - x1) * dx + (py - y1) * dy) / lenSq;
        t = Math.max(0f, Math.min(1f, t));
        float cx = x1 + t * dx;
        float cy = y1 + t * dy;
        return distance(px, py, cx, cy);
    }
}
