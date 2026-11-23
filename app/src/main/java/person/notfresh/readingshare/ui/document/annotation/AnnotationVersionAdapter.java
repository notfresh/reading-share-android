package person.notfresh.readingshare.ui.document.annotation;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import person.notfresh.readingshare.R;
import person.notfresh.readingshare.model.AnnotationVersion;

/**
 * 版本条适配器：横向列出历史版本，当前版本高亮。
 */
public class AnnotationVersionAdapter extends RecyclerView.Adapter<AnnotationVersionAdapter.VersionViewHolder> {

    private final List<AnnotationVersion> versions = new ArrayList<>();
    private int currentVersion = 0;

    public interface OnVersionSelectedListener {
        void onVersionSelected(int versionNumber);
    }

    /** 长按版本条目（用来删版本） */
    public interface OnVersionLongPressListener {
        void onVersionLongPress(int versionNumber);
    }

    private OnVersionSelectedListener listener;
    private OnVersionLongPressListener longPressListener;

    public void setOnVersionSelectedListener(OnVersionSelectedListener listener) {
        this.listener = listener;
    }

    public void setOnVersionLongPressListener(OnVersionLongPressListener listener) {
        this.longPressListener = listener;
    }

    public void setVersions(List<AnnotationVersion> newVersions) {
        versions.clear();
        if (newVersions != null) {
            versions.addAll(newVersions);
        }
        notifyDataSetChanged();
    }

    public void setCurrentVersion(int versionNumber) {
        this.currentVersion = versionNumber;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VersionViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_annotation_version, parent, false);
        return new VersionViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull VersionViewHolder holder, int position) {
        holder.bind(versions.get(position));
    }

    @Override
    public int getItemCount() {
        return versions.size();
    }

    class VersionViewHolder extends RecyclerView.ViewHolder {
        TextView label;
        TextView time;

        VersionViewHolder(View view) {
            super(view);
            label = view.findViewById(R.id.version_label);
            time = view.findViewById(R.id.version_time);
        }

        void bind(AnnotationVersion version) {
            boolean isCurrent = version.getVersionNumber() == currentVersion;
            if (version.isOriginal()) {
                label.setText(R.string.doc_annotation_version_original);
            } else {
                label.setText(itemView.getContext().getString(
                        R.string.doc_annotation_version_format, version.getVersionNumber()));
            }
            label.setTextColor(isCurrent ? Color.parseColor("#FFD24D") : Color.WHITE);

            SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
            time.setText(format.format(new Date(version.getCreatedAt())));
            time.setTextColor(isCurrent ? Color.parseColor("#FFD24D") : Color.parseColor("#AAAAAA"));

            itemView.setOnClickListener(v -> {
                if (listener != null) {
                    listener.onVersionSelected(version.getVersionNumber());
                }
            });

            // 长按 = 删除该版本（原图版本不可删，不给长按反应）
            if (version.isOriginal()) {
                itemView.setOnLongClickListener(null);
            } else {
                itemView.setOnLongClickListener(v -> {
                    if (longPressListener != null) {
                        longPressListener.onVersionLongPress(version.getVersionNumber());
                    }
                    return true;
                });
            }
        }
    }
}
