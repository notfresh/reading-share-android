package person.notfresh.readingshare.agent.bridge;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import person.notfresh.readingshare.core.model.Subject;
import person.notfresh.readingshare.core.model.SubjectItem;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.SubjectDao;
import person.notfresh.readingshare.util.ExportUtil;

/**
 * 「链接 ↔ 主题」关系操作 —— agent 的 add / remove 能力实现。
 *
 * <p><b>数据模型</b>:</p>
 * <pre>
 * links（链接自己的属性：标题/URL/标签/置顶）—— 没有任何主题字段
 *   ↓
 * subject_items（关系表）—— 一行 = 一条「主题↔链接」关联
 *   subject_id ──FK→ subjects._id
 *   link_id    （无 FK：链接被删后关系行要留着，UI 显示「链接已删除」）
 *   remark / add_time / order_index / is_archived
 *   ↓
 * subject_item_images（主题项的图片）
 * </pre>
 *
 * <p><b>所以 add / remove 只动 subject_items 行，绝不碰 links 行。</b>
 * 链接本身（标题/URL/标签）不受影响 —— 那是 link 自己的范畴。</p>
 *
 * <p><b>移动 = 拷贝 + 删源行</b>（用户拍板）：</p>
 * <ol>
 *   <li>读源关系行（linkId / remark / images[]）</li>
 *   <li><b>物理拷贝</b>图片文件 → 目标主题的新路径（不能共用路径！）</li>
 *   <li>在目标主题建新关系行（linkId + remark + 新图片路径）</li>
 *   <li>删源关系行 —— {@code deleteSubjectItem} 会物理删源图片文件，
 *       第 2 步的副本独立存在，不受影响</li>
 * </ol>
 *
 * <p><b>为什么必须物理拷贝</b>:共用同一路径的话，第 4 步删源行时会把
 * 图片文件一起删掉，目标主题就变成死链。</p>
 */
public final class SubjectLinkOps {

    private static final String TAG = "SubjectLinkOps";

    /** 批量操作上限（用户拍板：最多 10 条）。 */
    public static final int BATCH_LIMIT = 10;

    /** 主题项图片存放目录名（与 AddSubjectItemDialog 一致）。 */
    private static final String IMAGES_DIR_NAME = "subject_images";

    private final Context context;
    private final SubjectDao subjectDao;

    public SubjectLinkOps(Context context) {
        this.context = context.getApplicationContext();
        this.subjectDao = new SubjectDao(DbConnection.get(this.context).writable());
    }

    // ── 结果 ──────────────────────────────────────────────────────────

    /** 单条操作的结果。 */
    public static final class Result {
        /** 是否真的动了数据（false = 跳过：已存在 / 不存在）。 */
        public final boolean changed;
        /** 跳过或失败的原因。 */
        public final String message;
        /** 实际拷贝的图片数（移动场景）。 */
        public final int copiedImages;

        Result(boolean changed, String message, int copiedImages) {
            this.changed = changed;
            this.message = message;
            this.copiedImages = copiedImages;
        }
    }

    // ── 添加 ──────────────────────────────────────────────────────────

    /**
     * 把链接加进主题 —— 已在该主题则跳过（去重）。
     *
     * @param linkId            链接 id
     * @param subjectId         目标主题 id
     * @param copyFromSubjectId 非 0 时，从该主题**拷贝** remark + 图片过来
     * @return 操作结果
     */
    public Result add(long linkId, long subjectId, long copyFromSubjectId) {
        if (linkId <= 0) {
            return new Result(false, "link_id 无效", 0);
        }
        if (subjectId <= 0) {
            return new Result(false, "subject_id 无效", 0);
        }
        Subject target = subjectDao.getSubjectById(subjectId);
        if (target == null) {
            return new Result(false, "找不到 id=" + subjectId + " 的主题", 0);
        }

        // 去重：目标主题已有该链接 → 跳过（活跃项 + 归档项都要查）
        if (containsLink(subjectId, linkId)) {
            return new Result(false, "链接已在主题「" + subjectTitle(target) + "」中，跳过", 0);
        }

        // 源关系行（可选）：移动时拷 remark + 图片
        SubjectItem source = null;
        if (copyFromSubjectId > 0 && copyFromSubjectId != subjectId) {
            source = findRelation(copyFromSubjectId, linkId);
        }

        List<SubjectItem> existing = subjectDao.getSubjectItemsBySubjectId(subjectId);
        SubjectItem item = new SubjectItem(subjectId);
        item.setLinkId(linkId);
        int orderIndex = person.notfresh.readingshare.core.model.SubjectUtil
                .calculateOrderIndex(existing, -1);
        item.setOrderIndex(orderIndex);

        int copied = 0;
        if (source != null) {
            item.setRemark(source.getRemark());
            List<String> newPaths = copyImages(source.getImages());
            item.setImages(newPaths);
            copied = newPaths.size();
        }

        long newId = subjectDao.insertSubjectItem(item);
        if (newId <= 0) {
            return new Result(false, "创建主题项失败", 0);
        }
        String msg = source != null
                ? "已移动到主题「" + subjectTitle(target) + "」（含 " + copied + " 张图片）"
                : "已添加到主题「" + subjectTitle(target) + "」";
        return new Result(true, msg, copied);
    }

    // ── 移除 ──────────────────────────────────────────────────────────

    /**
     * 把链接从主题里断开 —— <b>只删关系行</b>，links 行完全不动。
     *
     * <p>关系行上的 remark 和图片属于这一行，随行删除。
     * （移动场景下数据已在目标主题留了副本。）</p>
     *
     * @param linkId    链接 id
     * @param subjectId 主题 id
     * @return 操作结果
     */
    public Result remove(long linkId, long subjectId) {
        if (linkId <= 0) {
            return new Result(false, "link_id 无效", 0);
        }
        if (subjectId <= 0) {
            return new Result(false, "subject_id 无效", 0);
        }
        SubjectItem relation = findRelation(subjectId, linkId);
        if (relation == null) {
            return new Result(false, "链接不在该主题中，跳过", 0);
        }
        boolean deleted = subjectDao.deleteSubjectItem(relation.getId());
        if (!deleted) {
            return new Result(false, "删除关系行失败", 0);
        }
        Subject subject = subjectDao.getSubjectById(subjectId);
        return new Result(true, "已从主题「"
                + (subject != null ? subjectTitle(subject) : String.valueOf(subjectId))
                + "」移除", 0);
    }

    // ── 内部 ──────────────────────────────────────────────────────────

    /**
     * 该主题下是否已有这条链接 —— <b>活跃项和归档项都查</b>。
     *
     * <p>{@code getSubjectItemsBySubjectId} 过滤掉了 {@code is_archived=1}，
     * 只查活跃项会让归档里的链接被重复添加。</p>
     */
    private boolean containsLink(long subjectId, long linkId) {
        return findRelation(subjectId, linkId) != null;
    }

    /** 找到主题下指向该链接的关系行（活跃 + 归档）。找不到返回 null。 */
    private SubjectItem findRelation(long subjectId, long linkId) {
        for (SubjectItem si : subjectDao.getSubjectItemsBySubjectId(subjectId)) {
            if (matchesLink(si, linkId)) {
                return si;
            }
        }
        for (SubjectItem si : subjectDao.getArchivedSubjectItemsBySubjectId(subjectId, true)) {
            if (matchesLink(si, linkId)) {
                return si;
            }
        }
        return null;
    }

    private static boolean matchesLink(SubjectItem si, long linkId) {
        Long lid = si.getLinkId();
        return lid != null && lid == linkId;
    }

    /**
     * <b>物理拷贝</b>图片文件到主题图片目录 —— 不能共用路径。
     *
     * <p>共用路径的话，删源关系行时源图文件会被删，目标主题就变成死链。</p>
     *
     * @return 拷贝后的新路径列表（源文件不存在的跳过）
     */
    private List<String> copyImages(List<String> sourcePaths) {
        List<String> copied = new ArrayList<>();
        if (sourcePaths == null || sourcePaths.isEmpty()) {
            return copied;
        }
        File dir = new File(context.getFilesDir(), IMAGES_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "创建图片目录失败: " + dir.getAbsolutePath());
            return copied;
        }
        for (String path : sourcePaths) {
            if (path == null || path.trim().isEmpty()) {
                continue;
            }
            File src = new File(path);
            if (!src.exists()) {
                Log.w(TAG, "源图片不存在，跳过: " + path);
                continue;
            }
            String fileName = "subject_image_copy_" + System.currentTimeMillis()
                    + "_" + Math.abs(src.getName().hashCode() % 100000) + ".jpg";
            File dst = new File(dir, fileName);
            try {
                ExportUtil.copyFile(src, dst);
                copied.add(dst.getAbsolutePath());
            } catch (IOException e) {
                Log.e(TAG, "拷贝图片失败: " + path, e);
            }
        }
        return copied;
    }

    private static String subjectTitle(Subject subject) {
        if (subject == null) {
            return "";
        }
        String title = subject.getTitle();
        if (title == null || title.trim().isEmpty()) {
            return "未命名";
        }
        return title.trim();
    }
}
