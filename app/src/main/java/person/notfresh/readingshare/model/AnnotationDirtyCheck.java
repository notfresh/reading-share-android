package person.notfresh.readingshare.model;

import java.util.List;

/**
 * 判断「画布笔迹」和「当前已保存版本」是否不一致。
 *
 * 抽成纯函数（不依赖 Android）的理由：
 * 「未保存」提示和「退出标注时要不要确认」两处都要用这个判定，
 * 而这两处都在 Activity 里 —— 逻辑一旦写在 Activity 里就没法单测，
 * 改坏了（比如撤销后误报"已保存"）也不会有人发现。
 */
public final class AnnotationDirtyCheck {

    private AnnotationDirtyCheck() {
    }

    /**
     * 画布上的笔迹是否和已保存版本不一致（= 有未保存修改）。
     *
     * @param onCanvas   画布上当前的笔迹
     * @param savedStrokes 当前已保存版本的笔迹（null 表示"没有对应的已保存版本"）
     * @return true = 有未保存修改
     */
    public static boolean isDirty(List<AnnotationStroke> onCanvas, List<AnnotationStroke> savedStrokes) {
        if (onCanvas == null) {
            // 画布都没有 → 谈不上修改
            return false;
        }
        if (savedStrokes == null) {
            // 没有已保存版本，但画布上有东西 → 有修改
            return !onCanvas.isEmpty();
        }
        return !onCanvas.equals(savedStrokes);
    }
}
