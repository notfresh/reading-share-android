package person.notfresh.readingshare.ui.document.annotation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import person.notfresh.readingshare.model.AnnotationDragCalculator;
import person.notfresh.readingshare.model.AnnotationHitTest;
import person.notfresh.readingshare.model.AnnotationStroke;
import person.notfresh.readingshare.model.AnnotationStrokeTransform;

/**
 * 画笔图层：叠在图片上面的一层透明 View，负责接收手指轨迹并画成笔迹。
 *
 * 关键设计：**笔迹坐标存在原图像素坐标系**，不是屏幕坐标。
 * 绘制时用 imageToScreen 矩阵把原图坐标映射到屏幕，
 * 所以图片缩放/平移时笔迹自动跟着走，零重算。
 *
 * 只在"画笔模式"下消费触摸事件；浏览模式下不拦截，
 * 让下层的 {@link person.notfresh.readingshare.ui.document.ZoomableImageView} 处理缩放平移。
 */
public class AnnotationCanvasView extends View {

    /** 当前画笔形状 */
    public enum Mode {
        /** 不画（浏览模式）—— 不拦截触摸 */
        NONE,
        /** 自由手绘 */
        FREE,
        /** 椭圆圈注 */
        ELLIPSE,
        /**
         * 移动/编辑已有笔迹。
         *
         * 单指：点中笔迹后拖动 = 移动；拖椭圆角点 = 改大小；点空白 = 取消选中。
         * 双指：照常缩放/拖动图片。
         */
        MOVE
    }

    private static final float DEFAULT_STROKE_WIDTH = 6f;
    private static final int DEFAULT_COLOR = Color.RED;

    /**
     * 命中容差（屏幕像素）—— 手指按下时，离笔迹多近算命中。
     *
     * 换算到原图坐标时要除以当前缩放比，这样"手指粗细"的直觉
     * 在任何缩放级别下都一致。
     */
    private static final float HIT_TOLERANCE_PX = 24f;

    /** 选中框的线宽（屏幕像素） */
    private static final float SELECTION_STROKE_PX = 2f;
    /** 椭圆控制点（角）的大小（屏幕像素） */
    private static final float HANDLE_SIZE_PX = 12f;

    /**
     * 默认线宽：按原图短边取 0.4%（最少 3px）。
     *
     * 为什么不用固定值：笔迹线宽的单位是**原图像素**（这样缩放时跟着图片一起变大，
     * 导出时也是 1:1 还原）。固定 6px 在 3000px 宽的原图上只有 0.2%，
     * 几乎看不见；在小图上又太粗。
     *
     * @param imageWidth 原图宽
     * @param imageHeight 原图高
     * @return 建议线宽（像素）
     */
    public static float defaultStrokeWidth(int imageWidth, int imageHeight) {
        int minSide = Math.min(imageWidth, imageHeight);
        if (minSide <= 0) {
            return DEFAULT_STROKE_WIDTH;
        }
        float ratio = minSide * 0.004f;
        return Math.max(3f, ratio);
    }

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /**
     * 椭圆圈注用的画笔：半透明填充 + 实线描边。
     *
     * 半透明填充是为了让被圈住的内容依然看得清，
     * 描边是为了圈的范围清楚。
     */
    private final Paint ellipseFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ellipseStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * 选中框的画笔：虚线，用来标出"当前选中的是哪一笔"。
     *
     * 注意选中框和角点是**屏幕尺寸**（线宽 2px、方块 12px），
     * 不是原图像素 —— 用户看到的是 UI 控件，跟图片缩放无关。
     * 所以它们在 onDraw 里要在 concat 矩阵**之前**画。
     */
    private final Paint selectionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 椭圆控制点（角）的画笔 */
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // ---------------- MOVE 模式的状态 ----------------

    /** 当前选中的笔迹下标；-1 = 没选中 */
    private int selectedIndex = -1;
    /** 正在拖动笔迹时：按下点与笔迹原点的偏移（避免跳一下） */
    private float dragOffsetX;
    private float dragOffsetY;
    /**
     * 拖动开始时笔迹包围盒的左上角（原图像素）。
     *
     * 每次拖动都从它算绝对新位置，而不是在当前位置上累加 ——
     * 累加会累积漂移（拖得越远偏得越多）。
     */
    private float[] dragOrigin;
    /**
     * 拖动开始时的那一笔（原始笔迹）。
     *
     * 每次 MOVE 都从它算绝对新位置。
     * 早先的 bug：拿**当前**笔迹做增量平移，第 2 次 MOVE 又加一次同样的位移，
     * 位移越叠越大 —— 一碰就"飞"出去，标记看着像消失了。
     */
    private AnnotationStroke dragOriginStroke;
    /** 正在拖动椭圆角点时：角点编号（0=左上 1=右上 2=右下 3=左下），-1 = 没在拖角点 */
    private int draggingHandle = -1;
    /** 拖角点时的原始两个对角点 */
    private float[] handleOriginA;
    private float[] handleOriginB;

    private Mode mode = Mode.NONE;
    private int currentColor = DEFAULT_COLOR;
    private float currentStrokeWidth = DEFAULT_STROKE_WIDTH;

    /** 已完成的笔迹 */
    private final List<AnnotationStroke> strokes = new ArrayList<>();
    /** 正在画的这一笔 */
    private Path activePath;
    private float[] activeStart;
    private float[] activeEnd;

    /** 原图坐标 → 屏幕坐标的映射矩阵（由宿主设置） */
    private android.graphics.Matrix imageToScreen = new android.graphics.Matrix();
    /** 屏幕坐标 → 原图坐标的逆映射（触摸点转换用） */
    private android.graphics.Matrix screenToImage = new android.graphics.Matrix();
    private boolean matrixValid = false;

    private OnStrokeCompletedListener listener;

    public interface OnStrokeCompletedListener {
        void onStrokeCompleted(AnnotationStroke stroke);
    }

    /**
     * 笔迹内容变化的回调（画了一笔、撤销了、加载了别的版本…）。
     *
     * 用来驱动「未保存」提示 —— 画布上的笔迹和已保存版本不一致时，
     * 要让用户看得见，否则撤销会让人以为撤销失败。
     */
    public interface OnStrokesChangedListener {
        void onStrokesChanged();
    }

    private OnStrokesChangedListener strokesChangedListener;

    public void setOnStrokesChangedListener(OnStrokesChangedListener listener) {
        this.strokesChangedListener = listener;
    }

    /** 通知外部：笔迹变了 */
    private void notifyStrokesChanged() {
        if (strokesChangedListener != null) {
            strokesChangedListener.onStrokesChanged();
        }
    }

    public AnnotationCanvasView(@NonNull Context context) {
        super(context);
        init();
    }

    public AnnotationCanvasView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public AnnotationCanvasView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeWidth(currentStrokeWidth);
        strokePaint.setColor(currentColor);

        // 椭圆：半透明填充（被圈住的内容要看得见）
        ellipseFillPaint.setStyle(Paint.Style.FILL);
        ellipseFillPaint.setColor(withAlpha(currentColor, AnnotationStroke.ELLIPSE_FILL_ALPHA));

        // 椭圆：描边（圈的范围要清楚）
        ellipseStrokePaint.setStyle(Paint.Style.STROKE);
        ellipseStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        ellipseStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        ellipseStrokePaint.setStrokeWidth(currentStrokeWidth);
        ellipseStrokePaint.setColor(currentColor);

        // 选中框：白色虚线
        selectionPaint.setStyle(Paint.Style.STROKE);
        selectionPaint.setStrokeWidth(SELECTION_STROKE_PX);
        selectionPaint.setColor(Color.WHITE);
        selectionPaint.setPathEffect(new DashPathEffect(new float[]{8f, 6f}, 0f));

        // 椭圆控制点：白心蓝边的小方块
        handlePaint.setStyle(Paint.Style.FILL);
        handlePaint.setColor(Color.WHITE);
    }

    /**
     * 给颜色加透明度。
     */
    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /**
     * 设置原图坐标 → 屏幕坐标的映射矩阵
     */
    public void setImageToScreenMatrix(android.graphics.Matrix matrix) {
        this.imageToScreen = new android.graphics.Matrix(matrix);
        try {
            this.screenToImage = new android.graphics.Matrix(matrix);
            this.screenToImage.invert(this.screenToImage);
            this.matrixValid = true;
        } catch (Exception e) {
            this.matrixValid = false;
        }
        invalidate();
    }

    public void setMode(Mode mode) {
        this.mode = mode;
        // 切回浏览模式时丢掉画到一半的笔迹
        if (mode != Mode.FREE && mode != Mode.ELLIPSE) {
            activePath = null;
            activeStart = null;
            activeEnd = null;
        }
        // 离开 MOVE 模式 → 取消选中（选中的高亮框不该挂在别的模式下）
        if (mode != Mode.MOVE) {
            clearSelection();
        }
        invalidate();
    }

    /**
     * 取消选中。
     */
    public void clearSelection() {
        selectedIndex = -1;
        draggingHandle = -1;
        dragOrigin = null;
        dragOriginStroke = null;
        handleOriginA = null;
        handleOriginB = null;
    }

    /**
     * 当前选中的笔迹下标；-1 = 没选中。
     */
    public int getSelectedIndex() {
        return selectedIndex;
    }

    /**
     * 删除当前选中的笔迹。
     *
     * @return 删掉了没有
     */
    public boolean deleteSelectedStroke() {
        if (selectedIndex < 0 || selectedIndex >= strokes.size()) {
            return false;
        }
        strokes.remove(selectedIndex);
        clearSelection();
        invalidate();
        notifyStrokesChanged();
        return true;
    }

    public Mode getMode() {
        return mode;
    }

    public void setCurrentColor(int color) {
        this.currentColor = color;
        strokePaint.setColor(color);
        ellipseStrokePaint.setColor(color);
        ellipseFillPaint.setColor(withAlpha(color, AnnotationStroke.ELLIPSE_FILL_ALPHA));
    }

    public int getCurrentColor() {
        return currentColor;
    }

    public void setCurrentStrokeWidth(float width) {
        this.currentStrokeWidth = width;
        strokePaint.setStrokeWidth(width);
        ellipseStrokePaint.setStrokeWidth(width);
    }

    public float getCurrentStrokeWidth() {
        return currentStrokeWidth;
    }

    /**
     * 设置已有的笔迹（切版本时用）
     */
    public void setStrokes(List<AnnotationStroke> newStrokes) {
        strokes.clear();
        if (newStrokes != null) {
            strokes.addAll(newStrokes);
        }
        // 换了笔迹集合，之前选中的下标不再有意义
        clearSelection();
        invalidate();
        notifyStrokesChanged();
    }

    public List<AnnotationStroke> getStrokes() {
        return new ArrayList<>(strokes);
    }

    public void clearStrokes() {
        strokes.clear();
        activePath = null;
        activeStart = null;
        activeEnd = null;
        invalidate();
        notifyStrokesChanged();
    }

    public void setOnStrokeCompletedListener(OnStrokeCompletedListener listener) {
        this.listener = listener;
    }

    /**
     * 接收来自宿主（ZoomableImageView）的单指轨迹。
     *
     * 画笔层**不自己消费触摸事件** —— 那样会把图片的缩放也一起禁掉。
     * 改成由下层图片控件处理完手势后转发单指轨迹过来，
     * 这样「单指画线 + 双指缩放/拖动」可以同时用。
     *
     * @param action MotionEvent 的 action
     * @param viewX 视图坐标 x
     * @param viewY 视图坐标 y
     */
    public void handleSingleFingerTrace(int action, float viewX, float viewY) {
        if (mode == Mode.NONE || !matrixValid) {
            return;
        }

        float[] imagePoint = new float[]{viewX, viewY};
        screenToImage.mapPoints(imagePoint);

        // MOVE 模式：操作已有笔迹，不画新的
        if (mode == Mode.MOVE) {
            handleMoveTrace(action, imagePoint[0], imagePoint[1], viewX, viewY);
            return;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                beginStroke(imagePoint);
                break;
            case MotionEvent.ACTION_MOVE:
                continueStroke(imagePoint);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                endStroke(imagePoint);
                break;
            default:
                break;
        }
    }

    private void beginStroke(float[] imagePoint) {
        activeStart = new float[]{imagePoint[0], imagePoint[1]};
        activeEnd = new float[]{imagePoint[0], imagePoint[1]};
        activePath = new Path();
        activePath.moveTo(imagePoint[0], imagePoint[1]);
        activeFreePoints.clear();
        activeFreePoints.add(new float[]{imagePoint[0], imagePoint[1]});
    }

    private void continueStroke(float[] imagePoint) {
        if (activePath == null) {
            return;
        }
        activeEnd = new float[]{imagePoint[0], imagePoint[1]};
        if (mode == Mode.FREE) {
            activePath.lineTo(imagePoint[0], imagePoint[1]);
            activeFreePoints.add(new float[]{imagePoint[0], imagePoint[1]});
        }
        invalidate();
    }

    private void endStroke(float[] imagePoint) {
        if (activePath == null) {
            return;
        }
        activeEnd = new float[]{imagePoint[0], imagePoint[1]};

        List<float[]> points = new ArrayList<>();
        AnnotationStroke.Shape shape;

        if (mode == Mode.ELLIPSE) {
            shape = AnnotationStroke.Shape.ELLIPSE;
            points.add(new float[]{activeStart[0], activeStart[1]});
            points.add(new float[]{activeEnd[0], activeEnd[1]});
        } else {
            shape = AnnotationStroke.Shape.FREE;
            points.add(new float[]{activeStart[0], activeStart[1]});
            // 折线的中间点：Path 里已经记录了，这里从 activePath 拿不到，
            // 所以单独维护一条点列表
            points.addAll(activeFreePoints);
        }

        AnnotationStroke stroke = new AnnotationStroke(
                shape, currentColor, currentStrokeWidth, points);
        if (stroke.isValid()) {
            strokes.add(stroke);
            if (listener != null) {
                listener.onStrokeCompleted(stroke);
            }
        }

        activePath = null;
        activeStart = null;
        activeEnd = null;
        activeFreePoints.clear();
        invalidate();
        notifyStrokesChanged();
    }

    /** 自由绘时记录的所有点 */
    private final List<float[]> activeFreePoints = new ArrayList<>();

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!matrixValid) {
            return;
        }

        // 选中框和角点：屏幕尺寸的 UI 元素，在原图坐标系下画会跟着缩放变形
        // → 先画它们（用屏幕坐标），再画笔迹
        drawSelectionOverlay(canvas);

        // 用矩阵把原图坐标画到屏幕上
        canvas.save();
        canvas.concat(imageToScreen);

        // 已完成的笔迹
        for (AnnotationStroke stroke : strokes) {
            drawStroke(canvas, stroke);
        }
        // 正在画的这一笔
        if (activePath != null) {
            if (mode == Mode.FREE) {
                strokePaint.setStyle(Paint.Style.STROKE);
                canvas.drawPath(activePath, strokePaint);
            } else if (activeStart != null && activeEnd != null) {
                drawEllipse(canvas, activeStart, activeEnd,
                        currentColor, currentStrokeWidth);
            }
        }

        canvas.restore();
    }

    /**
     * 画选中框和椭圆的角点控制柄。
     *
     * 用**屏幕坐标**画（不 concat 原图矩阵）—— 它们是 UI 元素，
     * 尺寸固定，不该随图片缩放变大变小。
     */
    private void drawSelectionOverlay(Canvas canvas) {
        if (mode != Mode.MOVE || selectedIndex < 0 || selectedIndex >= strokes.size()) {
            return;
        }
        AnnotationStroke selected = strokes.get(selectedIndex);
        float[] bounds = AnnotationStrokeTransform.bounds(selected);
        if (bounds == null) {
            return;
        }

        // 原图坐标的包围盒 → 屏幕坐标
        float[] topLeft = {bounds[0], bounds[1]};
        float[] bottomRight = {bounds[2], bounds[3]};
        imageToScreen.mapPoints(topLeft);
        imageToScreen.mapPoints(bottomRight);
        RectF screenRect = new RectF(
                Math.min(topLeft[0], bottomRight[0]),
                Math.min(topLeft[1], bottomRight[1]),
                Math.max(topLeft[0], bottomRight[0]),
                Math.max(topLeft[1], bottomRight[1]));

        // 虚线选中框
        canvas.drawRect(screenRect, selectionPaint);

        // 椭圆：四个角点画成小方块，可以拖
        if (selected.getShape() == AnnotationStroke.Shape.ELLIPSE
                && selected.getPoints().size() >= 2) {
            float half = HANDLE_SIZE_PX / 2f;
            float[] a = selected.getPoints().get(0);
            float[] b = selected.getPoints().get(1);
            float[][] corners = {
                    {Math.min(a[0], b[0]), Math.min(a[1], b[1])},
                    {Math.max(a[0], b[0]), Math.min(a[1], b[1])},
                    {Math.max(a[0], b[0]), Math.max(a[1], b[1])},
                    {Math.min(a[0], b[0]), Math.max(a[1], b[1])}
            };
            for (float[] corner : corners) {
                float[] screen = new float[]{corner[0], corner[1]};
                imageToScreen.mapPoints(screen);
                canvas.drawRect(
                        screen[0] - half, screen[1] - half,
                        screen[0] + half, screen[1] + half,
                        handlePaint);
            }
        }
    }

    /**
     * 当前缩放比（原图像素 → 屏幕像素）。
     *
     * 用来把屏幕上的长度（命中容差、角点大小）换算成原图单位 ——
     * 命中检测在原图坐标系里做，容差必须跟着缩放走，
     * 否则放大后手指很难点中，缩小时又乱命中。
     */
    private float currentScale() {
        float[] values = new float[9];
        imageToScreen.getValues(values);
        float sx = values[Matrix.MSCALE_X];
        float sy = values[Matrix.MSCALE_Y];
        float scale = (float) Math.sqrt(Math.abs(sx * sy));
        return scale <= 0f ? 1f : scale;
    }

    /**
     * MOVE 模式下的单指处理。
     *
     * @param action  MotionEvent 的 action
     * @param imageX  触点 x（原图像素）
     * @param imageY  触点 y（原图像素）
     * @param viewX   触点 x（屏幕像素）
     * @param viewY   触点 y（屏幕像素）
     */
    private void handleMoveTrace(int action, float imageX, float imageY,
                                 float viewX, float viewY) {
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                onMoveDown(imageX, imageY, viewX, viewY);
                break;
            case MotionEvent.ACTION_MOVE:
                onMoveMove(imageX, imageY);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                onMoveUp();
                break;
            default:
                break;
        }
    }

    /**
     * 按下：决定这次手势是「拖角点」还是「拖笔迹」还是「选中」。
     */
    private void onMoveDown(float imageX, float imageY, float viewX, float viewY) {
        // 1) 先看是不是按在选中椭圆的角点上（角点用屏幕坐标判定最准）
        if (selectedIndex >= 0 && selectedIndex < strokes.size()) {
            AnnotationStroke selected = strokes.get(selectedIndex);
            if (selected.getShape() == AnnotationStroke.Shape.ELLIPSE
                    && selected.getPoints().size() >= 2) {
                int handle = hitHandle(viewX, viewY, selected);
                if (handle >= 0) {
                    draggingHandle = handle;
                    handleOriginA = new float[]{
                            selected.getPoints().get(0)[0], selected.getPoints().get(0)[1]};
                    handleOriginB = new float[]{
                            selected.getPoints().get(1)[0], selected.getPoints().get(1)[1]};
                    invalidate();
                    return;
                }
            }
        }

        // 2) 否则看有没有命中笔迹（容差从屏幕换算到原图）
        float tolerance = HIT_TOLERANCE_PX / currentScale();
        int hit = AnnotationHitTest.hitTest(strokes, imageX, imageY, tolerance);
        if (hit < 0) {
            // 点空白 → 取消选中
            if (selectedIndex != -1) {
                clearSelection();
                invalidate();
            }
            return;
        }

        selectedIndex = hit;
        // 记下「按下点 - 笔迹位置」的偏移，拖动时按这个偏移走 → 不会跳
        float[] bounds = AnnotationStrokeTransform.bounds(strokes.get(hit));
        if (bounds != null) {
            dragOffsetX = imageX - bounds[0];
            dragOffsetY = imageY - bounds[1];
            // 拖动起点（原始位置），后续都从它算绝对新坐标
            dragOrigin = new float[]{bounds[0], bounds[1]};
        } else {
            dragOffsetX = 0f;
            dragOffsetY = 0f;
            dragOrigin = new float[]{imageX, imageY};
        }
        // 拖动起点上的**原始笔迹**：后续每次 MOVE 都从它算绝对位置
        dragOriginStroke = strokes.get(hit);
        invalidate();
    }

    /**
     * 拖动中。
     */
    private void onMoveMove(float imageX, float imageY) {
        // 拖角点：改椭圆包围盒
        if (draggingHandle >= 0 && selectedIndex >= 0 && selectedIndex < strokes.size()) {
            AnnotationStroke selected = strokes.get(selectedIndex);
            float[] a = new float[]{handleOriginA[0], handleOriginA[1]};
            float[] b = new float[]{handleOriginB[0], handleOriginB[1]};
            // 只动被拖的那个角，另一个角不动
            switch (draggingHandle) {
                case 0:
                case 1: a = new float[]{imageX, imageY}; break;
                case 2:
                case 3: b = new float[]{imageX, imageY}; break;
                default: break;
            }
            strokes.set(selectedIndex,
                    AnnotationStrokeTransform.withEndpoints(selected, a, b));
            invalidate();
            notifyStrokesChanged();
            return;
        }

        // 拖笔迹：整体平移
        //
        // 关键：每次都从**拖动开始时的原始笔迹**算出绝对新位置，
        // 不能拿当前位置做增量平移 ——
        // 增量会累积（第 2 次 MOVE 又加一次同样的位移，越拖越快地飞出去）。
        if (selectedIndex < 0 || selectedIndex >= strokes.size() || dragOriginStroke == null) {
            return;
        }
        float dx = (imageX - dragOffsetX) - dragOrigin[0];
        float dy = (imageY - dragOffsetY) - dragOrigin[1];
        if (dx == 0f && dy == 0f) {
            return;
        }
        // 从原始笔迹算，而不是在当前笔迹上加 → 位移绝对值，不会累积
        strokes.set(selectedIndex,
                AnnotationDragCalculator.dragged(dragOriginStroke, dx, dy));
        invalidate();
        notifyStrokesChanged();
    }

    /**
     * 松手：结束拖动。
     */
    private void onMoveUp() {
        draggingHandle = -1;
        dragOrigin = null;
        dragOriginStroke = null;
        handleOriginA = null;
        handleOriginB = null;
        invalidate();
    }

    /**
     * 判断触点（屏幕坐标）是否落在选中椭圆的某个角点上。
     *
     * @return 角点编号（0=左上 1=右上 2=右下 3=左下）；没落在角点上返回 -1
     */
    private int hitHandle(float viewX, float viewY, AnnotationStroke ellipse) {
        List<float[]> points = ellipse.getPoints();
        if (points.size() < 2) {
            return -1;
        }
        float[] a = points.get(0);
        float[] b = points.get(1);
        float left = Math.min(a[0], b[0]);
        float right = Math.max(a[0], b[0]);
        float top = Math.min(a[1], b[1]);
        float bottom = Math.max(a[1], b[1]);

        float[][] corners = {
                {left, top}, {right, top}, {right, bottom}, {left, bottom}
        };
        float radius = HANDLE_SIZE_PX;
        for (int i = 0; i < corners.length; i++) {
            float[] screen = new float[]{corners[i][0], corners[i][1]};
            imageToScreen.mapPoints(screen);
            float dx = screen[0] - viewX;
            float dy = screen[1] - viewY;
            if (dx * dx + dy * dy <= radius * radius) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 画一条笔迹（已在原图坐标系里）
     */
    private void drawStroke(Canvas canvas, AnnotationStroke stroke) {
        List<float[]> points = stroke.getPoints();
        if (stroke.getShape() == AnnotationStroke.Shape.ELLIPSE) {
            if (points.size() >= 2) {
                drawEllipse(canvas, points.get(0), points.get(1),
                        stroke.getColor(), stroke.getStrokeWidth());
            }
            return;
        }

        if (points.isEmpty()) {
            return;
        }
        strokePaint.setColor(stroke.getColor());
        strokePaint.setStrokeWidth(stroke.getStrokeWidth());
        Path path = new Path();
        path.moveTo(points.get(0)[0], points.get(0)[1]);
        for (int i = 1; i < points.size(); i++) {
            path.lineTo(points.get(i)[0], points.get(i)[1]);
        }
        canvas.drawPath(path, strokePaint);
    }

    /**
     * 画椭圆：以两个对角点决定的矩形内的内切椭圆。
     *
     * 半透明填充 + 实线描边 —— 被圈住的内容看得清，圈的范围也清楚。
     */
    private void drawEllipse(Canvas canvas, float[] a, float[] b,
                             int color, float strokeWidth) {
        RectF rect = new RectF(
                Math.min(a[0], b[0]), Math.min(a[1], b[1]),
                Math.max(a[0], b[0]), Math.max(a[1], b[1]));

        ellipseFillPaint.setColor(withAlpha(color, AnnotationStroke.ELLIPSE_FILL_ALPHA));
        canvas.drawOval(rect, ellipseFillPaint);

        ellipseStrokePaint.setColor(color);
        ellipseStrokePaint.setStrokeWidth(strokeWidth);
        canvas.drawOval(rect, ellipseStrokePaint);
    }
}
