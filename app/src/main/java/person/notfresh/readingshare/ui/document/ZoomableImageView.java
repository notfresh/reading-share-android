package person.notfresh.readingshare.ui.document;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 可缩放 / 可拖动的图片显示控件。
 *
 * 支持：
 * - 双指捏合缩放（1x ~ 8x）
 * - 单指拖动（放大后有效）
 * - 双击切换 1x / 2.5x
 * - 缩放后平移边界收敛（图片不会拖出视野）
 *
 * 不引三方图片库，自己实现。缩放矩阵用 Matrix 累乘，
 * baseMatrix 记录"适配屏幕"的初始矩阵，suppMatrix 记录用户手势累加。
 */
public class ZoomableImageView extends androidx.appcompat.widget.AppCompatImageView {

    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 8.0f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;

    private final Matrix matrix = new Matrix();
    /** 适配屏幕的基准矩阵 */
    private final Matrix baseMatrix = new Matrix();
    /** 用户手势累加的矩阵 */
    private final Matrix suppMatrix = new Matrix();
    private final Matrix drawMatrix = new Matrix();

    private final RectF drawableRect = new RectF();
    private final RectF displayRect = new RectF();
    private final float[] matrixValues = new float[9];

    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;

    private boolean layoutDone = false;

    public ZoomableImageView(@NonNull Context context) {
        super(context);
        init();
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        super.setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(getContext(), new ScaleListener());
        gestureDetector = new GestureDetector(getContext(), new GestureListener());

        setClickable(true);
        setFocusable(true);
    }

    @Override
    public void setImageDrawable(@Nullable Drawable drawable) {
        super.setImageDrawable(drawable);
        resetBaseMatrix();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        resetBaseMatrix();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (changed) {
            resetBaseMatrix();
        }
    }

    /**
     * 重新计算"适配屏幕"的基准矩阵，并清空用户手势矩阵。
     */
    private void resetBaseMatrix() {
        Drawable d = getDrawable();
        if (d == null) {
            layoutDone = false;
            return;
        }
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            layoutDone = false;
            return;
        }

        float imageWidth = d.getIntrinsicWidth();
        float imageHeight = d.getIntrinsicHeight();
        if (imageWidth <= 0 || imageHeight <= 0) {
            layoutDone = false;
            return;
        }

        float scale = Math.min(viewWidth / imageWidth, viewHeight / imageHeight);
        // 允许放大到超过屏幕（图片小的时候铺满），但至少适配
        baseMatrix.reset();
        baseMatrix.postScale(scale, scale);
        baseMatrix.postTranslate(
                (viewWidth - imageWidth * scale) / 2f,
                (viewHeight - imageHeight * scale) / 2f);

        suppMatrix.reset();
        applyMatrix();
        layoutDone = true;
    }

    /**
     * 把 baseMatrix + suppMatrix 合并后应用到 ImageView
     */
    private void applyMatrix() {
        drawMatrix.set(baseMatrix);
        drawMatrix.postConcat(suppMatrix);
        setImageMatrix(drawMatrix);
        notifyMatrixChanged();
    }

    /**
     * 当前用户缩放倍率（相对于适配屏幕的基准）
     */
    private float currentScale() {
        suppMatrix.getValues(matrixValues);
        return matrixValues[Matrix.MSCALE_X];
    }

    private void setSuppScale(float target) {
        float clamped = Math.max(MIN_SCALE, Math.min(MAX_SCALE, target));
        float current = currentScale();
        if (current <= 0) {
            return;
        }
        float factor = clamped / current;
        suppMatrix.postScale(factor, factor, getWidth() / 2f, getHeight() / 2f);
        applyMatrix();
    }

    /**
     * 平移边界收敛：放大后把图片拉回视野内。
     * 缩放倍数 <= 1 时直接居中。
     */
    private void constrainTranslation() {
        Drawable d = getDrawable();
        if (d == null) {
            return;
        }
        float scale = currentScale();
        if (scale <= MIN_SCALE + 0.001f) {
            // 未放大：清掉平移，回到居中状态
            suppMatrix.reset();
            applyMatrix();
            return;
        }

        drawMatrix.set(baseMatrix);
        drawMatrix.postConcat(suppMatrix);
        drawableRect.set(d.getBounds());
        drawMatrix.mapRect(displayRect, drawableRect);

        float deltaX = 0f;
        float deltaY = 0f;
        int viewWidth = getWidth();
        int viewHeight = getHeight();

        if (displayRect.width() <= viewWidth) {
            deltaX = (viewWidth - displayRect.width()) / 2f - displayRect.left;
        } else if (displayRect.left > 0) {
            deltaX = -displayRect.left;
        } else if (displayRect.right < viewWidth) {
            deltaX = viewWidth - displayRect.right;
        }

        if (displayRect.height() <= viewHeight) {
            deltaY = (viewHeight - displayRect.height()) / 2f - displayRect.top;
        } else if (displayRect.top > 0) {
            deltaY = -displayRect.top;
        } else if (displayRect.bottom < viewHeight) {
            deltaY = viewHeight - displayRect.bottom;
        }

        if (deltaX != 0 || deltaY != 0) {
            suppMatrix.postTranslate(deltaX, deltaY);
            applyMatrix();
        }
    }

    /**
     * 单指轨迹转发接口。
     *
     * 画笔模式下，单指拖动要用来画线而不是拖动图片；
     * 但双指缩放/平移仍然要正常工作。
     *
     * 实现方式：ZoomableImageView 照常处理所有手势（缩放、双击），
     * 只是把**单指轨迹**转发给监听器，由监听器决定是画线还是拖图。
     */
    public interface OnSingleFingerTraceListener {
        /**
         * @param action 对应 MotionEvent 的 action（DOWN / MOVE / UP / CANCEL）
         * @param x 视图坐标 x
         * @param y 视图坐标 y
         */
        void onSingleFingerTrace(int action, float x, float y);
    }

    private OnSingleFingerTraceListener singleFingerTraceListener;

    public void setOnSingleFingerTraceListener(OnSingleFingerTraceListener listener) {
        this.singleFingerTraceListener = listener;
    }

    /**
     * 是否禁用单指平移。
     *
     * 画笔模式下单指要用来画线，不能同时拖动图片；
     * 双指缩放/双指拖动不受影响。
     */
    private boolean panDisabled = false;

    public void setPanDisabled(boolean disabled) {
        this.panDisabled = disabled;
    }

    /** 双指拖动用：上一帧双指中心点 */
    private float lastTwoFingerCenterX = 0f;
    private float lastTwoFingerCenterY = 0f;
    private boolean twoFingerTracking = false;

    /**
     * 计算双指中心点
     */
    private float[] twoFingerCenter(MotionEvent event) {
        if (event.getPointerCount() < 2) {
            return null;
        }
        return new float[]{
                (event.getX(0) + event.getX(1)) / 2f,
                (event.getY(0) + event.getY(1)) / 2f};
    }

    /**
     * 双指拖动图片（画笔模式下，用户靠双指来移动放大的图片）。
     */
    private void handleTwoFingerPan(MotionEvent event) {
        float[] center = twoFingerCenter(event);
        if (center == null) {
            return;
        }
        if (!twoFingerTracking) {
            twoFingerTracking = true;
            lastTwoFingerCenterX = center[0];
            lastTwoFingerCenterY = center[1];
            return;
        }
        float dx = center[0] - lastTwoFingerCenterX;
        float dy = center[1] - lastTwoFingerCenterY;
        lastTwoFingerCenterX = center[0];
        lastTwoFingerCenterY = center[1];

        if (dx == 0 && dy == 0) {
            return;
        }
        suppMatrix.postTranslate(dx, dy);
        applyMatrix();
        constrainTranslation();
    }

    public boolean isPanDisabled() {
        return panDisabled;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!layoutDone) {
            return super.onTouchEvent(event);
        }

        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        // 双指拖动图片（画笔模式下用户靠双指移动放大的图片）
        if (event.getPointerCount() >= 2) {
            handleTwoFingerPan(event);
        } else {
            twoFingerTracking = false;
        }

        // 缩放进行中要屏蔽拖动
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            constrainTranslation();
        }

        // 单指轨迹转发（多指时不转发，避免和缩放打架）
        // ACTION_POINTER_DOWN / ACTION_POINTER_UP 也不转发：
        // 双指抬起一根手指后 pointerCount 会变回 1，此时的 MOVE 若转发，
        // 会画出一条从双指操作中途接上的多余线。
        if (singleFingerTraceListener != null
                && event.getPointerCount() <= 1
                && event.getActionMasked() != MotionEvent.ACTION_POINTER_DOWN
                && event.getActionMasked() != MotionEvent.ACTION_POINTER_UP) {
            singleFingerTraceListener.onSingleFingerTrace(
                    event.getActionMasked(), event.getX(), event.getY());
        }
        return true;
    }

    /**
     * 当前绘制矩阵（基准矩阵 + 用户手势矩阵）。
     *
     * 供叠加层（如标注画布）做「原图坐标 → 屏幕坐标」的映射：
     * 画笔层用它在图片缩放/平移时同步笔迹位置。
     *
     * @return 当前矩阵的副本
     */
    public android.graphics.Matrix getCurrentMatrix() {
        return new android.graphics.Matrix(drawMatrix);
    }

    /**
     * 主动同步一次矩阵给叠加层。
     *
     * setImageDrawable 时如果视图还没布局（宽高为 0），基准矩阵算不出来，
     * 叠加层就拿不到有效矩阵。此时宿主在布局完成后调用本方法补一次同步。
     */
    public void syncMatrixToOverlay() {
        if (layoutDone) {
            notifyMatrixChanged();
        }
    }

    /**
     * 矩阵变化回调。图片被缩放/平移/复位时触发。
     *
     * 叠加层用它同步重绘，避免笔迹和图片错位。
     */
    public interface OnMatrixChangedListener {
        void onMatrixChanged(android.graphics.Matrix imageToScreen);
    }

    private OnMatrixChangedListener matrixChangedListener;

    public void setOnMatrixChangedListener(OnMatrixChangedListener listener) {
        this.matrixChangedListener = listener;
    }

    /**
     * 应用矩阵后通知监听器
     */
    private void notifyMatrixChanged() {
        if (matrixChangedListener != null) {
            matrixChangedListener.onMatrixChanged(new android.graphics.Matrix(drawMatrix));
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private class ScaleListener extends ScaleGestureDetector.SimpleOnScaleGestureListener {
        @Override
        public boolean onScale(@NonNull ScaleGestureDetector detector) {
            float current = currentScale();
            float factor = detector.getScaleFactor();
            float target = current * factor;
            if (target < MIN_SCALE || target > MAX_SCALE) {
                // 超出范围：夹住，不让图片缩到看不清或无限放大
                factor = Math.max(MIN_SCALE, Math.min(MAX_SCALE, target)) / current;
            }
            suppMatrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
            applyMatrix();
            return true;
        }
    }

    private class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
            // 画笔模式下：单指专用于画线，平移一律交给双指
            if (panDisabled) {
                return false;
            }
            // 普通模式：单指拖动只在放大状态下生效
            if (currentScale() <= MIN_SCALE + 0.001f) {
                return false;
            }
            suppMatrix.postTranslate(-distanceX, -distanceY);
            applyMatrix();
            constrainTranslation();
            return true;
        }

        @Override
        public boolean onDoubleTap(@NonNull MotionEvent e) {
            if (currentScale() > MIN_SCALE + 0.001f) {
                // 已放大 → 复位
                suppMatrix.reset();
                applyMatrix();
            } else {
                // 未放大 → 放大到 DOUBLE_TAP_SCALE，焦点对准双击点
                float factor = DOUBLE_TAP_SCALE;
                suppMatrix.postScale(factor, factor, e.getX(), e.getY());
                applyMatrix();
                constrainTranslation();
            }
            return true;
        }

        @Override
        public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
            performClick();
            return true;
        }
    }
}
