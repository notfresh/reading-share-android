package person.notfresh.readingshare.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 「移动笔迹」功能的两个纯函数测试：命中检测 + 几何变换。
 *
 * 命中检测最容易出隐蔽 bug（点在椭圆边上没命中、点在线段中间没命中、
 * 后画的没被优先命中），几何变换最容易出漂移 —— 都必须锁住。
 */
public class AnnotationMoveTest {

    private static AnnotationStroke freeStroke(float... xy) {
        List<float[]> points = new ArrayList<>();
        for (int i = 0; i + 1 < xy.length; i += 2) {
            points.add(new float[]{xy[i], xy[i + 1]});
        }
        return new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f, points);
    }

    private static AnnotationStroke ellipse(float x1, float y1, float x2, float y2) {
        List<float[]> points = new ArrayList<>();
        points.add(new float[]{x1, y1});
        points.add(new float[]{x2, y2});
        return new AnnotationStroke(AnnotationStroke.Shape.ELLIPSE, 0xFFFF0000, 6f, points);
    }

    // ---------------- 命中检测 ----------------

    @Test
    public void emptyList_noHit() {
        assertEquals(-1, AnnotationHitTest.hitTest(
                Collections.<AnnotationStroke>emptyList(), 10f, 10f, 5f));
    }

    @Test
    public void nullList_noHit() {
        assertEquals(-1, AnnotationHitTest.hitTest(null, 10f, 10f, 5f));
    }

    @Test
    public void freeStroke_hitsOnTheLine() {
        List<AnnotationStroke> strokes = Collections.singletonList(freeStroke(0f, 0f, 100f, 0f));
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 0f, 2f));
    }

    @Test
    public void freeStroke_hitsNearTheLineWithinTolerance() {
        List<AnnotationStroke> strokes = Collections.singletonList(freeStroke(0f, 0f, 100f, 0f));
        // 距离 3，容差 5 → 命中
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 3f, 5f));
        // 距离 3，容差 2 → 不命中
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 50f, 3f, 2f));
    }

    @Test
    public void freeStroke_noHitFarAway() {
        List<AnnotationStroke> strokes = Collections.singletonList(freeStroke(0f, 0f, 100f, 0f));
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 50f, 50f, 5f));
    }

    @Test
    public void freeStroke_hitsOnSegmentMiddle_notJustEndpoints() {
        // 折线两个点，(50,0) 是线段中点 —— 必须命中，不能只判端点
        List<AnnotationStroke> strokes = Collections.singletonList(freeStroke(0f, 0f, 100f, 0f));
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 0.5f, 2f));
    }

    @Test
    public void freeStroke_multiSegment_hitsOnSecondSegment() {
        List<AnnotationStroke> strokes = Collections.singletonList(
                freeStroke(0f, 0f, 50f, 0f, 50f, 50f));
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 25f, 2f));
    }

    @Test
    public void freeStroke_singlePoint_hitsWithinTolerance() {
        List<float[]> points = new ArrayList<>();
        points.add(new float[]{10f, 10f});
        AnnotationStroke dot = new AnnotationStroke(
                AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f, points);
        assertEquals(0, AnnotationHitTest.hitTest(
                Collections.singletonList(dot), 11f, 11f, 3f));
    }

    @Test
    public void ellipse_hitsInside() {
        // 椭圆 (0,0)-(100,100)，中心 (50,50)
        List<AnnotationStroke> strokes = Collections.singletonList(ellipse(0f, 0f, 100f, 100f));
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 50f, 2f));
    }

    @Test
    public void ellipse_hitsNearEdge() {
        List<AnnotationStroke> strokes = Collections.singletonList(ellipse(0f, 0f, 100f, 100f));
        // 左边界 x=0 处
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 0f, 50f, 5f));
        // 稍微超出边界一点，容差够 → 命中
        assertEquals(0, AnnotationHitTest.hitTest(strokes, -3f, 50f, 5f));
        // 超得太多 → 不命中
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, -20f, 50f, 5f));
    }

    @Test
    public void ellipse_noHitOutside() {
        List<AnnotationStroke> strokes = Collections.singletonList(ellipse(0f, 0f, 100f, 100f));
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 150f, 50f, 5f));
    }

    @Test
    public void ellipse_noHitAtCornerOutsideOval() {
        // 包围盒是 (0,0)-(100,100)，但椭圆不填满四个角
        // (95,5) 在包围盒里，但在椭圆外
        List<AnnotationStroke> strokes = Collections.singletonList(ellipse(0f, 0f, 100f, 100f));
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 95f, 5f, 2f));
    }

    @Test
    public void laterStrokeTakesPriority() {
        // 两笔重叠，后画的在上面 → 应该命中后画的那笔
        List<AnnotationStroke> strokes = Arrays.asList(
                freeStroke(0f, 0f, 100f, 0f),
                freeStroke(0f, 0f, 100f, 0f));
        assertEquals(1, AnnotationHitTest.hitTest(strokes, 50f, 0f, 2f));
    }

    @Test
    public void invalidStrokeIsSkipped() {
        // 退化椭圆（两个点重合）无效 → 不该被命中，也不该挡住后面的
        List<AnnotationStroke> strokes = Arrays.asList(
                ellipse(10f, 10f, 10f, 10f),
                freeStroke(0f, 0f, 100f, 0f));
        assertEquals(1, AnnotationHitTest.hitTest(strokes, 50f, 0f, 2f));
    }

    // ---------------- 平移 ----------------

    @Test
    public void translate_movesAllPoints() {
        AnnotationStroke moved = AnnotationStrokeTransform.translate(
                freeStroke(0f, 0f, 10f, 20f), 5f, -3f);
        assertEquals(5f, moved.getPoints().get(0)[0], 0.001f);
        assertEquals(-3f, moved.getPoints().get(0)[1], 0.001f);
        assertEquals(15f, moved.getPoints().get(1)[0], 0.001f);
        assertEquals(17f, moved.getPoints().get(1)[1], 0.001f);
    }

    @Test
    public void translate_keepsShapeColorWidth() {
        AnnotationStroke original = new AnnotationStroke(
                AnnotationStroke.Shape.FREE, 0xFF00FF00, 12f,
                Collections.singletonList(new float[]{0f, 0f}));
        AnnotationStroke moved = AnnotationStrokeTransform.translate(original, 1f, 1f);
        assertEquals(original.getShape(), moved.getShape());
        assertEquals(original.getColor(), moved.getColor());
        assertEquals(original.getStrokeWidth(), moved.getStrokeWidth(), 0.001f);
    }

    @Test
    public void translate_zeroDelta_returnsSameInstance() {
        AnnotationStroke original = freeStroke(0f, 0f, 10f, 10f);
        assertTrue(original == AnnotationStrokeTransform.translate(original, 0f, 0f));
    }

    @Test
    public void translate_null_returnsNull() {
        assertEquals(null, AnnotationStrokeTransform.translate(null, 1f, 1f));
    }

    @Test
    public void translate_doesNotMutateOriginal() {
        AnnotationStroke original = freeStroke(0f, 0f, 10f, 20f);
        AnnotationStrokeTransform.translate(original, 100f, 100f);
        // 原笔迹的坐标不能被平移改掉
        assertEquals(0f, original.getPoints().get(0)[0], 0.001f);
        assertEquals(0f, original.getPoints().get(0)[1], 0.001f);
        assertEquals(10f, original.getPoints().get(1)[0], 0.001f);
        assertEquals(20f, original.getPoints().get(1)[1], 0.001f);
    }

    // ---------------- 椭圆端点 ----------------

    @Test
    public void withEndpoints_changesBoundingBox() {
        AnnotationStroke resized = AnnotationStrokeTransform.withEndpoints(
                ellipse(0f, 0f, 100f, 100f),
                new float[]{0f, 0f}, new float[]{200f, 50f});
        assertEquals(200f, resized.getPoints().get(1)[0], 0.001f);
        assertEquals(50f, resized.getPoints().get(1)[1], 0.001f);
    }

    @Test
    public void withEndpoints_keepsColorAndWidth() {
        AnnotationStroke original = ellipse(0f, 0f, 100f, 100f);
        AnnotationStroke resized = AnnotationStrokeTransform.withEndpoints(
                original, new float[]{0f, 0f}, new float[]{200f, 50f});
        assertEquals(original.getColor(), resized.getColor());
        assertEquals(original.getStrokeWidth(), resized.getStrokeWidth(), 0.001f);
    }

    @Test
    public void withEndpoints_onFreeStroke_isNoop() {
        AnnotationStroke original = freeStroke(0f, 0f, 10f, 10f);
        assertTrue(original == AnnotationStrokeTransform.withEndpoints(
                original, new float[]{0f, 0f}, new float[]{99f, 99f}));
    }

    @Test
    public void withEndpoints_nullPoint_isNoop() {
        AnnotationStroke original = ellipse(0f, 0f, 100f, 100f);
        assertTrue(original == AnnotationStrokeTransform.withEndpoints(
                original, null, new float[]{99f, 99f}));
    }

    // ---------------- 包围盒 ----------------

    @Test
    public void bounds_ofEllipse() {
        float[] b = AnnotationStrokeTransform.bounds(ellipse(10f, 20f, 110f, 80f));
        assertEquals(10f, b[0], 0.001f);
        assertEquals(20f, b[1], 0.001f);
        assertEquals(110f, b[2], 0.001f);
        assertEquals(80f, b[3], 0.001f);
    }

    @Test
    public void bounds_ofReversedEndpoints_isNormalized() {
        // 对角点给反了 → 包围盒仍要是从小到大
        float[] b = AnnotationStrokeTransform.bounds(ellipse(110f, 80f, 10f, 20f));
        assertEquals(10f, b[0], 0.001f);
        assertEquals(20f, b[1], 0.001f);
        assertEquals(110f, b[2], 0.001f);
        assertEquals(80f, b[3], 0.001f);
    }

    @Test
    public void bounds_ofFreeStroke() {
        float[] b = AnnotationStrokeTransform.bounds(freeStroke(5f, 15f, 25f, 35f));
        assertEquals(5f, b[0], 0.001f);
        assertEquals(15f, b[1], 0.001f);
        assertEquals(25f, b[2], 0.001f);
        assertEquals(35f, b[3], 0.001f);
    }

    @Test
    public void bounds_ofNull_isNull() {
        assertEquals(null, AnnotationStrokeTransform.bounds(null));
    }

    // ---------------- 组合场景 ----------------

    @Test
    public void moveThenHitTest_landsOnNewPosition() {
        // 移动之后，命中检测要落在新位置，不是老位置
        AnnotationStroke moved = AnnotationStrokeTransform.translate(
                freeStroke(0f, 0f, 100f, 0f), 0f, 200f);
        List<AnnotationStroke> strokes = Collections.singletonList(moved);
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 50f, 200f, 2f));
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 50f, 0f, 2f));
    }

    @Test
    public void resizedEllipse_hitTestReflectsNewSize() {
        AnnotationStroke resized = AnnotationStrokeTransform.withEndpoints(
                ellipse(0f, 0f, 100f, 100f),
                new float[]{0f, 0f}, new float[]{20f, 20f});
        List<AnnotationStroke> strokes = Collections.singletonList(resized);
        // 缩小后 (50,50) 在外面了
        assertEquals(-1, AnnotationHitTest.hitTest(strokes, 50f, 50f, 2f));
        // (10,10) 还在里面
        assertEquals(0, AnnotationHitTest.hitTest(strokes, 10f, 10f, 2f));
    }

    @Test
    public void translatedStroke_staysEqualToExpectedValue() {
        // 移动后的笔迹和"直接构造的同坐标笔迹"必须 equals ——
        // 否则「未保存」检测会误报
        AnnotationStroke moved = AnnotationStrokeTransform.translate(
                freeStroke(1f, 2f, 3f, 4f), 10f, 20f);
        AnnotationStroke direct = freeStroke(11f, 22f, 13f, 24f);
        assertTrue(moved.equals(direct));
        assertFalse(moved.equals(freeStroke(1f, 2f, 3f, 4f)));
    }
}
