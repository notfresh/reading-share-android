package person.notfresh.readingshare.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 标注版本链的序列化 / 反序列化单测。
 *
 * <p>用自写文本格式（不用 org.json —— JVM 单测里 org.json 是 stub 会抛 not mocked）。</p>
 */
public class AnnotationCodecTest {

    private static List<float[]> points(float... xy) {
        List<float[]> list = new ArrayList<>();
        for (int i = 0; i + 1 < xy.length; i += 2) {
            list.add(new float[]{xy[i], xy[i + 1]});
        }
        return list;
    }

    // ---------- 基本往返 ----------

    @Test
    public void round_trip_preserves_versions_and_strokes() {
        List<AnnotationVersion> versions = new ArrayList<>();
        versions.add(new AnnotationVersion(0, 1000L, null));
        versions.add(new AnnotationVersion(1, 2000L, Arrays.asList(
                new AnnotationStroke(AnnotationStroke.Shape.FREE, 0xFFFF0000, 6f,
                        points(10f, 20f, 30f, 40f, 50f, 60f)),
                new AnnotationStroke(AnnotationStroke.Shape.ELLIPSE, 0xFF00FF00, 8f,
                        points(1f, 2f, 30f, 40f)))));

        String encoded = AnnotationCodec.encode(versions);
        List<AnnotationVersion> decoded = AnnotationCodec.decode(encoded);

        assertEquals(2, decoded.size());
        assertEquals(0, decoded.get(0).getVersionNumber());
        assertTrue(decoded.get(0).isOriginal());
        assertEquals(1, decoded.get(1).getVersionNumber());
        assertEquals(2000L, decoded.get(1).getCreatedAt());
        assertEquals(2, decoded.get(1).getStrokes().size());

        AnnotationStroke free = decoded.get(1).getStrokes().get(0);
        assertEquals(AnnotationStroke.Shape.FREE, free.getShape());
        assertEquals(0xFFFF0000, free.getColor());
        assertEquals(6f, free.getStrokeWidth(), 0.01f);
        assertEquals(3, free.getPoints().size());
        assertEquals(10f, free.getPoints().get(0)[0], 0.01f);
        assertEquals(60f, free.getPoints().get(2)[1], 0.01f);

        AnnotationStroke ellipse = decoded.get(1).getStrokes().get(1);
        assertEquals(AnnotationStroke.Shape.ELLIPSE, ellipse.getShape());
        assertEquals(2, ellipse.getPoints().size());
        assertEquals(30f, ellipse.getPoints().get(1)[0], 0.01f);
    }

    @Test
    public void empty_input_yields_empty_list() {
        assertTrue(AnnotationCodec.decode(null).isEmpty());
        assertTrue(AnnotationCodec.decode("").isEmpty());
        assertTrue(AnnotationCodec.decode("   \n  \n").isEmpty());
    }

    @Test
    public void original_version_with_no_strokes_round_trips() {
        List<AnnotationVersion> versions = new ArrayList<>();
        versions.add(new AnnotationVersion(0, 12345L, null));

        List<AnnotationVersion> decoded = AnnotationCodec.decode(
                AnnotationCodec.encode(versions));
        assertEquals(1, decoded.size());
        assertEquals(0, decoded.get(0).getVersionNumber());
        assertEquals(12345L, decoded.get(0).getCreatedAt());
        assertTrue(decoded.get(0).getStrokes().isEmpty());
    }

    // ---------- 损坏容错 ----------

    @Test
    public void corrupted_line_does_not_break_other_lines() {
        String content =
                "V 0 1000\n"
                        + "S FREE garbage notanumber 6 1 2 3 4\n"   // 这行坏
                        + "S FREE 255 6 10 20 30 40\n";              // 这行好
        List<AnnotationVersion> decoded = AnnotationCodec.decode(content);
        assertEquals(1, decoded.size());
        assertEquals(1, decoded.get(0).getStrokes().size());
    }

    @Test
    public void unknown_tag_is_ignored() {
        String content = "V 0 1000\nX 1 2 3\nS FREE 255 6 10 20\n";
        List<AnnotationVersion> decoded = AnnotationCodec.decode(content);
        assertEquals(1, decoded.size());
        assertEquals(1, decoded.get(0).getStrokes().size());
    }

    // ---------- 浮点精度 ----------

    @Test
    public void float_coordinates_keep_two_decimal_precision() {
        List<AnnotationVersion> versions = new ArrayList<>();
        versions.add(new AnnotationVersion(1, 1L, Arrays.asList(
                new AnnotationStroke(AnnotationStroke.Shape.FREE, 255, 4.5f,
                        points(1.234f, 5.678f, 9.1f, 10.2f)))));

        List<AnnotationVersion> decoded = AnnotationCodec.decode(
                AnnotationCodec.encode(versions));
        List<float[]> pts = decoded.get(0).getStrokes().get(0).getPoints();
        assertEquals(1.23f, pts.get(0)[0], 0.01f);
        assertEquals(5.68f, pts.get(0)[1], 0.01f);
        assertEquals(9.1f, pts.get(1)[0], 0.01f);
    }

    @Test
    public void integer_coordinates_stay_integers() {
        List<AnnotationVersion> versions = new ArrayList<>();
        versions.add(new AnnotationVersion(1, 1L, Arrays.asList(
                new AnnotationStroke(AnnotationStroke.Shape.FREE, 255, 6f,
                        points(10f, 20f)))));

        String encoded = AnnotationCodec.encode(versions);
        assertTrue("整数不该有小数点: " + encoded, encoded.contains("10 20"));
    }

    // ---------- 笔迹有效性 ----------

    @Test
    public void ellipse_with_too_small_box_is_invalid() {
        AnnotationStroke tiny = new AnnotationStroke(
                AnnotationStroke.Shape.ELLIPSE, 255, 6f, points(10f, 10f, 10.5f, 10.5f));
        assertFalse(tiny.isValid());

        AnnotationStroke normal = new AnnotationStroke(
                AnnotationStroke.Shape.ELLIPSE, 255, 6f, points(10f, 10f, 100f, 100f));
        assertTrue(normal.isValid());
    }

    @Test
    public void ellipse_with_one_point_is_invalid() {
        AnnotationStroke stroke = new AnnotationStroke(
                AnnotationStroke.Shape.ELLIPSE, 255, 6f, points(10f, 10f));
        assertFalse(stroke.isValid());
    }

    @Test
    public void free_stroke_with_no_points_is_invalid() {
        assertFalse(new AnnotationStroke(
                AnnotationStroke.Shape.FREE, 255, 6f, null).isValid());
    }

    @Test
    public void strokes_are_immutable() {
        List<float[]> source = new ArrayList<>(Arrays.asList(new float[]{1f, 2f}));
        AnnotationStroke stroke = new AnnotationStroke(
                AnnotationStroke.Shape.FREE, 255, 6f, source);
        source.add(new float[]{3f, 4f});
        assertEquals("外部改原 list 不应影响笔迹", 1, stroke.getPoints().size());
    }
}
