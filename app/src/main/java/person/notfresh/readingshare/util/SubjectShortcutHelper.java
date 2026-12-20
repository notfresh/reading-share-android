package person.notfresh.readingshare.util;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.widget.Toast;

/**
 * 主题「添加到桌面」的**图标选择弹窗** —— 单一来源。
 *
 * <p><b>为什么抽出来</b>:同一个交互原本散在三处
 * ({@code SubjectAdapter} 长按菜单 / {@code SubjectListDialog} /
 * 主题页右上角菜单),每处抄一遍弹窗 + 相册回传就是三份近复制代码。
 * 抽到这里后,新增入口只要调 {@link #show(Context, Callback)}。</p>
 *
 * <p><b>交互</b>(与主题列表里已有的「添加到桌面」完全一致):
 * 两个选项 —— 「从相册选择」/「使用默认图标」。</p>
 */
public final class SubjectShortcutHelper {

    /**
     * 图标选择的结果回调。
     *
     * <p>两个分支各自一个方法 —— 调用方一眼能看出
     * 「默认图标」和「用户选了图」分别怎么处理。</p>
     */
    public interface Callback {
        /** 用户选了「使用默认图标」。 */
        void onUseDefaultIcon();

        /** 用户选了「从相册选择」—— 宿主去拉起相册。 */
        void onPickFromGallery();
    }

    private SubjectShortcutHelper() {
    }

    /**
     * 弹出图标选择对话框。
     *
     * @param context  上下文
     * @param callback 结果回调;为 null 时只允许默认图标
     */
    public static void show(Context context, Callback callback) {
        if (context == null) {
            return;
        }
        String[] options = {"从相册选择", "使用默认图标"};
        new AlertDialog.Builder(context)
                .setTitle("选择快捷方式图标")
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            if (callback != null) {
                                callback.onPickFromGallery();
                            } else {
                                Toast.makeText(context, "无法打开相册", Toast.LENGTH_SHORT).show();
                            }
                            break;
                        case 1:
                            if (callback != null) {
                                callback.onUseDefaultIcon();
                            }
                            break;
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 读相册选中的图片并缩放成正方形 —— 供宿主的 onActivityResult 回调。
     *
     * @param context 上下文
     * @param uri     相册返回的 Uri
     * @return 正方形 Bitmap;读取失败返回 null
     */
    public static Bitmap loadSquareIcon(Context context, android.net.Uri uri) {
        if (context == null || uri == null) {
            return null;
        }
        Bitmap bitmap = ImageUtil.uriToBitmap(context, uri);
        if (bitmap == null) {
            return null;
        }
        Bitmap square = ImageUtil.resizeToSquareForShortcut(bitmap);
        if (square != bitmap) {
            bitmap.recycle();
        }
        return square;
    }
}
