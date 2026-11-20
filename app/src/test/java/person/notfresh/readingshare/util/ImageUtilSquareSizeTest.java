package person.notfresh.readingshare.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 快捷方式图标裁剪的尺寸计算单测。
 *
 * <p>回归背景：原实现用浮点缩放后 (int) 截断，短边会算成 255（比目标少 1px），
 * 裁剪时 {@code Bitmap.createBitmap(scaled, x, y, 256, 256)} 抛
 * {@code IllegalArgumentException: y + height must be <= bitmap.height()}。
 * 凡是短边缩放后不等于目标值的图都会触发，几乎必崩。</p>
 *
 * <p>核心不变量：缩放后短边必须恰好等于 size，长边必须 >= size，
 * 否则居中裁剪的 size×size 区域一定越界。</p>
 */
public class ImageUtilSquareSizeTest {

    private static final int SIZE = 256;

    /** 裁剪是否越界：x + size 必须 <= 缩放后宽，y + size 必须 <= 缩放后高 */
    private static void assertCropFits(int[] scaled, int size) {
        int w = scaled[0];
        int h = scaled[1];
        int x = Math.max(0, (w - size) / 2);
        int y = Math.max(0, (h - size) / 2);
        assertTrue("裁剪越界: x+size=" + (x + size) + " > width=" + w,
                x + size <= w);
        assertTrue("裁剪越界: y+size=" + (y + size) + " > height=" + h,
                y + size <= h);
    }

    // ---------- 真实常见尺寸：手机截图 / 相机原图 / 横图 ----------

    @Test
    public void common_phone_screenshot_scales_without_overflow() {
        int[] scaled = ImageUtil.computeSquareScaledSize(1080, 1920, SIZE);
        assertEquals(SIZE, scaled[0]);   // 短边（宽）
        assertTrue(scaled[1] >= SIZE);    // 长边（高）
        assertCropFits(scaled, SIZE);
    }

    @Test
    public void camera_original_scales_without_overflow() {
        int[] scaled = ImageUtil.computeSquareScaledSize(3000, 4000, SIZE);
        assertEquals(SIZE, scaled[0]);
        assertTrue(scaled[1] >= SIZE);
        assertCropFits(scaled, SIZE);
    }

    @Test
    public void landscape_image_keeps_width_as_long_side() {
        int[] scaled = ImageUtil.computeSquareScaledSize(1920, 1080, SIZE);
        assertTrue("长边应落在宽上", scaled[0] >= SIZE);
        assertEquals(SIZE, scaled[1]);   // 短边（高）
        assertCropFits(scaled, SIZE);
    }

    // ---------- 旧实现在这些尺寸上会算出 255 ----------

    @Test
    public void short_side_is_exactly_target_not_one_pixel_short() {
        // 1080 -> 256/1080 缩放后浮点截断得 255，这是原 bug 的触发点
        int[] scaled = ImageUtil.computeSquareScaledSize(1080, 1080, SIZE);
        assertEquals("短边必须恰好等于目标值，不能是 255", SIZE, scaled[0]);
        assertEquals(SIZE, scaled[1]);
    }

    // ---------- 穷举：短边 1..2000，任何尺寸都不能越界 ----------

    @Test
    public void no_short_side_produces_overflowing_crop() {
        for (int min = 1; min <= 2000; min++) {
            // 正方形
            int[] square = ImageUtil.computeSquareScaledSize(min, min, SIZE);
            assertEquals("短边=" + min + " 短边缩放值应为 " + SIZE, SIZE, square[0]);
            assertEquals("短边=" + min + " 短边缩放值应为 " + SIZE, SIZE, square[1]);
            assertCropFits(square, SIZE);

            // 竖图
            int[] portrait = ImageUtil.computeSquareScaledSize(min, min * 2, SIZE);
            assertEquals(SIZE, portrait[0]);
            assertTrue("长边 " + portrait[1] + " 必须 >= " + SIZE, portrait[1] >= SIZE);
            assertCropFits(portrait, SIZE);

            // 横图
            int[] landscape = ImageUtil.computeSquareScaledSize(min * 2, min, SIZE);
            assertTrue("长边 " + landscape[0] + " 必须 >= " + SIZE, landscape[0] >= SIZE);
            assertEquals(SIZE, landscape[1]);
            assertCropFits(landscape, SIZE);
        }
    }

    // ---------- 极端比例 ----------

    @Test
    public void extreme_aspect_ratio_still_fits() {
        int[] veryWide = ImageUtil.computeSquareScaledSize(10000, 10, SIZE);
        assertEquals(SIZE, veryWide[1]);
        assertTrue(veryWide[0] >= SIZE);
        assertCropFits(veryWide, SIZE);

        int[] veryTall = ImageUtil.computeSquareScaledSize(10, 10000, SIZE);
        assertEquals(SIZE, veryTall[0]);
        assertTrue(veryTall[1] >= SIZE);
        assertCropFits(veryTall, SIZE);
    }

    @Test
    public void small_image_is_upscaled_to_target() {
        // 比目标还小的图要放大到刚好够裁剪。
        // 100x50 是横图（宽>高）→ 长边落在宽上：100 -> 512，短边落在高上：50 -> 256
        int[] scaled = ImageUtil.computeSquareScaledSize(100, 50, SIZE);
        assertEquals("长边按 2:1 比例放大", 512, scaled[0]);
        assertEquals("短边应放大到目标值", SIZE, scaled[1]);
        assertCropFits(scaled, SIZE);
    }

    @Test
    public void small_portrait_image_is_upscaled_to_target() {
        // 竖图 50x100 → 短边在宽上：50 -> 256，长边在高上：100 -> 512
        int[] scaled = ImageUtil.computeSquareScaledSize(50, 100, SIZE);
        assertEquals("短边应放大到目标值", SIZE, scaled[0]);
        assertEquals("长边按 2:1 比例放大", 512, scaled[1]);
        assertCropFits(scaled, SIZE);
    }

    @Test
    public void aspect_ratio_is_preserved_within_rounding() {
        int[] scaled = ImageUtil.computeSquareScaledSize(1080, 1920, SIZE);
        double originalRatio = 1080 / 1920.0;
        double scaledRatio = scaled[0] / (double) scaled[1];
        assertEquals("宽高比必须保持", originalRatio, scaledRatio, 0.01);
    }
}
