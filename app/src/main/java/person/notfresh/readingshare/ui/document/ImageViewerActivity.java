package person.notfresh.readingshare.ui.document;

import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.DocumentDao;
import person.notfresh.readingshare.model.AnnotationDirtyCheck;
import person.notfresh.readingshare.model.AnnotationStroke;
import person.notfresh.readingshare.model.AnnotationVersion;
import person.notfresh.readingshare.model.DocumentItem;
import person.notfresh.readingshare.ui.document.annotation.AnnotationCanvasView;
import person.notfresh.readingshare.ui.document.annotation.AnnotationConfirmDialog;
import person.notfresh.readingshare.ui.document.annotation.AnnotationExporter;
import person.notfresh.readingshare.ui.document.annotation.AnnotationStore;
import person.notfresh.readingshare.ui.document.annotation.AnnotationVersionAdapter;
import person.notfresh.readingshare.util.ImageUtil;

/**
 * 图片查看器：全屏显示一张文档图片，支持双指缩放 / 拖动 / 双击放大。
 *
 * 另外支持**圈注**：进入标注模式后可以自由手绘或画椭圆，
 * 每次保存产生一个历史版本，版本之间可来回切换。
 *
 * 标注结果存在应用私有目录，**系统相册看不见**；
 * 只有用户明确点「导出到相册」才会写进相册。
 *
 * 入口统一由 {@link DocumentLauncher} 决定，外部不直接 new 本 Activity。
 */
public class ImageViewerActivity extends AppCompatActivity {

    private static final String TAG = "ImageViewerActivity";
    private static final String EXTRA_DOCUMENT_ID = "document_id";

    private static final int COLOR_RED = 0xFFFF4444;
    private static final int COLOR_YELLOW = 0xFFFFD24D;
    private static final int COLOR_GREEN = 0xFF4CD964;

    private ZoomableImageView imageView;
    private AnnotationCanvasView annotationCanvas;
    private Toolbar toolbar;
    private View annotationToolbar;
    private RecyclerView versionRecycler;
    /** 「未保存」提示（画布笔迹和已保存版本不一致时显示） */
    private TextView unsavedMarker;

    private DocumentDao documentDao;
    private AnnotationStore annotationStore;

    private DocumentItem document;
    /**
     * 原图（版本 0）。
     *
     * 图片控件**永远只显示这一张**，标注版本之间切换只换画布上的笔迹 ——
     * 笔迹是矢量数据，实时渲染，放多大都清晰。
     */
    private Bitmap originalBitmap;

    private List<AnnotationVersion> versions;
    private int currentVersion = 0;
    private boolean annotationMode = false;

    private AnnotationVersionAdapter versionAdapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_viewer);

        toolbar = findViewById(R.id.toolbar);
        imageView = findViewById(R.id.image_view);
        annotationCanvas = findViewById(R.id.annotation_canvas);
        annotationToolbar = findViewById(R.id.annotation_toolbar);
        versionRecycler = findViewById(R.id.version_recycler);
        unsavedMarker = findViewById(R.id.unsaved_marker);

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
        annotationStore = new AnnotationStore(this);

        document = documentDao.getDocumentById(documentId);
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

        setupAnnotationUi();
        loadImage(document);
    }

    /**
     * 标注相关 UI 的初始化
     */
    private void setupAnnotationUi() {
        // 图片矩阵变化时同步画笔层，保证笔迹跟着缩放走
        imageView.setOnMatrixChangedListener(matrix -> {
            if (annotationCanvas != null) {
                annotationCanvas.setImageToScreenMatrix(matrix);
            }
        });

        // 图片控件处理完手势后，把单指轨迹转发给画笔层：
        // 单指画线 + 双指缩放/拖动可以同时用，缩放功能不会被画笔模式关掉
        imageView.setOnSingleFingerTraceListener(
                (action, x, y) -> annotationCanvas.handleSingleFingerTrace(action, x, y));

        // 笔迹变化时更新「未保存」提示
        annotationCanvas.setOnStrokesChangedListener(this::updateUnsavedMarker);

        // 版本条
        versionAdapter = new AnnotationVersionAdapter();
        versionAdapter.setOnVersionSelectedListener(this::switchToVersion);
        versionAdapter.setOnVersionLongPressListener(this::confirmDeleteVersion);
        versionRecycler.setLayoutManager(
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        versionRecycler.setAdapter(versionAdapter);

        ImageButton btnFree = findViewById(R.id.btn_free_draw);
        ImageButton btnEllipse = findViewById(R.id.btn_ellipse);
        ImageButton btnMove = findViewById(R.id.btn_move);
        ImageButton btnDeleteSelected = findViewById(R.id.btn_delete_selected);
        ImageButton btnUndo = findViewById(R.id.btn_undo);
        ImageButton btnSave = findViewById(R.id.btn_save_version);
        ImageButton btnExport = findViewById(R.id.btn_export_gallery);
        ImageButton btnExit = findViewById(R.id.btn_exit_annotation);

        btnFree.setOnClickListener(v -> setDrawMode(AnnotationCanvasView.Mode.FREE));
        btnEllipse.setOnClickListener(v -> setDrawMode(AnnotationCanvasView.Mode.ELLIPSE));
        btnMove.setOnClickListener(v -> setDrawMode(AnnotationCanvasView.Mode.MOVE));
        btnDeleteSelected.setOnClickListener(v -> deleteSelectedStroke());
        btnUndo.setOnClickListener(v -> undoLastStroke());
        btnSave.setOnClickListener(v -> saveAnnotationVersion());
        btnExport.setOnClickListener(v -> exportToGallery());
        btnExit.setOnClickListener(v -> exitAnnotationMode());

        findViewById(R.id.btn_color_red).setOnClickListener(
                v -> annotationCanvas.setCurrentColor(COLOR_RED));
        findViewById(R.id.btn_color_yellow).setOnClickListener(
                v -> annotationCanvas.setCurrentColor(COLOR_YELLOW));
        findViewById(R.id.btn_color_green).setOnClickListener(
                v -> annotationCanvas.setCurrentColor(COLOR_GREEN));

        // 顶部菜单：进入标注模式
        if (toolbar != null) {
            toolbar.inflateMenu(R.menu.image_viewer_menu);
            toolbar.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.action_annotate) {
                    enterAnnotationMode();
                    return true;
                }
                return false;
            });
        }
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

        originalBitmap = bitmap;
        imageView.setImageBitmap(bitmap);

        // 线宽按原图尺寸自适应（原图像素单位）
        annotationCanvas.setCurrentStrokeWidth(
                AnnotationCanvasView.defaultStrokeWidth(bitmap.getWidth(), bitmap.getHeight()));

        // 图片刚 set 时视图可能还没布局，基准矩阵算不出来 → 画笔层拿不到矩阵。
        // 布局完成后补一次同步，否则画笔无法使用。
        imageView.post(() -> imageView.syncMatrixToOverlay());

        // 读取版本链
        versions = annotationStore.loadVersions(document.getId());
        // 默认显示最新版本
        currentVersion = versions.size() - 1;
        versionAdapter.setVersions(versions);
        versionAdapter.setCurrentVersion(currentVersion);
        // 版本条常驻显示（不进标注模式也可见），当前版本高亮
        versionRecycler.setVisibility(View.VISIBLE);

        // 把当前版本的笔迹直接画到画布上 ——
        // 不然一进页面画布是空的，要先进标注模式才看得到圈注。
        applyCurrentVersionToCanvas();
    }

    // ---------------- 标注模式 ----------------

    private void enterAnnotationMode() {
        annotationMode = true;
        annotationToolbar.setVisibility(View.VISIBLE);
        setDrawMode(AnnotationCanvasView.Mode.FREE);
        applyCurrentVersionToCanvas();
    }

    /**
     * 退出标注模式。
     *
     * 画布上的笔迹是**草稿**,已保存的版本在索引里 ——
     * 退出时要把草稿还原成当前版本的笔迹,否则版本条常驻可见时
     * 会看到"画着的东西凭空消失"。
     *
     * 有未保存修改时先确认一次,免得用户白画。
     */
    private void exitAnnotationMode() {
        if (hasUnsavedChanges()) {
            AnnotationConfirmDialog.show(this,
                    R.string.doc_annotation_exit_title,
                    R.string.doc_annotation_exit_message,
                    new Object[]{},
                    R.string.doc_annotation_exit_confirm,
                    R.string.doc_annotation_exit_cancel,
                    this::doExitAnnotationMode);
            return;
        }
        doExitAnnotationMode();
    }

    private void doExitAnnotationMode() {
        annotationMode = false;
        annotationToolbar.setVisibility(View.GONE);
        annotationCanvas.setMode(AnnotationCanvasView.Mode.NONE);
        // 还原成当前已保存版本的笔迹(草稿丢弃)
        applyCurrentVersionToCanvas();
        // 恢复图片的单指平移
        imageView.setPanDisabled(false);
    }

    private void setDrawMode(AnnotationCanvasView.Mode mode) {
        annotationCanvas.setMode(mode);
        // 画笔模式下的手势分工：
        //   单指 = 画线（图片的单指平移禁掉）
        //   双指 = 缩放 + 拖动图片
        //   双击 = 放大 / 复位
        // 注意不能用 setEnabled(false) —— 那会把整个图片控件禁掉，缩放也没了。
        imageView.setPanDisabled(mode != AnnotationCanvasView.Mode.NONE);
    }

    /**
     * 把当前版本的笔迹画到画布上
     */
    private void applyCurrentVersionToCanvas() {
        if (versions == null || currentVersion < 0 || currentVersion >= versions.size()) {
            return;
        }
        annotationCanvas.setStrokes(versions.get(currentVersion).getStrokes());
    }

    /**
     * 画布上的笔迹是否和当前已保存版本不一致(= 有未保存修改)。
     *
     * 判断依据:笔迹列表逐条比对 —— 画了新笔、撤销过一笔,都会让两者不一致。
     */
    private boolean hasUnsavedChanges() {
        List<AnnotationStroke> saved = currentVersion >= 0 && versions != null
                && currentVersion < versions.size()
                ? versions.get(currentVersion).getStrokes()
                : null;
        return AnnotationDirtyCheck.isDirty(annotationCanvas.getStrokes(), saved);
    }

    /**
     * 更新「未保存」提示。
     */
    private void updateUnsavedMarker() {
        if (unsavedMarker == null) {
            return;
        }
        unsavedMarker.setVisibility(hasUnsavedChanges() ? View.VISIBLE : View.GONE);
    }

    /**
     * 切换到某个版本。
     *
     * 图片控件**永远只显示原图**，笔迹全部由画布层渲染 ——
     * 这样笔迹是矢量数据，放多大都清晰，也不会有「图里一份 + 画布一份」的双重叠加。
     */
    private void switchToVersion(int versionNumber) {
        if (versions == null) {
            return;
        }
        for (int i = 0; i < versions.size(); i++) {
            if (versions.get(i).getVersionNumber() == versionNumber) {
                currentVersion = i;
                break;
            }
        }
        versionAdapter.setCurrentVersion(versionNumber);

        // 换笔迹
        applyCurrentVersionToCanvas();
    }

    /**
     * 撤销最后一笔
     */
    private void undoLastStroke() {
        List<AnnotationStroke> strokes = annotationCanvas.getStrokes();
        if (strokes.isEmpty()) {
            Toast.makeText(this, R.string.doc_annotation_nothing_to_undo, Toast.LENGTH_SHORT).show();
            return;
        }
        strokes.remove(strokes.size() - 1);
        annotationCanvas.setStrokes(strokes);
    }

    /**
     * 删除当前选中的那一笔。
     *
     * 选中由画布层维护（「移动」模式下点一下笔迹就选中）。
     */
    private void deleteSelectedStroke() {
        if (annotationCanvas.getSelectedIndex() < 0) {
            Toast.makeText(this, R.string.doc_annotation_nothing_selected, Toast.LENGTH_SHORT).show();
            return;
        }
        if (annotationCanvas.deleteSelectedStroke()) {
            Toast.makeText(this, R.string.doc_annotation_stroke_deleted, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * 保存当前标注为一个新版本。
     *
     * 只存笔迹（矢量数据），不存合成图 —— 画质零损失，存储只增几 KB。
     */
    private void saveAnnotationVersion() {
        List<AnnotationStroke> strokes = annotationCanvas.getStrokes();
        if (strokes.isEmpty()) {
            Toast.makeText(this, R.string.doc_annotation_nothing_to_save, Toast.LENGTH_SHORT).show();
            return;
        }

        int newVersion = annotationStore.saveVersion(document.getId(), strokes);
        if (newVersion < 0) {
            Toast.makeText(this, R.string.doc_annotation_save_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        // 刷新版本链
        versions = annotationStore.loadVersions(document.getId());
        currentVersion = versions.size() - 1;
        versionAdapter.setVersions(versions);
        versionAdapter.setCurrentVersion(currentVersion);
        versionRecycler.setVisibility(View.VISIBLE);
        // 刚保存完，画布和最新版本一致 → 撤掉「未保存」提示
        updateUnsavedMarker();

        Toast.makeText(this, getString(R.string.doc_annotation_saved, newVersion), Toast.LENGTH_SHORT).show();
    }

    /**
     * 长按版本条目 → 弹确认框
     */
    private void confirmDeleteVersion(int versionNumber) {
        if (versionNumber <= 0) {
            // 原图版本不可删
            return;
        }
        AnnotationConfirmDialog.show(this,
                R.string.doc_annotation_delete_title,
                R.string.doc_annotation_delete_message,
                new Object[]{versionNumber},
                R.string.doc_annotation_delete_confirm,
                R.string.doc_annotation_delete_cancel,
                () -> deleteVersion(versionNumber));
    }

    /**
     * 真正删除某个版本。
     *
     * 删完跳回**上一个版本**（删掉的是当前版本时），
     * 否则跳到新的最后一个版本。
     */
    private void deleteVersion(int versionNumber) {
        if (versions == null || versions.size() <= 1) {
            Toast.makeText(this, R.string.doc_annotation_delete_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        // 记下被删版本在列表里的位置，删完据此决定跳到哪一版
        int deletedIndex = -1;
        for (int i = 0; i < versions.size(); i++) {
            if (versions.get(i).getVersionNumber() == versionNumber) {
                deletedIndex = i;
                break;
            }
        }
        boolean wasCurrent = deletedIndex == currentVersion;

        if (!annotationStore.deleteVersion(document.getId(), versionNumber)) {
            Toast.makeText(this, R.string.doc_annotation_delete_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        // 重新读版本链（编号已重排）
        versions = annotationStore.loadVersions(document.getId());
        versionAdapter.setVersions(versions);
        versionRecycler.setVisibility(View.VISIBLE);

        // 决定跳到哪一版
        int targetIndex;
        if (wasCurrent) {
            // 删的是当前版本 → 跳回上一个
            targetIndex = Math.max(0, deletedIndex - 1);
        } else {
            // 删的不是当前版本 → 尽量保持还停在同一版
            targetIndex = Math.min(currentVersion, versions.size() - 1);
        }
        targetIndex = Math.max(0, Math.min(targetIndex, versions.size() - 1));

        int targetVersion = versions.get(targetIndex).getVersionNumber();
        currentVersion = targetIndex;
        versionAdapter.setCurrentVersion(targetVersion);
        // 换笔迹（图片始终是原图，不换）
        switchToVersion(targetVersion);

        Toast.makeText(this, getString(R.string.doc_annotation_deleted, versionNumber),
                Toast.LENGTH_SHORT).show();
    }

    /**
     * 导出到系统相册。
     *
     * 导出的是**原图 + 当前画布上的笔迹**（不管笔迹有没有保存成版本）——
     * 用户画完直接导出，笔迹不会丢。
     *
     * 只有用户明确点这个按钮才写相册 —— 标注结果默认应用外不可见。
     */
    private void exportToGallery() {
        if (originalBitmap == null) {
            Toast.makeText(this, R.string.doc_error_load_image, Toast.LENGTH_SHORT).show();
            return;
        }
        List<AnnotationStroke> strokes = annotationCanvas.getStrokes();

        // 合成（原图 + 笔迹）；没有笔迹时 compose 直接返回原图
        Bitmap toExport = AnnotationExporter.compose(originalBitmap, strokes);
        if (toExport == null) {
            Toast.makeText(this, R.string.doc_annotation_export_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String fileName = AnnotationExporter.buildExportFileName(document.getTitle());
            Uri uri = AnnotationExporter.exportToGallery(this, toExport, fileName);
            if (uri == null) {
                Toast.makeText(this, R.string.doc_annotation_export_failed, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.doc_annotation_exported, Toast.LENGTH_SHORT).show();
            }
        } finally {
            // compose 在有笔迹时会返回新 bitmap，要回收
            if (toExport != originalBitmap && !toExport.isRecycled()) {
                toExport.recycle();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (originalBitmap != null && !originalBitmap.isRecycled()) {
            originalBitmap.recycle();
            originalBitmap = null;
        }
        if (documentDao != null) {
            documentDao.close();
        }
        Log.d(TAG, "onDestroy");
    }
}
