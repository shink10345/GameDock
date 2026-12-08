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

    private static final int CARD_HEIGHT_DP = 220;
    private static final int DOTS_HEIGHT_DP = 20;
    private static final int GAP_DP = 10;
    private static final int PEEK_DP = 30;

    private final Theme theme;
    private final Scroller scroller;
    private final LinearLayout track;
    private final LinearLayout dots;
    private final View dimView;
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
        CoverImageView cover;
        String pkg;
        String loadedUrl;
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

        // 左右滑动时的透明遮罩：只盖住卡片区，不挡触摸，松手即消失。
        dimView = new View(context);
        dimView.setBackgroundColor(0x1F000000);
        dimView.setAlpha(0f);
        dimView.setClickable(false);
        dimView.setFocusable(false);
        addView(dimView, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cardHeight));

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

    /**
     * 刷新头版封面：资讯抓取/刷新后 DB 里才有图，卡片是之前建好的，
     * 不重建的话就一直显示旧图/图标——之前要杀进程重启才能加载，就是缺这一步。
     */
    public void refreshCovers() {
        Context context = getContext();
        com.dsh.gamedock.data.Db db = com.dsh.gamedock.data.Db.get(context);
        for (Holder holder : holders) {
            if (holder.cover == null || holder.pkg == null) continue;
            String url = db.heroImageForPkg(holder.pkg);
            if (url.isEmpty()) continue;
            // 同一张图已经在显示：不用重建模糊位图。
            if (url.equals(holder.loadedUrl)) continue;
            Bitmap cached = com.dsh.gamedock.util.ImageCache.cached(context, url);
            if (cached != null) {
                holder.cover.setAlpha(1f);
                holder.cover.setCover(cached);
                holder.loadedUrl = url;
            } else {
                com.dsh.gamedock.util.ImageCache.load(context, url, Ui.dp(context, 720),
                        bmp -> {
                            if (bmp == null || holder.cover.getParent() == null) return;
                            holder.cover.setAlpha(0f);
                            holder.cover.setCover(bmp);
                            holder.loadedUrl = url;
                            holder.cover.animate().alpha(1f)
                                    .setDuration(Motion.duration(200)).start();
                        });
            }
        }
    }

    public void setItems(List<GameStat> list) {
        List<GameStat> next = list == null ? new ArrayList<>() : list;
        // 签名里必须带上「封面图与模糊」开关：否则关掉开关后签名没变、卡片不重建，
        // 只能重启 App 才生效（用户反馈的「关闭仍需重启」就是这个）。
        StringBuilder sig = new StringBuilder().append("style").append(style)
                .append('|').append(com.dsh.gamedock.data.Prefs.get().heroCoverStyle())
                .append('|');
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
        if (!com.dsh.gamedock.data.Prefs.get().heroCoverStyle()) {
            return buildLegacyCard(stat);
        }
        final Game game = stat.game;
        Context context = getContext();
        int[] iconColors = IconColors.of(context, game.pkg, game.versionCode, theme);
        int tonal = com.dsh.gamedock.ui.theme.Tint.of(iconColors[0], theme);

        // 背景只露在文字区（图片不透明地盖住上半部），四档只影响文字区的底色倾向。
        int base;
        if (style == 1) {
            base = theme.primary;
        } else if (style == 2) {
            base = theme.surfaceContainerHighest;
        } else {
            base = tonal;
        }
        int top = Theme.blend(base, 0xFF000000, 0.55f);
        int bottom = Theme.blend(base, 0xFF000000, 0.85f);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{top, bottom});
        bg.setCornerRadius(Ui.dpF(context, Ui.RADIUS_SECTION));

        // 文字颜色等拿到封面后按图片亮度决定（亮图用深字、暗图用白字）。
        final boolean[] brightBox = {false};

        FrameLayout card = new FrameLayout(context);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setClickable(true);
        card.setFocusable(true);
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
        Holder holder = new Holder();
        holder.card = card;
        holder.pkg = game.pkg;

        // 封面样式开关：开 = 封面图 + 模糊 + 透明按钮（Play 风格）；
        // 关 = 纯渐变卡片 + 白胶囊按钮。
        final boolean coverStyle = com.dsh.gamedock.data.Prefs.get().heroCoverStyle();
        String imageUrl = "";
        Bitmap photo = null;
        View fade = null;
        if (coverStyle) {
            imageUrl = com.dsh.gamedock.data.Db.get(context)
                    .heroImageForPkg(game.pkg);
            photo = imageUrl.isEmpty() ? null
                    : com.dsh.gamedock.util.ImageCache.cached(context, imageUrl);
            Bitmap cover = photo != null ? photo
                    : AppIcons.load(context, game.pkg, Ui.dp(context, 240));
            // 封面：上半清晰、往下用 alpha 渐变过渡到模糊（连续过渡，没有分层断层）。
            CoverImageView coverView = new CoverImageView(context);
            if (cover != null) {
                coverView.setCover(cover);
                brightBox[0] = CoverImageView.isBright(cover);
            }
            holder.cover = coverView;
            holder.loadedUrl = imageUrl;
            card.addView(coverView, new FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // 文字底下再压一层轻渐变：亮图用白纱、暗图用黑纱，配合反色文字保证可读。
            fade = new View(context);
            android.graphics.drawable.GradientDrawable fadeDrawable =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{0x00000000, brightBox[0] ? 0x8CFFFFFF : 0x5C000000});
            fade.setBackground(fadeDrawable);
            card.addView(fade, new FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, Ui.dp(context, 120), Gravity.BOTTOM));
        }

        LinearLayout column = Ui.column(context);
        column.setPadding(Ui.dp(context, 16), Ui.dp(context, 9),
                Ui.dp(context, 16), Ui.dp(context, 9));
        card.addView(column, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        TextView title = Ui.text(context, game.title, 18f, 0xFFFFFFFF, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        column.addView(title);

        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        TextView subText = Ui.text(context, channel + " · 近 7 天 "
                        + TimeText.steam(stat.totalMs) + " · " + lastPlayedText(stat),
                11f, 0xC4FFFFFF, Typeface.NORMAL);
        subText.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        column.addView(subText, slp);
        holder.stats = subText;

        final boolean[] launching = {false};
        LinearLayout cta = Ui.row(context);
        cta.setGravity(Gravity.CENTER_VERTICAL);
        if (coverStyle) {
            // 半透明白底 + 细白描边 + 白字，和封面融合。
            cta.setBackground(Ui.roundedStroke(context, 0x80FFFFFF,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL, 0x80FFFFFF, 1));
        } else {
            cta.setBackground(Ui.rounded(context, 0xE6FFFFFF,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        }
        cta.setPadding(Ui.dp(context, 18), 0, Ui.dp(context, 18), 0);
        cta.setClickable(true);
        cta.setFocusable(true);
        cta.setContentDescription("启动 " + game.title);
        // 按下缩到 0.90（比原来 0.94 更明显）；抬起交给点击时的强调动画，
        // 只有手势被取消时才直接回弹。
        cta.setOnTouchListener((v, event) -> {
            if (!coverStyle) return false;
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate().scaleX(0.85f).scaleY(0.85f)
                        .setDuration(Motion.duration(80))
                        .setInterpolator(Motion.STANDARD).start();
            } else if (event.getActionMasked()
                    == android.view.MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f)
                        .setDuration(Motion.duration(160))
                        .setInterpolator(Motion.ELASTIC).start();
            }
            return false;
        });
        cta.setOnClickListener(v -> {
            if (!coverStyle) {
                if (onLaunch != null) onLaunch.run(game);
                return;
            }
            if (launching[0]) return;
            launching[0] = true;
            // 启动很快，先把反馈做足：按下态弹到 1.06 再回落，稍等一拍再启动，
            // 否则页面瞬间切走，用户根本看不到按钮动过。
            v.animate().cancel();
            v.animate().scaleX(1.03f).scaleY(1.03f)
                    .setDuration(Motion.duration(120))
                    .setInterpolator(Motion.STANDARD)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(Motion.duration(160))
                            .setInterpolator(Motion.ELASTIC).start())
                    .start();
            v.postDelayed(() -> {
                launching[0] = false;
                if (onLaunch != null) onLaunch.run(game);
            }, Motion.duration(160));
        });
        TextView ctaLabel = Ui.text(context, "继续游玩", 12f,
                coverStyle ? 0xFFFFFFFF : 0xFF1B1B1F, Typeface.BOLD);
        if (coverStyle) {
            ctaLabel.setShadowLayer(Ui.dp(context, 4), 0, Ui.dp(context, 1), 0x99000000);
        }
        cta.addView(ctaLabel, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, Ui.dp(context, 32));
        ctaLp.topMargin = Ui.dp(context, 6);
        column.addView(cta, ctaLp);
        holder.cta = cta;
        // 文字颜色按封面亮度反色（亮图深字 / 暗图白字），按钮描边跟着换。
        final int onColor = brightBox[0] ? 0xFF1B1B1F : 0xFFFFFFFF;
        final int muted = brightBox[0] ? 0xB31B1B1F : 0xC4FFFFFF;
        title.setTextColor(onColor);
        subText.setTextColor(muted);
        ctaLabel.setTextColor(onColor);
        cta.setBackground(coverStyle
                ? Ui.roundedStroke(context, brightBox[0] ? 0x59FFFFFF : 0x80FFFFFF,
                        com.dsh.gamedock.ui.M3E.SHAPE_FULL,
                        brightBox[0] ? 0x661B1B1F : 0x80FFFFFF, 1)
                : Ui.rounded(context, 0xE6FFFFFF, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
        if (coverStyle) {
            ctaLabel.setShadowLayer(Ui.dp(context, 4), 0, Ui.dp(context, 1),
                    brightBox[0] ? 0x66FFFFFF : 0x99000000);
        }
        if (coverStyle && photo == null && !imageUrl.isEmpty() && holder.cover != null) {
            final CoverImageView coverView = holder.cover;
            final TextView t = title;
            final TextView st = subText;
            final View f = fade;
            com.dsh.gamedock.util.ImageCache.load(context, imageUrl, Ui.dp(context, 720),
                    bmp -> {
                        if (bmp == null || coverView.getParent() == null) return;
                        boolean bright = CoverImageView.isBright(bmp);
                        int c = bright ? 0xFF1B1B1F : 0xFFFFFFFF;
                        int m = bright ? 0xB31B1B1F : 0xC4FFFFFF;
                        coverView.setAlpha(0f);
                        coverView.setCover(bmp);
                        coverView.animate().alpha(1f)
                                .setDuration(Motion.duration(240)).start();
                        t.setTextColor(c);
                        st.setTextColor(m);
                        if (f != null) {
                            android.graphics.drawable.GradientDrawable g =
                                    new android.graphics.drawable.GradientDrawable(
                                            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                            new int[]{0x00000000,
                                                    bright ? 0x8CFFFFFF : 0x5C000000});
                            f.setBackground(g);
                        }
                    });
        }
        holders.add(holder);
        return card;
    }

    private View buildLegacyCard(GameStat stat) {
        final Game game = stat.game;
        Context context = getContext();
        // 头版背景与「全部游戏卡片背景」同一套四档：图标取色 / 跟随主题 / 描边 / 渐变。
        int[] iconColors = IconColors.of(context, game.pkg, game.versionCode, theme);
        // 把图标主色规整到 M3 色调范围（保留色相、压低饱和、按明暗定亮度），
        // 再和容器色混合，避免直接用原色导致卡片发脏或过艳。
        int tonal = com.dsh.gamedock.ui.theme.Tint.of(iconColors[0], theme);
        final int orbColor;
        final android.graphics.drawable.Drawable cardBackground;
        if (style == 1) {
            cardBackground = Ui.rounded(context, theme.surfaceContainerHigh, Ui.RADIUS_SECTION);
            orbColor = Theme.alpha(theme.primary, 0.06f);
        } else if (style == 2) {
            cardBackground = Ui.roundedStroke(context, theme.surfaceContainerLow,
                    Ui.RADIUS_SECTION,
                    Theme.alpha(theme.outline, theme.dark ? 0.5f : 0.36f), 1);
            orbColor = Theme.alpha(theme.primary, 0.04f);
        } else if (style == 3) {
            // 图标色只保留约 38%，整体向主题表面色收敛，避免大面积色块太跳。
            int top = Theme.blend(tonal, theme.surfaceContainerHigh, 0.62f);
            int mid = Theme.blend(top, theme.surfaceContainerHigh, 0.5f);
            android.graphics.drawable.GradientDrawable grad =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                            new int[]{top, mid, theme.surfaceContainerHigh});
            grad.setCornerRadius(Ui.dpF(context, Ui.RADIUS_SECTION));
            cardBackground = grad;
            orbColor = Theme.alpha(Theme.blend(tonal, theme.onSurface, 0.10f),
                    theme.dark ? 0.22f : 0.14f);
        } else {
            cardBackground = Ui.rounded(context, tonal, Ui.RADIUS_SECTION);
            orbColor = Theme.alpha(Theme.blend(tonal, theme.onSurface, 0.10f),
                    theme.dark ? 0.22f : 0.14f);
        }
        final int onColor = theme.onSurface;
        final int muted = theme.onSurfaceVariant;
        final int iconBoxColor = theme.surfaceContainerLowest;
        final int ctaBg = theme.primary;
        final int ctaText = theme.onPrimary;
        final int dividerColor = Theme.alpha(theme.outlineVariant, 0.35f);
        FrameLayout card = new FrameLayout(context);
        card.setBackground(cardBackground);
        card.setClipToOutline(true);
        card.setClickable(true);
        card.setFocusable(true);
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

        // 静止装饰：右上/右下的半透明圆，被卡片圆角裁切。
        View orb = new View(context);
        orb.setBackground(Ui.rounded(context, orbColor, 60));
        FrameLayout.LayoutParams orbLp = new FrameLayout.LayoutParams(
                Ui.dp(context, 120), Ui.dp(context, 120), Gravity.TOP | Gravity.END);
        orbLp.topMargin = -Ui.dp(context, 26);
        orbLp.rightMargin = -Ui.dp(context, 20);
        card.addView(orb, orbLp);

        LinearLayout column = Ui.column(context);
        int pad = Ui.dp(context, 16);
        column.setPadding(pad, pad, pad, pad);
        card.addView(column, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout head = Ui.row(context);
        int iconSize = Ui.dp(context, 54);
        FrameLayout iconBox = new FrameLayout(context);
        iconBox.setBackground(Ui.rounded(context, iconBoxColor, 16));
        iconBox.setClipToOutline(true);
        head.addView(iconBox, new LinearLayout.LayoutParams(iconSize, iconSize));
        Holder holder = new Holder();
        holder.card = card;
        holder.iconBox = iconBox;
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
        head.addView(texts, textLp);

        TextView meta = Ui.text(context, "近 7 天 · " + TimeText.steam(stat.totalMs), 11f,
                muted, Typeface.BOLD);
        meta.setSingleLine(true);
        texts.addView(meta);

        TextView title = Ui.text(context, game.title, 18.5f, onColor, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(context, 2);
        texts.addView(title, titleLp);

        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        TextView sub = Ui.text(context, channel + " · " + lastPlayedText(stat), 11f,
                muted, Typeface.NORMAL);
        sub.setSingleLine(true);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dp(context, 2);
        texts.addView(sub, subLp);

        column.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(context);
        divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(context, 0.5f)));
        dividerLp.topMargin = Ui.dp(context, 12);
        column.addView(divider, dividerLp);

        LinearLayout stats = Ui.row(context);
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(context, 10);
        column.addView(stats, statsLp);
        holder.stats = stats;
        stats.addView(statColumn(context, "累计", TimeText.steam(stat.lifetimeMs), onColor), weightLp(0, false));
        stats.addView(statColumn(context, "启动", stat.launches + " 次", onColor), weightLp(0, true));
        stats.addView(statColumn(context, "上次", lastPlayedText(stat), onColor), weightLp(0, true));

        View filler = new View(context);
        column.addView(filler, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout cta = Ui.row(context);
        cta.setGravity(Gravity.CENTER_VERTICAL);
        cta.setBackground(Ui.rounded(context, ctaBg, 20));
        cta.setPadding(Ui.dp(context, 16), Ui.dp(context, 8),
                Ui.dp(context, 18), Ui.dp(context, 8));
        cta.setClickable(true);
        cta.setFocusable(true);
        cta.setContentDescription("启动 " + game.title);
        Ui.pressScale(cta);
        cta.setOnClickListener(v -> {
            if (onLaunch != null) onLaunch.run(game);
        });
        cta.addView(Ui.icon(context, Icons.of("play"), 15, ctaText));
        TextView ctaLabel = Ui.text(context, "继续游玩", 12f, ctaText, Typeface.BOLD);
        LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctlp.leftMargin = Ui.dp(context, 5);
        cta.addView(ctaLabel, ctlp);
        LinearLayout.LayoutParams ctaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40));
        ctaLp.topMargin = Ui.dp(context, 8);
        column.addView(cta, ctaLp);
        holder.cta = cta;
        holders.add(holder);
        return card;
    }

    private LinearLayout.LayoutParams weightLp(int leftMarginDp, boolean addLeft) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (addLeft) lp.leftMargin = Ui.dp(getContext(), leftMarginDp > 0 ? leftMarginDp : 10);
        return lp;
    }

    private LinearLayout statColumn(Context context, String label, String value, int onColor) {
        LinearLayout col = Ui.column(context);
        TextView v = Ui.text(context, value, 13f, onColor, Typeface.BOLD);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView l = Ui.text(context, label, 10f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(context, 1);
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
                    int slop = android.view.ViewConfiguration.get(getContext())
                            .getScaledTouchSlop();
                    if (Math.abs(ev.getX() - downX) > slop) showDim(true);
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
                    showDim(false);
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

    /** 滑动时显示半透明遮罩，停手后淡出。 */
    private void showDim(boolean show) {
        dimView.animate().cancel();
        dimView.animate().alpha(show ? 1f : 0f)
                .setDuration(Motion.duration(show ? 120 : 160))
                .setInterpolator(Motion.STANDARD).start();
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
