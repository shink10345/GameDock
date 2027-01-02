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

    private static final int CARD_HEIGHT_DP = 212;
    private static final int DOTS_HEIGHT_DP = 20;
    private static final int GAP_DP = 10;
    private static final int PEEK_DP = 30;

    private final Theme theme;
    private final Scroller scroller;
    private final LinearLayout track;
    private final DotIndicator dots;
    private final OnGame onClick;
    private final OnGame onLaunch;
    private final OnGame onLongClick;
    private final int cardHeight;
    private int style;
    private final int gap;
    private String activePkg;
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
        TextView meta;
        TextView footHint;
        TextView ctaLabel;
        String pkg;
        String defaultMeta;
        String defaultFootHint;
    }

    public HeroCarousel(Context context, Theme theme, int style,
                        OnGame onClick, OnGame onLaunch, OnGame onLongClick) {
        super(context);
        this.theme = theme;
        this.style = style;
        this.onClick = onClick;
        this.onLaunch = onLaunch;
        this.onLongClick = onLongClick;
        float fontScale = context.getResources().getConfiguration().fontScale;
        float extraScale = Math.max(1f, 1f + (fontScale - 1f) * 0.55f);
        cardHeight = Ui.dp(context, Math.round(CARD_HEIGHT_DP * extraScale));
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

        dots = new DotIndicator(context, theme);
        addView(dots, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                Ui.dp(context, DOTS_HEIGHT_DP), Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
    }

    /** 0 图标取色，1 跟随主题。切换后重建卡片。 */
    public void setStyle(int style) {
        if (this.style == style) return;
        this.style = style;
        signature = "";
        setItems(new ArrayList<>(items));
    }

    /** 更新正在游玩的游戏：原地切换右上状态胶囊、左下提示与 CTA 文案，不重建卡片。 */
    public void setActive(String pkg) {
        if (pkg == null ? activePkg == null : pkg.equals(activePkg)) return;
        activePkg = pkg;
        Context context = getContext();
        for (Holder h : holders) {
            boolean playing = h.pkg != null && h.pkg.equals(activePkg);
            if (h.meta != null) {
                styleStatusPill(context, h.meta, playing, playing ? "● 正在游玩" : h.defaultMeta);
            }
            if (h.footHint != null) {
                h.footHint.setText(playing ? "前台计时进行中" : h.defaultFootHint);
                h.footHint.setTextColor(playing ? theme.success : theme.onSurfaceVariant);
            }
            if (h.ctaLabel != null) {
                h.ctaLabel.setText(playing ? "回到游戏" : "继续游玩");
            }
        }
    }

    private void styleStatusPill(Context context, TextView pill, boolean playing, String text) {
        pill.setText(text);
        if (playing) {
            pill.setTextColor(theme.onSuccessContainer);
            pill.setBackground(Ui.rounded(context, theme.successContainer,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        } else {
            pill.setTextColor(theme.liquidGlass ? theme.primary : theme.onSecondaryContainer);
            pill.setBackground(theme.liquidGlass
                    ? com.dsh.gamedock.ui.theme.LiquidGlass.pillDrawable(
                            context, theme, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                    : Ui.rounded(context, Theme.alpha(theme.secondaryContainer, 0.86f),
                            com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        }
    }

    public void setItems(List<GameStat> list) {
        List<GameStat> next = list == null ? new ArrayList<>() : list;
        StringBuilder sig = new StringBuilder().append("style").append(style)
                .append('|').append(theme.liquidGlass ? 1 : 0).append('|');
        for (GameStat stat : next) {
            sig.append(stat.game.pkg).append(':').append(stat.totalMs)
                    .append(':').append(stat.lifetimeMs).append(':').append(stat.launches).append(';');
        }
        if (sig.toString().equals(signature)) return;
        signature = sig.toString();
        items.clear();
        items.addAll(next);
        track.removeAllViews();
        holders.clear();
        arrivedIndex = -1;
        for (GameStat stat : items) {
            track.addView(card(stat));
        }
        dots.setCount(items.size());
        dots.setVisibility(items.size() > 1 ? VISIBLE : GONE);
        scroller.scrollTo(0, 0);
        applyCardWidths();
        updateEffects(0);
        updateDots(0);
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
        return buildLegacyCard(stat);
    }

    private View buildLegacyCard(GameStat stat) {
        final Game game = stat.game;
        Context context = getContext();
        // 头版背景与「全部游戏卡片背景」同一套四档：图标取色 / 跟随主题 / 描边 / 渐变；液态玻璃下走高光半透材质。
        int[] iconColors = IconColors.of(context, game.pkg, game.versionCode, theme);
        int tonal = com.dsh.gamedock.ui.theme.Tint.of(iconColors[0], theme);
        final android.graphics.drawable.Drawable cardBackground;
        if (theme.liquidGlass) {
            int auraColor = (style == 1 || style == 2 || iconColors == null || iconColors.length == 0)
                    ? theme.primary : iconColors[0];
            cardBackground = com.dsh.gamedock.ui.theme.LiquidGlass.auraCardDrawable(
                    context, theme, Ui.RADIUS_SECTION, auraColor, 0.16f, 0.24f);
        } else if (style == 1) {
            cardBackground = Ui.rounded(context, theme.surfaceContainerHigh, Ui.RADIUS_SECTION);
        } else if (style == 2) {
            cardBackground = Ui.roundedStroke(context, theme.surfaceContainerLow,
                    Ui.RADIUS_SECTION,
                    Theme.alpha(theme.outline, theme.dark ? 0.5f : 0.36f), 1);
        } else if (style == 3) {
            int top = Theme.blend(tonal, theme.surfaceContainerHigh, 0.62f);
            int mid = Theme.blend(top, theme.surfaceContainerHigh, 0.5f);
            android.graphics.drawable.GradientDrawable grad =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                            new int[]{top, mid, theme.surfaceContainerHigh});
            grad.setCornerRadius(Ui.dpF(context, Ui.RADIUS_SECTION));
            cardBackground = grad;
        } else {
            cardBackground = Ui.rounded(context, tonal, Ui.RADIUS_SECTION);
        }
        final int onColor = theme.onSurface;
        final int muted = theme.onSurfaceVariant;
        final int iconBoxColor = theme.surfaceContainerLowest;
        final int ctaBg = theme.primary;
        final int ctaText = theme.onPrimary;
        final boolean playing = game.pkg.equals(activePkg);

        FrameLayout card = new FrameLayout(context);
        card.setBackground(cardBackground);
        if (theme.liquidGlass) {
            com.dsh.gamedock.ui.theme.LiquidGlass.applyCardElevation(card, theme, Ui.RADIUS_SECTION);
        }
        card.setClipToOutline(true);
        card.setClickable(true);
        card.setFocusable(true);
        Ui.setRipple(card, theme, Ui.RADIUS_SECTION);
        card.setContentDescription("继续游玩：" + game.title + "，近 7 天 "
                + TimeText.steam(stat.totalMs) + "，点按查看详情");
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
        column.setPadding(pad, Ui.dp(context, 15), pad, Ui.dp(context, 14));
        card.addView(column, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. 顶部：图标 + 游戏名/渠道版本 + 右上状态胶囊（层次清晰，不挤 3 行小字）
        LinearLayout head = Ui.row(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        int iconSize = Ui.dp(context, 54);
        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setBackground(Ui.roundedStroke(context, iconBoxColor,
                com.dsh.gamedock.ui.M3E.SHAPE_M,
                Theme.alpha(theme.outlineVariant, theme.liquidGlass ? 0.55f : 0.35f), 0.75f));
        iconBox.setClipToOutline(true);
        head.addView(iconBox, new LinearLayout.LayoutParams(iconSize, iconSize));

        Holder holder = new Holder();
        holder.card = card;
        holder.iconBox = iconBox;
        holder.pkg = game.pkg;

        Bitmap bitmap = AppIcons.load(context, game.pkg, iconSize);
        if (bitmap != null) {
            ImageView icon = new ImageView(context);
            icon.setImageBitmap(bitmap);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize));
        } else {
            TextView letter = Ui.text(context,
                    game.title.isEmpty() ? "?" : game.title.substring(0, 1), 22f,
                    onColor, Typeface.BOLD);
            letter.setGravity(Gravity.CENTER);
            iconBox.addView(letter, new FrameLayout.LayoutParams(iconSize, iconSize));
        }

        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Ui.dp(context, 12);
        textLp.rightMargin = Ui.dp(context, 8);
        head.addView(texts, textLp);

        TextView title = Ui.text(context, game.title, 18f, onColor, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);

        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        String subText = game.versionName.isEmpty() ? channel : (channel + " · v" + game.versionName);
        TextView sub = Ui.text(context, subText, 11.5f, muted, Typeface.NORMAL);
        sub.setSingleLine(true);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dp(context, 3);
        texts.addView(sub, subLp);

        String defaultMeta;
        if (stat.totalMs > 0) defaultMeta = "近 7 天 " + TimeText.brief(stat.totalMs);
        else if (stat.lifetimeMs > 0) defaultMeta = "累计 " + TimeText.steam(stat.lifetimeMs);
        else defaultMeta = "尚未游玩";
        holder.defaultMeta = defaultMeta;

        TextView meta = Ui.text(context, "", 11f, muted, Typeface.BOLD);
        meta.setSingleLine(true);
        meta.setGravity(Gravity.CENTER);
        meta.setPadding(Ui.dp(context, 10), Ui.dp(context, 4),
                Ui.dp(context, 10), Ui.dp(context, 4));
        styleStatusPill(context, meta, playing, playing ? "● 正在游玩" : defaultMeta);
        holder.meta = meta;
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.gravity = Gravity.TOP;
        head.addView(meta, metaLp);

        column.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. 中段：柔光指标托盘（累计时长 | 启动次数 | 上次游玩，三列均分+竖分隔线）
        LinearLayout statsTray = Ui.row(context);
        statsTray.setGravity(Gravity.CENTER_VERTICAL);
        int trayBg = theme.liquidGlass
                ? (theme.dark ? Theme.alpha(android.graphics.Color.WHITE, 0.06f) : 0xFFF5F5F5)
                : Theme.alpha(theme.surfaceContainerLowest, theme.dark ? 0.45f : 0.62f);
        statsTray.setBackground(theme.liquidGlass
                ? new com.dsh.gamedock.ui.theme.MiuixSquircle.SquircleDrawable(
                        context, trayBg, com.dsh.gamedock.ui.M3E.SHAPE_M)
                : Ui.rounded(context, trayBg, com.dsh.gamedock.ui.M3E.SHAPE_M));
        statsTray.setPadding(Ui.dp(context, 8), Ui.dp(context, 10),
                Ui.dp(context, 8), Ui.dp(context, 10));
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(context, 12);
        column.addView(statsTray, statsLp);
        holder.stats = statsTray;

        statsTray.addView(statColumn(context, "累计时长",
                stat.lifetimeMs > 0 ? TimeText.steam(stat.lifetimeMs) : "—", onColor),
                weightLp(0, false));
        statsTray.addView(trayDivider(context));
        statsTray.addView(statColumn(context, "启动次数",
                stat.launches > 0 ? (stat.launches + " 次") : "—", onColor),
                weightLp(0, false));
        statsTray.addView(trayDivider(context));
        statsTray.addView(statColumn(context, "上次游玩", lastPlayedText(stat), onColor),
                weightLp(0, false));

        View filler = new View(context);
        column.addView(filler, new LinearLayout.LayoutParams(1, 0, 1f));

        // 3. 底栏：左侧次要说明 + 右侧主操作胶囊（消除原来右下大片留白，更顺右手拇指）
        LinearLayout bottomRow = Ui.row(context);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bottomLp.topMargin = Ui.dp(context, 10);
        column.addView(bottomRow, bottomLp);

        String defaultFoot = stat.totalMs > 0
                ? "点按卡片查看 7 天趋势与日记"
                : "点按卡片查看游戏详情";
        holder.defaultFootHint = defaultFoot;
        TextView footHint = Ui.text(context, playing ? "前台计时进行中" : defaultFoot,
                11.5f, playing ? theme.success : muted, Typeface.NORMAL);
        footHint.setSingleLine(true);
        footHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        holder.footHint = footHint;
        LinearLayout.LayoutParams fhlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        fhlp.rightMargin = Ui.dp(context, 10);
        bottomRow.addView(footHint, fhlp);

        LinearLayout cta = Ui.row(context);
        cta.setGravity(Gravity.CENTER_VERTICAL);
        cta.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.luminousButtonDrawable(
                        context, theme, ctaBg, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                : Ui.rounded(context, ctaBg, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        cta.setPadding(Ui.dp(context, 16), Ui.dp(context, 8),
                Ui.dp(context, 18), Ui.dp(context, 8));
        cta.setClickable(true);
        cta.setFocusable(true);
        Ui.setRipple(cta, ctaText, com.dsh.gamedock.ui.M3E.SHAPE_FULL);
        cta.setContentDescription("启动 " + game.title);
        Ui.pressScale(cta);
        cta.setOnClickListener(v -> {
            if (onLaunch != null) onLaunch.run(game);
        });
        cta.addView(Ui.icon(context, Icons.of("play"), 15, ctaText));
        TextView ctaLabel = Ui.text(context, playing ? "回到游戏" : "继续游玩", 12.5f, ctaText, Typeface.BOLD);
        holder.ctaLabel = ctaLabel;
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctlp.leftMargin = Ui.dp(context, 5);
        cta.addView(ctaLabel, ctlp);
        bottomRow.addView(cta, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40)));
        holder.cta = cta;
        holders.add(holder);
        return card;
    }

    private View trayDivider(Context context) {
        View v = new View(context);
        v.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.35f : 0.48f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(context, 0.5f)), Ui.dp(context, 24));
        lp.leftMargin = Ui.dp(context, 4);
        lp.rightMargin = Ui.dp(context, 4);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout.LayoutParams weightLp(int leftMarginDp, boolean addLeft) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (addLeft) lp.leftMargin = Ui.dp(getContext(), leftMarginDp > 0 ? leftMarginDp : 10);
        return lp;
    }

    private LinearLayout statColumn(Context context, String label, String value, int onColor) {
        LinearLayout col = Ui.column(context);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = Ui.text(context, value, 13.5f, onColor, Typeface.BOLD);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView l = Ui.text(context, label, 10.5f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        l.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(context, 2);
        col.addView(v);
        col.addView(l, lp);
        return col;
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
        if (items.size() <= 1) return;
        int step = stride > 0 ? stride : Math.max(1, getWidth());
        dots.setPosition(scrollX / (float) step);
    }

    /** M3E 伸缩胶囊指示器：当前页平滑拉宽，零滚动期 Drawable 分配。 */
    private static final class DotIndicator extends View {
        private final Theme theme;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rect = new android.graphics.RectF();
        private final float dotSize;
        private final float pillWidth;
        private final float gap;
        private int count;
        private float position;

        DotIndicator(Context context, Theme theme) {
            super(context);
            this.theme = theme;
            dotSize = Ui.dpF(context, 6f);
            pillWidth = Ui.dpF(context, 18f);
            gap = Ui.dpF(context, 6f);
        }

        void setCount(int count) {
            this.count = Math.max(0, count);
            this.position = 0f;
            requestLayout();
            invalidate();
        }

        void setPosition(float pos) {
            float clamped = Math.max(0f, Math.min(Math.max(0, count - 1), pos));
            if (Math.abs(clamped - position) < 0.002f) return;
            position = clamped;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (count <= 1) {
                setMeasuredDimension(0, Ui.dp(getContext(), DOTS_HEIGHT_DP));
                return;
            }
            float w = pillWidth + (count - 1) * dotSize + (count - 1) * gap + Ui.dpF(getContext(), 4f);
            setMeasuredDimension((int) Math.ceil(w), Ui.dp(getContext(), DOTS_HEIGHT_DP));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            if (count <= 1) return;
            float totalW = 0f;
            for (int i = 0; i < count; i++) {
                float focus = Math.max(0f, 1f - Math.abs(position - i));
                totalW += dotSize + (pillWidth - dotSize) * focus;
                if (i > 0) totalW += gap;
            }
            float x = (getWidth() - totalW) / 2f;
            float cy = getHeight() / 2f;
            float r = dotSize / 2f;
            int idleColor = Theme.alpha(theme.outlineVariant, 0.85f);
            for (int i = 0; i < count; i++) {
                float focus = Math.max(0f, 1f - Math.abs(position - i));
                float w = dotSize + (pillWidth - dotSize) * focus;
                paint.setColor(Theme.blend(idleColor, theme.primary, focus));
                rect.set(x, cy - r, x + w, cy + r);
                canvas.drawRoundRect(rect, r, r, paint);
                x += w + gap;
            }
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
