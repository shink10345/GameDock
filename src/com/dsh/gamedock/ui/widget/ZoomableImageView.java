package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.VelocityTracker;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;

/**
 * 可缩放的截图视图：双击放大/还原、双指捏合、放大后拖动平移；
 * 缩放为 1 时水平滑动交给翻页，单击交给上层切换界面。
 */
public final class ZoomableImageView extends ImageView {

    public interface Listener {
        /** 按下：给上层机会取消正在进行的翻页动画，避免拖动和动画打架。 */
        void onDragStart();

        /** 缩小状态下的水平拖动：dx 是相对按下点的位移，用于跟手翻页。 */
        void onDrag(float dx);

        /** 松手：按位移与甩动速度决定翻页或回弹。 */
        void onDragEnd(float dx, float velocityX);

        void onTap();
    }

    private static final float MAX_SCALE = 5f;
    private static final float DOUBLE_SCALE = 2.4f;
    private static final long DOUBLE_TAP_MS = 280L;

    private final ScaleGestureDetector scaleDetector;
    private Listener listener;
    private final Runnable tapRunnable = () -> {
        if (listener != null) listener.onTap();
    };
    private float scale = 1f;
    private float offsetX;
    private float offsetY;
    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private long lastTapAt;
    private float lastTapX;
    private float lastTapY;
    private boolean multiTouch;
    private boolean touchEnabled = true;
    private boolean dragging;
    private VelocityTracker velocityTracker;

    public ZoomableImageView(Context context) {
        super(context);
        setScaleType(ScaleType.FIT_CENTER);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float factor = detector.getScaleFactor();
                        float next = Math.max(1f, Math.min(MAX_SCALE, scale * factor));
                        float ratio = next / scale;
                        // 以双指中点为中心缩放：焦点下的内容保持不动。
                        float fx = detector.getFocusX() - getWidth() / 2f;
                        float fy = detector.getFocusY() - getHeight() / 2f;
                        setTransform(next,
                                offsetX + fx * scale * (1f - ratio),
                                offsetY + fy * scale * (1f - ratio));
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        if (scale < 1.02f) animateTo(1f, 0f, 0f);
                    }
                });
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 退出动画期间关掉手势，避免和缩放/平移动画打架。 */
    public void setTouchEnabled(boolean enabled) {
        touchEnabled = enabled;
    }

    public boolean isZoomed() {
        return scale > 1.02f;
    }

    /** 切换图片时复位。 */
    public void reset(boolean animate) {
        animate().cancel();
        scale = 1f;
        offsetX = 0f;
        offsetY = 0f;
        setScaleX(1f);
        setScaleY(1f);
        setTranslationX(0f);
        setTranslationY(0f);
        if (animate) setAlpha(1f);
    }

    private void setTransform(float nextScale, float nextX, float nextY) {
        scale = nextScale;
        offsetX = clampOffset(nextX, getWidth(), scale);
        offsetY = clampOffset(nextY, getHeight(), scale);
        setScaleX(scale);
        setScaleY(scale);
        setTranslationX(offsetX);
        setTranslationY(offsetY);
    }

    private static float clampOffset(float value, int size, float scale) {
        float max = Math.max(0f, (scale - 1f) * size / 2f);
        return Math.max(-max, Math.min(max, value));
    }

    private void animateTo(float targetScale, float targetX, float targetY) {
        animate().cancel();
        scale = targetScale;
        offsetX = targetX;
        offsetY = targetY;
        animate().scaleX(targetScale).scaleY(targetScale)
                .translationX(targetX).translationY(targetY)
                .setDuration(Motion.duration(220)).setInterpolator(Motion.EMPHASIZED)
                .start();
    }

    private float dp(float value) {
        return Ui.dp(getContext(), value);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!touchEnabled) return false;
        scaleDetector.onTouchEvent(event);
        if (velocityTracker != null) velocityTracker.addMovement(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                lastX = downX;
                lastY = downY;
                multiTouch = false;
                dragging = false;
                if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
                else velocityTracker.clear();
                velocityTracker.addMovement(event);
                if (listener != null) listener.onDragStart();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                multiTouch = true;
                removeCallbacks(tapRunnable);
                setLayerType(View.LAYER_TYPE_HARDWARE, null);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() > 1) {
                    multiTouch = true;
                    float focusX = (event.getX(0) + event.getX(1)) / 2f;
                    float focusY = (event.getY(0) + event.getY(1)) / 2f;
                    if (isZoomed()) {
                        setTransform(scale, offsetX + (focusX - lastX),
                                offsetY + (focusY - lastY));
                    }
                    lastX = focusX;
                    lastY = focusY;
                } else if (isZoomed()) {
                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;
                    setTransform(scale, offsetX + dx, offsetY + dy);
                    lastX = event.getX();
                    lastY = event.getY();
                } else {
                    float dx = event.getX() - downX;
                    if (!dragging && Math.abs(dx) > dp(3)) dragging = true;
                    if (dragging && listener != null) listener.onDrag(dx);
                    lastX = event.getX();
                    lastY = event.getY();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (getLayerType() == View.LAYER_TYPE_HARDWARE) {
                    setLayerType(View.LAYER_TYPE_NONE, null);
                }
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!multiTouch && !isZoomed() && dragging) {
                    dragging = false;
                    float velocity = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        velocity = velocityTracker.getXVelocity();
                    }
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    if (listener != null) listener.onDragEnd(dx, velocity);
                    return true;
                }
                boolean tap = Math.abs(dx) < dp(12) && Math.abs(dy) < dp(12) && !multiTouch;
                if (tap) {
                    long now = System.currentTimeMillis();
                    if (now - lastTapAt < DOUBLE_TAP_MS
                            && Math.abs(event.getX() - lastTapX) < dp(44)
                            && Math.abs(event.getY() - lastTapY) < dp(44)) {
                        lastTapAt = 0;
                        removeCallbacks(tapRunnable);
                        if (isZoomed()) {
                            animateTo(1f, 0f, 0f);
                        } else {
                            float fx = event.getX() - getWidth() / 2f;
                            float fy = event.getY() - getHeight() / 2f;
                            animateTo(DOUBLE_SCALE,
                                    fx * (1f - DOUBLE_SCALE), fy * (1f - DOUBLE_SCALE));
                        }
                    } else {
                        lastTapAt = now;
                        lastTapX = event.getX();
                        lastTapY = event.getY();
                        postDelayed(tapRunnable, DOUBLE_TAP_MS);
                    }
                }
                multiTouch = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                multiTouch = false;
                dragging = false;
                if (getLayerType() == View.LAYER_TYPE_HARDWARE) {
                    setLayerType(View.LAYER_TYPE_NONE, null);
                }
                if (velocityTracker != null) {
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                removeCallbacks(tapRunnable);
                return true;
            default:
                return true;
        }
    }
}
