package com.dsh.gamedock.ui.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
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
 * {@link #STYLE_STANDARD} 标准 2 列、{@link #STYLE_WIDE} 大图标 2 列、
 * {@link #STYLE_COMPACT} 紧凑单列行。
 */
public final class GameCard extends FrameLayout {

    public static final int STYLE_STANDARD = 0;
    public static final int STYLE_WIDE = 1;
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
    private boolean bgApplied;
    private Bitmap boundIcon;
    private boolean iconBound;
    private String boundChannel = "";

    /** PC 卡片：整卡大图。 */
    private ArtworkView artView;
    /** PC 列表行：时长数字、上次游玩与占比条。 */
    private TextView hoursView;
    private TextView lastView;
    private ShareBar shareBar;
    private long pcTotalMs;
    /** PC 封面的取色结果，用于给行卡片上同色系的底。 */
    private Integer pcTint;

    public GameCard(Context context, Theme theme, Game game, boolean active,
                    OnGame onClick, OnGame onLongClick) {
        this(context, theme, game, active, onClick, onLongClick, STYLE_STANDARD);
    }

    public GameCard(Context context, Theme theme, Game game, boolean active,
                    OnGame onClick, OnGame onLongClick, int style) {
        super(context);
        this.theme = theme;
        this.style = style;
        this.game = game;
        this.onClick = onClick;
        this.onLongClick = onLongClick;

        boolean compact = style == STYLE_COMPACT;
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

        if (game != null && game.isPc()) {
            iconSize = Ui.dp(context, compact ? 42 : 50);
            buildPcCard(context);
        } else if (compact) {
            iconSize = Ui.dp(context, 42);
            buildCompact(context);
        } else if (style == STYLE_WIDE) {
            iconSize = Ui.dp(context, 64);
            buildWide(context);
        } else {
            iconSize = Ui.dp(context, 50);
            buildStandard(context);
        }
        setPadding(Ui.dp(context, compact ? 10 : 12), Ui.dp(context, compact ? 8 : 12),
                Ui.dp(context, compact ? 12 : 12), Ui.dp(context, compact ? 8 : 11));
        setMinimumHeight(Ui.dp(context, compact ? 72 : (style == STYLE_WIDE ? 176 : 128)));
        if (game != null && game.isPc()) {
            // 大图铺满整张卡片，内边距交给内容列，卡片本身不再留边。
            setPadding(0, 0, 0, 0);
        }
        bind(game, active);
    }

    /**
     * PC 列表行：封面（带来源角标）+ 标题 + 大号时长 + 上次游玩 + 占比细条。
     * 信息层级：标题 > 时长 > 辅助信息，单位与次级文字降一号，避免整行一样重。
     */
    private void buildPcCard(Context context) {
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(context, 12), Ui.dp(context, 10),
                Ui.dp(context, 14), Ui.dp(context, 10));
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        FrameLayout thumb = new FrameLayout(context);
        thumb.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,
                com.dsh.gamedock.ui.M3E.SHAPE_M));
        thumb.setClipToOutline(true);
        artView = new ArtworkView(context, theme);
        artView.setScrim(false);
        artView.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,
                com.dsh.gamedock.ui.M3E.SHAPE_M));
        artView.setClipToOutline(true);
        thumb.addView(artView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 平台不放在卡片上：Steam 作为来源标签只出现在详情页的标签行。
        row.addView(thumb, new LinearLayout.LayoutParams(
                Ui.dp(context, 108), Ui.dp(context, 62)));

        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Ui.dp(context, 12);
        row.addView(texts, textsLp);

        LinearLayout titleRow = titleRow(context, true);
        texts.addView(titleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout hoursRow = Ui.row(context);
        hoursRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hoursRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hoursRowLp.topMargin = Ui.dp(context, 7);
        texts.addView(hoursRow, hoursRowLp);

        hoursView = Ui.text(context, "", 13f, theme.onSurface, Typeface.BOLD);
        hoursRow.addView(hoursView);
        View spacer = new View(context);
        hoursRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        lastView = Ui.text(context, "", 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        lastView.setGravity(Gravity.END);
        hoursRow.addView(lastView);

        shareBar = new ShareBar(context, theme);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(context, 4));
        barLp.topMargin = Ui.dp(context, 8);
        texts.addView(shareBar, barLp);
    }

    /** 标准 2 列：图标 + 渠道徽标一行，下面是名称与状态。 */
    private void buildStandard(Context context) {
        LinearLayout column = Ui.column(context);
        // 高度用 WRAP_CONTENT：卡片跟着内容长，字体放大时最后一行不会被裁。
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        LinearLayout top = Ui.row(context);
        top.setGravity(Gravity.TOP);
        top.addView(iconBox(context), new LinearLayout.LayoutParams(iconWidth(), iconSize));
        View spacer = new View(context);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        chip = buildChip(context);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = Ui.dp(context, 2);
        top.addView(chip, chipLp);
        column.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleRow = titleRow(context, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(context, 9);
        column.addView(titleRow, titleLp);

        metaView = metaText(context, Gravity.START);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Ui.dp(context, 4);
        column.addView(metaView, metaLp);

        infoView = infoText(context, Gravity.START);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Ui.dp(context, 2);
        column.addView(infoView, infoLp);
    }

    /** 大图标 2 列：图标居中放大，名称与状态居中，信息一眼可辨。 */
    private void buildWide(Context context) {
        LinearLayout column = Ui.column(context);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(column, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        column.addView(iconBox(context), new LinearLayout.LayoutParams(iconWidth(), iconSize));

        LinearLayout titleRow = titleRow(context, false);
        titleRow.setGravity(Gravity.CENTER);
        // 名称连同收藏/置顶图标作为一组居中；超长名称先省略，不把卡片撑破。
        titleView.setMaxWidth(Ui.dp(context, 168));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(context, 10);
        column.addView(titleRow, titleLp);

        chip = buildChip(context);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = Ui.dp(context, 6);
        chipLp.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(chip, chipLp);

        metaView = metaText(context, Gravity.CENTER);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Ui.dp(context, 4);
        column.addView(metaView, metaLp);

        infoView = infoText(context, Gravity.CENTER);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Ui.dp(context, 2);
        column.addView(infoView, infoLp);
    }

    /** 紧凑单列：一行放下图标、名称、状态与渠道，一屏能看更多游戏。 */
    private void buildCompact(Context context) {
        LinearLayout row = Ui.row(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        row.addView(iconBox(context), new LinearLayout.LayoutParams(iconWidth(), iconSize));

        LinearLayout texts = Ui.column(context);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Ui.dp(context, 12);
        row.addView(texts, textsLp);

        texts.addView(titleRow(context, true), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        metaView = metaText(context, Gravity.START);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Ui.dp(context, 3);
        texts.addView(metaView, metaLp);

        infoView = infoText(context, Gravity.START);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Ui.dp(context, 2);
        texts.addView(infoView, infoLp);

        chip = buildChip(context);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = Ui.dp(context, 8);
        row.addView(chip, chipLp);
    }

    private FrameLayout iconBox(Context context) {
        FrameLayout box = new FrameLayout(context);
        box.setBackground(Ui.rounded(context, theme.surfaceContainerLowest,
                style == STYLE_COMPACT ? 12 : (style == STYLE_WIDE ? 18 : 14)));
        box.setClipToOutline(true);

        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.addView(iconView, new FrameLayout.LayoutParams(iconSize, iconSize));

        letterView = Ui.text(context, "?", style == STYLE_WIDE ? 24f : 20f,
                theme.onSurfaceVariant, Typeface.BOLD);
        letterView.setGravity(Gravity.CENTER);
        box.addView(letterView, new FrameLayout.LayoutParams(iconSize, iconSize));
        return box;
    }

    private int iconWidth() {
        return iconSize;
    }

    /** stretch=true 时标题占满剩余宽度；false 时按内容宽度，便于整组居中。 */
    private LinearLayout titleRow(Context context, boolean stretch) {
        LinearLayout row = Ui.row(context);
        titleView = Ui.text(context, "", 15f, theme.onSurface, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(titleView, stretch
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        starView = smallIcon(context, Icons.of("star"), theme.primary, Ui.dp(context, 4));
        row.addView(starView);
        pinView = smallIcon(context, Icons.of("pin"), theme.primary, Ui.dp(context, 3));
        row.addView(pinView);
        return row;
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
     * 全部游戏卡片背景：0 图标取色（HSV 规整），1 跟随主题。
     *
     * <p>每次刷新都会重绑所有卡片，而换背景要新建 Drawable 并触发重绘；
     * 颜色没变时直接跳过（取色结果本身有缓存，比对成本可以忽略）。</p>
     */
    private void applyCardBackground() {
        int color = theme.surfaceContainerHigh;
        if (game != null && game.isPc() && pcTint != null) {
            color = com.dsh.gamedock.ui.theme.Tint.of(pcTint, theme);
        } else if (com.dsh.gamedock.data.Prefs.get().cardTint() == 0 && game != null && !game.isPc()) {
            int[] icon = com.dsh.gamedock.util.IconColors.of(getContext(), game.pkg,
                    game.versionCode, theme);
            if (icon != null && icon.length > 0) {
                color = com.dsh.gamedock.ui.theme.Tint.of(icon[0], theme);
            }
        }
        if (bgApplied && color == boundBgColor) return;
        bgApplied = true;
        boundBgColor = color;
        setBackground(Ui.rounded(getContext(), color, com.dsh.gamedock.ui.M3E.SHAPE_M));
    }

    /** PC 图标位的宽幅大图：横向铺满、居中裁切，右侧渐隐到图标盒底色。 */
    private static final class ArtworkView extends View {
        private final Theme theme;
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap bitmap;
        private String appId;
        private String pkg;
        private boolean requested;
        private int fadeColor = 0;
        private boolean scrim = true;
        private TintListener listener;

        ArtworkView(Context context, Theme theme) {
            super(context);
            this.theme = theme;
        }

        interface TintListener {
            void onArtwork(Bitmap bitmap);
        }

        void setListener(TintListener value) {
            listener = value;
        }

        void setScrim(boolean value) {
            scrim = value;
            invalidate();
        }

        void setFadeColor(int color) {
            if (color == fadeColor) return;
            fadeColor = color;
            invalidate();
        }

        void forceReload() {
            bitmap = null;
            requested = false;
            invalidate();
        }

        void setSource(Game game) {
            String id = com.dsh.gamedock.util.SteamCovers.appId(game);
            if (id == null ? appId == null : id.equals(appId)) return;
            appId = id;
            pkg = game.pkg;
            bitmap = null;
            requested = false;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (bitmap == null) {
                if (!requested && appId != null) {
                    requested = true;
                    String expected = pkg;
                    com.dsh.gamedock.util.SteamCovers.loadHeader(getContext(), appId, 200, b -> {
                        if (b == null || expected == null || !expected.equals(pkg)) return;
                        bitmap = b;
                        if (listener != null) listener.onArtwork(b);
                        invalidate();
                    });
                }
                // 图还没到：整卡铺一层淡色，底部同样压暗。
                paint.setColor(Theme.alpha(theme.onSurfaceVariant, 0.12f));
                canvas.drawRect(0, 0, w, h, paint);
                int target = fadeColor != 0 ? fadeColor : theme.surfaceContainerHigh;
                fade.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{target & 0x00FFFFFF, Theme.alpha(target, 0.88f), target},
                        new float[]{0.08f, 0.52f, 0.78f}, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, fade);
                return;
            }
            float bw = bitmap.getWidth();
            float bh = bitmap.getHeight();
            float scale = Math.max(w / bw, h / bh);
            float sw = w / scale;
            float sh = h / scale;
            float sx = (bw - sw) / 2f;
            float sy = (bh - sh) / 2f;
            paint.setAlpha(255);
            canvas.drawBitmap(bitmap,
                    new Rect((int) sx, (int) sy, (int) (sx + sw), (int) (sy + sh)),
                    new RectF(0, 0, w, h), paint);
            if (!scrim) return;
            // 整卡先压一层暗色，再从上往下加深：标题与时长压在图上也能读清。
            paint.setAlpha(255);
            paint.setColor(0x33000000);
            canvas.drawRect(0, 0, w, h, paint);
            int target = fadeColor != 0 ? fadeColor : theme.surfaceContainerHigh;
            fade.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{target & 0x00FFFFFF,
                            Theme.alpha(target, 0.88f),
                            target},
                    new float[]{0.08f, 0.52f, 0.78f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, fade);
        }
    }

    public Game game() {
        return game;
    }

    /** 数据变化时重新绑定；不重建视图、不重复解码图标。 */
    public void bind(Game game, boolean active) {
        bind(game, active, totalMs);
    }

    /** totalMs：历史累计游玩时长，用于卡片上的“累计 …”。 */
    public void bind(Game game, boolean active, long totalMs, long pcTotalMs) {
        this.pcTotalMs = Math.max(0, pcTotalMs);
        bind(game, active, totalMs);
    }

    public void bind(Game game, boolean active, long totalMs) {
        this.game = game;
        this.active = active;
        this.totalMs = Math.max(0, totalMs);
        applyCardBackground();
        setContentDescription(game.title + "，"
                + (game.channelName.isEmpty() ? "未知渠道" : game.channelName));

        // 图标没变就不重设：setImageBitmap 会新建 BitmapDrawable 并触发重绘。
        // PC 记录没有应用图标：直接走占位分支，别让 PackageManager 为每个 pkg 抛一次名找不到。
        if (game.isPc()) {
            if (artView != null) {
                artView.setFadeColor(boundBgColor);
                artView.setListener(bitmap -> {
                    if (game == null || !game.isPc()) return;
                    String id = com.dsh.gamedock.util.SteamCovers.appId(game);
                    if (id == null) return;
                    pcTint = com.dsh.gamedock.util.SteamCovers.colorOf(id, bitmap);
                    applyCardBackground();
                    artView.setFadeColor(boundBgColor);
                });
                artView.setSource(game);
            }
        }
        Bitmap bitmap = game.isPc() ? null : AppIcons.load(getContext(), game.pkg, iconSize);
        if (!iconBound || bitmap != boundIcon) {
            iconBound = true;
            boundIcon = bitmap;
            if (bitmap != null) {
                iconView.setImageBitmap(bitmap);
                iconView.setVisibility(View.VISIBLE);
                letterView.setVisibility(View.GONE);
            } else if (game.isPc()) {
                // PC 图标位由 ArtworkView 负责，这里不再放占位图。
            } else {
                iconView.setImageDrawable(null);
                iconView.setVisibility(View.GONE);
                letterView.setText(firstLetter(game.title));
                letterView.setVisibility(View.VISIBLE);
            }
        }


        // 渠道徽标只在渠道变化时重建 Spannable 与背景。
        String channel = game.channelName.isEmpty() ? "未知渠道" : game.channelName;
        if (chip != null && !channel.equals(boundChannel)) {
            boundChannel = channel;
            // 渠道标志：前导色点用渠道品牌色 + 渠道名，比纯文字更易扫读。
            android.text.SpannableString label = new android.text.SpannableString("● " + channel);
            label.setSpan(new android.text.style.ForegroundColorSpan(channelColor(channel)),
                    0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chip.setText(label);
            chip.setBackground(Ui.rounded(getContext(), theme.secondaryContainer,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
            chip.setPadding(Ui.dp(getContext(), 8), Ui.dp(getContext(), 4),
                    Ui.dp(getContext(), 10), Ui.dp(getContext(), 4));
            chip.setTextColor(theme.onSecondaryContainer);
        }

        titleView.setText(game.title);
        transitionMark(starView, boundFavorite, game.favorite);
        transitionMark(pinView, boundPinned, game.pinned);
        boundFavorite = game.favorite;
        boundPinned = game.pinned;
        firstBind = false;
        updateMeta();
        updateInfo();
    }

    /** 基础信息：版本号 + 累计游玩时长；都没有时整行隐藏，不留空行。 */
    private void updateInfo() {
        if (infoView == null) return;
        StringBuilder text = new StringBuilder();
        if (!game.versionName.isEmpty()) text.append("v").append(game.versionName);
        if (totalMs > 0) {
            if (text.length() > 0) text.append(" · ");
            text.append("累计 ").append(TimeText.steam(totalMs));
        }
        infoView.setText(text);
        infoView.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
    }

    /** 重新向 Steam 拉一次封面（清掉内存里的旧图与请求标记）。 */
    public void retryArtwork() {
        if (artView != null) artView.forceReload();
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
        int metaColor = theme.onSurfaceVariant;
        if (game.isPc()) {
            updatePcRow(now);
            return;
        } else if (active) {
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
        if (metaView != null) {
            metaView.setText(meta);
            metaView.setTextColor(metaColor);
        }
    }

    /** PC 行的三个数据：累计时长、上次游玩、占总时长比例。 */
    private void updatePcRow(long now) {
        if (hoursView == null) return;
        long ms = Math.max(0L, game.externalMs);
        double hours = ms / 3_600_000.0;
        String number = ms >= 3_600_000L
                ? String.format(java.util.Locale.US, "%.1f", hours)
                : (ms > 0 ? String.valueOf(Math.max(1, Math.round(ms / 60_000.0))) : null);
        if (number == null) {
            hoursView.setText("—");
        } else {
            String unit = ms >= 3_600_000L ? " 小时" : " 分钟";
            android.text.SpannableString value = new android.text.SpannableString(number + unit);
            int bigPx = (int) android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, 20,
                    getResources().getDisplayMetrics());
            value.setSpan(new android.text.style.AbsoluteSizeSpan(bigPx), 0, number.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            value.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, number.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            value.setSpan(new android.text.style.ForegroundColorSpan(theme.onSurfaceVariant),
                    number.length(), value.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            hoursView.setText(value);
        }
        lastView.setText(game.lastPlayed > 0
                ? "上次 " + TimeText.relative(game.lastPlayed, now) : "");
        float fraction = pcTotalMs > 0 ? (float) (hours / (pcTotalMs / 3_600_000.0)) : 0f;
        shareBar.setFraction(fraction);
    }

    /** 细长的占比条：轨道 + 主题色填充，两端圆角。 */
    private static final class ShareBar extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fraction;

        ShareBar(Context context, Theme theme) {
            super(context);
            trackPaint.setColor(Theme.alpha(theme.onSurfaceVariant, 0.18f));
            fillPaint.setColor(theme.primary);
        }

        void setFraction(float value) {
            fraction = Math.max(0f, Math.min(1f, value));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float h = getHeight();
            float w = getWidth();
            float r = h / 2f;
            canvas.drawRoundRect(0, 0, w, h, r, r, trackPaint);
            if (fraction > 0) {
                // 占比很小时也给一个圆点，看得见“有数据”，不至于整条空着。
                float fill = Math.max(h, w * fraction);
                canvas.drawRoundRect(0, 0, fill, h, r, r, fillPaint);
            }
        }
    }

    private static String firstLetter(String title) {
        if (title == null || title.isEmpty()) return "?";
        return title.substring(0, 1).toUpperCase();
    }
}
