package person.notfresh.readingshare.ui.document.annotation;

import android.content.Context;

import androidx.appcompat.app.AlertDialog;

/**
 * 通用确认弹窗。
 *
 * 单独成类而不是写在 Activity 里：
 * 弹窗只管「问用户确不确认」，具体做什么由调用方决定（单一职责）。
 */
public final class AnnotationConfirmDialog {

    /** 确认后的回调 */
    public interface OnConfirmListener {
        void onConfirm();
    }

    private AnnotationConfirmDialog() {
    }

    /**
     * 弹出一个「是 / 否」确认框（消息带格式化参数）。
     *
     * @param context       上下文
     * @param title         标题（string res id）
     * @param message       正文（string res id，会用 args 格式化）
     * @param args          正文里的格式化参数
     * @param confirmText   确认按钮文字（string res id）
     * @param cancelText    取消按钮文字（string res id）
     * @param onConfirm     点了确认后的回调
     */
    public static void show(Context context,
                            int title,
                            int message,
                            Object[] args,
                            int confirmText,
                            int cancelText,
                            OnConfirmListener onConfirm) {
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMessage(context.getString(message, args))
                .setCancelable(true)
                .setPositiveButton(confirmText, (dialog, which) -> {
                    if (onConfirm != null) {
                        onConfirm.onConfirm();
                    }
                })
                .setNegativeButton(cancelText, null)
                .show();
    }
}
