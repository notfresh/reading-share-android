package person.notfresh.readingshare.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 采样解码的尺寸稳定性单测。
 *
 * <p>回归背景：标注功能的笔迹坐标存在「解码后 bitmap 的像素坐标系」里。
 * 版本文件是合成图（尺寸 = 解码后尺寸）的 JPEG，切版本时会再解码一次。
 * 如果两次解码得到的尺寸不一致，笔迹就会错位。</p>
 *
 * <p>不变式：只要解码目标固定，第二次解码必定 sampleSize=1 → 尺寸稳定。</p>
 */
public class ImageUtilSampleSizeTest {

    /** 复刻 ImageUtil.calculateInSampleSize 的逻辑（纯算术，可在 JVM 跑） */
    private static int calculateInSampleSize(int width, int height, int reqWidth, int reqHeight) {
        if (reqWidth <= 0 || reqHeight <= 0) {
            return 1;
        }
        int sampleSize = 1;
        int halfWidth = width / 2;
        int halfHeight = height / 2;
        while ((halfWidth / sampleSize) >= reqWidth && (halfHeight / sampleSize) >= reqHeight) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    private static int[] decodedSize(int w, int h, int reqW, int reqH) {
        int s = calculateInSampleSize(w, h, reqW, reqH);
        return new int[]{w / s, h / s};
    }

    private static final int REQ_W = 2160;
    private static final int REQ_H = 4800;

    @Test
    public void decoding_a_version_file_twice_keeps_the_same_size() {
        int[][] sources = {
                {3000, 4000},   // 大图
                {800, 600},      // 小图
                {2160, 4800},   // 恰好等于目标
                {5000, 3000},   // 超大图
                {1000, 1000},   // 方图
        };
        for (int[] src : sources) {
            int[] first = decodedSize(src[0], src[1], REQ_W, REQ_H);
            int[] second = decodedSize(first[0], first[1], REQ_W, REQ_H);
            assertEquals("原图 " + src[0] + "x" + src[1]
                            + " 两次解码尺寸必须一致（否则笔迹错位）",
                    first[0], second[0]);
            assertEquals(first[1], second[1]);
        }
    }

    @Test
    public void second_decode_never_samples_again() {
        int[] first = decodedSize(3000, 4000, REQ_W, REQ_H);
        assertEquals("版本文件再解码时 sampleSize 必须是 1",
                1, calculateInSampleSize(first[0], first[1], REQ_W, REQ_H));
    }

    @Test
    public void sample_size_is_power_of_two() {
        for (int w = 100; w <= 8000; w += 137) {
            int s = calculateInSampleSize(w, w, 100, 100);
            assertTrue("sampleSize 必须是 2 的幂: " + s,
                    s > 0 && (s & (s - 1)) == 0);
        }
    }

    @Test
    public void zero_request_means_no_sampling() {
        assertEquals(1, calculateInSampleSize(4000, 4000, 0, 0));
        assertEquals(1, calculateInSampleSize(4000, 4000, -1, 100));
    }

    @Test
    public void decoded_size_never_smaller_than_request_when_possible() {
        // 目标较小时应采样，采样后尺寸 >= 目标
        int[] decoded = decodedSize(4000, 4000, 500, 500);
        assertTrue("采样后应不小于目标宽度", decoded[0] >= 500);
        assertTrue("采样后应不小于目标高度", decoded[1] >= 500);
    }
}
