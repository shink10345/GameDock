package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;
import android.widget.ImageView;

import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;

/**
 * 相册里的一页：双击缩放、双指捏合、放大后拖动平移。
 * 缩放为 1 时把水平拖动让给父容器（ScreenshotPager）翻页。
 */
public final class ZoomPage extends ImageView {

    public interface Host {
        /** 单击（用于切换工具栏）。 */
        void onTap();
    }

    private static final float MAX_SCALE = 5f;
    private static final float DOUBLE_SCALE = 2.4f;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private Host host;
    private float scale = 1f;
    private float tx;
    private float ty;
    private float lastX;
    private float lastY;

    public ZoomPage(Context context) {
        super(context);
        setScaleType(ScaleType.FIT_CENTER);
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        float next = Math.max(1f, Math.min(MAX_SCALE,
                                scale * detector.getScaleFactor()));
                        apply(next, tx, ty);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        if (scale < 1.02f) animateTo(1f, 0f, 0f);
                    }
                });
        tapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (scale > 1.02f) animateTo(1f, 0f, 0f);
                else animateTo(DOUBLE_SCALE, 0f, 0f);
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (host != null) host.onTap();
                return true;
            }
        });
    }

    public void setHost(Host host) {
        this.host = host;
    }

    public boolean isZoomed() {
        return scale > 1.02f;
    }

    public void reset(boolean animate) {
        animate().cancel();
        if (animate) animateTo(1f, 0f, 0f);
        else {
            scale = 1f;
            tx = 0f;
            ty = 0f;
            setScaleX(1f);
            setScaleY(1f);
            setTranslationX(0f);
            setTranslationY(0f);
        }
    }

    private void apply(float nextScale, float nextX, float nextY) {
        scale = nextScale;
        tx = clamp(nextX, getWidth(), scale);
        ty = clamp(nextY, getHeight(), scale);
        setScaleX(scale);
        setScaleY(scale);
        setTranslationX(tx);
        setTranslationY(ty);
    }

    private static float clamp(float value, int size, float scale) {
        float max = Math.max(0f, (scale - 1f) * size / 2f);
        return Math.max(-max, Math.min(max, value));
    }

    private void animateTo(float targetScale, float targetX, float targetY) {
        animate().cancel();
        scale = targetScale;
        tx = targetX;
        ty = targetY;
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
        scaleDetector.onTouchEvent(event);
        tapDetector.onTouchEvent(event);
        ViewParent parent = getParent();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!isZoomed()) {
                    // 缩放为 1：把水平拖动留给父容器翻页。
                    if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                    return true;
                }
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                apply(scale, tx + (event.getX() - lastX), ty + (event.getY() - lastY));
                lastX = event.getX();
                lastY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                return true;
            default:
                return true;
        }
    }
}
