package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.ui.Icons;
import com.dsh.gamedock.ui.Motion;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.AppIcons;

/**
 * 游戏库卡片。三种样式共用同一套数据绑定，只换布局：
 * {@link #STYLE_STANDARD} 标准 2 列、{@link #STYLE_COMPACT} 紧凑单列行。
 */
public final class GameCard extends FrameLayout {

    public static final int STYLE_STANDARD = 0;
    public static final int STYLE_COMPACT = 2;

    /** 卡片点击：传入卡片当前绑定的 Game，避免回调持有旧对象。 */
    public interface OnGame {
        void run(Game game);
    }

    private final Theme theme;
    private final int style;
    private final int iconSize;
    // 这些控件由 buildXxx() 按样式创建，构造时只会走其中一支，不能用 final。
    private ImageView iconView;
    private TextView letterView;
    private TextView chip;
    private TextView titleView;
    private ImageView starView;
    private ImageView pinView;
    private TextView metaView;
    private TextView infoView;
    private TextView durationView;
    private final OnGame onClick;
    private final OnGame onLongClick;

    private Game game;
    private boolean active;
    /** 上一次绑定的收藏/置顶状态，用于只在"变化时"播过渡。 */
    private boolean boundFavorite;
    private boolean boundPinned;
    private boolean firstBind = true;
    private long totalMs;
    /** 背景颜色 / 图标只在实际变化时才重设，避免每次刷新都新建 Drawable。 */
    private int boundBgColor;
    private int boundTint = -1;
    private boolean bgApplied;
    /** 按卡片背景亮度选的文字色：亮底用深字、暗底用白字。 */
    private int onCardTitle;
    private int onCardMuted;
    private Bitmap boundIcon;
    private String boundChannel = "";
    /** 标准卡是否套用「封面图 + 模糊」（受头版那个开关控制）。 */
    private boolean coverStyle;
    private CoverImageView coverView;
    private View coverMask;

    public GameCard(Context context, Theme theme, Game game, boolean active,
                    OnGame onClick, OnGame onLongClick) {
        this(context, theme, game, active, onClick, onLongClick, STYLE_STANDARD);
    }

    public GameCard(Context context, Theme theme, Game game, boolean active,
                    OnGame onClick, OnGame onLongClick, int style) {
        super(context);
        this.theme = theme;
        this.style = style;
        this.onClick = onClick;
        this.onLongClick = onLongClick;

        boolean compact = style == STYLE_COMPACT;
        coverStyle = !compact && com.dsh.gamedock.data.Prefs.get().cardCoverStyle();
        int cardRadius = compact ? com.dsh.gamedock.ui.M3E.SHAPE_M
                : com.dsh.gamedock.ui.M3E.SHAPE_L;
        applyCardBackground();
        Ui.setRipple(this, theme, cardRadius);
        setClipToOutline(true);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> {
            if (this.onClick != null) this.onClick.run(this.game);
        });
        setOnLongClickListener(v -> {
            if (this.onLongClick != null) this.onLongClick.run(this.game);
            return true;
        });
        Ui.pressScale(this);

        if (compact) {
            iconSize = Ui.dp(context, 42);
            buildCompact(context);
        } else {
            iconSize = Ui.dp(context, 50);
            buildStandard(context);
        }
        // 内边距放到内容容器里，卡片自身不留白——封面才能铺满整卡。
        setPadding(0, 0, 0, 0);
        setMinimumHeight(Ui.dp(context, compact ? 72 : 128));
        bind(game, active);
    }

    /** 标准 2 列：图标 + 标记一行 → 名称 → 累计时长 / 状态 → 版本与渠道。 */
    private void buildStandard(Context context) {
        LinearLayout column = Ui.column(context);
        column.setPadding(Ui.dp(context, 12), Ui.dp(context, 12),
                Ui.dp(context, 12), Ui.dp(context, 11));
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout top = Ui.row(context);
        top.setGravity(Gravity.TOP);
        View icon = iconBox(context);
        top.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
        // 封面样式下封面已经占满卡片，左上角图标就多余了；
        // 用 INVISIBLE 占位，文字不会被顶到卡片顶部。
        if (coverStyle) icon.setVisibility(View.INVISIBLE);
        View spacer = new View(context);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(markRow(context));
        column.addView(top, new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout titleRow = Ui.row(context);
        titleRow.addView(titleText(context), new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(context, 9);
        column.addView(titleRow, titleLp);

        LinearLayout stats = Ui.row(context);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        stats.addView(durationText(context, 13f, Gravity.START), new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        metaView = metaText(context, Gravity.END);
        stats.addView(metaView);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        column.addView(stats, slp);

        LinearLayout foot = Ui.row(context);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        infoView = infoText(context, Gravity.START);
        foot.addView(infoView, new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        chip = buildChip(context);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = Ui.dp(context, 6);
        foot.addView(chip, chipLp);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(context, 4);
        column.addView(foot, flp);
    }

    /** 紧凑单列：名称与累计时长同一行，第二行放状态与渠道，一屏看更多。 */
    private void buildCompact(Context context) {
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(context, 10), Ui.dp(context, 8),
                Ui.dp(context, 12), Ui.dp(context, 8));
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        row.addView(iconBox(context), new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Ui.dp(context, 12);
        row.addView(texts, textsLp);

        LinearLayout titleRow = Ui.row(context);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(titleText(context), new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(markRow(context));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        texts.addView(titleRow, titleLp);

        LinearLayout stats = Ui.row(context);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        metaView = metaText(context, Gravity.START);
        stats.addView(metaView, new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f));
        chip = buildChip(context);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = Ui.dp(context, 6);
        stats.addView(chip, chipLp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(context, 3);
        texts.addView(stats, slp);

        infoView = infoText(context, Gravity.START);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Ui.dp(context, 2);
        texts.addView(infoView, infoLp);

        // 累计时长右对齐、颜色偏主色：紧凑行里这是主数据。
        TextView duration = durationText(context, 13f, Gravity.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = Ui.dp(context, 8);
        row.addView(duration, dlp);
    }

    private FrameLayout iconBox(Context context) {
        FrameLayout box = new FrameLayout(context);
        box.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,
                style == STYLE_COMPACT ? com.dsh.gamedock.ui.M3E.SHAPE_S
                        : com.dsh.gamedock.ui.M3E.SHAPE_M));
        box.setClipToOutline(true);

        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.addView(iconView, new FrameLayout.LayoutParams(iconSize, iconSize));

        letterView = Ui.text(context, "?", 20f,
                theme.onSurfaceVariant, Typeface.BOLD);
        letterView.setGravity(Gravity.CENTER);
        box.addView(letterView, new FrameLayout.LayoutParams(iconSize, iconSize));
        return box;
    }

    private TextView titleText(Context context) {
        titleView = Ui.text(context, "", 15f, theme.onSurface, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return titleView;
    }

    /** 收藏 / 置顶标记：图标行（标准）或名称行（紧凑）的右侧。 */
    private LinearLayout markRow(Context context) {
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        starView = smallIcon(context, Icons.of("star"), theme.primary, 0);
        row.addView(starView);
        pinView = smallIcon(context, Icons.of("pin"), theme.primary, Ui.dp(context, 3));
        row.addView(pinView);
        return row;
    }

    /** 累计游玩时长，卡片里的主数据；没有记录时显示「—」。 */
    private TextView durationText(Context context, float sp, int gravity) {
        durationView = Ui.text(context, "", sp, theme.primary, Typeface.BOLD);
        durationView.setSingleLine(true);
        durationView.setGravity(gravity);
        return durationView;
    }

    private TextView metaText(Context context, int gravity) {
        TextView view = Ui.text(context, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setGravity(gravity);
        return view;
    }

    private TextView infoText(Context context, int gravity) {
        TextView view = Ui.text(context, "", 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setGravity(gravity);
        return view;
    }

    /** 渠道品牌色：用于胶囊里的小圆点，直观区分来自哪个渠道。 */
    private int channelColor(String channel) {
        if (channel == null) return theme.onSurfaceVariant;
        String c = channel.toLowerCase(java.util.Locale.ROOT);
        if (c.contains("tap")) return 0xFF14B9C4;          // TapTap 青
        if (c.contains("b服") || c.contains("bilibili")) return 0xFFFB7299; // 哔哩哔哩粉
        if (c.contains("小米")) return 0xFFFF6900;          // 小米橙
        if (c.contains("华为")) return 0xFFE60012;          // 华为红
        if (c.contains("oppo")) return 0xFF1A9E4B;
        if (c.contains("vivo")) return 0xFF415FFF;
        if (c.contains("google") || c.contains("play")) return 0xFF34A853;
        if (c.contains("steam")) return 0xFF1B2838;
        return theme.onSurfaceVariant;
    }

    private TextView buildChip(Context context) {
        TextView view = Ui.text(context, "", 10f, theme.onSurfaceVariant, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(context, 7), Ui.dp(context, 3), Ui.dp(context, 7), Ui.dp(context, 3));
        view.setMaxWidth(Ui.dp(context, 86));
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    private static ImageView smallIcon(Context context, int res, int color, int leftMargin) {
        ImageView view = new ImageView(context);
        view.setImageResource(res);
        view.setColorFilter(color);
        view.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(context, 13), Ui.dp(context, 13));
        lp.leftMargin = leftMargin;
        view.setLayoutParams(lp);
        return view;
    }

    /**
     * 全部游戏卡片背景：0 图标取色（HSV 规整），1 跟随主题，2 描边，3 渐变。
     *
     * <p>每次刷新都会重绑所有卡片，而换背景要新建 Drawable 并触发重绘；
     * 样式与颜色都没变时直接跳过（取色结果本身有缓存，比对成本可以忽略）。</p>
     */
    private void applyCardBackground() {
        int tint = com.dsh.gamedock.data.Prefs.get().cardTint();
        int radius = style == STYLE_COMPACT
                ? com.dsh.gamedock.ui.M3E.SHAPE_M : com.dsh.gamedock.ui.M3E.SHAPE_L;
        // 描边：浅底 + 1dp 描边，图标与文字都保持原样。
        if (tint == 2) {
            if (bgApplied && boundTint == tint) return;
            bgApplied = true;
            boundTint = tint;
            boundBgColor = theme.surfaceContainerLow;
            setBackground(Ui.roundedStroke(getContext(), theme.surfaceContainerLow,
                    radius, Theme.alpha(theme.outline, theme.dark ? 0.5f : 0.36f), 1));
            updateTextColors();
            return;
        }
        int color = theme.surfaceContainerHigh;
        int accent = 0;
        if (tint == 0) {
            int[] icon = com.dsh.gamedock.util.IconColors.of(getContext(), game.pkg,
                    game.versionCode, theme);
            if (icon != null && icon.length > 0) accent = icon[0];
        }
        if (game != null) {
            int[] icon = com.dsh.gamedock.util.IconColors.of(getContext(), game.pkg,
                    game.versionCode, theme);
            if (icon != null && icon.length > 0) accent = icon[0];
        }
        // 渐变：让图标色只保留约 38%，整体向主题表面色收敛；色块感太强会像贴纸。
        if (tint == 3) {
            int top = accent != 0
                    ? Theme.blend(com.dsh.gamedock.ui.theme.Tint.of(accent, theme),
                            theme.surfaceContainerHigh, 0.62f)
                    : Theme.blend(theme.surfaceContainerHighest, theme.surfaceContainerHigh, 0.5f);
            if (bgApplied && boundTint == tint && boundBgColor == top) return;
            bgApplied = true;
            boundTint = tint;
            boundBgColor = top;
            int mid = Theme.blend(top, theme.surfaceContainerHigh, 0.5f);
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                            new int[]{top, mid, theme.surfaceContainerHigh});
            g.setCornerRadius(Ui.dpF(getContext(), radius));
            setBackground(g);
            updateTextColors();
            return;
        }
        if (bgApplied && boundTint == tint && color == boundBgColor) return;
        bgApplied = true;
        boundTint = tint;
        boundBgColor = color;
        setBackground(Ui.rounded(getContext(), color, radius));
        updateTextColors();
    }

    /** 封面图 + 模糊背景（标准卡）：文字按封面亮度反色，保证读得清。 */
    private void applyCover() {
        if (!coverStyle) return;
        Context context = getContext();
        String url = com.dsh.gamedock.data.Db.get(context).cardImageForPkg(game.pkg);
        Bitmap photo = url.isEmpty() ? null
                : com.dsh.gamedock.util.ImageCache.cached(context, url);
        Bitmap manual = com.dsh.gamedock.util.CoverStore.load(context, game.pkg);
        Bitmap cover = manual != null ? manual
                : photo != null ? photo
                : com.dsh.gamedock.util.AppIcons.load(context, game.pkg, Ui.dp(context, 240));
        if (cover != null) applyCoverBitmap(cover);
        if (photo == null && !url.isEmpty()) {
            com.dsh.gamedock.util.ImageCache.load(context, url, Ui.dp(context, 480), bmp -> {
                if (bmp != null) applyCoverBitmap(bmp);
            });
        }
    }

    private void applyCoverBitmap(Bitmap cover) {
        if (coverView == null) {
            coverView = new CoverImageView(getContext());
            addView(coverView, 0, new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.MATCH_PARENT));
        }
        coverView.setCover(cover);
        // 小卡文字分布在中部/底部，按整卡亮度判断反色。
        boolean bright = CoverImageView.isBrightOverall(cover);
        // 封面上压一层很淡的纱：亮图压白、暗图压黑，把文字对比度拉出来，
        // 同时让封面"退后"一点，不再和图里的字抢注意力。
        if (coverMask == null) {
            coverMask = new View(getContext());
            addView(coverMask, 1, new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.MATCH_PARENT));
        }
        coverMask.setBackgroundColor(bright ? 0x66FFFFFF : 0x59000000);
        onCardTitle = bright ? 0xFF1B1B1F : 0xFFFFFFFF;
        onCardMuted = bright ? 0xB31B1B1F : 0xB3FFFFFF;
        if (titleView != null) {
            titleView.setTextColor(onCardTitle);
            if (bright) {
                titleView.setShadowLayer(0, 0, 0, 0);
            } else {
                // 白字配一圈黑柔边，压在亮部/图内文字上也能认出来。
                titleView.setShadowLayer(Ui.dp(getContext(), 6), 0,
                        Ui.dp(getContext(), 2), 0xCC000000);
            }
        }
        if (infoView != null) infoView.setTextColor(onCardMuted);
        if (durationView != null) durationView.setTextColor(onCardTitle);
        if (chip != null) chip.setTextColor(onCardMuted);
        if (metaView != null) updateMeta();
    }

    /** 背景亮度决定文字反色，避免浅底白字/深底黑字看不清。 */
    private void updateTextColors() {
        int bg = boundBgColor == 0 ? theme.surfaceContainerHigh : boundBgColor;
        double lum = (0.299 * ((bg >> 16) & 0xff) + 0.587 * ((bg >> 8) & 0xff)
                + 0.114 * (bg & 0xff)) / 255.0;
        boolean darkText = lum > 0.62;
        onCardTitle = darkText ? 0xFF1B1B1F : 0xFFFFFFFF;
        onCardMuted = darkText ? 0xB31B1B1F : 0xB3FFFFFF;
        if (titleView != null) titleView.setTextColor(onCardTitle);
        if (infoView != null) infoView.setTextColor(onCardMuted);
        if (metaView != null) updateMeta();
    }

    public Game game() {
        return game;
    }

    /** 数据变化时重新绑定；不重建视图、不重复解码图标。 */
    public void bind(Game game, boolean active) {
        bind(game, active, totalMs);
    }

    /** totalMs：历史累计游玩时长，用于卡片上的“累计 …”。 */
    public void bind(Game game, boolean active, long totalMs) {
        this.game = game;
        this.active = active;
        this.totalMs = Math.max(0, totalMs);
        applyCardBackground();
        applyCover();
        setContentDescription(game.title + "，"
                + (game.channelName.isEmpty() ? "未知渠道" : game.channelName));

        // 图标没变就不重设：setImageBitmap 会新建 BitmapDrawable 并触发重绘。
        Bitmap bitmap = AppIcons.load(getContext(), game.pkg, iconSize);
        if (bitmap != boundIcon) {
            boundIcon = bitmap;
            if (bitmap != null) {
                iconView.setImageBitmap(bitmap);
                iconView.setVisibility(View.VISIBLE);
                letterView.setVisibility(View.GONE);
            } else {
                iconView.setImageDrawable(null);
                iconView.setVisibility(View.GONE);
                letterView.setText(firstLetter(game.title));
                letterView.setVisibility(View.VISIBLE);
            }
        }

        // 渠道徽标只在渠道变化时重建 Spannable 与背景。
        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        if (!channel.equals(boundChannel)) {
            boundChannel = channel;
            // 渠道标志：前导色点用渠道品牌色 + 渠道名，比纯文字更易扫读。
            android.text.SpannableString label = new android.text.SpannableString("● " + channel);
            label.setSpan(new android.text.style.ForegroundColorSpan(channelColor(channel)),
                    0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chip.setText(label);
            if (coverStyle) {
                // 封面图上不挂胶囊：只留品牌色圆点 + 半透明文字，像水印一样不抢图。
                chip.setBackground(null);
                chip.setPadding(0, 0, 0, 0);
                chip.setTextColor(onCardMuted);
                chip.setShadowLayer(Ui.dp(getContext(), 4), 0, Ui.dp(getContext(), 1),
                        0xCC000000);
            } else {
                chip.setBackground(Ui.rounded(getContext(), theme.secondaryContainer,
                        com.dsh.gamedock.ui.M3E.SHAPE_FULL));
                chip.setPadding(Ui.dp(getContext(), 8), Ui.dp(getContext(), 4),
                        Ui.dp(getContext(), 10), Ui.dp(getContext(), 4));
                chip.setTextColor(theme.onSecondaryContainer);
            }
        }

        titleView.setText(game.title);
        if (coverStyle) {
            // 封面样式下标题也走水印式：略小一号、半透明，不抢封面画面。
            titleView.setTextColor(onCardMuted);
            titleView.setTextSize(14f);
        } else {
            titleView.setTextColor(onCardTitle == 0 ? theme.onSurface : onCardTitle);
        }
        transitionMark(starView, boundFavorite, game.favorite);
        transitionMark(pinView, boundPinned, game.pinned);
        boundFavorite = game.favorite;
        boundPinned = game.pinned;
        firstBind = false;
        updateMeta();
        updateDuration();
        updateInfo();
    }

    /** 辅助信息：只放版本号，累计时长单独一行展示；没有版本时整行隐藏。 */
    private void updateInfo() {
        if (infoView == null) return;
        String text = game.versionName.isEmpty() ? "" : "v" + game.versionName;
        infoView.setText(text);
        infoView.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** 主数据：累计游玩时长；没有记录时用次要色显示「—」。 */
    private void updateDuration() {
        if (durationView == null) return;
        durationView.setText(totalMs > 0 ? TimeText.steam(totalMs) : "—");
        durationView.setTextColor(totalMs > 0 ? theme.primary : theme.onSurfaceVariant);
    }

    /** 只切换“正在游玩”状态，用于前台游戏变化时避免整页重建。 */
    public void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;
        updateMeta();
    }

    /**
     * 收藏/置顶标记的过渡：新出现时从 0.5 弹到 1（弹簧）+ 淡入；取消时缩回并淡出再隐藏。
     * 首次绑定直接按最终状态显示，不播动画（避免整页刷新时满屏弹）。
     */
    private void transitionMark(final android.widget.ImageView view, boolean was, boolean now) {
        if (view == null) return;
        if (firstBind || was == now) {
            view.animate().cancel();
            view.setVisibility(now ? View.VISIBLE : View.GONE);
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setAlpha(1f);
            return;
        }
        view.animate().cancel();
        if (now) {
            view.setVisibility(View.VISIBLE);
            view.setScaleX(0.5f);
            view.setScaleY(0.5f);
            view.setAlpha(0f);
            Motion.spring(0.5f, 1f, 0.55f, 520f, v -> {
                view.setScaleX(v);
                view.setScaleY(v);
            }, null);
            view.animate().alpha(1f).setDuration(Motion.duration(140)).start();
        } else {
            Motion.spring(1f, 0.55f, 0.9f, 600f, v -> {
                view.setScaleX(v);
                view.setScaleY(v);
            }, null);
            view.animate().alpha(0f).setDuration(Motion.duration(160))
                    .withEndAction(() -> {
                        if (view.getAlpha() < 0.5f) view.setVisibility(View.GONE);
                    }).start();
        }
    }

    private void updateMeta() {
        long now = System.currentTimeMillis();
        String meta;
        int metaColor = onCardMuted == 0 ? theme.onSurfaceVariant : onCardMuted;
        if (active) {
            meta = "正在游玩";
            metaColor = theme.success;
        } else if (com.dsh.gamedock.data.Prefs.get().isNoTrack(game.pkg)) {
            meta = "不计时";
        } else if (game.hasStoreUpdate()) {
            meta = "可更新 · v" + game.availableVersion;
            metaColor = theme.primary;
        } else if (game.hasPendingUpdate()) {
            meta = "已更新" + (game.versionName.isEmpty() ? "" : " · v" + game.versionName);
            metaColor = theme.success;
        } else if (!game.launchable) {
            meta = "无法启动";
            metaColor = theme.error;
        } else if (game.lastPlayed <= 0) {
            meta = "尚未游玩";
        } else {
            meta = "上次 " + TimeText.relative(game.lastPlayed, now);
        }
        metaView.setText(meta);
        metaView.setTextColor(metaColor);
    }

    private static String firstLetter(String title) {
        if (title == null || title.isEmpty()) return "?";
        return title.substring(0, 1).toUpperCase();
    }
}
