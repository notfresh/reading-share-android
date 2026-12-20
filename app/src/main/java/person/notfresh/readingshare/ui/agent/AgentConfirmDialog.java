package person.notfresh.readingshare.ui.agent;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.agent.bridge.MainThreadConfirmGate;
import person.notfresh.readingshare.core.model.Subject;
import person.notfresh.readingshare.db.DbConnection;
import person.notfresh.readingshare.db.LinkDao;
import person.notfresh.readingshare.db.SubjectDao;
import person.notfresh.readingshare.model.LinkItem;

/**
 * 写操作确认弹窗 —— 把"agent 想干什么"用中文说清楚,让用户能判断。
 *
 * <p>**按钮放在布局里**(见 dialog_agent_confirm.xml 的注释):
 * AlertDialog 的默认按钮(setPositiveButton)点击即 dismiss,回调回来时
 * 宿主可能已 detach —— reading-share §30 踩过的坑。这里用普通 AlertDialog
 * + 布局内按钮,行为可控。</p>
 *
 * <p><b>链接一律显示标题</b>(用户拍板):link_id 对用户没有实际意义,
 * 弹窗里换成链接标题。文案规则见 {@link AgentToolDetail}。</p>
 */
public class AgentConfirmDialog implements MainThreadConfirmGate.ConfirmDialogPresenter {

    private final Context context;

    public AgentConfirmDialog(Context context) {
        this.context = context;
    }

    @Override
    public void present(String toolName, String argsJson, MainThreadConfirmGate.ConfirmResultCallback onResult) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_agent_confirm, null);
        TextView detail = view.findViewById(R.id.confirm_detail);
        detail.setText(buildDetail(toolName, argsJson));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(view)
                .setCancelable(true)
                .create();

        view.findViewById(R.id.confirm_ok).setOnClickListener(v -> {
            dialog.dismiss();
            onResult.onResult(null);   // null = 同意
        });
        view.findViewById(R.id.confirm_cancel).setOnClickListener(v -> {
            dialog.dismiss();
            onResult.onResult(context.getString(R.string.agent_confirm_rejected));
        });
        // 点外面/返回键 = 取消
        dialog.setOnCancelListener(d -> onResult.onResult(context.getString(R.string.agent_confirm_rejected)));

        dialog.show();
    }

    /**
     * 把工具名 + 参数拼成人能看懂的描述。
     *
     * <p>不直接展示原始 JSON —— 用户看到的是"给链接 42 添加标签「小红书」"
     * 这种句子,而不是 {@code {"link_id":42,"tag":"小红书"}}。</p>
     *
     * <p><b>link_id 换成链接标题</b>(用户拍板:显示 id 没实际作用)。
     * 查库在主线程做 —— 弹窗本来就在主线程,单行主键查询不卡。</p>
     */
    private String buildDetail(String toolName, String argsJson) {
        Map<String, String> params = parseArgs(argsJson);
        return AgentToolDetail.describe(toolName, params, resolveTitles(params));
    }

    /**
     * 把参数 JSON 拆成有序键值对 —— 解析失败就当空参数。
     *
     * <p>JSON 解析留在 UI 层(这里有 org.json),格式化规则在
     * {@link AgentToolDetail}(纯逻辑,可单测)。</p>
     */
    private Map<String, String> parseArgs(String argsJson) {
        Map<String, String> params = new LinkedHashMap<>();
        try {
            JSONObject args = new JSONObject(argsJson == null ? "{}" : argsJson);
            Iterator<String> keys = args.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                params.put(key, args.optString(key));
            }
        } catch (JSONException e) {
            android.util.Log.w("AgentConfirmDialog", "参数 JSON 解析失败", e);
        }
        return params;
    }

    /**
     * 查参数里各 id 参数对应的标题 —— link_id → 链接标题,subject_id → 主题标题。
     *
     * <p>查不到就不放进去(弹窗只显示 id)。查库失败不能让弹窗崩掉 ——
     * 确认流程挂了就等于 agent 写操作全废。</p>
     */
    private Map<String, String> resolveTitles(Map<String, String> params) {
        Map<String, String> titles = new LinkedHashMap<>();
        long linkId = AgentToolDetail.linkIdOf(params);
        if (linkId > 0) {
            String linkTitle = queryLinkTitle(linkId);
            if (linkTitle != null) {
                titles.put(AgentToolDetail.KEY_LINK_ID, linkTitle);
            }
        }
        long subjectId = AgentToolDetail.longParamOf(params, AgentToolDetail.KEY_SUBJECT_ID);
        if (subjectId > 0) {
            String subjectTitle = querySubjectTitle(subjectId);
            if (subjectTitle != null) {
                titles.put(AgentToolDetail.KEY_SUBJECT_ID, subjectTitle);
            }
        }
        return titles;
    }

    /** 查链接标题 —— 查不到返回 null。 */
    private String queryLinkTitle(long linkId) {
        try {
            LinkDao dao = new LinkDao(DbConnection.get(context).writable());
            LinkItem item = dao.getLinkById(linkId);
            if (item == null) {
                return null;
            }
            return AgentToolDetail.titleOrUntitled(item.getTitle());
        } catch (Exception e) {
            android.util.Log.w("AgentConfirmDialog", "查链接标题失败: id=" + linkId, e);
            return null;
        }
    }

    /** 查主题标题 —— 查不到返回 null。 */
    private String querySubjectTitle(long subjectId) {
        try {
            SubjectDao dao = new SubjectDao(DbConnection.get(context).writable());
            Subject subject = dao.getSubjectById(subjectId);
            if (subject == null) {
                return null;
            }
            return AgentToolDetail.titleOrUntitled(subject.getTitle());
        } catch (Exception e) {
            android.util.Log.w("AgentConfirmDialog", "查主题标题失败: id=" + subjectId, e);
            return null;
        }
    }
}
