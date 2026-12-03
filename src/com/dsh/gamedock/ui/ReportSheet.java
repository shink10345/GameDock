package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.GameStat;
import com.dsh.gamedock.core.StatRange;
import com.dsh.gamedock.core.Stats;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.ui.widget.Sheet;
import com.dsh.gamedock.util.AppIcons;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 统计 → 报告：月度/年度总结，可渲染成长图分享。 */
public final class ReportSheet {

    private static final String SHARE_AUTHORITY = "com.dsh.gamedock.share";
    private static final String POSTER_NAME = "gamedock-report.png";

    private ReportSheet() {
    }

    /**
     * 先在后台把数据算好，再打开面板。
     * 之前是「先开面板放占位、动画结束后再换内容」，窗口高度在中途突变会表现为“卡一半后闪一下”；
     * 现在面板一次成型，上滑动画全程高度不变。
     */
    public static void show(Activity activity, Theme theme) {
        final StatRange first = StatRange.MONTH;
        ExecutorService io = Executors.newSingleThreadExecutor();
        io.execute(() -> {
            Stats stats = load(activity, first);
            activity.runOnUiThread(() -> {
                io.shutdownNow();
                if (activity.isFinishing() || activity.isDestroyed()) return;
                present(activity, theme, first, stats);
            });
        });
    }

    private static Stats load(Activity activity, StatRange range) {
        try {
            return LibraryRepository.get(activity).stats(range);
        } catch (Throwable t) {
            Stats empty = new Stats();
            empty.frame = range.frame(System.currentTimeMillis());
            return empty;
        }
    }

    private static void present(Activity activity, Theme theme, StatRange initialRange,
                                Stats initialStats) {
        Sheet sheet = new Sheet(activity, theme, "报告");
        LinearLayout content = sheet.content();
        Handler main = new Handler(Looper.getMainLooper());
        ExecutorService io = Executors.newSingleThreadExecutor();

        final StatRange[] range = {initialRange};
        final StatRange[] applied = {initialRange};
        final Runnable[] reload = new Runnable[1];
        SegmentedControl segmented = new SegmentedControl(activity, theme,
                new String[]{"本月", "今年"}, initialRange == StatRange.YEAR ? 1 : 0, index -> {
                    range[0] = index == 0 ? StatRange.MONTH : StatRange.YEAR;
                    if (reload[0] != null && range[0] != applied[0]) reload[0].run();
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 44));
        content.addView(segmented, slp);

        LinearLayout body = Ui.column(activity);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(activity, 12);
        content.addView(body, blp);

        M3Button share = new M3Button(activity, theme, "分享长图", Icons.of("open"),
                M3Button.FILLED);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 46));
        shlp.topMargin = Ui.dp(activity, 12);
        content.addView(share, shlp);

        final int[] token = {0};
        reload[0] = () -> {
            final int mine = ++token[0];
            // 保留旧内容并压暗，等新数据到了再一次性替换；
            // 避免中途窗口高度塌缩，露出下面的统计页。
            body.animate().cancel();
            // 锁住当前高度，避免替换内容时面板塌缩又长回来（看起来像闪一下）。
            final int lockedHeight = body.getHeight();
            if (lockedHeight > 0) body.setMinimumHeight(lockedHeight);
            body.animate().alpha(0.65f).setDuration(Motion.duration(90)).start();
            io.execute(() -> {
                final Stats result = load(activity, range[0]);
                main.post(() -> {
                    if (mine != token[0] || activity.isFinishing()) return;
                    body.animate().cancel();
                    body.removeAllViews();
                    applied[0] = range[0];
                    render(activity, theme, body, result, range[0]);
                    body.animate().alpha(1f).setDuration(Motion.duration(180))
                            .setInterpolator(Motion.STANDARD)
                            .withEndAction(() -> body.setMinimumHeight(0)).start();
                });
            });
        };
        share.setOnClickListener(v -> sharePoster(activity, theme, body, sheet));

        // 数据已经就绪：直接渲染，面板高度一次到位，上滑过程不再变化。
        render(activity, theme, body, initialStats, initialRange);
        sheet.setOnDismissListener(d -> io.shutdownNow());
        sheet.disableHostBlur();
        sheet.show();
    }

    private static void render(Activity activity, Theme theme, LinearLayout body,
                               Stats stats, StatRange range) {
        TextView kind = Ui.text(activity, range.caption, 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        body.addView(kind);

        TextView total = Ui.text(activity, TimeText.duration(stats.totalMs), 34f,
                theme.onSurface, Typeface.BOLD);
        // 与统计页一致：时长过百小时后缩字号，不顶到卡片边缘。
        total.setSingleLine(true);
        total.setAutoSizeTextTypeUniformWithConfiguration(20, 34, 1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(activity, 2);
        body.addView(total, tlp);

        TextView trend = Ui.text(activity, trendText(stats), 12f,
                trendColor(theme, stats), Typeface.BOLD);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = Ui.dp(activity, 4);
        body.addView(trend, trlp);

        LinearLayout mini = Ui.row(activity);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(activity, 16);
        body.addView(mini, mlp);
        mini.addView(miniCol(activity, theme, "启动", stats.launches + " 次"),
                weight());
        mini.addView(miniCol(activity, theme, "活跃", stats.activeDays + " 天"), weight());
        mini.addView(miniCol(activity, theme, "日均", TimeText.compact(stats.averagePerActiveDay())),
                weight());

        if (!stats.games.isEmpty()) {
            TextView topTitle = Ui.text(activity, "最常玩", 13f, theme.onSurface,
                    Typeface.BOLD);
            LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ttlp.topMargin = Ui.dp(activity, 18);
            body.addView(topTitle, ttlp);

            long max = Math.max(1, stats.games.get(0).totalMs);
            int count = Math.min(5, stats.games.size());
            for (int i = 0; i < count; i++) {
                body.addView(gameRow(activity, theme, stats.games.get(i), i, max));
            }
        }

        TextView foot = Ui.text(activity, insightText(stats), 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        foot.setLineSpacing(Ui.dp(activity, 3), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(activity, 16);
        body.addView(foot, flp);

        TextView src = Ui.text(activity, "数据来自系统使用记录 · 本机统计，不上传",
                9.5f, Theme.alpha(theme.onSurfaceVariant, 0.7f), Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(activity, 8);
        body.addView(src, slp);
    }

    private static View miniCol(Activity activity, Theme theme, String label, String value) {
        LinearLayout col = Ui.column(activity);
        col.addView(Ui.text(activity, label, 11f, theme.onSurfaceVariant, Typeface.NORMAL));
        TextView v = Ui.text(activity, value, 15f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(activity, 2);
        col.addView(v, lp);
        return col;
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static View gameRow(Activity activity, Theme theme, GameStat stat, int rank,
                                long max) {
        LinearLayout row = Ui.row(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(activity, 10);
        row.setLayoutParams(rlp);

        TextView rankView = Ui.text(activity, String.valueOf(rank + 1), 11f,
                theme.onSurfaceVariant, Typeface.BOLD);
        LinearLayout.LayoutParams rankLp = new LinearLayout.LayoutParams(
                Ui.dp(activity, 18), ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(rankView, rankLp);

        int size = Ui.dp(activity, 30);
        FrameLayout iconBox = new FrameLayout(activity);
        iconBox.setBackground(Ui.rounded(activity, theme.surfaceContainerLowest, 9));
        iconBox.setClipToOutline(true);
        Bitmap icon = AppIcons.load(activity, stat.game.pkg, size);
        if (icon != null) {
            ImageView iv = new ImageView(activity);
            iv.setImageBitmap(icon);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(iv, new FrameLayout.LayoutParams(size, size));
        }
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(size, size);
        iconLp.leftMargin = Ui.dp(activity, 4);
        row.addView(iconBox, iconLp);

        LinearLayout texts = Ui.column(activity);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(activity, 10);
        row.addView(texts, tlp);

        TextView name = Ui.text(activity, stat.game.title, 12.5f, theme.onSurface,
                Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);

        LinearLayout track = Ui.row(activity);
        track.setBackground(Ui.rounded(activity, theme.surfaceContainerHighest, 3));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 6));
        trLp.topMargin = Ui.dp(activity, 5);
        texts.addView(track, trLp);
        float fraction = Math.max(0.02f, (float) stat.totalMs / max);
        View fill = new View(activity);
        fill.setBackground(Ui.rounded(activity, theme.primary, 3));
        track.addView(fill, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, fraction));
        View rest = new View(activity);
        track.addView(rest, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f - fraction));

        TextView duration = Ui.text(activity, TimeText.compact(stat.totalMs), 11f,
                theme.onSurfaceVariant, Typeface.BOLD);
        // 固定宽度：否则每行右侧时长宽度不同，进度条轨道等宽不统一，比例无法横向比较。
        duration.setGravity(Gravity.END);
        duration.setSingleLine(true);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(activity, 96), ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = Ui.dp(activity, 10);
        row.addView(duration, dlp);
        return row;
    }

    private static String trendText(Stats stats) {
        if (stats.previousTotalMs <= 0) {
            return stats.totalMs > 0 ? "首次统计，暂无上期对比" : "本期还没有记录";
        }
        long delta = stats.totalMs - stats.previousTotalMs;
        if (delta == 0) return "与上期持平";
        // 不报百分比：上期基数很小时会冒出 +993% 这种看不懂的数字，直接说多了/少了多久。
        String span = TimeText.compact(Math.abs(delta));
        return delta > 0 ? "比上期多 " + span : "比上期少 " + span;
    }

    private static int trendColor(Theme theme, Stats stats) {
        if (stats.previousTotalMs <= 0) return theme.onSurfaceVariant;
        return stats.totalMs >= stats.previousTotalMs ? theme.success : theme.onSurfaceVariant;
    }

    private static String insightText(Stats stats) {
        int bestHour = -1;
        long best = 0;
        long[] hours = stats.hourBuckets;
        for (int i = 0; i < hours.length; i++) {
            if (hours[i] > best) {
                best = hours[i];
                bestHour = i;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (bestHour >= 0) {
            sb.append("最活跃时段 ").append(bestHour).append(":00–")
                    .append(bestHour + 1).append(":00");
        }
        sb.append(" · 最长单次 ").append(TimeText.compact(stats.longestSessionMs));
        if (stats.currentStreak > 0) {
            sb.append(" · 连续活跃 ").append(stats.currentStreak).append(" 天");
        }
        return sb.toString();
    }

    /** 把报告主体渲染成 PNG 并交给系统分享。 */
    private static void sharePoster(Activity activity, Theme theme, LinearLayout body,
                                    Sheet sheet) {
        int width = body.getWidth();
        int height = body.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        try {
            int pad = Ui.dp(activity, 24);
            Bitmap bitmap = Bitmap.createBitmap(width + pad * 2, height + pad * 2,
                    Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(theme.surface);
            canvas.translate(pad, pad);
            body.draw(canvas);

            File file = new File(activity.getCacheDir(), POSTER_NAME);
            try (FileOutputStream out = new FileOutputStream(file)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            bitmap.recycle();

            Uri uri = Uri.parse("content://" + SHARE_AUTHORITY + "/" + POSTER_NAME);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, "分享报告"));
        } catch (Throwable t) {
            // 分享失败时不影响面板本身。
        }
    }
}
