package com.dsh.gamedock.ui.widget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.dsh.gamedock.ui.Motion;

/**
 * 三页横向 Pager：页面并排排列，手指跟随拖动，松手按距离/速度吸附到最近页。
 * 不依赖 AndroidX；纵向滚动仍交给各页自己的 ScrollView。
 *
 * <p>吸附动画被打断（吸附途中再次按下/反向拖动）时不能回落到旧动画终点：
 * 每次动画都有代次，旧动画的 end 回调一律作废，按下时把 offset 冻结在视觉位置，
 * 手势从冻结位置继续，避免“快速滑回上一页”时闪一帧。</p>
 */
public final class SwipePager extends FrameLayout {

    public interface Listener {
        /** 页面位置连续变化（拖动或吸附动画），position 在 0..count-1。 */
        void onPageScrolled(float position);

        /** 手势/动画停在新页面时回调（current 已更新）。 */
        void onPageSettled(int index);
    }

    private static final long SETTLE_MS = 300L;
    private static final float FLING_VELOCITY = 460f;
    private static final float DRAG_DISTANCE = 0.14f;

    private final int touchSlop;
    private Listener listener;
    private ValueAnimator animator;
    /** 动画代次：只有最新一代的 update/end 回调才允许改写 offset 与 current。 */
    private int animGeneration;
    private VelocityTracker tracker;
    private float offset;
    private int current;
    private float downX;
    private float downY;
    /** 手势起点：按下瞬间的视觉位置（可能是吸附动画中途的 0.4 这种小数）。 */
    private float gestureBase;
    /** 手势归属页：与 current 一致，用于判断翻页方向。 */
    private int anchorPage;
    private boolean dragging;
    private boolean draggingStarted;
    /** 该 View 区域内的横向手势不拦截，交给内部横向滑动组件。 */
    private View touchExclusion;
    private boolean skipGesture;

    /** 手势切页开关：默认关闭，只允许底栏点击（{@link #setCurrent}）切换页面。 */
    private boolean swipeEnabled = false;

    public void setSwipeEnabled(boolean enabled) {
        swipeEnabled = enabled;
    }

    public SwipePager(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClipChildren(true);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setTouchExclusion(View view) {
        touchExclusion = view;
    }

    public int current() {
        return current;
    }

    /** 程序切换页面：animate=true 时用滑动动画，否则立即就位。 */
    public void setCurrent(int index, boolean animate) {
        int count = getChildCount();
        if (count == 0) return;
        index = Math.max(0, Math.min(count - 1, index));
        cancelAnimator();
        current = index;
        applyAccessibility();
        if (animate && getWidth() > 0) {
            animateOffset(index, 260, false);
        } else {
            offset = index;
            applyOffset();
            if (listener != null) listener.onPageScrolled(offset);
        }
    }

    @Override
    public void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left;
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(0, 0, width, bottom - top);
        }
        applyOffset();
    }

    /** 判断按下位置是否落在内部横向组件上（屏幕坐标比较，兼容嵌套滚动）。 */
    private boolean inExclusion(MotionEvent down) {
        if (touchExclusion == null || touchExclusion.getVisibility() != View.VISIBLE) return false;
        int[] childLoc = new int[2];
        int[] selfLoc = new int[2];
        touchExclusion.getLocationOnScreen(childLoc);
        getLocationOnScreen(selfLoc);
        float x = down.getX() + selfLoc[0];
        float y = down.getY() + selfLoc[1];
        return x >= childLoc[0] && x <= childLoc[0] + touchExclusion.getWidth()
                && y >= childLoc[1] && y <= childLoc[1] + touchExclusion.getHeight();
    }

    /** 非当前页不参与无障碍朗读，避免读屏读到屏幕外的内容。 */
    private void applyAccessibility() {
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).setImportantForAccessibility(i == current
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                    : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }

    private void applyOffset() {
        int width = getWidth();
        if (width <= 0) return;
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).setTranslationX((i - offset) * width);
        }
    }

    private int pageCount() {
        return Math.max(1, getChildCount());
    }

    private int clampPage(int page) {
        return Math.max(0, Math.min(pageCount() - 1, page));
    }

    private int nearestPage() {
        return clampPage(Math.round(offset));
    }

    /** 进入手势前冻结在视觉位置：取消吸附动画，但不让旧动画把 offset 拉回终点。 */
    private void freezeForGesture() {
        cancelAnimator();
        gestureBase = offset;
        anchorPage = current;
        dragging = false;
        draggingStarted = false;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!swipeEnabled) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                skipGesture = inExclusion(ev);
                freezeForGesture();
                break;
            case MotionEvent.ACTION_MOVE: {
                if (draggingStarted) return true;
                if (skipGesture) return false;
                float dx = ev.getX() - downX;
                float dy = ev.getY() - downY;
                if (Math.abs(dx) > touchSlop * 1.2f && Math.abs(dx) > Math.abs(dy) * 1.1f) {
                    dragging = true;
                    draggingStarted = true;
                    startVelocity(ev);
                    ViewGroup parent = (ViewGroup) getParent();
                    if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                resetGesture();
                break;
            default:
                break;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!swipeEnabled) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = ev.getY();
                freezeForGesture();
                dragging = true;
                draggingStarted = true;
                startVelocity(ev);
                return true;
            case MotionEvent.ACTION_MOVE: {
                trackVelocity(ev);
                float dx = ev.getX() - downX;
                float target = gestureBase - dx / Math.max(1, getWidth());
                float min = 0f;
                float max = getChildCount() - 1;
                offset = Math.max(min, Math.min(max, target));
                applyOffset();
                if (listener != null) listener.onPageScrolled(offset);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                trackVelocity(ev);
                float dx = ev.getX() - downX;
                finishDrag(ev, dx);
                return true;
            }
            default:
                return true;
        }
    }

    private void resetGesture() {
        dragging = false;
        draggingStarted = false;
        recycleTracker();
    }

    private void recycleTracker() {
        if (tracker != null) {
            tracker.recycle();
            tracker = null;
        }
    }

    private void startVelocity(MotionEvent ev) {
        recycleTracker();
        tracker = VelocityTracker.obtain();
        tracker.addMovement(ev);
    }

    private void trackVelocity(MotionEvent ev) {
        if (tracker != null) tracker.addMovement(ev);
    }

    private void finishDrag(MotionEvent ev, float dx) {
        float vx = 0f;
        if (tracker != null) {
            tracker.computeCurrentVelocity(1000, 8000f);
            vx = tracker.getXVelocity();
            recycleTracker();
        }
        // 以“手势起点的视觉页”为基准（吸附动画中途按下时 current 还是旧页），
        // 并且一次手势最多翻一页，杜绝跳过中间页。
        int basePage = clampPage(Math.round(gestureBase));
        float travel = -dx / Math.max(1f, getWidth());
        int target;
        if (vx < -FLING_VELOCITY || travel > DRAG_DISTANCE) {
            target = basePage + 1;
        } else if (vx > FLING_VELOCITY || travel < -DRAG_DISTANCE) {
            target = basePage - 1;
        } else {
            // 没有越过阈值：吸附到视觉位置最近的一页（吸附动画被打断也成立）。
            target = Math.round(offset);
        }
        target = clampPage(target);
        target = Math.max(basePage - 1, Math.min(basePage + 1, target));
        boolean wasDragging = dragging;
        dragging = false;
        draggingStarted = false;
        if (!wasDragging && target == current && Math.abs(offset - target) < 0.001f) return;
        animateOffset(target, SETTLE_MS, target != current);
    }

    private void animateOffset(final int target, long duration, final boolean notify) {
        cancelAnimator();
        final int generation = animGeneration;
        // 物理弹簧吸附：阻尼 0.82 收尾干净、只有极轻微的落位感（不用过冲大的弹跳）。
        animator = Motion.spring(offset, target, 0.82f, 380f, v -> {
            if (generation != animGeneration) return;
            offset = v;
            applyOffset();
            if (listener != null) listener.onPageScrolled(offset);
        }, () -> {
            if (generation != animGeneration) return;
            animator = null;
            offset = target;
            applyOffset();
            boolean changed = current != target;
            current = target;
            applyAccessibility();
            if (listener != null) listener.onPageScrolled(offset);
            if (notify && changed && listener != null) listener.onPageSettled(target);
        });
    }

    /** 取消动画时移除监听，旧动画的 end 回调不会再改写 offset/current。 */
    private void cancelAnimator() {
        animGeneration++;
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
    }
}
