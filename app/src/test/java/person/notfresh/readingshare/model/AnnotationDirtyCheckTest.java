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
 * 「未保存」判定逻辑的测试。
 *
 * 这个判定同时驱动两处 UI：
 * 1. 画布旁的「未保存」角标
 * 2. 退出标注模式时的确认框
 * 判错任一处都会让用户以为"撤销没生效"或"白画了"，所以必须锁住。
 */
public class AnnotationDirtyCheckTest {

    private static AnnotationStroke freeStroke(float x, float y) {
        List<float[]> points = new ArrayList<>();
        points.add(new float[]{x, y});
        points.add(new float[]{x + 10f, y + 10f});
        return new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f, points);
    }

    private static AnnotationStroke ellipseStroke(float x1, float y1, float x2, float y2) {
        List<float[]> points = new ArrayList<>();
        points.add(new float[]{x1, y1});
        points.add(new float[]{x2, y2});
        return new AnnotationStroke(AnnotationStroke.Shape.ELLIPSE, 0xFF00FF00, 6f, points);
    }

    @Test
    public void bothEmpty_isNotDirty() {
        assertFalse(AnnotationDirtyCheck.isDirty(
                Collections.<AnnotationStroke>emptyList(),
                Collections.<AnnotationStroke>emptyList()));
    }

    @Test
    public void identicalStrokes_isNotDirty() {
        List<AnnotationStroke> a = Arrays.asList(freeStroke(10, 10), ellipseStroke(0, 0, 50, 50));
        List<AnnotationStroke> b = Arrays.asList(freeStroke(10, 10), ellipseStroke(0, 0, 50, 50));
        assertFalse(AnnotationDirtyCheck.isDirty(a, b));
    }

    @Test
    public void extraStrokeOnCanvas_isDirty() {
        List<AnnotationStroke> saved = Collections.singletonList(freeStroke(10, 10));
        List<AnnotationStroke> canvas = Arrays.asList(freeStroke(10, 10), freeStroke(20, 20));
        assertTrue(AnnotationDirtyCheck.isDirty(canvas, saved));
    }

    @Test
    public void undoMadeCanvasShorter_isDirty() {
        List<AnnotationStroke> saved = Arrays.asList(freeStroke(10, 10), freeStroke(20, 20));
        List<AnnotationStroke> canvas = Collections.singletonList(freeStroke(10, 10));
        assertTrue(AnnotationDirtyCheck.isDirty(canvas, saved));
    }

    @Test
    public void sameCountButDifferentContent_isDirty() {
        List<AnnotationStroke> saved = Collections.singletonList(freeStroke(10, 10));
        List<AnnotationStroke> canvas = Collections.singletonList(freeStroke(11, 11));
        assertTrue(AnnotationDirtyCheck.isDirty(canvas, saved));
    }

    @Test
    public void differentOrder_isDirty() {
        List<AnnotationStroke> saved = Arrays.asList(freeStroke(10, 10), freeStroke(20, 20));
        List<AnnotationStroke> canvas = Arrays.asList(freeStroke(20, 20), freeStroke(10, 10));
        assertTrue(AnnotationDirtyCheck.isDirty(canvas, saved));
    }

    @Test
    public void nullSaved_withEmptyCanvas_isNotDirty() {
        // 原图版本：没有已保存笔迹，画布也是空的 → 不算修改
        assertFalse(AnnotationDirtyCheck.isDirty(Collections.<AnnotationStroke>emptyList(), null));
    }

    @Test
    public void nullSaved_withStrokesOnCanvas_isDirty() {
        // 在原图上画了一笔，还没保存 → 算修改
        assertTrue(AnnotationDirtyCheck.isDirty(
                Collections.singletonList(freeStroke(10, 10)), null));
    }

    @Test
    public void nullCanvas_isNotDirty() {
        assertFalse(AnnotationDirtyCheck.isDirty(null, Collections.<AnnotationStroke>emptyList()));
    }

    @Test
    public void ellipseAndFreeAreNotEqual() {
        assertFalse(freeStroke(10, 10).equals(ellipseStroke(10, 10, 30, 30)));
    }

    @Test
    public void strokeEqualityRespectsWidthAndColor() {
        List<float[]> points = Collections.singletonList(new float[]{1f, 2f});
        AnnotationStroke a = new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f, points);
        AnnotationStroke b = new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 8f, points);
        assertFalse(a.equals(b));
        assertEquals(a, a);
        assertEquals(a.hashCode(), a.hashCode());
    }
}
