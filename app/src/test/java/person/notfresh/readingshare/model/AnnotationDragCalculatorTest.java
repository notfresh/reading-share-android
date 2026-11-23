package person.notfresh.readingshare.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 拖动笔迹的位置计算测试。
 *
 * 锁的是一条硬规则：**拖动过程中笔迹的位置必须等于
 * 「拖动起点位置 + 当前累计位移」，不能一次比一次偏得更远。**
 *
 * 曾经的 bug：用当前笔迹做增量平移，第 N 次 MOVE 的实际位移
 * 变成 N 倍累计量 —— 一碰就"飞"出屏幕，用户看到的是"标记瞬间消失"。
 */
public class AnnotationDragCalculatorTest {

    private static AnnotationStroke strokeAt(float x, float y) {
        List<float[]> points = new ArrayList<>();
        points.add(new float[]{x, y});
        points.add(new float[]{x + 10f, y});
        return new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f, points);
    }

    @Test
    public void firstMove_movesByOffset() {
        AnnotationStroke origin = strokeAt(100f, 100f);
        AnnotationStroke moved = AnnotationDragCalculator.dragged(origin, 5f, 7f);
        assertEquals(105f, moved.getPoints().get(0)[0], 0.001f);
        assertEquals(107f, moved.getPoints().get(0)[1], 0.001f);
    }

    @Test
    public void repeatedMoves_doNotAccumulate() {
        // 模拟一次拖动的 3 个 MOVE 事件，位移分别是 5、10、15
        // 每次都必须从**原始笔迹**算 → 实际位移就是 5、10、15
        AnnotationStroke origin = strokeAt(100f, 100f);

        AnnotationStroke afterFirst = AnnotationDragCalculator.dragged(origin, 5f, 0f);
        assertEquals(105f, afterFirst.getPoints().get(0)[0], 0.001f);

        // 第二次：调用方传的仍是「相对拖动起点的累计位移」10
        AnnotationStroke afterSecond = AnnotationDragCalculator.dragged(origin, 10f, 0f);
        assertEquals(110f, afterSecond.getPoints().get(0)[0], 0.001f);

        // 第三次：15
        AnnotationStroke afterThird = AnnotationDragCalculator.dragged(origin, 15f, 0f);
        assertEquals(115f, afterThird.getPoints().get(0)[0], 0.001f);
    }

    @Test
    public void incrementalBug_wouldGiveWrongResult() {
        // 反证：拿**当前笔迹**做增量平移会得到 15（错误，应是 10）
        AnnotationStroke origin = strokeAt(100f, 100f);
        AnnotationStroke wrong = AnnotationStrokeTransform.translate(
                AnnotationStrokeTransform.translate(origin, 5f, 0f), 5f, 0f);
        assertEquals(110f, wrong.getPoints().get(0)[0], 0.001f);

        // 正确做法：始终从原始笔迹算
        AnnotationStroke right = AnnotationDragCalculator.dragged(origin, 5f, 0f);
        assertEquals(105f, right.getPoints().get(0)[0], 0.001f);
    }

    @Test
    public void dragBackToOrigin_returnsOriginalPosition() {
        AnnotationStroke origin = strokeAt(100f, 100f);
        AnnotationStroke moved = AnnotationDragCalculator.dragged(origin, -30f, -20f);
        assertEquals(70f, moved.getPoints().get(0)[0], 0.001f);
        assertEquals(80f, moved.getPoints().get(0)[1], 0.001f);
    }

    @Test
    public void nullOrigin_returnsNull() {
        assertNull(AnnotationDragCalculator.dragged(null, 5f, 5f));
    }

    @Test
    public void draggedStroke_staysEqualToDirectConstruction() {
        // 移动后的笔迹必须和"直接构造的同坐标笔迹"equals ——
        // 否则「未保存」检测会误报
        AnnotationStroke origin = strokeAt(100f, 100f);
        AnnotationStroke moved = AnnotationDragCalculator.dragged(origin, 5f, 7f);
        AnnotationStroke direct = strokeAt(105f, 107f);
        assertEquals(direct, moved);
    }
}
