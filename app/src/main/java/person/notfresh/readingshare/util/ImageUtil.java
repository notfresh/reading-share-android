package person.notfresh.readingshare.util;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.InputStream;

/**
 * 图片处理工具类
 * 提供图片选择、转换、缩放等通用功能
 */
public class ImageUtil {

    /**
     * 创建相册选择 Intent（单选）
     * @return 相册选择 Intent
     */
    public static Intent createGalleryPickerIntent() {
        return new Intent(Intent.ACTION_PICK,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
    }

    /**
     * 创建相册选择 Intent（多选）
     * @return 支持多选的相册选择 Intent
     */
    public static Intent createGalleryPickerIntentMultiple() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return intent;
    }

    /**
     * 从 URI 转换为 Bitmap
     * 支持 content:// 和 file:// 协议
     * @param context 上下文
     * @param uri 图片 URI
     * @return Bitmap 对象，如果转换失败返回 null
     */
    public static Bitmap uriToBitmap(Context context, Uri uri) {
        if (context == null || uri == null) {
            Log.w("ImageUtil", "Context or URI is null");
            return null;
        }

        try {
            InputStream inputStream = context.getContentResolver().openInputStream(uri);
            if (inputStream == null) {
                Log.w("ImageUtil", "Failed to open input stream for URI: " + uri);
                return null;
            }

            Bitmap bitmap = BitmapFactory.decodeStream(inputStream);
            inputStream.close();

            if (bitmap != null) {
                Log.d("ImageUtil", "Successfully converted URI to Bitmap, size: " +
                      bitmap.getWidth() + "x" + bitmap.getHeight());
            } else {
                Log.w("ImageUtil", "Failed to decode bitmap from URI: " + uri);
            }

            return bitmap;
        } catch (Exception e) {
            Log.e("ImageUtil", "Error converting URI to Bitmap: " + e.getMessage(), e);
            return null;
        }
    }

    /**
     * 缩放图片，保持宽高比
     * @param image 原始图片
     * @param maxSize 最大尺寸（宽度或高度）
     * @return 缩放后的图片
     */
    public static Bitmap resizeBitmap(Bitmap image, int maxSize) {
        if (image == null) {
            Log.w("ImageUtil", "Image is null");
            return null;
        }

        int width = image.getWidth();
        int height = image.getHeight();

        // 如果图片已经小于等于最大尺寸，直接返回
        if (width <= maxSize && height <= maxSize) {
            return image;
        }

        float bitmapRatio = (float) width / (float) height;
        int newWidth, newHeight;

        if (bitmapRatio > 1) {
            // 宽度大于高度
            newWidth = maxSize;
            newHeight = (int) (newWidth / bitmapRatio);
        } else {
            // 高度大于等于宽度
            newHeight = maxSize;
            newWidth = (int) (newHeight * bitmapRatio);
        }

        Log.d("ImageUtil", "Resizing bitmap from " + width + "x" + height +
              " to " + newWidth + "x" + newHeight);

        return Bitmap.createScaledBitmap(image, newWidth, newHeight, true);
    }

    /**
     * 计算缩放成正方形前的目标尺寸。
     *
     * 独立成纯函数是为了能直接跑单测 —— 尺寸计算是这个方法最容易出错的地方
     * （浮点截断会算出 255 这种短边，裁剪时越界抛异常），
     * 而 Bitmap 相关操作在 JVM 单测里跑不了。
     *
     * 规则：短边恰好等于 size；长边按比例向上取整，保证 >= size（裁剪才不越界）。
     *
     * @param width 原图宽
     * @param height 原图高
     * @param size 目标正方形边长
     * @return {scaledWidth, scaledHeight}
     */
    public static int[] computeSquareScaledSize(int width, int height, int size) {
        int minSide = Math.min(width, height);
        int maxSide = Math.max(width, height);
        boolean landscape = width > height;

        // 短边固定为 size（整数运算保证精确，不会出现 255）
        int scaledMin = size;
        // 长边按比例向上取整，保证不小于 size
        long scaledMaxLong = ((long) maxSide * size + minSide - 1) / minSide;
        int scaledMax = (int) Math.min(scaledMaxLong, Integer.MAX_VALUE);

        return landscape
                ? new int[]{scaledMax, scaledMin}
                : new int[]{scaledMin, scaledMax};
    }

    /**
     * 将图片缩放为正方形（用于快捷方式图标）
     * 采用居中裁剪的方式，保留图片中心部分
     *
     * 尺寸计算全部用整数运算，不用浮点缩放后截断：
     * 浮点路径会把短边算成 255 这种值（比目标少 1px），裁剪时
     * "y + height(256) > bitmap.height(255)" 直接抛
     * IllegalArgumentException: y + height must be <= bitmap.height()。
     * 凡是短边缩放后不等于目标值的图都会触发，几乎必崩。
     *
     * @param image 原始图片
     * @param size 目标尺寸（正方形边长）
     * @return 缩放后的正方形图片
     */
    public static Bitmap resizeToSquare(Bitmap image, int size) {
        if (image == null) {
            Log.w("ImageUtil", "Image is null");
            return null;
        }
        if (size <= 0) {
            Log.w("ImageUtil", "Invalid target size: " + size);
            return null;
        }

        int width = image.getWidth();
        int height = image.getHeight();

        // 如果已经是目标尺寸的正方形，直接返回
        if (width == size && height == size) {
            return image;
        }

        int[] scaled = computeSquareScaledSize(width, height, size);
        int scaledWidth = scaled[0];
        int scaledHeight = scaled[1];

        // 先缩放图片
        Bitmap scaledBitmap = Bitmap.createScaledBitmap(image, scaledWidth, scaledHeight, true);

        // 如果缩放后不是正方形，进行居中裁剪
        if (scaledWidth != scaledHeight) {
            int x = (scaledWidth - size) / 2;
            int y = (scaledHeight - size) / 2;

            // 确保裁剪区域有效
            x = Math.max(0, x);
            y = Math.max(0, y);

            // 双保险：裁剪区域必须落在缩放图范围内，否则 createBitmap 会抛
            // "y + height must be <= bitmap.height()"
            if (x + size > scaledWidth || y + size > scaledHeight) {
                x = Math.max(0, scaledWidth - size);
                y = Math.max(0, scaledHeight - size);
            }

            Bitmap squareBitmap = Bitmap.createBitmap(scaledBitmap, x, y, size, size);

            // 释放缩放后的图片（如果不是原图）
            if (scaledBitmap != image) {
                scaledBitmap.recycle();
            }

            Log.d("ImageUtil", "Resized to square: " + size + "x" + size
                    + " (scaled " + scaledWidth + "x" + scaledHeight + ")");
            return squareBitmap;
        }

        Log.d("ImageUtil", "Resized to square: " + size + "x" + size);
        return scaledBitmap;
    }

    /**
     * 将图片缩放为正方形（用于快捷方式图标）
     * 如果图片已经是正方形，直接缩放；否则先缩放再居中裁剪
     * @param image 原始图片
     * @param size 目标尺寸（正方形边长）
     * @return 缩放后的正方形图片
     */
    public static Bitmap resizeToSquareForShortcut(Bitmap image) {
        return resizeToSquare(image, 256); // 快捷方式图标标准尺寸
    }

    /**
     * 按目标尺寸采样解码图片，避免大图直接 decode 造成 OOM。
     *
     * 两趟解码：第一趟只读边界算 inSampleSize，第二趟按采样率解码。
     *
     * @param path 图片文件路径
     * @param reqWidth 期望宽度（像素），<=0 表示不限
     * @param reqHeight 期望高度（像素），<=0 表示不限
     * @return 解码后的 Bitmap；失败返回 null
     */
    public static Bitmap decodeSampledBitmap(String path, int reqWidth, int reqHeight) {
        if (path == null) {
            return null;
        }
        File file = new File(path);
        if (!file.exists()) {
            Log.w("ImageUtil", "图片文件不存在: " + path);
            return null;
        }

        try {
            // 第一趟：只读尺寸
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Log.w("ImageUtil", "无法解析图片尺寸: " + path);
                return null;
            }

            // 第二趟：按采样率解码
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = calculateInSampleSize(
                    bounds.outWidth, bounds.outHeight, reqWidth, reqHeight);
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;

            Bitmap bitmap = BitmapFactory.decodeFile(path, options);
            if (bitmap != null) {
                Log.d("ImageUtil", "采样解码成功 " + path
                        + " " + bitmap.getWidth() + "x" + bitmap.getHeight()
                        + " sampleSize=" + options.inSampleSize);
            }
            return bitmap;
        } catch (Exception e) {
            Log.e("ImageUtil", "解码图片失败: " + path, e);
            return null;
        }
    }

    /**
     * 计算 inSampleSize：使解码后的尺寸不小于请求尺寸的量级
     */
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
}
