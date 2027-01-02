package com.dsh.gamedock.ui.widget;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.NewsImages;

import java.util.List;

/**
 * 资讯缩略图全屏放大看图器：点击缩略图平滑展开，支持双指缩放、双击放大、
 * 多图左右滑动切换与平滑退出；先展示已缓存缩略图再无感替换高清图，零白屏闪烁。
 */
public final class NewsImageViewer {

    private NewsImageViewer() {
    }

    public static void show(Context context, Theme theme, List<String> urls, int startIndex,
                            Bitmap initialPreview, boolean allowSquare,
                            String title, Runnable onOpenSource) {
        if (context == null || urls == null || urls.isEmpty()) return;
        new ViewerDialog(context, theme, urls, startIndex, initialPreview,
                allowSquare, title, onOpenSource).show();
    }

    private static final class ViewerDialog extends Dialog {
        private final Context ctx;
        private final Theme theme;
        private final List<String> urls;
        private final boolean allowSquare;
        private final String title;
        private final Runnable onOpenSource;

        private final FrameLayout root;
        private final View backdrop;
        private final ZoomImageView imageView;
        private final TextView counterPill;
        private final LinearLayout topOverlay;
        private final LinearLayout bottomOverlay;

        private int index;
        private boolean closing;
        private NewsImages.Request activeRequest;

        ViewerDialog(Context context, Theme theme, List<String> urls, int startIndex,
                     Bitmap initialPreview, boolean allowSquare,
                     String title, Runnable onOpenSource) {
            super(context, android.R.style.Theme_Translucent_NoTitleBar);
            this.ctx = context;
            this.theme = theme;
            this.urls = urls;
            this.allowSquare = allowSquare;
            this.title = title == null ? "" : title;
            this.onOpenSource = onOpenSource;
            this.index = Math.max(0, Math.min(urls.size() - 1, startIndex));

            Window w = getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                w.setStatusBarColor(Color.TRANSPARENT);
                w.setNavigationBarColor(Color.TRANSPARENT);
                w.setWindowAnimations(0);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    WindowManager.LayoutParams lp = w.getAttributes();
                    lp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    w.setAttributes(lp);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    w.setDecorFitsSystemWindows(false);
                }
            }

            root = new FrameLayout(ctx);
            setContentView(root);

            backdrop = new View(ctx);
            backdrop.setBackgroundColor(0xF0000000);
            backdrop.setAlpha(0f);
            root.addView(backdrop, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            imageView = new ZoomImageView(ctx);
            imageView.setAlpha(0f);
            imageView.setScaleX(0.92f);
            imageView.setScaleY(0.92f);
            imageView.setListener(new ZoomImageView.Listener() {
                @Override
                public void onSingleTap() {
                    closeSmooth();
                }

                @Override
                public void onSwipeDelta(int dir) {
                    if (urls.size() <= 1) return;
                    int next = index + dir;
                    if (next >= 0 && next < urls.size()) {
                        switchTo(next, dir);
                    }
                }
            });
            root.addView(imageView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // 顶部浮层：页码指示 + 关闭按钮
            topOverlay = Ui.row(ctx);
            topOverlay.setGravity(Gravity.CENTER_VERTICAL);
            topOverlay.setBackground(scrim(true));
            topOverlay.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 18));
            topOverlay.setAlpha(0f);

            counterPill = Ui.text(ctx, "", 12.5f, 0xFFFFFFFF, Typeface.BOLD);
            counterPill.setBackground(Ui.rounded(ctx, 0x66000000, M3E.SHAPE_FULL));
            counterPill.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 4), Ui.dp(ctx, 10), Ui.dp(ctx, 4));
            counterPill.setVisibility(urls.size() > 1 ? View.VISIBLE : View.GONE);
            topOverlay.addView(counterPill);

            topOverlay.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

            FrameLayout closeBtn = Ui.iconButton(ctx, theme, Icons.of("close"), 20, 0xFFFFFFFF,
                    v -> closeSmooth(), 10);
            closeBtn.setBackground(Ui.rounded(ctx, 0x66000000, M3E.SHAPE_FULL));
            closeBtn.setClipToOutline(true);
            closeBtn.setContentDescription("关闭预览");
            topOverlay.addView(closeBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 40), Ui.dp(ctx, 40)));

            root.addView(topOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

            // 底部浮层：标题 + 原文跳转
            bottomOverlay = Ui.row(ctx);
            bottomOverlay.setGravity(Gravity.CENTER_VERTICAL);
            bottomOverlay.setBackground(scrim(false));
            bottomOverlay.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 22), Ui.dp(ctx, 18), Ui.dp(ctx, 18));
            bottomOverlay.setAlpha(0f);

            TextView caption = Ui.text(ctx, this.title, 13.5f, 0xEEFFFFFF, Typeface.NORMAL);
            caption.setMaxLines(2);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setLineSpacing(Ui.dp(ctx, 2), 1f);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.rightMargin = Ui.dp(ctx, 12);
            bottomOverlay.addView(caption, clp);

            if (this.onOpenSource != null) {
                TextView openBtn = Ui.text(ctx, "看原文", 12.5f, 0xFFFFFFFF, Typeface.BOLD);
                openBtn.setBackground(Ui.roundedStroke(ctx, 0x38FFFFFF, M3E.SHAPE_FULL, 0x55FFFFFF, 0.5f));
                openBtn.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 7), Ui.dp(ctx, 12), Ui.dp(ctx, 7));
                openBtn.setClickable(true);
                openBtn.setFocusable(true);
                Ui.setRipple(openBtn, 0xFFFFFFFF, M3E.SHAPE_FULL);
                Ui.pressScale(openBtn);
                openBtn.setOnClickListener(v -> {
                    closeSmooth();
                    root.postDelayed(this.onOpenSource, Motion.duration(120));
                });
                bottomOverlay.addView(openBtn);
            }

            root.addView(bottomOverlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

            Ui.listenInsets(root, (top, bottom) -> {
                topOverlay.setPadding(Ui.dp(ctx, 16), top + Ui.dp(ctx, 10),
                        Ui.dp(ctx, 16), Ui.dp(ctx, 16));
                bottomOverlay.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 22),
                        Ui.dp(ctx, 18), bottom + Ui.dp(ctx, 16));
            });

            if (initialPreview != null && !initialPreview.isRecycled()) {
                imageView.setImageBitmap(initialPreview);
            }
            updateCounter();
            loadCurrentHighRes();
            playEnter();
        }

        @Override
        protected void onStart() {
            super.onStart();
            Window w = getWindow();
            if (w != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    c.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                    c.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
        }

        private void playEnter() {
            long ms = Motion.duration(220);
            backdrop.animate().alpha(1f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
            imageView.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(ms).setInterpolator(Motion.EMPHASIZED).start();
            topOverlay.animate().alpha(1f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
            bottomOverlay.animate().alpha(1f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
        }

        private void switchTo(int newIndex, int dir) {
            index = newIndex;
            updateCounter();
            float shift = Ui.dp(ctx, dir > 0 ? 28 : -28);
            imageView.animate().cancel();
            imageView.setAlpha(0.35f);
            imageView.setTranslationX(shift);
            imageView.animate().alpha(1f).translationX(0f)
                    .setDuration(Motion.duration(200))
                    .setInterpolator(Motion.EMPHASIZED).start();
            loadCurrentHighRes();
        }

        private void updateCounter() {
            if (urls.size() > 1) {
                counterPill.setText((index + 1) + " / " + urls.size());
            }
        }

        private void loadCurrentHighRes() {
            if (activeRequest != null) {
                activeRequest.cancel();
                activeRequest = null;
            }
            final int wantIndex = index;
            String url = urls.get(wantIndex);
            int targetW = ctx.getResources().getDisplayMetrics().widthPixels;
            NewsImages.Callback cb = new NewsImages.Callback() {
                @Override
                public void onLoaded(Bitmap bitmap, boolean fromMemory) {
                    activeRequest = null;
                    if (closing || wantIndex != index) return;
                    imageView.setImageBitmap(bitmap);
                }

                @Override
                public void onFailed() {
                    activeRequest = null;
                }
            };
            activeRequest = allowSquare
                    ? NewsImages.loadTile(ctx, url, targetW, cb)
                    : NewsImages.load(ctx, url, targetW, cb);
        }

        private void closeSmooth() {
            if (closing) return;
            closing = true;
            if (activeRequest != null) {
                activeRequest.cancel();
                activeRequest = null;
            }
            long ms = Motion.duration(170);
            backdrop.animate().cancel();
            imageView.animate().cancel();
            topOverlay.animate().cancel();
            bottomOverlay.animate().cancel();
            if (ms <= 0) {
                dismiss();
                return;
            }
            backdrop.animate().alpha(0f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
            topOverlay.animate().alpha(0f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
            bottomOverlay.animate().alpha(0f).setDuration(ms).setInterpolator(Motion.STANDARD).start();
            imageView.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f)
                    .setDuration(ms).setInterpolator(Motion.STANDARD)
                    .withEndAction(() -> {
                        try {
                            dismiss();
                        } catch (Throwable ignored) {
                        }
                    }).start();
        }

        @Override
        public void onBackPressed() {
            closeSmooth();
        }

        private static Drawable scrim(boolean topDown) {
            return new GradientDrawable(
                    topDown ? GradientDrawable.Orientation.TOP_BOTTOM
                            : GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{0x99000000, 0x00000000});
        }
    }

    /** 轻量可缩放看图视图：适配屏幕居中展示 + 双指缩放 + 双击放大/还原 + 1x 态左右滑切图。 */
    private static final class ZoomImageView extends ImageView {

        interface Listener {
            void onSingleTap();

            void onSwipeDelta(int dir);
        }

        private static final float MIN_SCALE = 1f;
        private static final float MAX_SCALE = 3.5f;

        private final Matrix drawMatrix = new Matrix();
        private final float[] values = new float[9];
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private Listener listener;

        private float baseScale = 1f;
        private float currentScale = 1f;
        private float transX;
        private float transY;
        private float lastX;
        private float lastY;
        private boolean dragging;
        private ValueAnimator zoomAnim;

        ZoomImageView(Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector d) {
                            float factor = d.getScaleFactor();
                            float target = Math.max(MIN_SCALE, Math.min(MAX_SCALE, currentScale * factor));
                            float ratio = target / currentScale;
                            currentScale = target;
                            float px = d.getFocusX() - getWidth() / 2f;
                            float py = d.getFocusY() - getHeight() / 2f;
                            transX = (transX - px) * ratio + px;
                            transY = (transY - py) * ratio + py;
                            clampAndApply();
                            return true;
                        }
                    });
            gestureDetector = new GestureDetector(context,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onSingleTapConfirmed(MotionEvent e) {
                            if (listener != null) listener.onSingleTap();
                            return true;
                        }

                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            float target = currentScale > 1.25f ? 1f : 2.3f;
                            animateZoomTo(target, e.getX(), e.getY());
                            return true;
                        }

                        @Override
                        public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                            if (currentScale <= 1.05f && listener != null
                                    && Math.abs(vx) > Math.abs(vy) && Math.abs(vx) > 600f) {
                                listener.onSwipeDelta(vx < 0 ? 1 : -1);
                                return true;
                            }
                            return false;
                        }
                    });
        }

        void setListener(Listener listener) {
            this.listener = listener;
        }

        @Override
        public void setImageBitmap(Bitmap bm) {
            super.setImageBitmap(bm);
            resetFit();
        }

        @Override
        protected boolean setFrame(int l, int t, int r, int b) {
            boolean changed = super.setFrame(l, t, r, b);
            if (changed) resetFit();
            return changed;
        }

        private void resetFit() {
            if (zoomAnim != null) {
                zoomAnim.cancel();
                zoomAnim = null;
            }
            Drawable d = getDrawable();
            int vw = getWidth();
            int vh = getHeight();
            if (d == null || vw <= 0 || vh <= 0) return;
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) return;
            baseScale = Math.min((float) vw / dw, (float) vh / dh);
            currentScale = 1f;
            transX = 0f;
            transY = 0f;
            clampAndApply();
        }

        private void animateZoomTo(float targetScale, float focusX, float focusY) {
            if (zoomAnim != null) zoomAnim.cancel();
            final float startScale = currentScale;
            final float startTx = transX;
            final float startTy = transY;
            final float endTx;
            final float endTy;
            if (targetScale <= 1.01f) {
                endTx = 0f;
                endTy = 0f;
            } else {
                float px = focusX - getWidth() / 2f;
                float py = focusY - getHeight() / 2f;
                float ratio = targetScale / startScale;
                endTx = (startTx - px) * ratio + px;
                endTy = (startTy - py) * ratio + py;
            }
            zoomAnim = ValueAnimator.ofFloat(0f, 1f);
            zoomAnim.setDuration(Motion.duration(200));
            zoomAnim.setInterpolator(Motion.EMPHASIZED);
            zoomAnim.addUpdateListener(a -> {
                float t = (float) a.getAnimatedValue();
                currentScale = startScale + (targetScale - startScale) * t;
                transX = startTx + (endTx - startTx) * t;
                transY = startTy + (endTy - startTy) * t;
                clampAndApply();
            });
            zoomAnim.start();
        }

        private void clampAndApply() {
            Drawable d = getDrawable();
            int vw = getWidth();
            int vh = getHeight();
            if (d == null || vw <= 0 || vh <= 0) return;
            float dw = d.getIntrinsicWidth();
            float dh = d.getIntrinsicHeight();
            float totalScale = baseScale * currentScale;
            float maxX = Math.max(0f, (dw * totalScale - vw) / 2f);
            float maxY = Math.max(0f, (dh * totalScale - vh) / 2f);
            transX = Math.max(-maxX, Math.min(maxX, transX));
            transY = Math.max(-maxY, Math.min(maxY, transY));

            drawMatrix.reset();
            drawMatrix.postTranslate(-dw / 2f, -dh / 2f);
            drawMatrix.postScale(totalScale, totalScale);
            drawMatrix.postTranslate(vw / 2f + transX, vh / 2f + transY);
            setImageMatrix(drawMatrix);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                lastX = event.getX();
                lastY = event.getY();
                dragging = true;
            } else if (action == MotionEvent.ACTION_MOVE && dragging
                    && !scaleDetector.isInProgress() && currentScale > 1.02f) {
                transX += event.getX() - lastX;
                transY += event.getY() - lastY;
                lastX = event.getX();
                lastY = event.getY();
                clampAndApply();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                    || action == MotionEvent.ACTION_POINTER_UP) {
                dragging = false;
            }
            return true;
        }
    }
}
