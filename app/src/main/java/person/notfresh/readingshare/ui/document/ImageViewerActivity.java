package person.notfresh.readingshare.ui.document;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.DocumentDao;
import person.notfresh.readingshare.model.DocumentItem;
import person.notfresh.readingshare.util.ImageUtil;

/**
 * 图片查看器：全屏显示一张文档图片，支持双指缩放 / 拖动 / 双击放大。
 *
 * 入口统一由 {@link DocumentLauncher} 决定，外部不直接 new 本 Activity。
 *
 * 打开次数在这里自增（图片没有 PDF 阅读器那套进度/书签机制）。
 */
public class ImageViewerActivity extends AppCompatActivity {

    private static final String TAG = "ImageViewerActivity";
    private static final String EXTRA_DOCUMENT_ID = "document_id";

    private ZoomableImageView imageView;
    private Toolbar toolbar;
    private DocumentDao documentDao;
    private Bitmap loadedBitmap;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);

        toolbar = findViewById(R.id.toolbar);
        imageView = findViewById(R.id.image_view);

        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> finish());
        }

        long documentId = getIntent().getLongExtra(EXTRA_DOCUMENT_ID, -1);
        if (documentId == -1) {
            Toast.makeText(this, R.string.doc_error_invalid_id, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        documentDao = new DocumentDao(DbConnection.get(this).writable());
        documentDao.open();

        DocumentItem document = documentDao.getDocumentById(documentId);
        if (document == null) {
            Toast.makeText(this, R.string.doc_error_not_found, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        setTitle(document.getTitle());
        if (toolbar != null) {
            toolbar.setTitle(document.getTitle());
        }

        // 打开次数 +1
        document.incrementClickCount();
        documentDao.updateClickCount(document.getId(), document.getClickCount());

        loadImage(document);
    }

    /**
     * 采样解码并显示。解码目标尺寸取屏幕的 2 倍，保证放大后仍清晰。
     */
    private void loadImage(DocumentItem document) {
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int screenHeight = getResources().getDisplayMetrics().heightPixels;

        Bitmap bitmap = ImageUtil.decodeSampledBitmap(
                document.getFilePath(), screenWidth * 2, screenHeight * 2);

        if (bitmap == null) {
            Toast.makeText(this, R.string.doc_error_load_image, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        loadedBitmap = bitmap;
        imageView.setImageBitmap(bitmap);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (loadedBitmap != null && !loadedBitmap.isRecycled()) {
            loadedBitmap.recycle();
            loadedBitmap = null;
        }
        if (documentDao != null) {
            documentDao.close();
        }
        Log.d(TAG, "onDestroy");
    }
}
