package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

/**
 * 自绘控件的无障碍桥（不依赖 AndroidX：这个工程没有 ExploreByTouchHelper）。
 *
 * <p>自绘图表在无障碍树里只有一个"整块 View"。{@link VirtualNodes} 把这块区域
 * 拆成若干虚拟子节点，读屏可以逐根柱子/逐个时段聚焦、朗读，点按也能落到具体数据项；
 * 触摸探索时按手指位置映射到对应节点，和原生图表的手感一致。</p>
 */
public final class A11y {

    private A11y() {
    }

    /** 无障碍是否开启：关闭时发事件会抛 IllegalStateException（新系统会直接检查）。 */
    public static boolean enabled(View view) {
        AccessibilityManager manager =
                (AccessibilityManager) view.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
        return manager != null && manager.isEnabled();
    }

    /** 播报一句话；无障碍关闭时什么也不做。 */
    public static void announce(View view, CharSequence text) {
        if (text == null || text.length() == 0 || !enabled(view)) return;
        view.announceForAccessibility(text);
    }

    /** 纯装饰视图（指示条、底色块）：读屏直接跳过，避免出现无名的空节点。 */
    public static void decorative(View view) {
        view.setFocusable(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /**
     * 虚拟子节点集合。子类只描述"有几项、每项念什么、范围多大、能不能点"，
     * 节点信息、焦点/悬停状态、事件派发都在这里统一处理。
     */
    public abstract static class VirtualNodes extends AccessibilityNodeProvider {

        /** 没有命中的虚拟节点。 */
        private static final int INVALID_ID = -1;

        private final View host;
        private final Rect bounds = new Rect();
        private final Rect screen = new Rect();
        private final int[] location = new int[2];
        private int hovered = INVALID_ID;
        private int focused = INVALID_ID;

        protected VirtualNodes(View host) {
            this.host = host;
        }

        /** 子节点数量。 */
        public abstract int count();

        /** 第 index 项朗读的文字。 */
        protected abstract CharSequence text(int index);

        /** 第 index 项在宿主坐标系中的区域（用于触摸探索与节点范围）。 */
        protected abstract void bounds(int index, Rect out);

        /** 是否可点按（可点按才会带 ACTION_CLICK 并被读屏念成按钮）。 */
        protected boolean clickable(int index) {
            return false;
        }

        /** 是否处于选中态（读屏会念"已选择"）。 */
        protected boolean selected(int index) {
            return false;
        }

        /** 节点类名，默认普通 View。 */
        protected String className(int index) {
            return "android.view.View";
        }

        /** 读屏点按该节点；返回 true 表示已处理。 */
        protected boolean onClick(int index) {
            return false;
        }

        @Override
        public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
            if (virtualViewId == HOST_VIEW_ID) {
                AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(host);
                host.onInitializeAccessibilityNodeInfo(info);
                int count = count();
                for (int i = 0; i < count; i++) info.addChild(host, i);
                return info;
            }
            if (virtualViewId < 0 || virtualViewId >= count()) return null;
            bounds(virtualViewId, bounds);
            AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(host, virtualViewId);
            info.setParent(host);
            info.setClassName(className(virtualViewId));
            info.setContentDescription(text(virtualViewId));
            info.setBoundsInParent(bounds);
            host.getLocationOnScreen(location);
            screen.set(bounds);
            screen.offset(location[0], location[1]);
            info.setBoundsInScreen(screen);
            info.setEnabled(host.isEnabled());
            info.setVisibleToUser(true);
            info.setFocusable(true);
            info.setSelected(selected(virtualViewId));
            if (clickable(virtualViewId)) {
                info.setClickable(true);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            }
            if (focused == virtualViewId) {
                info.setAccessibilityFocused(true);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
            } else {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS);
            }
            return info;
        }

        @Override
        public boolean performAction(int virtualViewId, int action, Bundle arguments) {
            if (virtualViewId == HOST_VIEW_ID) return host.performAccessibilityAction(action, arguments);
            if (virtualViewId < 0 || virtualViewId >= count()) return false;
            if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                if (focused == virtualViewId) return false;
                focused = virtualViewId;
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS) {
                if (focused != virtualViewId) return false;
                focused = INVALID_ID;
                send(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED);
                return true;
            }
            if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                return clickable(virtualViewId) && onClick(virtualViewId);
            }
            return false;
        }

        @Override
        public AccessibilityNodeInfo findFocus(int focus) {
            if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY && focused != INVALID_ID) {
                return createAccessibilityNodeInfo(focused);
            }
            return null;
        }

        /** 点按/选中变化后补一个事件，读屏会念出新的选中项。 */
        public void announceSelection(int index) {
            if (index < 0 || index >= count()) return;
            send(index, AccessibilityEvent.TYPE_VIEW_SELECTED);
        }

        /**
         * 触摸探索：手指划过时把焦点移到手指下的那一项。
         * 无障碍没开或没开触摸探索时返回 false，交回给普通触摸流程。
         */
        public boolean dispatchHover(MotionEvent event) {
            AccessibilityManager manager =
                    (AccessibilityManager) host.getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (manager == null || !manager.isEnabled() || !manager.isTouchExplorationEnabled()) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_MOVE: {
                    int index = indexAt(event.getX(), event.getY());
                    if (index != hovered) {
                        if (hovered != INVALID_ID) send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                        hovered = index;
                        if (index != INVALID_ID) {
                            send(index, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER);
                            if (focused != index) {
                                focused = index;
                                send(index, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                            }
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_HOVER_EXIT: {
                    if (hovered != INVALID_ID) {
                        send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT);
                        hovered = INVALID_ID;
                    }
                    return true;
                }
                default:
                    return false;
            }
        }

        private int indexAt(float x, float y) {
            int count = count();
            for (int i = 0; i < count; i++) {
                bounds(i, bounds);
                if (bounds.contains((int) x, (int) y)) return i;
            }
            return INVALID_ID;
        }

        private void send(int index, int type) {
            if (index < 0 || index >= count()) return;
            if (host.getParent() == null) return;
            // 无障碍关闭时 requestSendAccessibilityEvent 会抛 IllegalStateException，
            // 普通用户（从没开过读屏）点柱子就会崩，所以先判断。
            if (!A11y.enabled(host)) return;
            AccessibilityEvent event = AccessibilityEvent.obtain(type);
            event.setSource(host, index);
            event.setPackageName(host.getContext().getPackageName());
            event.setClassName(className(index));
            CharSequence label = text(index);
            if (label != null) event.getText().add(label);
            event.setEnabled(host.isEnabled());
            host.getParent().requestSendAccessibilityEvent(host, event);
        }
    }
}
