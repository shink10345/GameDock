package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.view.Gravity;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.AppIcons;
import com.dsh.gamedock.util.IconColors;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页“继续游玩”头版：露出下一张的大卡横向翻页。
 * 拖动超过约 14% 宽度或快速滑动即可翻页；滑动时卡片缩放渐隐，静止时有描边与装饰。
 */
public final class HeroCarousel extends FrameLayout {

    public interface OnGame {
        void run(Game game);
    }

    private static final int CARD_HEIGHT_DP = 200;
    private static final int DOTS_HEIGHT_DP = 20;
    private static final int GAP_DP = 10;
    private static final int PEEK_DP = 30;

    private final Theme theme;
    private final Scroller scroller;
    private final LinearLayout track;
    private final LinearLayout dots;
    private final OnGame onClick;
    private final OnGame onLaunch;
    private final OnGame onLongClick;
    private final int cardHeight;
    private int style;
    private final int gap;
    private final List<GameStat> items = new ArrayList<>();
    /** 每张卡的关键部件，用于“切换到大卡后”的灵动动效。 */
    private final List<Holder> holders = new ArrayList<>();
    private String signature = "";
    private int cardWidth;
    private int stride;
    /** 已经播过“到达动效”的卡片下标；拖远后重置，允许再次接近时重播。 */
    private int arrivedIndex = -1;
    /** 本次手势起点的卡片下标 + 是否已经拖离过半。 */
    private int gestureStartIndex = -1;
    private boolean movedAway;

    private static final class Holder {
        FrameLayout card;
        View iconBox;
        View stats;
        View cta;
    }

    public HeroCarousel(Context context, Theme theme, int style,
                        OnGame onClick, OnGame onLaunch, OnGame onLongClick) {
        super(context);
        this.theme = theme;
        this.style = style;
        this.onClick = onClick;
        this.onLaunch = onLaunch;
        this.onLongClick = onLongClick;
        cardHeight = Ui.dp(context, CARD_HEIGHT_DP);
        gap = Ui.dp(context, GAP_DP);

        track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setClipChildren(false);
        track.setClipToPadding(false);

        scroller = new Scroller(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        scroller.setOverScrollMode(OVER_SCROLL_NEVER);
        scroller.addView(track, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, cardHeight));
        addView(scroller, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight));

        dots = Ui.row(context);
        dots.setGravity(Gravity.CENTER);
        addView(dots, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
    }

    /** 0 图标取色，1 跟随主题。切换后重建卡片。 */
    public void setStyle(int style) {
        if (this.style == style) return;
        this.style = style;
        signature = "";
        setItems(new ArrayList<>(items));
    }

    public void setItems(List<GameStat> list) {
        List<GameStat> next = list == null ? new ArrayList<>() : list;
        StringBuilder sig = new StringBuilder().append("style").append(style).append('|');
        for (GameStat stat : next) {
            sig.append(stat.game.pkg).append(':').append(stat.totalMs)
                    .append(':').append(stat.lifetimeMs).append(':').append(stat.launches).append(';');
        }
        if (sig.toString().equals(signature)) return;
        signature = sig.toString();
        items.clear();
        items.addAll(next);
        track.removeAllViews();
        dots.removeAllViews();
        holders.clear();
        arrivedIndex = -1;
        for (GameStat stat : items) {
            track.addView(card(stat));
        }
        buildDots();
        dots.setVisibility(items.size() > 1 ? VISIBLE : GONE);
        scroller.scrollTo(0, 0);
        applyCardWidths();
        updateEffects(0);
        updateDots(0);
    }

    private void buildDots() {
        int size = Ui.dp(getContext(), 6);
        int space = Ui.dp(getContext(), 6);
        for (int i = 0; i < items.size(); i++) {
            View dot = new View(getContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.leftMargin = i == 0 ? 0 : space;
            dot.setLayoutParams(lp);
            dots.addView(dot);
        }
    }

    private void applyCardWidths() {
        int available = getWidth();
        if (available <= 0) available = Math.max(1, getResources().getDisplayMetrics().widthPixels
                - Ui.dp(getContext(), 32));
        if (items.size() <= 1) {
            cardWidth = available;
            stride = available;
        } else {
            cardWidth = Math.max(1, available - Ui.dp(getContext(), PEEK_DP));
            stride = cardWidth + gap;
        }
        for (int i = 0; i < track.getChildCount(); i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    cardWidth, cardHeight);
            lp.rightMargin = i == track.getChildCount() - 1 ? 0 : gap;
            track.getChildAt(i).setLayoutParams(lp);
        }
    }

    /**
     * 图标主色 → M3 色调：先大幅混入容器色（保证和主题同族），再把亮度夹到
     * 深色 0.30 / 浅色 0.80 附近，避免卡片发脏、发艳或与背景糊在一起。
     */
    private static int tonalize(int argb, Theme theme, boolean dark) {
        return com.dsh.gamedock.ui.theme.Tint.of(argb, theme);
    }

    private View card(GameStat stat) {
        final Game game = stat.game;
        Context context = getContext();
        int[] iconColors = IconColors.of(context, game.pkg, game.versionCode, theme);
        int tonal = com.dsh.gamedock.ui.theme.Tint.of(iconColors[0], theme);

        // Google Play 式头版：上亮下暗的深色渐变封面色，白色文字浮在上面。
        // 背景四档只决定渐变来源色，保证头版始终是一张"深色封面"。
        int base;
        if (style == 1) {
            base = theme.primary;
        } else if (style == 2) {
            base = theme.surfaceContainerHighest;
        } else {
            base = tonal;
        }
        int top = Theme.blend(base, 0xFF000000, 0.28f);
        int bottom = Theme.blend(base, 0xFF000000, 0.82f);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{top, bottom});
        bg.setCornerRadius(Ui.dpF(context, Ui.RADIUS_SECTION));

        final int onColor = 0xFFFFFFFF;
        final int muted = 0xC4FFFFFF;
        final int onBadge = 0xFF1B1B1F;

        FrameLayout card = new FrameLayout(context);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("继续游玩：" + game.title + "，近 7 天 "
                + TimeText.steam(stat.totalMs) + "，点按查看详情");

        // 封面优先级：官方资讯配图（B站宣传图 / 公告长图）> 游戏图标 > 渐变色。
        // 配图来自该游戏最近一条带图的资讯，离线时用游戏图标顶上，下载完成再淡入替换。
        String imageUrl = com.dsh.gamedock.data.Db.get(context)
                .latestNewsImageForPkg(game.pkg);
        Bitmap photo = imageUrl.isEmpty() ? null
                : com.dsh.gamedock.util.ImageCache.cached(context, imageUrl);
        android.util.Log.d("GameDock", "hero " + game.pkg + " url="
                + (imageUrl.isEmpty() ? "none" : imageUrl) + " cached=" + (photo != null));
        Bitmap cover = photo != null ? photo
                : AppIcons.load(context, game.pkg, Ui.dp(context, 240));
        ImageView coverView = new ImageView(context);
        coverView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (cover != null) coverView.setImageBitmap(cover);
        card.addView(coverView, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        View scrim = new View(context);
        scrim.setBackgroundColor(0x5C000000);
        card.addView(scrim, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (photo == null && !imageUrl.isEmpty()) {
            com.dsh.gamedock.util.ImageCache.load(context, imageUrl, Ui.dp(context, 480), bmp -> {
                if (bmp == null || coverView.getParent() == null) return;
                coverView.setAlpha(0f);
                coverView.setImageBitmap(bmp);
                coverView.animate().alpha(1f).setDuration(Motion.duration(240)).start();
            });
        }
        Ui.pressScale(card);
        card.setOnClickListener(v -> {
            if (onClick != null) onClick.run(game);
        });
        card.setOnLongClickListener(v -> {
            if (onLongClick != null) onLongClick.run(game);
            return true;
        });

        LinearLayout column = Ui.column(context);
        int pad = Ui.dp(context, 16);
        column.setPadding(pad, pad, pad, pad);
        card.addView(column, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));

        // 顶部：不再放「继续游玩」胶囊，只留右上角图标（渐变色模式下的标识）。
        LinearLayout head = Ui.row(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View headSpacer = new View(context);
        head.addView(headSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        Holder holder = new Holder();
        holder.card = card;
        // 有封面图时不再放右上角小图标：图标已经是整张卡片的底了。
        if (cover == null) {
            int iconSize = Ui.dp(context, 42);
            FrameLayout iconBox = new FrameLayout(context);
            iconBox.setBackground(Ui.rounded(context, 0x33FFFFFF, 12));
            iconBox.setClipToOutline(true);
            head.addView(iconBox, new LinearLayout.LayoutParams(iconSize, iconSize));
            holder.iconBox = iconBox;
            Bitmap bitmap = AppIcons.load(context, game.pkg, iconSize);
            if (bitmap != null) {
                ImageView icon = new ImageView(context);
                icon.setImageBitmap(bitmap);
                icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iconBox.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize));
            } else {
                TextView letter = Ui.text(context, game.title.isEmpty() ? "?"
                                : game.title.substring(0, 1), 18f, onColor, Typeface.BOLD);
                letter.setGravity(Gravity.CENTER);
                iconBox.addView(letter, new FrameLayout.LayoutParams(iconSize, iconSize));
            }
        }
        column.addView(head);

        // 底部渐变压暗：封面图里可能自带文字（游戏 logo、活动标题），
        // 在文字区加一层从透明到黑的渐变，白色标题才不会和底色文字糊在一起。
        View fade = new View(context);
        android.graphics.drawable.GradientDrawable fadeDrawable =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x00000000, 0x99000000});
        fade.setBackground(fadeDrawable);
        FrameLayout.LayoutParams fadeLp = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, Ui.dp(context, 130), Gravity.BOTTOM);
        card.addView(fade, fadeLp);

        View filler = new View(context);
        column.addView(filler, new LinearLayout.LayoutParams(1, 0, 1f));

        // 底部：白色大标题 + 一行摘要，Play 卡的信息层级。
        TextView title = Ui.text(context, game.title, 20f, onColor, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLineSpacing(Ui.dp(context, 1), 1f);
        // 文字阴影是"模糊"的柔边，配合底部渐变让标题从截图背景里立起来。
        title.setShadowLayer(Ui.dp(context, 8), 0, Ui.dp(context, 2), 0xCC000000);
        column.addView(title);

        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        LinearLayout stats = Ui.row(context);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        TextView subText = Ui.text(context, channel + " · 近 7 天 "
                        + TimeText.steam(stat.totalMs) + " · " + lastPlayedText(stat),
                12f, muted, Typeface.NORMAL);
        subText.setShadowLayer(Ui.dp(context, 6), 0, Ui.dp(context, 1), 0xCC000000);
        stats.addView(subText, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(context, 4);
        column.addView(stats, statsLp);
        holder.stats = stats;

        LinearLayout cta = Ui.row(context);
        cta.setGravity(Gravity.CENTER_VERTICAL);
        cta.setBackground(Ui.rounded(context, 0xE6FFFFFF,
                com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        cta.setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 18), 0);
        cta.setClickable(true);
        cta.setFocusable(true);
        cta.setContentDescription("启动 " + game.title);
        Ui.pressScale(cta);
        cta.setOnClickListener(v -> {
            if (onLaunch != null) onLaunch.run(game);
        });
        cta.addView(Ui.icon(context, Icons.of("play"), 15, onBadge));
        TextView ctaLabel = Ui.text(context, "继续游玩", 12f, onBadge, Typeface.BOLD);
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        ctlp.leftMargin = Ui.dp(context, 5);
        cta.addView(ctaLabel, ctlp);
        LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.dp(context, 34));
        ctaLp.topMargin = Ui.dp(context, 8);
        column.addView(cta, ctaLp);
        holder.cta = cta;
        holders.add(holder);
        return card;
    }

    private String lastPlayedText(GameStat stat) {
        long last = Math.max(stat.lastPlayed, stat.game.lastPlayed);
        return last <= 0 ? "尚未游玩" : TimeText.relative(last, System.currentTimeMillis());
    }

    private void updateEffects(int scrollX) {
        int w = getWidth();
        if (w <= 0) return;
        int step = stride > 0 ? stride : w;
        for (int i = 0; i < track.getChildCount(); i++) {
            View card = track.getChildAt(i);
            float offset = i * step - scrollX;
            float norm = Math.min(1f, Math.abs(offset) / Math.max(1f, step));
            float scale = 1f - 0.05f * norm;
            card.setScaleX(scale);
            card.setScaleY(scale);
            card.setAlpha(1f - 0.22f * norm);
        }
    }

    private void updateDots(int scrollX) {
        if (dots.getChildCount() == 0) return;
        int step = stride > 0 ? stride : 1;
        int nearest = Math.max(0, Math.min(dots.getChildCount() - 1, Math.round(scrollX / (float) step)));
        for (int i = 0; i < dots.getChildCount(); i++) {
            int color = i == nearest ? theme.primary : Theme.alpha(theme.outlineVariant, 0.9f);
            dots.getChildAt(i).setBackground(Ui.rounded(getContext(), color, 3));
            dots.getChildAt(i).setAlpha(i == nearest ? 1f : 0.7f);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec,
                MeasureSpec.makeMeasureSpec(cardHeight + Ui.dp(getContext(), DOTS_HEIGHT_DP),
                        MeasureSpec.EXACTLY));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyCardWidths();
        updateEffects(scroller.getScrollX());
        updateDots(scroller.getScrollX());
    }

    private final class Scroller extends HorizontalScrollView {
        private VelocityTracker tracker;
        private float downX;

        Scroller(Context context) {
            super(context);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (tracker != null) {
                tracker.recycle();
                tracker = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                // DOWN 通常被子卡片消费，这里先记下起点与速度轨迹。
                downX = ev.getX();
                int step = stride > 0 ? stride : Math.max(1, getWidth());
                gestureStartIndex = Math.max(0, Math.round(getScrollX() / (float) step));
                movedAway = false;
                if (tracker == null) tracker = VelocityTracker.obtain();
                tracker.clear();
                tracker.addMovement(ev);
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    if (tracker == null) tracker = VelocityTracker.obtain();
                    tracker.clear();
                    tracker.addMovement(ev);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (tracker != null) tracker.addMovement(ev);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float vx = 0f;
                    if (tracker != null) {
                        tracker.addMovement(ev);
                        tracker.computeCurrentVelocity(1000, 6000f);
                        vx = tracker.getXVelocity();
                        tracker.recycle();
                        tracker = null;
                    }
                    float dx = downX - ev.getX();
                    boolean handled = super.onTouchEvent(ev);
                    snap(dx, vx);
                    return handled;
                default:
                    break;
            }
            return super.onTouchEvent(ev);
        }

        /** 交给 snap 处理，禁用系统 fling，避免和吸附打架。 */
        @Override
        public void fling(int velocityX) {
        }

        @Override
        protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            updateEffects(l);
            updateDots(l);
            maybeArrive(l);
        }
    }

    private ValueAnimator snapAnimator;

    /** 翻页动画走全局速率，和页面切换保持一致；停稳后给新卡播放灵动动效。 */
    private void animateTo(int targetX) {
        if (snapAnimator != null) snapAnimator.cancel();
        final int from = scroller.getScrollX();
        if (from == targetX) return;
        // 物理弹簧吸附：阻尼 0.9（几乎不过冲），刚度 420，落位更"贴手"，不再有匀速尾段的生硬感。
        snapAnimator = Motion.spring(from, targetX, 0.9f, 420f,
                v -> scroller.scrollTo(Math.round(v), 0), null);
    }

    /**
     * 滑动中按距离衔接“到达动效”（0.13.0 的观感：图标先缩后放、数据行上浮淡入、CTA 弹性归位）。
     * 当目标卡已经进入 68% 以上（|位置差| <= 0.32）时开始，正好在吸附结束时播完；
     * 用户拖远（> 0.5）后重置，允许再次接近时重播。
     */
    private void maybeArrive(int scrollX) {
        if (items.isEmpty()) return;
        int step = stride > 0 ? stride : getWidth();
        if (step <= 0) return;
        float pos = scrollX / (float) step;
        int target = Math.max(0, Math.min(items.size() - 1, Math.round(pos)));
        float dist = Math.abs(pos - target);
        if (!movedAway && gestureStartIndex >= 0
                && Math.abs(pos - gestureStartIndex) > 0.5f) {
            movedAway = true;
        }
        // 刚起手的当前卡不播动效；只有“换了卡”或“拖远后又回到起点卡”才播。
        boolean worthPlaying = target != gestureStartIndex || movedAway;
        if (dist <= 0.32f && worthPlaying) {
            if (arrivedIndex != target) {
                arrivedIndex = target;
                playArriving(target);
            }
        } else if (dist > 0.5f && arrivedIndex == target) {
            arrivedIndex = -1;
        }
    }

    /** 0.13.0 版到达动效（错峰 60/80/110ms，全部走 Motion.duration）。 */
    private void playArriving(int index) {
        if (index < 0 || index >= holders.size()) return;
        Holder h = holders.get(index);
        if (h == null) return;
        if (h.iconBox != null) {
            h.iconBox.animate().cancel();
            h.iconBox.setScaleX(0.78f);
            h.iconBox.setScaleY(0.78f);
            // 图标用物理弹簧放大：阻尼 0.6，落位时有一点点"弹"（M3 Expressive 观感）。
            Motion.spring(0.78f, 1f, 0.6f, 360f, v -> {
                h.iconBox.setScaleX(v);
                h.iconBox.setScaleY(v);
            }, null);
        }
        if (h.stats != null) {
            h.stats.animate().cancel();
            h.stats.setAlpha(0.35f);
            h.stats.setTranslationY(Ui.dpF(getContext(), 6));
            h.stats.animate().alpha(1f).translationY(0f)
                    .setStartDelay(Motion.duration(80L))
                    .setDuration(Motion.duration(320L))
                    .setInterpolator(Motion.EMPHASIZED).start();
        }
        if (h.cta != null) {
            h.cta.animate().cancel();
            h.cta.setScaleX(0.92f);
            h.cta.setScaleY(0.92f);
            h.cta.animate().scaleX(1f).scaleY(1f)
                    .setStartDelay(Motion.duration(110L))
                    .setDuration(Motion.duration(440L))
                    .setInterpolator(Motion.ELASTIC).start();
        }
    }



    /** 松手后吸附到目标卡：拖动超过 14% 或速度超过 480 就翻页。 */
    private void snap(float dx, float vx) {
        if (items.isEmpty()) return;
        int step = stride > 0 ? stride : getWidth();
        if (step <= 0) return;
        float pos = scroller.getScrollX() / (float) step;
        int target = Math.round(pos);
        if (Math.abs(vx) > 480) {
            target = vx < 0 ? (int) Math.floor(pos) + 1 : (int) Math.ceil(pos) - 1;
        } else if (dx > step * 0.14f) {
            target = (int) Math.floor(pos) + 1;
        } else if (dx < -step * 0.14f) {
            target = (int) Math.ceil(pos) - 1;
        }
        target = Math.max(0, Math.min(items.size() - 1, target));
        animateTo(target * step);
    }
}
