package person.notfresh.readingshare.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * DocumentType 的扩展名判定与历史数据纠正规则单测。
 *
 * <p>纯 Java 逻辑，无 Android 依赖，可直接跑。</p>
 */
public class DocumentTypeTest {

    // ---------- fromFilePath：各图片扩展名都要判成 IMAGE ----------

    @Test
    public void image_extensions_map_to_image_type() {
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.jpg"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.jpeg"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.png"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.gif"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.webp"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("a.bmp"));
    }

    @Test
    public void image_detection_is_case_insensitive() {
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("PHOTO.JPG"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromFilePath("Photo.Png"));
    }

    @Test
    public void existing_types_keep_their_mapping() {
        assertEquals(DocumentType.PDF, DocumentType.fromFilePath("a.pdf"));
        assertEquals(DocumentType.LATEX, DocumentType.fromFilePath("a.tex"));
        assertEquals(DocumentType.MARKDOWN, DocumentType.fromFilePath("a.md"));
        assertEquals(DocumentType.TEXT, DocumentType.fromFilePath("a.txt"));
    }

    @Test
    public void unknown_extension_falls_back_to_text() {
        assertEquals(DocumentType.TEXT, DocumentType.fromFilePath("a.xyz"));
        assertEquals(DocumentType.TEXT, DocumentType.fromFilePath(null));
    }

    // ---------- resolve：只纠正 IMAGE，其余不动 ----------

    @Test
    public void resolve_corrects_legacy_text_row_holding_an_image() {
        assertEquals(DocumentType.IMAGE,
                DocumentType.resolve(DocumentType.TEXT, "/data/documents/image/20260101_120000_a.jpg"));
    }

    @Test
    public void resolve_leaves_non_image_rows_untouched() {
        assertEquals(DocumentType.TEXT,
                DocumentType.resolve(DocumentType.TEXT, "/data/documents/text/a.txt"));
        assertEquals(DocumentType.PDF,
                DocumentType.resolve(DocumentType.PDF, "/data/documents/pdf/a.pdf"));
    }

    @Test
    public void resolve_keeps_image_type_even_without_image_extension() {
        assertEquals(DocumentType.IMAGE,
                DocumentType.resolve(DocumentType.IMAGE, "/data/documents/image/no_extension"));
    }

    // ---------- fromString：老库里的枚举名仍要能读 ----------

    @Test
    public void from_string_reads_existing_stored_values() {
        assertEquals(DocumentType.PDF, DocumentType.fromString("PDF"));
        assertEquals(DocumentType.TEXT, DocumentType.fromString("TEXT"));
        assertEquals(DocumentType.IMAGE, DocumentType.fromString("IMAGE"));
        assertEquals(DocumentType.TEXT, DocumentType.fromString("garbage"));
    }

    // ---------- 扩展名元数据 ----------

    @Test
    public void image_type_exposes_all_its_extensions() {
        assertTrue(DocumentType.IMAGE.getExtensions().contains(".jpg"));
        assertTrue(DocumentType.IMAGE.getExtensions().contains(".webp"));
        assertEquals(6, DocumentType.IMAGE.getExtensions().size());
    }

    @Test
    public void primary_extension_is_stable_for_image_type() {
        // getExtension() 的返回值必须确定，不能随 set 迭代顺序漂移
        assertEquals(".jpg", DocumentType.IMAGE.getExtension());
    }
}
