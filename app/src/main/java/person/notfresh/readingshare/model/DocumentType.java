package person.notfresh.readingshare.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 文档类型枚举
 * 支持多种文档格式：PDF、LaTeX、Markdown、文本、图片等
 *
 * 扩展名 → 类型的判定只有这一处（fromFilePath），新增格式只改本枚举。
 */
public enum DocumentType {
    PDF("PDF", "application/pdf", ".pdf"),
    LATEX("LaTeX", "text/plain", ".tex"),
    MARKDOWN("Markdown", "text/markdown", ".md"),
    TEXT("文本", "text/plain", ".txt"),
    IMAGE("图片", "image/*", ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp");

    private final String displayName;
    private final String mimeType;
    private final List<String> extensions;

    DocumentType(String displayName, String mimeType, String... extensions) {
        this.displayName = displayName;
        this.mimeType = mimeType;
        this.extensions = Collections.unmodifiableList(Arrays.asList(extensions));
    }

    public String getDisplayName() {
        return displayName;
    }

    /**
     * 主扩展名（兼容旧调用方）。IMAGE 返回首个扩展名。
     */
    public String getExtension() {
        return extensions.get(0);
    }

    public String getMimeType() {
        return mimeType;
    }

    /**
     * 该类型支持的全部扩展名（含前导点，全小写）
     */
    public Set<String> getExtensions() {
        return new LinkedHashSet<>(extensions);
    }

    /**
     * 根据文件路径判断文档类型
     */
    public static DocumentType fromFilePath(String filePath) {
        if (filePath == null) {
            return TEXT;
        }
        String lowerPath = filePath.toLowerCase();
        for (DocumentType type : values()) {
            for (String ext : type.extensions) {
                if (lowerPath.endsWith(ext)) {
                    return type;
                }
            }
        }
        return TEXT; // 默认返回文本类型
    }

    /**
     * 根据类型名称获取枚举
     */
    public static DocumentType fromString(String typeName) {
        try {
            return valueOf(typeName.toUpperCase());
        } catch (IllegalArgumentException e) {
            return TEXT; // 默认返回文本类型
        }
    }

    /**
     * 纠正历史数据里的类型误判。
     *
     * 背景：图片格式是后加的，在它之前导入的图片在库里存的是 TEXT（fromFilePath 兜底）。
     * 这里按文件扩展名把这类行纠正回 IMAGE，让列表显示和实际打开方式一致。
     *
     * 只纠正 IMAGE —— 其它类型的既有判定不动（存量少改）。
     *
     * @param storedType 库里存的类型
     * @param filePath 文件路径
     * @return 纠正后的类型
     */
    public static DocumentType resolve(DocumentType storedType, String filePath) {
        if (storedType == IMAGE) {
            return IMAGE;
        }
        return fromFilePath(filePath) == IMAGE ? IMAGE : storedType;
    }
}
