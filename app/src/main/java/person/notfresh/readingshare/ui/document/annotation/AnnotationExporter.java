package person.notfresh.readingshare.ui.document.annotation;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

import person.notfresh.readingshare.model.AnnotationStroke;

/**
 * 标注的合成与导出。
 *
 * 两件事：
 * 1. 把笔迹画到原图 Bitmap 上 → 合成图（导出到相册的源）
 * 2. 写到系统相册 —— **只有用户明确点了"导出到相册"才走这一步**
 *
 * 笔迹坐标在原图像素坐标系，直接用 Canvas 的原始比例绘制即可（1:1）。
 *
 * 绘制规则要和 {@link AnnotationCanvasView} 保持一致 ——
 * 否则屏幕上看到的和导出的不一样。半透明填充的系数是同一个常量。
 */
public final class AnnotationExporter {

    private static final String TAG = "AnnotationExporter";

    /** 相册里的存放目录 */
    private static final String ALBUM_DIR = "Pictures/读享";

    private AnnotationExporter() {
    }

    /**
     * 把笔迹合成到原图上。
     *
     * @param base 原图
     * @param strokes 笔迹列表（坐标为原图像素）
     * @return 合成后的新 Bitmap；失败返回 null
     */
    public static Bitmap compose(Bitmap base, List<AnnotationStroke> strokes) {
        if (base == null) {
            return null;
        }
        if (strokes == null || strokes.isEmpty()) {
            return base;
        }

        try {
            Bitmap result = base.copy(base.getConfig() != null ? base.getConfig() : Bitmap.Config.ARGB_8888, true);
            if (result == null) {
                return null;
            }
            Canvas canvas = new Canvas(result);

            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            for (AnnotationStroke stroke : strokes) {
                paint.setColor(stroke.getColor());
                paint.setStrokeWidth(stroke.getStrokeWidth());
                drawStroke(canvas, stroke, paint);
            }

            return result;
        } catch (Exception e) {
            Log.e(TAG, "合成标注失败", e);
            return null;
        }
    }

    /**
     * 画一条笔迹（Canvas 原始比例 1:1）
     */
    private static void drawStroke(Canvas canvas, AnnotationStroke stroke, Paint paint) {
        List<float[]> points = stroke.getPoints();
        if (points.isEmpty()) {
            return;
        }

        if (stroke.getShape() == AnnotationStroke.Shape.ELLIPSE) {
            if (points.size() < 2) {
                return;
            }
            float[] a = points.get(0);
            float[] b = points.get(1);
            RectF rect = new RectF(
                    Math.min(a[0], b[0]), Math.min(a[1], b[1]),
                    Math.max(a[0], b[0]), Math.max(a[1], b[1]));

            // 半透明填充（被圈住的内容要看得见）
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor((stroke.getColor() & 0x00FFFFFF)
                    | (AnnotationStroke.ELLIPSE_FILL_ALPHA << 24));
            canvas.drawOval(rect, fill);

            // 描边（圈的范围要清楚）
            canvas.drawOval(rect, paint);
            return;
        }

        Path path = new Path();
        path.moveTo(points.get(0)[0], points.get(0)[1]);
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i)[0], points.get(i)[1]);
        }
        canvas.drawPath(path, paint);
    }

    /**
     * 导出到系统相册。
     *
     * 只在用户明确要求时调用 —— 标注结果默认只在应用私有目录，系统相册看不见。
     *
     * @param context 上下文
     * @param bitmap 要导出的图
     * @param fileName 文件名（含扩展名）
     * @return 导出成功返回 Uri，失败返回 null
     */
    public static Uri exportToGallery(Context context, Bitmap bitmap, String fileName) {
        if (bitmap == null) {
            return null;
        }
        try {
            ContentResolver resolver = context.getContentResolver();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Android 10+：MediaStore API，不需要写权限
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, ALBUM_DIR);

                Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    Log.e(TAG, "创建相册条目失败");
                    return null;
                }
                OutputStream os = resolver.openOutputStream(uri);
                if (os == null) {
                    return null;
                }
                try {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, os)) {
                        Log.e(TAG, "写入相册失败");
                        return null;
                    }
                } finally {
                    os.close();
                }
                Log.d(TAG, "已导出到相册: " + uri);
                return uri;
            }

            // Android 9 及以下：写公共 Pictures 目录，需要写权限
            File dir = new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "读享");
            if (!dir.exists() && !dir.mkdirs()) {
                Log.e(TAG, "创建相册目录失败");
                return null;
            }
            File target = new File(dir, fileName);
            OutputStream os = new java.io.FileOutputStream(target);
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, os)) {
                    return null;
                }
            } finally {
                os.close();
            }
            // 通知媒体库刷新
            Uri uri = Uri.fromFile(target);
            try {
                android.media.MediaScannerConnection.scanFile(
                        context, new String[]{target.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
            } catch (Exception ignored) {
            }
            Log.d(TAG, "已导出到相册: " + target.getAbsolutePath());
            return uri;
        } catch (Exception e) {
            Log.e(TAG, "导出到相册失败", e);
            return null;
        }
    }

    /**
     * 生成导出文件名：原文件名 + "_标注" + 时间戳 + ".jpg"
     */
    public static String buildExportFileName(String originalTitle) {
        String base = (originalTitle == null || originalTitle.trim().isEmpty())
                ? "图片" : originalTitle.trim();
        // 去掉可能已有的扩展名
        int dot = base.lastIndexOf('.');
        if (dot > 0) {
            base = base.substring(0, dot);
        }
        return base + "_标注_" + System.currentTimeMillis() + ".jpg";
    }
}
