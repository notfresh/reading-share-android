package person.notfresh.readingshare.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 删除版本后的编号重排单测。
 *
 * <p>回归背景：删除中间版本时，如果先改名再删文件，
 * 会误删掉刚改名的文件；且版本号必须保持连续，
 * 否则下次保存新版本会撞号。
 */
public class AnnotationVersionRenumberTest {

    private List<AnnotationVersion> chain(int count) {
        List<AnnotationVersion> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            // v0 是原图（无笔迹），其余各有 1 笔
            List<AnnotationStroke> strokes = new ArrayList<>();
            if (i > 0) {
                List<float[]> points = new ArrayList<>();
                points.add(new float[]{i * 10f, i * 10f});
                points.add(new float[]{i * 10f + 5f, i * 10f + 5f});
                strokes.add(new AnnotationStroke(
                        AnnotationStroke.Shape.FREE, 0xFFFF4444, 1f, points));
            }
            list.add(new AnnotationVersion(i, 1000L + i, strokes));
        }
        return list;
    }

    @Test
    public void 删除中间版本后编号连续() {
        List<AnnotationVersion> result = AnnotationVersionRenumber.afterDelete(chain(4), 2);
        assertEquals(3, result.size());
        assertEquals(0, result.get(0).getVersionNumber());
        assertEquals(1, result.get(1).getVersionNumber());
        assertEquals(2, result.get(2).getVersionNumber());
    }

    @Test
    public void 删除中间版本后笔迹跟着版本走() {
        List<AnnotationVersion> before = chain(4);
        List<AnnotationVersion> result = AnnotationVersionRenumber.afterDelete(before, 2);
        // 原 v1 → 新 v1，笔迹不变
        assertEquals(before.get(1).getStrokes().size(),
                result.get(1).getStrokes().size());
        // 原 v3 → 新 v2，笔迹不变
        assertEquals(before.get(3).getStrokes().size(),
                result.get(2).getStrokes().size());
        assertEquals(1000L + 3, result.get(2).getCreatedAt());
    }

    @Test
    public void 删除原图版本不可能_但逻辑上仍按位置处理() {
        // 原图永远在 index 0 且不可删；这里只验证纯函数的边界行为
        List<AnnotationVersion> result = AnnotationVersionRenumber.afterDelete(chain(3), 0);
        assertEquals(2, result.size());
        assertEquals(0, result.get(0).getVersionNumber());
    }

    @Test
    public void 删除最后一个版本() {
        List<AnnotationVersion> result = AnnotationVersionRenumber.afterDelete(chain(3), 2);
        assertEquals(2, result.size());
        assertEquals(0, result.get(0).getVersionNumber());
        assertEquals(1, result.get(1).getVersionNumber());
    }

    @Test
    public void 文件重命名映射正确() {
        // 删掉 index 1（原 v1）：原 v0→v0, 原 v1→删除, 原 v2→v1, 原 v3→v2
        int[] mapping = AnnotationVersionRenumber.mappingAfterDelete(chain(4), 1);
        assertEquals(4, mapping.length);
        assertEquals(0, mapping[0]);
        assertEquals(-1, mapping[1]);
        assertEquals(1, mapping[2]);
        assertEquals(2, mapping[3]);
    }

    @Test
    public void 映射与重排结果一致() {
        for (int remove = 0; remove < 4; remove++) {
            List<AnnotationVersion> before = chain(4);
            int[] mapping = AnnotationVersionRenumber.mappingAfterDelete(before, remove);
            List<AnnotationVersion> after = AnnotationVersionRenumber.afterDelete(before, remove);
            // after 里的每个版本，都能追溯到一个旧版本
            int newIdx = 0;
            for (int oldIdx = 0; oldIdx < before.size(); oldIdx++) {
                if (oldIdx == remove) {
                    continue;
                }
                assertEquals("oldIdx=" + oldIdx + " remove=" + remove,
                        before.get(oldIdx).getCreatedAt(),
                        after.get(newIdx).getCreatedAt());
                assertEquals(mapping[oldIdx], after.get(newIdx).getVersionNumber());
                newIdx++;
            }
        }
    }

    @Test
    public void 原图版本始终保留且无笔迹() {
        List<AnnotationVersion> result = AnnotationVersionRenumber.afterDelete(chain(3), 1);
        assertTrue(result.get(0).isOriginal());
        // 原图的笔迹列表为空（不是 null）
        assertTrue(result.get(0).getStrokes().isEmpty());
    }
}
