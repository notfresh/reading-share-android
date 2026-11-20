package person.notfresh.readingshare.ui.document;

import android.content.Context;
import android.content.Intent;

import person.notfresh.readingshare.model.DocumentItem;
import person.notfresh.readingshare.model.DocumentType;

/**
 * 文档打开方式的唯一决策点。
 *
 * "这个文档该用什么方式打开" 只有这一处说了算：
 * - 列表点击
 * - 桌面快捷方式
 * 两者都调这里，避免同一份决策散落两处、日后改一处漏一处。
 */
public final class DocumentLauncher {

    private DocumentLauncher() {
    }

    /**
     * 构造打开指定文档的 Intent。
     *
     * @param context 上下文
     * @param document 文档
     * @return 打开该文档的 Intent
     */
    public static Intent buildOpenIntent(Context context, DocumentItem document) {
        DocumentType type = DocumentType.resolve(document.getType(), document.getFilePath());
        Intent intent;
        switch (type) {
            case IMAGE:
                intent = new Intent(context, ImageViewerActivity.class);
                break;
            case PDF:
            default:
                intent = new Intent(context, DocumentViewerActivity.class);
                break;
        }
        intent.setAction(Intent.ACTION_VIEW);
        intent.putExtra("document_id", document.getId());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return intent;
    }

    /**
     * 打开文档
     */
    public static void open(Context context, DocumentItem document) {
        context.startActivity(buildOpenIntent(context, document));
    }
}
