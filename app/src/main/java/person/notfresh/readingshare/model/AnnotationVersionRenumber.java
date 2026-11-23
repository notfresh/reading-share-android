package person.notfresh.readingshare.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 删除版本后的**编号重排**。
 *
 * 为什么要重排：新版本的版本号是按「当前版本链长度」递增的
 * （见 AnnotationStore.saveVersion），所以版本号必须保持连续，
 * 否则删掉中间某个版本后，版本号会出现空洞，
 * 下次保存就会撞号（覆盖已有版本）。
 *
 * 纯逻辑，不碰文件 —— 单独拆出来是为了能直接单测。
 */
public final class AnnotationVersionRenumber {

    private AnnotationVersionRenumber() {
    }

    /**
     * 删掉某个版本后，重排剩下的版本号。
     *
     * @param versions  删除前的完整版本链（index 0 必须是原图版本）
     * @param removedIndex 要删除的**下标**
     * @return 重排后的版本链：版本号变成 0,1,2,... 连续递增，
     *         笔迹和时间戳原样保留
     */
    public static List<AnnotationVersion> afterDelete(List<AnnotationVersion> versions,
                                                     int removedIndex) {
        List<AnnotationVersion> result = new ArrayList<>();
        if (versions == null) {
            return result;
        }
        int newNumber = 0;
        for (int i = 0; i < versions.size(); i++) {
            if (i == removedIndex) {
                continue;
            }
            AnnotationVersion old = versions.get(i);
            result.add(new AnnotationVersion(
                    newNumber, old.getCreatedAt(), old.getStrokes()));
            newNumber++;
        }
        return result;
    }

    /**
     * 算出重排后，旧版本号各自变成的新版本号。
     *
     * 用于同步重命名文件。
     *
     * @param versions    删除前的完整版本链
     * @param removedIndex 要删除的下标
     * @return 数组 oldNumber -&gt; newNumber；该版本被删时值为 -1
     */
    public static int[] mappingAfterDelete(List<AnnotationVersion> versions,
                                           int removedIndex) {
        if (versions == null) {
            return new int[0];
        }
        int[] mapping = new int[versions.size()];
        int newNumber = 0;
        for (int i = 0; i < versions.size(); i++) {
            if (i == removedIndex) {
                mapping[i] = -1;
                continue;
            }
            mapping[i] = newNumber;
            newNumber++;
        }
        return mapping;
    }
}
