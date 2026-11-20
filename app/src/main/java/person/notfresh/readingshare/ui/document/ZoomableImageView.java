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

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!layoutDone) {
            return super.onTouchEvent(event);
        }

        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        // 缩放进行中要屏蔽拖动
        if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            constrainTranslation();
        }
        return true;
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
            // 单指拖动：只在放大状态下生效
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
