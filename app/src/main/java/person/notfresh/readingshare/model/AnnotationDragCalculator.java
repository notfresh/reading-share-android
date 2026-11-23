package person.notfresh.readingshare.model;

/**
 * 拖动笔迹时的位置计算。
 *
 * 抽成纯函数的原因：这个计算**曾经出过一个很难发现的 bug** ——
 * 每次 MOVE 用「当前笔迹 + 本次位移」做增量平移，
 * 第 2 次 MOVE 又把同样的位移加一遍，位移越叠越大，
 * 一碰笔迹就"飞"出屏幕（用户看到的现象是"标记瞬间消失"）。
 *
 * 正确做法：**永远从拖动开始时的原始笔迹算绝对位置**。
 * 把这条规则放进纯函数并单测锁住，才不会再犯。
 */
public final class AnnotationDragCalculator {

    private AnnotationDragCalculator() {
    }

    /**
     * 算出拖动后的笔迹。
     *
     * @param originStroke 拖动**开始时**的那一笔（不是当前笔迹）
     * @param dx           从拖动起点算起的 x 位移（原图像素）
     * @param dy           从拖动起点算起的 y 位移（原图像素）
     * @return 拖动后的笔迹
     */
    public static AnnotationStroke dragged(AnnotationStroke originStroke, float dx, float dy) {
        if (originStroke == null) {
            return null;
        }
        return AnnotationStrokeTransform.translate(originStroke, dx, dy);
    }
}
