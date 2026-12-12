package person.notfresh.readingshare.ui.settings;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.List;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.ui.Dropdown;
import person.notfresh.readingshare.core.model.Subject;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.LinkDao;
import person.notfresh.readingshare.db.SubjectDao;
import person.notfresh.readingshare.model.ReaderSourceSpec;
import person.notfresh.readingshare.util.ReaderSourceStore;

/**
 * 设置页「阅读页数据来源」区块（2.3.19）。
 *
 * <p>为什么独立成类：SettingFragment 已经 970 行，再塞 150 行 UI 拉线只会让它更不可读。
 * 本类只负责"类型 + 参数"两个下拉的联动与持久化，读写全部走
 * {@link ReaderSourceStore}（单一真相源），自己不碰 SharedPreferences。</p>
 *
 * <p>2.3.19.4：两个下拉从裸 Spinner 换成 Material exposed dropdown
 * （{@link Dropdown}），与项目里既有的 TextInputLayout 输入框同一套视觉。</p>
 */
public final class ReaderSourceSectionBinder {

    /** 展示顺序 = 存储类型顺序，新增来源在这里加一项即可（TYPES 与 TYPE_LABELS 必须等长）。 */
    private static final String[] TYPES = {
            ReaderSourceSpec.TYPE_ALL,
            ReaderSourceSpec.TYPE_PINNED,
            ReaderSourceSpec.TYPE_TAG,
            ReaderSourceSpec.TYPE_SUBJECT,
            ReaderSourceSpec.TYPE_FOR_YOU
    };

    private static final int[] TYPE_LABELS = {
            R.string.reader_source_type_all,
            R.string.reader_source_type_pinned,
            R.string.reader_source_type_tag,
            R.string.reader_source_type_subject,
            R.string.reader_source_type_for_you
    };

    private ReaderSourceSectionBinder() {
        // utility class
    }

    public static void bind(Fragment host, View root) {
        ViewGroup container = sectionContainer(root);
        if (container == null) return;

        final Context ctx = host.requireContext();
        final Context app = ctx.getApplicationContext();

        final List<String> tags = loadTagNames(app);
        final List<String> subjectTitles = new ArrayList<>();
        final List<Long> subjectIds = new ArrayList<>();
        for (Subject subject : loadSubjects(app)) {
            subjectTitles.add(subject.getTitle());
            subjectIds.add(subject.getId());
        }

        container.addView(sectionTitle(ctx));

        final Dropdown typeDropdown = Dropdown.attach(ctx, container)
                .setHint(R.string.reader_source_hint_type);
        final Dropdown paramDropdown = Dropdown.attach(ctx, container)
                .setHint(R.string.reader_source_hint_param);

        List<String> typeLabels = new ArrayList<>(TYPE_LABELS.length);
        for (int labelRes : TYPE_LABELS) {
            typeLabels.add(ctx.getString(labelRes));
        }

        ReaderSourceSpec current = ReaderSourceStore.load(app);
        typeDropdown.setOptions(typeLabels, typeIndex(current.getType()));
        applyParamOptions(paramDropdown, current, tags, subjectTitles, subjectIds);

        typeDropdown.setOnSelected(position -> {
            ReaderSourceSpec next = specForType(TYPES[position], tags, subjectIds);
            ReaderSourceStore.save(app, next);
            if (!TYPES[position].equals(next.getType())) {
                // 该类型下没有任何可选项(没标签/没主题):不能"显示标签、实际存全部",把类型回滚并提示
                typeDropdown.setOptions(typeLabels, typeIndex(next.getType()));
                Toast.makeText(ctx, R.string.reader_source_no_options, Toast.LENGTH_SHORT).show();
            }
            applyParamOptions(paramDropdown, next, tags, subjectTitles, subjectIds);
        });

        paramDropdown.setOnSelected(position -> {
            ReaderSourceSpec spec = ReaderSourceStore.load(app);
            if (ReaderSourceSpec.TYPE_TAG.equals(spec.getType()) && position < tags.size()) {
                ReaderSourceStore.save(app, ReaderSourceSpec.tag(tags.get(position)));
            } else if (ReaderSourceSpec.TYPE_SUBJECT.equals(spec.getType()) && position < subjectIds.size()) {
                ReaderSourceStore.save(app, ReaderSourceSpec.subject(subjectIds.get(position)));
            }
        });
    }

    /** 参数下拉随类型切换：标签列表 / 主题列表 / 不适用则整块隐藏（不摆"（无需选择）"占位）。 */
    private static void applyParamOptions(Dropdown paramDropdown, ReaderSourceSpec spec,
                                          List<String> tags, List<String> subjectTitles,
                                          List<Long> subjectIds) {
        String type = spec == null ? ReaderSourceSpec.TYPE_ALL : spec.getType();
        if (ReaderSourceSpec.TYPE_TAG.equals(type)) {
            paramDropdown.setOptions(tags, Math.max(0, tags.indexOf(spec.getParam())));
        } else if (ReaderSourceSpec.TYPE_SUBJECT.equals(type)) {
            int index = subjectIds.indexOf(parseLong(spec.getParam()));
            paramDropdown.setOptions(subjectTitles, Math.max(0, index));
        } else {
            paramDropdown.setOptions(new ArrayList<>(), 0);
        }
    }

    private static ReaderSourceSpec specForType(String type, List<String> tags, List<Long> subjectIds) {
        if (ReaderSourceSpec.TYPE_TAG.equals(type)) {
            return tags.isEmpty() ? ReaderSourceSpec.all() : ReaderSourceSpec.tag(tags.get(0));
        }
        if (ReaderSourceSpec.TYPE_SUBJECT.equals(type)) {
            return subjectIds.isEmpty() ? ReaderSourceSpec.all() : ReaderSourceSpec.subject(subjectIds.get(0));
        }
        return new ReaderSourceSpec(type, "");
    }

    private static int typeIndex(String type) {
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equals(type)) return i;
        }
        return 0;
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (Exception e) {
            return -1L;
        }
    }

    private static List<String> loadTagNames(Context app) {
        try {
            return new LinkDao(DbConnection.get(app).writable()).getAllTags();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static List<Subject> loadSubjects(Context app) {
        try {
            return new SubjectDao(DbConnection.get(app).writable()).getAllSubjects();
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static TextView sectionTitle(Context ctx) {
        TextView title = new TextView(ctx);
        title.setText(R.string.reader_source_section_title);
        title.setTextSize(18f);
        int dp = (int) ctx.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 24 * dp;
        lp.bottomMargin = 8 * dp;
        title.setLayoutParams(lp);
        return title;
    }

    /**
     * 找到本区块的宿主容器。
     *
     * <p>2.8.7：改为取布局里预留的 {@code reader_source_host}（位于「选择默认启动页」
     * 正下方）。原来这里取的是 ScrollView 的根容器，本区块被 addView 追加到末尾，
     * 于是落在设置页最底部；改成专用宿主后位置由布局决定。</p>
     */
    private static ViewGroup sectionContainer(View root) {
        if (!(root instanceof ScrollView)) return null;
        View host = root.findViewById(R.id.reader_source_host);
        return host instanceof ViewGroup ? (ViewGroup) host : null;
    }
}
