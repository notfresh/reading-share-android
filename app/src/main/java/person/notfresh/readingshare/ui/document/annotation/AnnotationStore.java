package person.notfresh.readingshare.ui.document.annotation;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import person.notfresh.readingshare.model.AnnotationCodec;
import person.notfresh.readingshare.model.AnnotationStroke;
import person.notfresh.readingshare.model.AnnotationVersion;
import person.notfresh.readingshare.model.AnnotationVersionRenumber;

/**
 * 标注版本链的存储。
 *
 * 存在**应用私有目录**里，系统相册看不见：
 * <pre>
 * files/documents/image/annotations/&lt;docId&gt;.index      版本链索引（笔迹数据）
 * files/documents/image/annotations/&lt;docId&gt;_v&lt;N&gt;.jpg   各版本的合成图
 * </pre>
 *
 * 不改 DB schema —— 版本链用文件索引表达，回滚就是单 commit revert。
 *
 * 版本 0 = 原图（不产生文件，直接用原图路径）。
 */
public class AnnotationStore {

    private static final String TAG = "AnnotationStore";

    private static final String DIR_ANNOTATIONS = "annotations";
    private static final String INDEX_SUFFIX = ".index";
    private static final String VERSION_FILE_PREFIX = "_v";
    private static final String VERSION_FILE_SUFFIX = ".jpg";

    private final Context appContext;

    public AnnotationStore(Context context) {
        this.appContext = context.getApplicationContext();
    }

    /**
     * 标注文件所在目录
     */
    private File annotationsDir() {
        File imageDir = new File(new File(appContext.getFilesDir(), "documents"), "image");
        File dir = new File(imageDir, DIR_ANNOTATIONS);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private File indexFile(long documentId) {
        return new File(annotationsDir(), documentId + INDEX_SUFFIX);
    }

    private File versionFile(long documentId, int versionNumber) {
        return new File(annotationsDir(),
                documentId + VERSION_FILE_PREFIX + versionNumber + VERSION_FILE_SUFFIX);
    }

    /**
     * 读取版本链。不存在时返回只有原图的单版本列表。
     *
     * @param documentId 文档 ID
     * @return 版本列表，index 0 一定是原图版本
     */
    public List<AnnotationVersion> loadVersions(long documentId) {
        File file = indexFile(documentId);
        if (!file.exists()) {
            return singleOriginalVersion();
        }
        String content = readText(file);
        List<AnnotationVersion> versions = AnnotationCodec.decode(content);
        if (versions.isEmpty()) {
            return singleOriginalVersion();
        }
        // 原图版本永远在链首
        if (versions.get(0).getVersionNumber() != 0 || !versions.get(0).isOriginal()) {
            versions.add(0, new AnnotationVersion(0, versions.get(0).getCreatedAt(), null));
        }
        return versions;
    }

    /**
     * 只有一个原图版本的列表
     */
    private List<AnnotationVersion> singleOriginalVersion() {
        List<AnnotationVersion> list = new ArrayList<>();
        list.add(new AnnotationVersion(0, System.currentTimeMillis(), null));
        return list;
    }

    /**
     * 保存一个新版本。
     *
     * **只存笔迹，不存合成图**：笔迹是矢量数据，存下来只有几 KB，
     * 而且没有 JPEG 压缩损失 —— 切版本时由画布实时渲染，永远清晰。
     *
     * @param documentId 文档 ID
     * @param strokes 本版本的笔迹
     * @return 新版本的版本号；失败返回 -1
     */
    public int saveVersion(long documentId, List<AnnotationStroke> strokes) {
        if (strokes == null || strokes.isEmpty()) {
            return -1;
        }
        try {
            List<AnnotationVersion> existing = loadVersions(documentId);
            int newVersionNumber = existing.size(); // 版本号连续递增

            // 更新索引（笔迹数据在这里）
            List<AnnotationVersion> updated = new ArrayList<>(existing);
            updated.add(new AnnotationVersion(newVersionNumber, System.currentTimeMillis(), strokes));
            writeText(indexFile(documentId), AnnotationCodec.encode(updated));

            Log.d(TAG, "保存标注版本 v" + newVersionNumber + " for doc " + documentId
                    + " 笔迹数=" + strokes.size());
            return newVersionNumber;
        } catch (Exception e) {
            Log.e(TAG, "保存标注版本失败", e);
            return -1;
        }
    }

    /**
     * 删除某文档的全部标注数据（文件 + 索引）。
     * 删文档时调用，避免留下孤儿文件。
     *
     * @param documentId 文档 ID
     */
    public void deleteAll(long documentId) {
        File dir = annotationsDir();
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        String prefix = String.valueOf(documentId);
        for (File file : files) {
            String name = file.getName();
            // 只删属于该文档的：<docId>.index 或 <docId>_v<N>.jpg
            // （_v<N>.jpg 是 2.6.2 之前的遗留合成图，现在不再生成）
            if (name.startsWith(prefix)
                    && (name.endsWith(INDEX_SUFFIX) || name.endsWith(VERSION_FILE_SUFFIX))) {
                if (file.delete()) {
                    Log.d(TAG, "删除标注文件: " + name);
                }
            }
        }
    }

    /**
     * 删除某个标注版本（版本 0 = 原图，不可删）。
     *
     * 删除后会把剩下的版本号**重排为连续**（0,1,2,...），
     * 因为新版本的版本号是按「当前版本数」递增的，
     * 不重排会出现撞号。
     *
     * @param documentId 文档 ID
     * @param versionNumber 要删的版本号
     * @return 是否删除成功
     */
    public boolean deleteVersion(long documentId, int versionNumber) {
        if (versionNumber <= 0) {
            // 原图版本不可删
            return false;
        }
        List<AnnotationVersion> existing = loadVersions(documentId);
        int targetIndex = -1;
        for (int i = 0; i < existing.size(); i++) {
            if (existing.get(i).getVersionNumber() == versionNumber) {
                targetIndex = i;
                break;
            }
        }
        if (targetIndex < 0) {
            return false;
        }
        try {
            // 编号重排用纯函数（可单测）
            List<AnnotationVersion> renumbered =
                    AnnotationVersionRenumber.afterDelete(existing, targetIndex);

            // 写回索引
            writeText(indexFile(documentId), AnnotationCodec.encode(renumbered));

            // 清理旧版遗留的合成图文件（2.6.2 之前存的 JPEG，现在不再需要）
            File legacy = versionFile(documentId, versionNumber);
            if (legacy.exists() && !legacy.delete()) {
                Log.w(TAG, "删除遗留版本文件失败: " + legacy.getName());
            }

            Log.d(TAG, "删除标注版本 v" + versionNumber + " for doc " + documentId);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "删除标注版本失败", e);
            return false;
        }
    }

    /**
     * 某文档是否存在标注版本（>0 的版本）
     */
    public boolean hasAnnotations(long documentId) {
        File file = indexFile(documentId);
        if (!file.exists()) {
            return false;
        }
        return loadVersions(documentId).size() > 1;
    }

    private String readText(File file) {
        InputStream is = null;
        try {
            is = new java.io.FileInputStream(file);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = is.read(buffer)) != -1) {
                bos.write(buffer, 0, read);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            Log.e(TAG, "读取标注索引失败: " + file, e);
            return null;
        } finally {
            closeQuietly(is);
        }
    }

    private void writeText(File file, String content) throws IOException {
        Writer writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8);
            writer.write(content);
            writer.flush();
        } finally {
            if (writer != null) {
                try {
                    writer.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void closeQuietly(InputStream is) {
        if (is != null) {
            try {
                is.close();
            } catch (IOException ignored) {
            }
        }
    }
}
