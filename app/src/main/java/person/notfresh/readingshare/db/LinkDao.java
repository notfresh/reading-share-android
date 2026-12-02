package person.notfresh.readingshare.db;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.text.SimpleDateFormat;

import org.json.JSONArray;
import org.json.JSONException;

import person.notfresh.readingshare.model.LinkItem;
import person.notfresh.readingshare.model.LinkHistoryItem;
import person.notfresh.readingshare.util.LinkSearchSpec;

public class LinkDao {
    private LinkDbHelper dbHelper;
    private SQLiteDatabase database;
    private static final String TAG = "LinkDao";

    /**
     * 新构造:由 DbConnection 注入共享 SQLiteDatabase。
     * open()/close() 变为空实现,调用方仍可保留以兼容旧代码,但不再真正开关连接。
     */
    public LinkDao(SQLiteDatabase database) {
        this.database = database;
    }

    /** @deprecated 推荐用 DbConnection 注入连接。新构造。 */
    @Deprecated
    public LinkDao(Context context) {
        dbHelper = new LinkDbHelper(context);
    }

    /** @deprecated 推荐用 DbConnection 注入连接。归档库可走 DbConnection.helperFor(name)。 */
    @Deprecated
    public LinkDao(Context context, String databaseName) {
        dbHelper = new LinkDbHelper(context, databaseName);
    }

    /**
     * 兼容旧调用:若构造时注入了 database 则直接拿到;否则走 dbHelper。
     * 启动期连接由 DbConnection 持有,本方法调用开销几乎为零。
     */
    public void open() {
        if (database == null && dbHelper != null) {
            database = dbHelper.getWritableDatabase();
        }
    }

    /** 兼容旧调用。共享连接模式下什么都不做(连接由 DbConnection 管理)。 */
    public void close() {
        if (dbHelper != null) {
            dbHelper.close();
        }
        // 共享 database 不关
    }

    public long insertLink(LinkItem item) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TITLE, item.getTitle());
        values.put(LinkDbHelper.COLUMN_URL, item.getUrl());
        values.put(LinkDbHelper.COLUMN_SOURCE_APP, item.getSourceApp());
        values.put(LinkDbHelper.COLUMN_TIMESTAMP, item.getTimestamp());
        values.put(LinkDbHelper.COLUMN_ORIGINAL_INTENT, item.getOriginalIntent());
        values.put(LinkDbHelper.COLUMN_TARGET_ACTIVITY, item.getTargetActivity());
        values.put(LinkDbHelper.COLUMN_REMARK, item.getRemark());
        values.put(LinkDbHelper.COLUMN_SUMMARY, item.getSummary());
        // is_pinned 也要落库 —— 导入(ImportUtil 已解出 isPinned)走的就是这个方法,
        // 不写的话 CSV/JSON 里的置顶状态会被静默丢掉。
        values.put("is_pinned", item.isPinned() ? 1 : 0);

        long linkId = database.insert(LinkDbHelper.TABLE_LINKS, null, values);
        item.setId(linkId);
        updateLinkTags(item);
        return linkId;
    }

    /**
     * 用服务端给定的 {@code item.id} 写入 / 覆盖 links 行 — 同步折叠用：
     * 服务端 entity_id 即本地 link._id，原值写入避免 auto-id 漂移。
     * CONFLICT_REPLACE 保证重复到达（服务端重发）幂等。
     */
    public void replaceById(LinkItem item) {
        if (item == null || item.getId() <= 0) return;
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_ID, item.getId());
        values.put(LinkDbHelper.COLUMN_TITLE, item.getTitle());
        values.put(LinkDbHelper.COLUMN_URL, item.getUrl());
        values.put(LinkDbHelper.COLUMN_SOURCE_APP, item.getSourceApp());
        values.put(LinkDbHelper.COLUMN_TIMESTAMP, item.getTimestamp());
        values.put(LinkDbHelper.COLUMN_ORIGINAL_INTENT, item.getOriginalIntent());
        values.put(LinkDbHelper.COLUMN_TARGET_ACTIVITY, item.getTargetActivity());
        values.put(LinkDbHelper.COLUMN_REMARK, item.getRemark());
        values.put(LinkDbHelper.COLUMN_SUMMARY, item.getSummary());
        // is_pinned 也要落库 —— 拉取折叠(LinkEventApplier.handleCreate/handleUpdate)
        // 靠这里把服务端的置顶状态还原到本地,不写的话另一台永远置顶不上。
        values.put("is_pinned", item.isPinned() ? 1 : 0);
        // click_count 也要落库 —— CONFLICT_REPLACE 走 insertWithOnConflict,
        // ContentValues 没写的列会用列默认值(0),不写的话每次 sync pull 折叠都会
        // 把本地累积的点击数冲回 0。
        values.put("click_count", item.getClickCount());
        database.insertWithOnConflict(
                LinkDbHelper.TABLE_LINKS, null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
        updateLinkTags(item);
    }

    public void deleteLink(String url) {
        database.delete(
                LinkDbHelper.TABLE_LINKS,
                LinkDbHelper.COLUMN_URL + " = ?",
                new String[]{url}
        );
    }

    /**
     * 检查 URL 是否已存在于数据库中
     * @param url 要检查的 URL
     * @return 如果 URL 已存在返回 true，否则返回 false
     */
    public boolean urlExists(String url) {
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                new String[]{LinkDbHelper.COLUMN_ID},
                LinkDbHelper.COLUMN_URL + " = ?",
                new String[]{url},
                null,
                null,
                null,
                "1"  // 只查询一条记录即可
        );
        boolean exists = cursor.getCount() > 0;
        cursor.close();
        return exists;
    }

    public String getLinkTitleByUrl(String url) {
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                new String[]{LinkDbHelper.COLUMN_TITLE},
                LinkDbHelper.COLUMN_URL + " = ?",
                new String[]{url},
                null,
                null,
                null,
                "1");
        try {
            if (cursor.moveToFirst()) {
                return cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE));
            }
            return null;
        } finally {
            cursor.close();
        }
    }

    /**
     * 删除一个链接及其所有相关标签关联
     */
    public boolean deleteLink(long linkId) {
        Log.d("LinkDao", "删除链接ID: " + linkId);
        SQLiteDatabase db = database;
        boolean success = false;
        
        db.beginTransaction();
        try {
            // 删除链接和标签的关联
            int linkTagsDeleted = db.delete(
                LinkDbHelper.TABLE_LINK_TAGS,
                LinkDbHelper.COLUMN_LINK_ID + " = ?",
                new String[]{String.valueOf(linkId)}
            );
            Log.d("LinkDao", "删除了 " + linkTagsDeleted + " 个标签关联");
            
            // 删除链接本身
            int linksDeleted = db.delete(
                LinkDbHelper.TABLE_LINKS,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(linkId)}
            );
            Log.d("LinkDao", "删除了 " + linksDeleted + " 个链接记录");
            
            db.setTransactionSuccessful();
            success = (linksDeleted > 0);
        } finally {
            db.endTransaction();
        }
        
        return success;
    }

    /**
     * 按 URL 查链接 id（目标2）：加标签时若没有 linkId，用它解析。
     * 走 url 索引单行查，绝不 getAllLinks()（§6：3000+ 链接禁止全量）。
     *
     * @return 命中返回 id；未命中返回 null
     */
    public Long getLinkIdByUrl(String url) {
        if (url == null || url.isEmpty()) return null;
        Cursor cursor = null;
        try {
            cursor = database.query(LinkDbHelper.TABLE_LINKS,
                    new String[]{LinkDbHelper.COLUMN_ID},
                    LinkDbHelper.COLUMN_URL + " = ?",
                    new String[]{url}, null, null, null, "1");
            if (cursor != null && cursor.moveToFirst()) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            Log.e("LinkDao", "getLinkIdByUrl failed url=" + url, e);
        } finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    /** 按主键更新标题（2.3.20.3）：页面重定向后 URL 已变，只能认 link id。 */
    public int updateLinkTitleById(long linkId, String newTitle) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TITLE, newTitle);
        return database.update(
                LinkDbHelper.TABLE_LINKS,
                values,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(linkId)}
        );
    }

    public int updateLinkTitle(String url, String newTitle) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TITLE, newTitle);

        return database.update(
                LinkDbHelper.TABLE_LINKS,
                values,
                LinkDbHelper.COLUMN_URL + " = ?",
                new String[]{url}
        );
    }

    /**
     * 切换置顶状态。
     * @return 切换后的置顶状态 —— 调用方(埋点)要拿它写进事件 payload,
     *         否则 payload 里带的是旧值,同步出去等于没置顶。
     */
    public boolean togglePinStatus(long linkId) {
        SQLiteDatabase db = database;
        Log.d("LinkDao", "开始切换置顶状态, linkId: " + linkId);

        Cursor cursor = db.query(LinkDbHelper.TABLE_LINKS, new String[]{"is_pinned"},
                "_id = ?", new String[]{String.valueOf(linkId)}, null, null, null);

        int currentStatus = 0;
        if (cursor.moveToFirst()) {
            currentStatus = cursor.getInt(0);
            Log.d("LinkDao", "当前置顶状态: " + currentStatus);
        }
        cursor.close();

        ContentValues values = new ContentValues();
        values.put("is_pinned", currentStatus == 0 ? 1 : 0);

        int updatedRows = db.update(LinkDbHelper.TABLE_LINKS, values, "_id = ?",
                new String[]{String.valueOf(linkId)});
        Log.d("LinkDao", "更新结果: " + updatedRows + " 行受影响");
        return values.getAsInteger("is_pinned") == 1;
    }

    public void updateSummary(long linkId, String summary) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_SUMMARY, summary);
        database.update(LinkDbHelper.TABLE_LINKS, values,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(linkId)});
    }

    public void updateClickCount(long id, int count) {
        SQLiteDatabase db = database;
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("click_count", count);
            db.update("links", values, "_id = ?", new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public long insertLinkHistory(String title, String url, long visitedAt) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TITLE, title);
        values.put(LinkDbHelper.COLUMN_URL, url);
        values.put(LinkDbHelper.COLUMN_VISITED_AT, visitedAt);
        return database.insert(LinkDbHelper.TABLE_LINKS_HISTORY, null, values);
    }

    public List<LinkHistoryItem> getAllLinkHistory() {
        List<LinkHistoryItem> history = new ArrayList<>();
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS_HISTORY,
                null,
                null,
                null,
                null,
                null,
                LinkDbHelper.COLUMN_VISITED_AT + " DESC"
        );
        try {
            while (cursor.moveToNext()) {
                history.add(new LinkHistoryItem(
                        cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ID)),
                        cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE)),
                        cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_URL)),
                        cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_VISITED_AT))));
            }
        } finally {
            cursor.close();
        }
        return history;
    }

    public boolean deleteLinkHistory(long id) {
        return database.delete(
                LinkDbHelper.TABLE_LINKS_HISTORY,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public int clearLinkHistory() {
        return database.delete(LinkDbHelper.TABLE_LINKS_HISTORY, null, null);
    }

    public void _________(){}

    public List<LinkItem> getAllLinks() {
        List<LinkItem> links = new ArrayList<>();

        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                null,
                null,
                null,
                null,
                null,
                LinkDbHelper.COLUMN_TIMESTAMP + " DESC"
        );

        if (cursor.moveToFirst()) {
            do {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ID));
                String title = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE));
                String url = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_URL));
                String summary = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SUMMARY));
                String remark = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_REMARK));
                String sourceApp = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SOURCE_APP));
                String originalIntent = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ORIGINAL_INTENT));
                String targetActivity = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TARGET_ACTIVITY));
                long timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TIMESTAMP));
                int clickCount = cursor.getInt(cursor.getColumnIndexOrThrow("click_count"));  // 读取 click_count 字段
                
                LinkItem item = new LinkItem(title, url, sourceApp, originalIntent, targetActivity, timestamp);
                item.setId(id);  // 设置 id
                item.setSummary(summary);
                item.setRemark(remark);
                item.setClickCount(clickCount);  // 设置 clickCount
                // is_pinned 也要读 —— getAllLinks() 是 bootstrap 灌历史事件的数据源,
                // 不读的话事件 payload 里恒为 false,新设备整库拉取会把置顶冲掉。
                item.setPinned(cursor.getInt(cursor.getColumnIndexOrThrow("is_pinned")) == 1);

                // 加载该链接的标签
                List<String> tags = getLinkTags(id);
                for (String tag : tags) {
                    item.addTag(tag);
                }
                
                links.add(item);
            } while (cursor.moveToNext());
        }
        cursor.close();

        return links;
    }

    /**
     * 分页获取链接（按 timestamp DESC）
     * @param offset 起始偏移（从 0 开始）
     * @param limit  本页条数
     */
    public List<LinkItem> getLinksPage(int offset, int limit) {
        List<LinkItem> links = new ArrayList<>();
        if (limit <= 0) return links;
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                null, null, null, null, null,
                LinkDbHelper.COLUMN_TIMESTAMP + " DESC",
                String.valueOf(offset) + "," + String.valueOf(limit));
        try {
            if (cursor.moveToFirst()) {
                do {
                    links.add(createLinkItemFromCursor(cursor));
                } while (cursor.moveToNext());
            }
        } finally {
            cursor.close();
        }
        return links;
    }

    /**
     * 按创建时间范围取链接,半开区间 {@code [startMs, endMs)},按时间倒序。
     *
     * <p>走 {@code idx_links_timestamp} 索引。timestamp 列存的是**毫秒**
     * (见 LinksAdapter.formatDate 直接拿 long 格式化)。</p>
     */
    public List<LinkItem> getLinksByTimeRange(long startMs, long endMs, int limit) {
        List<LinkItem> links = new ArrayList<>();
        if (limit <= 0 || endMs <= startMs) {
            return links;
        }
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                null,
                LinkDbHelper.COLUMN_TIMESTAMP + " >= ? AND " + LinkDbHelper.COLUMN_TIMESTAMP + " < ?",
                new String[]{String.valueOf(startMs), String.valueOf(endMs)},
                null, null,
                LinkDbHelper.COLUMN_TIMESTAMP + " DESC",
                String.valueOf(limit));
        try {
            if (cursor.moveToFirst()) {
                do {
                    links.add(createLinkItemFromCursor(cursor));
                } while (cursor.moveToNext());
            }
        } finally {
            cursor.close();
        }
        return links;
    }

    /**
     * 按 spec 搜索链接。所有 SQL 拼装逻辑收敛到 {@link #buildSearchQuery} 一处。
     */
    public List<LinkItem> searchLinks(LinkSearchSpec spec) {
        if (spec == null || spec.isEmpty() || spec.limit() <= 0) {
            return new ArrayList<>();
        }
        String sql = buildSearchQuery(spec);
        List<String> args = buildSearchArgs(spec);
        Cursor cursor = database.rawQuery(sql, args.toArray(new String[0]));
        try {
            List<LinkItem> links = new ArrayList<>();
            if (cursor.moveToFirst()) {
                do {
                    links.add(createLinkItemFromCursor(cursor));
                } while (cursor.moveToNext());
            }
            return links;
        } finally {
            cursor.close();
        }
    }

    /** 唯一一处拼装搜索 SQL 的地方；新增 scope 时只需在这里加分支。 */
    private String buildSearchQuery(LinkSearchSpec spec) {
        String like = spec.likePattern();
        switch (spec.scope()) {
                case TITLE:
                    return "SELECT * FROM " + LinkDbHelper.TABLE_LINKS +
                            " WHERE " + LinkDbHelper.COLUMN_TITLE + " LIKE ?" +
                            " ORDER BY " + LinkDbHelper.COLUMN_TIMESTAMP + " DESC LIMIT " + spec.limit();
                case URL:
                    return "SELECT * FROM " + LinkDbHelper.TABLE_LINKS +
                            " WHERE " + LinkDbHelper.COLUMN_URL + " LIKE ?" +
                            " ORDER BY " + LinkDbHelper.COLUMN_TIMESTAMP + " DESC LIMIT " + spec.limit();
                case TAG:
                    return "SELECT DISTINCT l.* FROM " + LinkDbHelper.TABLE_LINKS + " l" +
                            " JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " lt ON l." + LinkDbHelper.COLUMN_ID + " = lt." + LinkDbHelper.COLUMN_LINK_ID +
                            " JOIN " + LinkDbHelper.TABLE_TAGS + " t ON lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = t." + LinkDbHelper.COLUMN_TAG_ID +
                            " WHERE t." + LinkDbHelper.COLUMN_TAG_NAME + " LIKE ?" +
                            " ORDER BY l." + LinkDbHelper.COLUMN_TIMESTAMP + " DESC LIMIT " + spec.limit();
                case ALL:
                default:
                    return "SELECT DISTINCT l.* FROM " + LinkDbHelper.TABLE_LINKS + " l" +
                            " LEFT JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " lt ON l." + LinkDbHelper.COLUMN_ID + " = lt." + LinkDbHelper.COLUMN_LINK_ID +
                            " LEFT JOIN " + LinkDbHelper.TABLE_TAGS + " t ON lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = t." + LinkDbHelper.COLUMN_TAG_ID +
                            " WHERE l." + LinkDbHelper.COLUMN_TITLE + " LIKE ?" +
                            " OR l." + LinkDbHelper.COLUMN_URL + " LIKE ?" +
                            " OR t." + LinkDbHelper.COLUMN_TAG_NAME + " LIKE ?" +
                            " ORDER BY l." + LinkDbHelper.COLUMN_TIMESTAMP + " DESC LIMIT " + spec.limit();
            }
    }

    private List<String> buildSearchArgs(LinkSearchSpec spec) {
        String like = spec.likePattern();
        switch (spec.scope()) {
            case ALL:
            default:
                return java.util.Arrays.asList(like, like, like);
            case TITLE:
            case URL:
            case TAG:
                return java.util.Collections.singletonList(like);
        }
    }

    // 获取按日期分组的链接
    public Map<String, List<LinkItem>> getLinksGroupByDate() {
        Map<String, List<LinkItem>> groupedLinks = new TreeMap<>(Collections.reverseOrder());
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());

        List<LinkItem> allLinks = getAllLinks();
        for (LinkItem link : allLinks) {
            String date = dateFormat.format(new Date(link.getTimestamp()));
            groupedLinks.computeIfAbsent(date, k -> new ArrayList<>()).add(link);
        }

        return groupedLinks;
    }

    public List<LinkItem> getLinksWithoutTags() {
        List<LinkItem> links = new ArrayList<>();

        // 查找没有任何标签的链接，按时间戳降序排序
        String query = "SELECT * FROM " + LinkDbHelper.TABLE_LINKS + " l " +
                "WHERE NOT EXISTS (SELECT 1 FROM " + LinkDbHelper.TABLE_LINK_TAGS +
                " lt WHERE l." + LinkDbHelper.COLUMN_ID + " = lt." + LinkDbHelper.COLUMN_LINK_ID + ") " +
                "ORDER BY " + LinkDbHelper.COLUMN_TIMESTAMP + " DESC";

        Cursor cursor = database.rawQuery(query, null);
        if (cursor.moveToFirst()) {
            do {
                LinkItem item = createLinkItemFromCursor(cursor);
                links.add(item);
            } while (cursor.moveToNext());
        }
        cursor.close();
        return links;
    }

    public List<LinkItem> getLinksByTag(String tag) {
        List<LinkItem> links = new ArrayList<>();
        String query = "SELECT DISTINCT l.* FROM " + LinkDbHelper.TABLE_LINKS + " l " +
                "JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " lt ON l." + LinkDbHelper.COLUMN_ID + " = lt." + LinkDbHelper.COLUMN_LINK_ID + " " +
                "JOIN " + LinkDbHelper.TABLE_TAGS + " t ON lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = t." + LinkDbHelper.COLUMN_TAG_ID + " " +
                "WHERE t." + LinkDbHelper.COLUMN_TAG_NAME + " = ?";

        Cursor cursor = database.rawQuery(query, new String[]{tag});

        if (cursor.moveToFirst()) {
            do {
                long id = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ID));
                String title = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE));
                String url = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_URL));
                String sourceApp = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SOURCE_APP));
                String originalIntent = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ORIGINAL_INTENT));
                String targetActivity = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TARGET_ACTIVITY));

                LinkItem item = new LinkItem(title, url, sourceApp, originalIntent, targetActivity);
                item.setId(id);

                // 加载该链接的所有标签
                List<String> tags = getLinkTags(id);
                for (String t : tags) {
                    item.addTag(t);
                }

                links.add(item);
            } while (cursor.moveToNext());
        }
        cursor.close();

        return links;
    }

    public List<LinkItem> getLinksByTags(Set<String> tags) {
        List<LinkItem> links = new ArrayList<>();
        if(tags.isEmpty()){
            return links;
        }
        // 构建查询语句，按时间戳降序排序
        String query = "SELECT DISTINCT l.* FROM " + LinkDbHelper.TABLE_LINKS + " l " +
                "JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " lt ON l." + LinkDbHelper.COLUMN_ID + " = lt." + LinkDbHelper.COLUMN_LINK_ID + " " +
                "JOIN " + LinkDbHelper.TABLE_TAGS + " t ON lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = t." + LinkDbHelper.COLUMN_TAG_ID + " " +
                "WHERE t." + LinkDbHelper.COLUMN_TAG_NAME + " IN (" + makePlaceholders(tags.size()) + ") " +
                "ORDER BY l." + LinkDbHelper.COLUMN_TIMESTAMP + " DESC";

        String[] selectionArgs = tags.toArray(new String[0]);
        Cursor cursor = database.rawQuery(query, selectionArgs);

        if (cursor.moveToFirst()) {
            do {
                LinkItem item = createLinkItemFromCursor(cursor);
                links.add(item);
            } while (cursor.moveToNext());
        }
        cursor.close();
        return links;
    }

    public List<LinkItem> getPinnedLinks() {
        List<LinkItem> pinnedLinks = new ArrayList<>();
        SQLiteDatabase db = database;

        Log.d("LinkDao", "获取置顶链接");
        Cursor cursor = db.query(LinkDbHelper.TABLE_LINKS, null, "is_pinned = 1", null,
                null, null, "timestamp DESC");

        Log.d("LinkDao", "找到 " + cursor.getCount() + " 个置顶链接");
        if (cursor.moveToFirst()) {
            do {
                LinkItem item = cursorToLinkItem(cursor);
                List<String> tags = getLinkTags(item.getId());
                for (String tag : tags) {
                    item.addTag(tag);
                }
                pinnedLinks.add(item);
            } while (cursor.moveToNext());
        }
        cursor.close();

        return pinnedLinks;
    }



    public void ___________________________________(){}
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////
    ///////////////////////////////////////////////////////////////////////////////////////////////





    // 获取链接的所有标签
    public List<String> getLinkTags(long linkId) {
        List<String> tags = new ArrayList<>();
        String query = "SELECT " + LinkDbHelper.COLUMN_TAG_NAME +
                " FROM " + LinkDbHelper.TABLE_TAGS +
                " JOIN " + LinkDbHelper.TABLE_LINK_TAGS +
                " ON " + LinkDbHelper.TABLE_TAGS + "." + LinkDbHelper.COLUMN_TAG_ID +
                " = " + LinkDbHelper.TABLE_LINK_TAGS + "." + LinkDbHelper.COLUMN_TAG_ID_REF +
                " WHERE " + LinkDbHelper.COLUMN_LINK_ID + " = ?";
        
        Cursor cursor = database.rawQuery(query, new String[]{String.valueOf(linkId)});
        if (cursor.moveToFirst()) {
            do {
                tags.add(cursor.getString(0));
            } while (cursor.moveToNext());
        }
        cursor.close();
        return tags;
    }

    // 获取所有标签
    public List<String> getAllTags() {
        List<String> tags = new ArrayList<>();
        Log.d("LinkDao", "Getting all tags");
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_TAGS,
                new String[]{LinkDbHelper.COLUMN_TAG_NAME},
                null, null, null, null, null);
        
        Log.d("LinkDao", "Cursor count: " + cursor.getCount());
        if (cursor.moveToFirst()) {
            do {
                String tag = cursor.getString(0);
                Log.d("LinkDao", "Found tag: " + tag);
                tags.add(tag);
            } while (cursor.moveToNext());
        }
        cursor.close();
        return tags;
    }

    public void updateLinkTags(LinkItem item) {
        // 先删除该链接的所有标签
        database.delete(
                LinkDbHelper.TABLE_LINK_TAGS,
                LinkDbHelper.COLUMN_LINK_ID + " = ?",
                new String[]{String.valueOf(item.getId())}
        );

        // 重新添加所有标签
        for (String tagName : item.getTags()) {
            // 先确保标签存在
            long tagId = getOrCreateTag(tagName);
            // 添加链接-标签关联
            addTagToLink(item.getId(), tagId);
        }
    }

    private long getOrCreateTag(String tagName) {
        // 查找标签是否存在
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_TAGS,
                new String[]{LinkDbHelper.COLUMN_TAG_ID},
                LinkDbHelper.COLUMN_TAG_NAME + " = ?",
                new String[]{tagName},
                null, null, null
        );

        if (cursor.moveToFirst()) {
            long tagId = cursor.getLong(0);
            cursor.close();
            return tagId;
        }

        // 如果标签不存在，创建新标签
        cursor.close();
        return addTag(tagName);
    }

    // 添加标签
    public long addTag(String tagName) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TAG_NAME, tagName);
        return database.insert(LinkDbHelper.TABLE_TAGS, null, values);
    }


    /**
     * 删除标签及其所有关联
     * @param tag 要删除的标签名
     */
    public void deleteTag(String tag) {
        SQLiteDatabase db = database;
        db.beginTransaction();
        
        try {
            // 1. 先查询标签ID
            long tagId = -1;
            Cursor cursor = db.query(
                    LinkDbHelper.TABLE_TAGS,
                    new String[]{LinkDbHelper.COLUMN_TAG_ID},
                    LinkDbHelper.COLUMN_TAG_NAME + " = ?",
                    new String[]{tag},
                    null, null, null
            );
            
            if (cursor.moveToFirst()) {
                tagId = cursor.getLong(0);
            }
            cursor.close();
            
            if (tagId != -1) {
                // 2. 删除链接-标签关联表中的记录
                Log.d("LinkDao", "删除标签关联: tagId=" + tagId);
                int linkTagsDeleted = db.delete(
                        LinkDbHelper.TABLE_LINK_TAGS,
                        LinkDbHelper.COLUMN_TAG_ID_REF + " = ?",
                        new String[]{String.valueOf(tagId)}
                );
                Log.d("LinkDao", "已删除" + linkTagsDeleted + "条关联记录");
                
                // 3. 最后删除标签本身
                int tagsDeleted = db.delete(
                        LinkDbHelper.TABLE_TAGS,
                        LinkDbHelper.COLUMN_TAG_ID + " = ?",
                        new String[]{String.valueOf(tagId)}
                );
                Log.d("LinkDao", "已删除" + tagsDeleted + "个标签");
            } else {
                Log.w("LinkDao", "未找到标签: " + tag);
            }
            
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e("LinkDao", "删除标签时出错: " + e.getMessage(), e);
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 删除标签及其所有关联,并且删除只有这个标签的链接。
     *
     * <p>返回被级联删除的链接快照(删除前状态),供调用方补发 links delete 事件
     * 同步到其它设备 —— 墓碑机制下,对端晚到的 create/update 才不会复活这些链接。</p>
     *
     * @param tag 要删除的标签名
     * @return 被级联删除的链接列表(删除前快照);标签不存在/出错时返回空列表
     */
    public List<LinkItem> deleteTagWithLinks(String tag) {
        List<LinkItem> deletedLinks = new ArrayList<>();
        SQLiteDatabase db = database;
        db.beginTransaction();
        
        try {
            // 1. 先查询标签ID
            long tagId = -1;
            Cursor cursor = db.query(
                    LinkDbHelper.TABLE_TAGS,
                    new String[]{LinkDbHelper.COLUMN_TAG_ID},
                    LinkDbHelper.COLUMN_TAG_NAME + " = ?",
                    new String[]{tag},
                    null, null, null
            );
            
            if (cursor.moveToFirst()) {
                tagId = cursor.getLong(0);
            }
            cursor.close();
            
            if (tagId != -1) {
                // 2. 查找只有这一个标签的链接
                // 首先找到所有有这个标签的链接ID
                String findLinksQuery = "SELECT " + LinkDbHelper.COLUMN_LINK_ID +
                                       " FROM " + LinkDbHelper.TABLE_LINK_TAGS + 
                                       " WHERE " + LinkDbHelper.COLUMN_TAG_ID_REF + " = ?";
                
                Cursor linksCursor = db.rawQuery(findLinksQuery, new String[]{String.valueOf(tagId)});
                
                // 保存要删除的链接ID列表
                List<Long> linksToDelete = new ArrayList<>();
                
                while (linksCursor.moveToNext()) {
                    long linkId = linksCursor.getLong(0);
                    
                    // 检查这个链接是否只有这一个标签
                    String countTagsQuery = "SELECT COUNT(*) FROM " + LinkDbHelper.TABLE_LINK_TAGS + 
                                           " WHERE " + LinkDbHelper.COLUMN_LINK_ID + " = ?";
                    
                    Cursor tagCountCursor = db.rawQuery(countTagsQuery, new String[]{String.valueOf(linkId)});
                    
                    if (tagCountCursor.moveToFirst() && tagCountCursor.getInt(0) <= 1) {
                        // 链接只有这一个标签，加入待删除列表
                        linksToDelete.add(linkId);
                    }
                    
                    tagCountCursor.close();
                }
                linksCursor.close();
                
                // 3. 删除只有一个标签的链接(先取删除前快照,供补发 delete 事件)
                for (long linkId : linksToDelete) {
                    Log.d("LinkDao", "删除仅有此标签的链接: linkId=" + linkId);
                    LinkItem snap = getLinkById(linkId);
                    if (snap != null) {
                        deletedLinks.add(snap);
                    }
                    db.delete(
                            LinkDbHelper.TABLE_LINKS,
                            LinkDbHelper.COLUMN_ID + " = ?",
                            new String[]{String.valueOf(linkId)}
                    );
                }
                
                // 4. 删除链接-标签关联
                int linkTagsDeleted = db.delete(
                        LinkDbHelper.TABLE_LINK_TAGS,
                        LinkDbHelper.COLUMN_TAG_ID_REF + " = ?",
                        new String[]{String.valueOf(tagId)}
                );
                Log.d("LinkDao", "已删除" + linkTagsDeleted + "条标签关联");
                
                // 5. 删除标签本身
                int tagsDeleted = db.delete(
                        LinkDbHelper.TABLE_TAGS,
                        LinkDbHelper.COLUMN_TAG_ID + " = ?",
                        new String[]{String.valueOf(tagId)}
                );
                Log.d("LinkDao", "已删除标签: " + tag);
            } else {
                Log.w("LinkDao", "未找到标签: " + tag);
            }
            
            db.setTransactionSuccessful();
        } catch (Exception e) {
            Log.e("LinkDao", "删除标签及链接时出错: " + e.getMessage(), e);
            deletedLinks.clear(); // 事务失败,快照不可信
        } finally {
            db.endTransaction();
        }
        return deletedLinks;
    }


    /**
     * 获取某个标签下的所有链接 ID(纯查询,不改 schema)。
     *
     * @param tag 标签名
     * @return 链接 ID 列表;标签不存在时返回空列表
     */
    public List<Long> getLinkIdsByTag(String tag) {
        List<Long> ids = new ArrayList<>();
        if (tag == null || tag.isEmpty()) {
            return ids;
        }
        Cursor cursor = database.rawQuery(
            "SELECT " + LinkDbHelper.COLUMN_LINK_ID +
            " FROM " + LinkDbHelper.TABLE_LINK_TAGS +
            " WHERE " + LinkDbHelper.COLUMN_TAG_ID_REF +
            " = (SELECT " + LinkDbHelper.COLUMN_TAG_ID +
            " FROM " + LinkDbHelper.TABLE_TAGS +
            " WHERE " + LinkDbHelper.COLUMN_TAG_NAME + " = ?)",
            new String[]{tag});
        try {
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0));
            }
        } finally {
            cursor.close();
        }
        return ids;
    }

    /**
     * 合并标签:把 source 标签下的所有链接关联搬到 target 标签下,然后删除 source 标签。
     *
     * <p>用 {@code INSERT OR IGNORE ... SELECT} 搬关联:{@code link_tags} 的主键是
     * {@code (link_id, tag_id_ref)},已同时挂着 target 的链接会主键冲突 → IGNORE
     * 自动跳过,不会产生重复关联。</p>
     *
     * <p>整个操作在一个事务里完成:要么全搬完 + 删掉 source,要么全不动。</p>
     *
     * @param source 要被合并掉的标签名
     * @param target 目标标签名(不存在会自动创建)
     * @return 被搬走的关联条数(= source 原有的关联数);参数非法时返回 0
     */
    public int mergeTag(String source, String target) {
        if (source == null || target == null
                || source.isEmpty() || target.isEmpty()
                || source.equals(target)) {
            return 0;
        }
        SQLiteDatabase db = database;
        db.beginTransaction();
        try {
            long sourceId = getTagIdByName(source);
            if (sourceId == -1L) {
                Log.w("LinkDao", "合并标签:未找到源标签 " + source);
                db.setTransactionSuccessful();
                return 0;
            }
            long targetId = getOrCreateTag(target);
            // 搬移关联:INSERT OR IGNORE ... SELECT(主键冲突自动跳过,不产生重复关联)
            db.execSQL("INSERT OR IGNORE INTO " + LinkDbHelper.TABLE_LINK_TAGS +
                    " (" + LinkDbHelper.COLUMN_LINK_ID + ", " + LinkDbHelper.COLUMN_TAG_ID_REF + ")" +
                    " SELECT " + LinkDbHelper.COLUMN_LINK_ID + ", ?" +
                    " FROM " + LinkDbHelper.TABLE_LINK_TAGS +
                    " WHERE " + LinkDbHelper.COLUMN_TAG_ID_REF + " = ?",
                    new Object[]{targetId, sourceId});
            int movedCount = countLinksOfTag(sourceId);
            db.delete(LinkDbHelper.TABLE_LINK_TAGS,
                    LinkDbHelper.COLUMN_TAG_ID_REF + " = ?",
                    new String[]{String.valueOf(sourceId)});
            db.delete(LinkDbHelper.TABLE_TAGS,
                    LinkDbHelper.COLUMN_TAG_ID + " = ?",
                    new String[]{String.valueOf(sourceId)});
            Log.d("LinkDao", "合并标签 " + source + " -> " + target + ",搬走 " + movedCount + " 条");
            db.setTransactionSuccessful();
            return movedCount;
        } catch (Exception e) {
            Log.e("LinkDao", "合并标签时出错: " + e.getMessage(), e);
            return 0;
        } finally {
            db.endTransaction();
        }
    }

    /** 统计某标签下的关联条数。 */
    private int countLinksOfTag(long tagId) {
        Cursor cursor = database.rawQuery(
            "SELECT COUNT(*) FROM " + LinkDbHelper.TABLE_LINK_TAGS +
            " WHERE " + LinkDbHelper.COLUMN_TAG_ID_REF + " = ?",
            new String[]{String.valueOf(tagId)});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    // 私有方法：使用ID添加标签
    private void addTagToLink(long linkId, long tagId) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_LINK_ID, linkId);
        values.put(LinkDbHelper.COLUMN_TAG_ID_REF, tagId);
        database.insert(LinkDbHelper.TABLE_LINK_TAGS, null, values);
    }

    // 公开方法：使用标签名称添加标签
    public void addTagToLink(long linkId, String tagName) {
        // 先确保标签存在，并获取标签ID
        long tagId = getOrCreateTag(tagName);
        // 添加链接-标签关联
        addTagToLink(linkId, tagId);
    }

    public void __________________________________(){}

    // 辅助方法：从游标创建 LinkItem 对象
    private LinkItem createLinkItemFromCursor(Cursor cursor) {
        long id = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ID));
        String title = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE));
        String url = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_URL));
        String summary = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SUMMARY));
        String remark = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_REMARK));
        String sourceApp = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SOURCE_APP));
        String originalIntent = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ORIGINAL_INTENT));
        String targetActivity = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TARGET_ACTIVITY));
        long timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TIMESTAMP));
        int clickCount = cursor.getInt(cursor.getColumnIndexOrThrow("click_count"));  // 读取 click_count 字段

        // mark
        LinkItem item = new LinkItem(title, url, sourceApp, originalIntent, targetActivity, timestamp);
        item.setId(id);
        item.setSummary(summary);
        item.setRemark(remark); // 数据库里写的备注优先于 URL 抽出的默认空备注
        item.setClickCount(clickCount);

        // 加载该链接的标签
        List<String> tags = getLinkTags(id);
        for (String tag : tags) {
            item.addTag(tag);
        }

        return item;
    }

    /**
     * Get a single LinkItem by its id.
     * Returns null if not found.
     */
    public LinkItem getLinkById(long linkId) {
        Cursor cursor = database.query(
                LinkDbHelper.TABLE_LINKS,
                null,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(linkId)},
                null, null, null, "1");
        try {
            if (cursor.moveToFirst()) {
                return createLinkItemFromCursor(cursor);
            }
            return null;
        } finally {
            cursor.close();
        }
    }

    private LinkItem cursorToLinkItem(Cursor cursor) {
        long id = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ID));
        String title = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TITLE));
        String url = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_URL));
        String summary = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SUMMARY));
        String sourceApp = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_SOURCE_APP));
        String originalIntent = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_ORIGINAL_INTENT));
        String targetActivity = cursor.getString(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TARGET_ACTIVITY));
        long timestamp = cursor.getLong(cursor.getColumnIndexOrThrow(LinkDbHelper.COLUMN_TIMESTAMP));
        boolean isPinned = cursor.getInt(cursor.getColumnIndexOrThrow("is_pinned")) == 1;
        int clickCount = cursor.getInt(cursor.getColumnIndexOrThrow("click_count"));  // 读取 click_count 字段


        LinkItem item = new LinkItem(title, url, sourceApp, originalIntent, targetActivity, timestamp);
        item.setId(id);
        item.setSummary(summary);
        item.setPinned(isPinned);
        item.setClickCount(clickCount);
        return item;
    }

    // 辅助方法：生成占位符
    private String makePlaceholders(int count) {
        if (count < 1) return "";
        StringBuilder sb = new StringBuilder(count * 2 - 1);
        sb.append("?");
        for (int i = 1; i < count; i++) {
            sb.append(",?");
        }
        return sb.toString();
    }



    public Map<String, Integer> getDailyStatistics() {
        Log.d(TAG, "getDailyStatistics: 开始查询每日统计数据");
        Map<String, Integer> statistics = new HashMap<>();
        Cursor cursor = null;
        try {
            String query = "SELECT date(timestamp/1000, 'unixepoch') as date, COUNT(*) as count " +
                          "FROM links GROUP BY date(timestamp/1000, 'unixepoch')";
            Log.d(TAG, "getDailyStatistics: SQL查询: " + query);
            cursor = database.rawQuery(query, null);
            
            Log.d(TAG, "getDailyStatistics: 查询结果行数: " + cursor.getCount());
            while (cursor.moveToNext()) {
                String date = cursor.getString(0);
                int count = cursor.getInt(1);
                Log.d(TAG, "getDailyStatistics: 统计数据: " + date + " -> " + count);
                statistics.put(date, count);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        Log.d(TAG, "getDailyStatistics: 统计完成，共 " + statistics.size() + " 条数据");
        return statistics;
    }

    public Cursor getClickStatistics(String period) {
        String query = "SELECT strftime('%Y-%m', datetime(timestamp/1000, 'unixepoch')) as period, " +
                "SUM(click_count) as total_clicks " +
                "FROM links " +
                "GROUP BY period " +
                "ORDER BY period DESC";
        
        if ("week".equals(period)) {
            query = "SELECT strftime('%Y-%W', datetime(timestamp/1000, 'unixepoch')) as period, " +
                    "SUM(click_count) as total_clicks " +
                    "FROM links " +
                    "GROUP BY period " +
                    "ORDER BY period DESC";
        }
        
        return database.rawQuery(query, null);
    }

    /**
     * 获取所有标签及其使用次数（按配置的排序）
     * @return Map<String, Integer> 标签名称和使用次数的映射
     */
    public Map<String, Integer> getTagsWithCount() {
        return getTagsWithCount(Collections.emptySet());
    }

    /**
     * 获取所有标签及其使用次数(按配置的排序)。
     * <p>
     * 排序规则(优先级从高到低):
     * <ol>
     *   <li>按传入的 {@code pinnedTagNames} 顺序</li>
     *   <li>按 {@link #getTagOrder()} 顺序</li>
     *   <li>未在配置中的新标签,按 tag_id 升序</li>
     * </ol>
     * @param pinnedTagNames 必须置顶的 tag 名字集合(按期望顺序)。可为 null。
     */
    public Map<String, Integer> getTagsWithCount(Set<String> pinnedTagNames) {
        Map<String, Integer> tagCountMap = new LinkedHashMap<>();
        SQLiteDatabase db = database;

        // 0. 拿 pinnedTagNames 不可变副本(保持顺序)
        LinkedHashSet<String> pinned = (pinnedTagNames == null)
                ? new LinkedHashSet<>()
                : new LinkedHashSet<>(pinnedTagNames);

        // 1. 获取配置的排序
        List<Long> orderedTagIds = getTagOrder();
        Set<Long> orderedSet = new HashSet<>(orderedTagIds);

        // 2. 获取所有标签及计数(不排序)
        Map<Long, TagCountInfo> allTags = new HashMap<>();
        Map<String, Long> tagNameToId = new HashMap<>();
        Cursor cursor = db.rawQuery(
            "SELECT t." + LinkDbHelper.COLUMN_TAG_ID +
            ", t." + LinkDbHelper.COLUMN_TAG_NAME +
            ", COUNT(lt." + LinkDbHelper.COLUMN_LINK_ID + ") as count " +
            "FROM " + LinkDbHelper.TABLE_TAGS + " t " +
            "LEFT JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " lt " +
            "ON t." + LinkDbHelper.COLUMN_TAG_ID + " = lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " " +
            "GROUP BY t." + LinkDbHelper.COLUMN_TAG_ID + ", t." + LinkDbHelper.COLUMN_TAG_NAME, null);

        if (cursor.moveToFirst()) {
            do {
                long tagId = cursor.getLong(0);
                String tagName = cursor.getString(1);
                int count = cursor.getInt(2);
                // 显示所有标签，包括count为0的标签
                allTags.put(tagId, new TagCountInfo(tagName, count));
                tagNameToId.put(tagName, tagId);
            } while (cursor.moveToNext());
        }
        cursor.close();

        // 3. 先输出 pinned
        Set<String> emittedNames = new HashSet<>();
        for (String pinName : pinned) {
            Long pinId = tagNameToId.get(pinName);
            if (pinId != null) {
                TagCountInfo info = allTags.get(pinId);
                if (info != null) {
                    tagCountMap.put(info.name, info.count);
                    emittedNames.add(info.name);
                }
            }
            // 找不到的 pinName(已被删除的 tag) → 静默忽略
        }

        // 4. 按配置的顺序添加(剔除已在 pinned 输出的)
        for (Long tagId : orderedTagIds) {
            TagCountInfo info = allTags.get(tagId);
            if (info != null && !emittedNames.contains(info.name)) {
                tagCountMap.put(info.name, info.count);
                emittedNames.add(info.name);
            }
        }

        // 5. 添加未在配置中的新标签(按tag_id排序)
        List<Long> unorderedTagIds = new ArrayList<>();
        for (Long tagId : allTags.keySet()) {
            if (!orderedSet.contains(tagId)) {
                unorderedTagIds.add(tagId);
            }
        }
        Collections.sort(unorderedTagIds);
        for (Long tagId : unorderedTagIds) {
            TagCountInfo info = allTags.get(tagId);
            if (info != null && !emittedNames.contains(info.name)) {
                tagCountMap.put(info.name, info.count);
                emittedNames.add(info.name);
            }
        }

        return tagCountMap;
    }
    
    // 辅助类
    private static class TagCountInfo {
        String name;
        int count;
        TagCountInfo(String name, int count) {
            this.name = name;
            this.count = count;
        }
    }

    public void updateLinkRemark(long linkId, String remark) {
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_REMARK, remark);

        database.update(
                LinkDbHelper.TABLE_LINKS,
                values,
                LinkDbHelper.COLUMN_ID + " = ?",
                new String[]{String.valueOf(linkId)}
        );
        Log.d("LinkDao", "更新链接备注: linkId=" + linkId + ", remark is " + remark);
    }

    /**
     * 保存标签排序
     * @param tagIds 按排序顺序排列的标签ID列表
     */
    public void saveTagOrder(List<Long> tagIds) {
        try {
            JSONArray jsonArray = new JSONArray();
            for (Long tagId : tagIds) {
                jsonArray.put(tagId);
            }
            
            ContentValues values = new ContentValues();
            values.put(LinkDbHelper.COLUMN_CONFIG_KEY, "tag_order");
            values.put(LinkDbHelper.COLUMN_CONFIG_VALUE, jsonArray.toString());
            
            // 先删除，再插入（实现 INSERT OR REPLACE）
            database.delete(LinkDbHelper.TABLE_CONFIG,
                LinkDbHelper.COLUMN_CONFIG_KEY + " = ?",
                new String[]{"tag_order"});
            database.insert(LinkDbHelper.TABLE_CONFIG, null, values);
            
            Log.d("LinkDao", "保存标签排序: " + tagIds.size() + " 个标签");
        } catch (Exception e) {
            Log.e("LinkDao", "保存标签排序失败", e);
        }
    }

    /**
     * 获取标签排序
     * @return 按排序顺序排列的标签ID列表，如果不存在则返回空列表
     */
    public List<Long> getTagOrder() {
        List<Long> tagIds = new ArrayList<>();
        Cursor cursor = database.query(
            LinkDbHelper.TABLE_CONFIG,
            new String[]{LinkDbHelper.COLUMN_CONFIG_VALUE},
            LinkDbHelper.COLUMN_CONFIG_KEY + " = ?",
            new String[]{"tag_order"},
            null, null, null);
        
        if (cursor.moveToFirst()) {
            try {
                String value = cursor.getString(0);
                JSONArray jsonArray = new JSONArray(value);
                for (int i = 0; i < jsonArray.length(); i++) {
                    tagIds.add(jsonArray.getLong(i));
                }
                Log.d("LinkDao", "获取标签排序: " + tagIds.size() + " 个标签");
            } catch (JSONException e) {
                Log.e("LinkDao", "解析标签排序失败", e);
            }
        }
        cursor.close();
        return tagIds;
    }

    /**
     * 根据标签ID获取标签名称
     */
    public String getTagNameById(long tagId) {
        Cursor cursor = database.query(
            LinkDbHelper.TABLE_TAGS,
            new String[]{LinkDbHelper.COLUMN_TAG_NAME},
            LinkDbHelper.COLUMN_TAG_ID + " = ?",
            new String[]{String.valueOf(tagId)},
            null, null, null);
        
        String tagName = null;
        if (cursor.moveToFirst()) {
            tagName = cursor.getString(0);
        }
        cursor.close();
        return tagName;
    }

    /**
     * 根据标签名称获取标签ID
     */
    public long getTagIdByName(String tagName) {
        Cursor cursor = database.query(
            LinkDbHelper.TABLE_TAGS,
            new String[]{LinkDbHelper.COLUMN_TAG_ID},
            LinkDbHelper.COLUMN_TAG_NAME + " = ?",
            new String[]{tagName},
            null, null, null);
        
        long tagId = -1;
        if (cursor.moveToFirst()) {
            tagId = cursor.getLong(0);
        }
        cursor.close();
        return tagId;
    }

    // ==================== 猜你喜欢：兴趣权重与候选 ====================
    //
    // 2026-11-30 重做（docs/261130-solution-猜你喜欢加载顺序-v1.0.md）：
    // 旧实现（getForYouCandidates + getForYouDomainCandidates）有两个致命问题 ——
    //  ① 只 JOIN 标签 → 无标签链接整个排除在推荐之外（库里大量链接没标签）；
    //  ② 域名兜底几乎全是 0 分 → 实际退化成"按保存时间倒序的最近链接"。
    // 新实现：标签权重 + 标题关键词权重（标题结合标签），打分在 Java 侧做。

    /**
     * 标签兴趣权重：最近 since 毫秒内，被读过的链接所带标签的阅读次数。
     *
     * <p>只统计「历史 URL 能对上 links 表」的记录 —— 被删掉的链接不该贡献权重。</p>
     *
     * @return tagName → 阅读次数；无历史时返回空 map
     */
    public Map<String, Integer> getForYouTagWeights(long since) {
        Map<String, Integer> weights = new HashMap<>();
        String query = "SELECT ht." + LinkDbHelper.COLUMN_TAG_NAME + " AS name, COUNT(*) AS cnt " +
                "FROM " + LinkDbHelper.TABLE_LINKS_HISTORY + " h " +
                "JOIN " + LinkDbHelper.TABLE_LINKS + " hl ON h." + LinkDbHelper.COLUMN_URL + " = hl." + LinkDbHelper.COLUMN_URL + " " +
                "JOIN " + LinkDbHelper.TABLE_LINK_TAGS + " hlt ON hl." + LinkDbHelper.COLUMN_ID + " = hlt." + LinkDbHelper.COLUMN_LINK_ID + " " +
                "JOIN " + LinkDbHelper.TABLE_TAGS + " ht ON hlt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = ht." + LinkDbHelper.COLUMN_TAG_ID + " " +
                "WHERE h." + LinkDbHelper.COLUMN_VISITED_AT + " >= ? " +
                "GROUP BY ht." + LinkDbHelper.COLUMN_TAG_NAME;
        Cursor cursor = database.rawQuery(query, new String[]{String.valueOf(since)});
        try {
            while (cursor.moveToNext()) {
                weights.put(cursor.getString(0), cursor.getInt(1));
            }
        } finally {
            cursor.close();
        }
        return weights;
    }

    /**
     * 标题关键词权重的原料：最近 since 毫秒内读过的标题及其次数。
     *
     * <p>关键词本身在 Java 侧由 {@code TitleKeywords} 抽取（bigram 口径），
     * SQL 只负责把「标题 → 次数」聚合出来，不做分词。</p>
     *
     * @param limit 最多取多少个不同标题（按次数降序），防止历史表巨大时全量进内存
     * @return title → 次数
     */
    public Map<String, Integer> getForYouHistoryTitleCounts(long since, int limit) {
        Map<String, Integer> counts = new HashMap<>();
        String query = "SELECT " + LinkDbHelper.COLUMN_TITLE + " AS title, COUNT(*) AS cnt " +
                "FROM " + LinkDbHelper.TABLE_LINKS_HISTORY + " " +
                "WHERE " + LinkDbHelper.COLUMN_VISITED_AT + " >= ? " +
                "AND " + LinkDbHelper.COLUMN_TITLE + " IS NOT NULL " +
                "AND " + LinkDbHelper.COLUMN_TITLE + " != '' " +
                "GROUP BY " + LinkDbHelper.COLUMN_TITLE + " " +
                "ORDER BY cnt DESC " +
                "LIMIT ?";
        Cursor cursor = database.rawQuery(query, new String[]{String.valueOf(since), String.valueOf(limit)});
        try {
            while (cursor.moveToNext()) {
                counts.put(cursor.getString(0), cursor.getInt(1));
            }
        } finally {
            cursor.close();
        }
        return counts;
    }

    /**
     * 未读链接分页扫描（猜你喜欢的候选池原料）。
     *
     * <p>「未读」= URL 不在 links_history 里。返回列：0=_id, 1=title。</p>
     *
     * <p>按 timestamp DESC 扫描 —— 有索引（idx_links_timestamp），
     * 配合分页避免一次性加载全库（AGENTS.md 第六条）。</p>
     */
    public Cursor getUnreadLinksPage(int offset, int limit) {
        String query = "SELECT l." + LinkDbHelper.COLUMN_ID + " AS _id, l." + LinkDbHelper.COLUMN_TITLE + " AS title " +
                "FROM " + LinkDbHelper.TABLE_LINKS + " l " +
                "WHERE NOT EXISTS (SELECT 1 FROM " + LinkDbHelper.TABLE_LINKS_HISTORY + " x " +
                "WHERE x." + LinkDbHelper.COLUMN_URL + " = l." + LinkDbHelper.COLUMN_URL + ") " +
                "ORDER BY l." + LinkDbHelper.COLUMN_TIMESTAMP + " DESC " +
                "LIMIT ? OFFSET ?";
        return database.rawQuery(query, new String[]{String.valueOf(limit), String.valueOf(offset)});
    }

    /**
     * 批量取一批链接的标签（避免逐条查 —— 扫描候选池时每条都查会 N+1）。
     *
     * @param linkIds 链接 id 集合
     * @return linkId → 标签名列表；没有标签的 id 不出现在结果里
     */
    public Map<Long, List<String>> getTagsByLinkIds(Collection<Long> linkIds) {
        Map<Long, List<String>> result = new HashMap<>();
        if (linkIds == null || linkIds.isEmpty()) return result;
        StringBuilder placeholders = new StringBuilder();
        List<String> args = new ArrayList<>();
        int i = 0;
        for (Long id : linkIds) {
            if (id == null) continue;
            if (i > 0) placeholders.append(',');
            placeholders.append('?');
            args.add(String.valueOf(id));
            i++;
        }
        if (i == 0) return result;
        String query = "SELECT lt." + LinkDbHelper.COLUMN_LINK_ID + " AS link_id, " +
                "t." + LinkDbHelper.COLUMN_TAG_NAME + " AS name " +
                "FROM " + LinkDbHelper.TABLE_LINK_TAGS + " lt " +
                "JOIN " + LinkDbHelper.TABLE_TAGS + " t " +
                "ON lt." + LinkDbHelper.COLUMN_TAG_ID_REF + " = t." + LinkDbHelper.COLUMN_TAG_ID + " " +
                "WHERE lt." + LinkDbHelper.COLUMN_LINK_ID + " IN (" + placeholders + ")";
        Cursor cursor = database.rawQuery(query, args.toArray(new String[0]));
        try {
            while (cursor.moveToNext()) {
                long linkId = cursor.getLong(0);
                List<String> tags = result.get(linkId);
                if (tags == null) {
                    tags = new ArrayList<>();
                    result.put(linkId, tags);
                }
                tags.add(cursor.getString(1));
            }
        } finally {
            cursor.close();
        }
        return result;
    }


    // ==================== 跨端同步：按 URL 定位 / 去重 ====================
    //
    // 同步的 entity_id 是 URL（不是自增 _id）—— 自增 id 在两台设备上必然
    // 碰撞（各自从 1 开始）。所以折叠远端事件时按 URL 找本地行。

    /**
     * 按 URL 取本地链接（带标签）。
     *
     * @param url 链接 URL
     * @return 本地链接；不存在返回 null
     */
    public LinkItem getLinkByUrl(String url) {
        if (url == null || url.isEmpty()) return null;
        Cursor cursor = null;
        try {
            cursor = database.query(
                    LinkDbHelper.TABLE_LINKS,
                    null,
                    LinkDbHelper.COLUMN_URL + " = ?",
                    new String[]{url}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                LinkItem item = createLinkItemFromCursor(cursor);
                List<String> tags = getLinkTags(item.getId());
                for (String t : tags) {
                    item.addTag(t);
                }
                return item;
            }
        } catch (Exception e) {
            Log.e("LinkDao", "getLinkByUrl failed url=" + url, e);
        } finally {
            if (cursor != null) cursor.close();
        }
        return null;
    }

    /**
     * 按 URL 写入/更新一条链接 —— 同步折叠用。
     *
     * <p>URL 已存在就更新那条，不存在就新增。Android 端 links.url 没有
     * UNIQUE 约束（历史数据可能有重复 URL），所以这里手工处理「找到哪条
     * 就更新哪条」，并由 {@link #dedupeByUrlKeepingNewest(String)} 收敛重复。</p>
     *
     * <p><b>不产生同步事件</b> —— 调用方在远端折叠作用域内调用，否则会
     * 造成「拉取 → 落库 → 记事件 → 推回服务端」的无限回环。</p>
     *
     * @param item 链接（只写共有字段 + 本地独有字段）
     * @return 本地 link id；失败返回 -1
     */
    public long upsertByUrl(LinkItem item) {
        if (item == null || item.getUrl() == null || item.getUrl().isEmpty()) {
            return -1L;
        }
        Long existingId = getLinkIdByUrl(item.getUrl());
        ContentValues values = new ContentValues();
        values.put(LinkDbHelper.COLUMN_TITLE, item.getTitle());
        values.put(LinkDbHelper.COLUMN_URL, item.getUrl());
        values.put(LinkDbHelper.COLUMN_TIMESTAMP, item.getTimestamp());
        values.put("is_pinned", item.isPinned() ? 1 : 0);

        long linkId;
        if (existingId != null) {
            linkId = existingId;
            // 更新已有行时**只写同步字段**。
            // source_app / original_intent / target_activity / remark /
            // summary / click_count 是 Android 本地独有的 —— 远端折叠来的
            // item 这些字段是空的，全量写会把本地数据冲掉。
            database.update(LinkDbHelper.TABLE_LINKS, values,
                    LinkDbHelper.COLUMN_ID + " = ?",
                    new String[]{String.valueOf(linkId)});
        } else {
            // 新增行：本地独有字段用 item 里的值（首次插入时它们有值）
            values.put(LinkDbHelper.COLUMN_SOURCE_APP, item.getSourceApp());
            values.put(LinkDbHelper.COLUMN_ORIGINAL_INTENT, item.getOriginalIntent());
            values.put(LinkDbHelper.COLUMN_TARGET_ACTIVITY, item.getTargetActivity());
            values.put(LinkDbHelper.COLUMN_REMARK, item.getRemark());
            values.put(LinkDbHelper.COLUMN_SUMMARY, item.getSummary());
            values.put("click_count", item.getClickCount());
            linkId = database.insert(LinkDbHelper.TABLE_LINKS, null, values);
            if (linkId <= 0) return -1L;
        }
        item.setId(linkId);
        updateLinkTags(item);
        return linkId;
    }

    /**
     * 同一个 URL 有多行时：保留 timestamp 最新的那条，其余删掉。
     *
     * <p>Android 端 links.url 没有 UNIQUE 约束，历史数据 / 异常路径可能留下
     * 重复行。两端必须收敛到「一条 URL 一条记录」，否则同一条链接会被折叠
     * 多次。</p>
     *
     * <p>保留规则：timestamp 最新的那条全量保留，其余删除。</p>
     *
     * @param url 链接 URL
     * @return 删除的行数；无重复返回 0
     */
    public int dedupeByUrlKeepingNewest(String url) {
        if (url == null || url.isEmpty()) return 0;
        List<LinkItem> matches = getLinksByUrl(url);
        if (matches.size() <= 1) return 0;

        LinkItem newest = matches.get(0);
        for (LinkItem candidate : matches) {
            if (candidate.getTimestamp() > newest.getTimestamp()) {
                newest = candidate;
            }
        }
        int deleted = 0;
        for (LinkItem m : matches) {
            if (m.getId() == newest.getId()) continue;
            if (deleteLink(m.getId())) {
                deleted++;
            }
        }
        if (deleted > 0) {
            Log.d("LinkDao", "dedupe url kept id=" + newest.getId() + " deleted=" + deleted);
        }
        return deleted;
    }

    /**
     * 取出所有 URL 等于给定值的链接行。
     *
     * @param url 链接 URL
     * @return 匹配的链接列表（可能多条）
     */
    public List<LinkItem> getLinksByUrl(String url) {
        List<LinkItem> out = new ArrayList<>();
        if (url == null || url.isEmpty()) return out;
        Cursor cursor = null;
        try {
            cursor = database.query(
                    LinkDbHelper.TABLE_LINKS,
                    null,
                    LinkDbHelper.COLUMN_URL + " = ?",
                    new String[]{url}, null, null, null);
            while (cursor != null && cursor.moveToNext()) {
                LinkItem item = createLinkItemFromCursor(cursor);
                List<String> tags = getLinkTags(item.getId());
                for (String t : tags) {
                    item.addTag(t);
                }
                out.add(item);
            }
        } catch (Exception e) {
            Log.e("LinkDao", "getLinksByUrl failed url=" + url, e);
        } finally {
            if (cursor != null) cursor.close();
        }
        return out;
    }

    /** 按 URL 删除所有匹配行 —— 同步折叠的 delete（tombstone）用。 */
    public int deleteLinksByUrl(String url) {
        if (url == null || url.isEmpty()) return 0;
        int n = database.delete(
                LinkDbHelper.TABLE_LINKS,
                LinkDbHelper.COLUMN_URL + " = ?",
                new String[]{url});
        if (n > 0) {
            Log.d("LinkDao", "deleteLinksByUrl deleted=" + n);
        }
        return n;
    }

} 