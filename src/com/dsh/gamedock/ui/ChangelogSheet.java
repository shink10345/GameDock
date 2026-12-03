package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.core.Changelog;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.Sheet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 设置 → 关于 → 更新历史：按大版本折叠，当前大版本默认展开。 */
public final class ChangelogSheet {

    private ChangelogSheet() {
    }

    public static void show(Activity activity, Theme theme) {
        Sheet sheet = new Sheet(activity, theme, "更新历史");
        LinearLayout content = sheet.content();
        String current = "";
        int currentCode = 0;
        try {
            PackageInfo info = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            current = info.versionName == null ? "" : info.versionName;
            currentCode = (int) info.getLongVersionCode();
        } catch (Throwable ignored) {
        }

        String currentLabel = current.isEmpty() ? "—"
                : current + (currentCode > 0 ? " (" + currentCode + ")" : "");
        TextView hint = Ui.text(activity, "当前版本 " + currentLabel
                        + " · 点击大版本展开",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        content.addView(hint);

        List<Changelog.Entry> entries = Changelog.all();
        Map<String, List<Changelog.Entry>> groups = new LinkedHashMap<>();
        for (Changelog.Entry entry : entries) {
            String series = series(entry.version);
            List<Changelog.Entry> bucket = groups.get(series);
            if (bucket == null) {
                bucket = new ArrayList<>();
                groups.put(series, bucket);
            }
            bucket.add(entry);
        }

        boolean firstGroup = true;
        for (Map.Entry<String, List<Changelog.Entry>> group : groups.entrySet()) {
            List<Changelog.Entry> bucket = group.getValue();
            boolean expanded = containsVersion(bucket, current) || (current.isEmpty() && firstGroup);
            View header = groupHeader(activity, theme, group.getKey(), bucket, expanded);
            content.addView(header);
            LinearLayout body = Ui.column(activity);
            body.setVisibility(expanded ? View.VISIBLE : View.GONE);
            for (int i = 0; i < bucket.size(); i++) {
                body.addView(entryBlock(activity, theme, bucket.get(i), current));
                if (i < bucket.size() - 1) body.addView(Ui.divider(activity, theme));
            }
            header.setTag(body);
            content.addView(body);
            if (!firstGroup) {
                // 分组之间用一条更明显的分隔。
                content.addView(Ui.divider(activity, theme));
            }
            firstGroup = false;
        }

        sheet.show();
    }

    private static View entryBlock(Activity activity, Theme theme, Changelog.Entry entry,
                                   String current) {
        LinearLayout block = Ui.column(activity);
        block.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 12),
                Ui.dp(activity, 0), Ui.dp(activity, 12));

        LinearLayout head = Ui.row(activity);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        boolean stable = !entry.version.contains(".")
                || entry.version.endsWith(".0");
        // 版本号后面补上括号里的 versionCode，和关于页显示的口径一致。
        android.text.SpannableString versionText = new android.text.SpannableString(
                "v" + entry.version + (entry.code > 0 ? " (" + entry.code + ")" : ""));
        if (entry.code > 0) {
            int start = versionText.length() - String.valueOf(entry.code).length() - 2;
            versionText.setSpan(new android.text.style.RelativeSizeSpan(0.68f),
                    start, versionText.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            versionText.setSpan(new android.text.style.ForegroundColorSpan(theme.onSurfaceVariant),
                    start, versionText.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView version = Ui.text(activity, versionText, 16f,
                entry.version.equals(current) ? theme.primary : theme.onSurface, Typeface.BOLD);
        head.addView(version, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (entry.version.equals(current)) {
            TextView now = Ui.text(activity, "当前", 10f, theme.onPrimaryContainer,
                    Typeface.BOLD);
            now.setPadding(Ui.dp(activity, 7), Ui.dp(activity, 2),
                    Ui.dp(activity, 7), Ui.dp(activity, 2));
            now.setBackground(Ui.rounded(activity, theme.primaryContainer,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
            head.addView(now);
        } else {
            // 版本位：x.y.0 为正式版，其余为小版本（与发版策略一致）
            TextView kind = Ui.text(activity, stable ? "正式" : "小版本", 10f,
                    stable ? theme.onSurfaceVariant : theme.onTertiaryContainer,
                    Typeface.BOLD);
            kind.setPadding(Ui.dp(activity, 7), Ui.dp(activity, 2),
                    Ui.dp(activity, 7), Ui.dp(activity, 2));
            kind.setBackground(Ui.rounded(activity,
                    stable ? theme.surfaceContainerHigh : theme.tertiaryContainer,
                    com.dsh.gamedock.ui.M3E.SHAPE_FULL));
            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            klp.leftMargin = Ui.dp(activity, 8);
            head.addView(kind, klp);
        }
        block.addView(head);

        TextView date = Ui.text(activity, entry.date, 11f, theme.onSurfaceVariant,
                Typeface.NORMAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(activity, 1);
        block.addView(date, dlp);

        for (String change : entry.changes) {
            TextView line = Ui.text(activity, "· " + change, 12f,
                    theme.onSurfaceVariant, Typeface.NORMAL);
            line.setLineSpacing(Ui.dp(activity, 2), 1f);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = Ui.dp(activity, 5);
            block.addView(line, llp);
        }
        return block;
    }

    private static View groupHeader(Activity activity, Theme theme, String series,
                                    List<Changelog.Entry> bucket, boolean expanded) {
        LinearLayout head = Ui.row(activity);
        head.setClickable(true);
        head.setFocusable(true);
        head.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 12),
                Ui.dp(activity, 8), Ui.dp(activity, 12));

        LinearLayout texts = Ui.column(activity);
        String newest = bucket.get(0).version;
        String oldest = bucket.get(bucket.size() - 1).version;
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        texts.addView(Ui.text(activity, "v" + series, 14f,
                theme.onSurface, Typeface.BOLD));

        // 区间按从旧到新写，和「17 个版本」的阅读顺序一致，不会看成倒序。
        String range = newest.equals(oldest) ? newest : oldest + " – " + newest;
        String subtitle = range + " · " + bucket.size() + " 个版本";
        TextView sub = Ui.text(activity, subtitle, 11f, theme.onSurfaceVariant,
                Typeface.NORMAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(activity, 2);
        texts.addView(sub, slp);

        // 周期概括：一句话说明这一批改了什么，扫读时不必展开。
        String summary = com.dsh.gamedock.core.Changelog.summaryOf(series);
        if (summary.isEmpty() && bucket.get(0).changes.length > 0) {
            summary = bucket.get(0).changes[0];
        }
        if (!summary.isEmpty()) {
            TextView sum = Ui.text(activity, summary, 12f, theme.onSurface,
                    Typeface.NORMAL);
            sum.setSingleLine(true);
            sum.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mmp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mmp.topMargin = Ui.dp(activity, 4);
            texts.addView(sum, mmp);
        }
        head.addView(texts, tlp);

        ImageView arrow = Ui.icon(activity, Icons.of("expand"), 18, theme.onSurfaceVariant);
        arrow.setRotation(expanded ? 180f : 0f);
        head.addView(arrow);

        head.setOnClickListener(v -> {
            View body = bodyOf(head);
            if (body == null) return;
            boolean open = body.getVisibility() != View.VISIBLE;
            if (open) {
                body.setVisibility(View.VISIBLE);
                body.setAlpha(0f);
                body.setTranslationY(-Ui.dpF(activity, 6));
                body.animate().alpha(1f).translationY(0f)
                        .setDuration(Motion.duration(200))
                        .setInterpolator(Motion.EMPHASIZED).start();
            } else {
                body.animate().alpha(0f).translationY(-Ui.dpF(activity, 6))
                        .setDuration(Motion.duration(150))
                        .withEndAction(() -> body.setVisibility(View.GONE)).start();
            }
            arrow.animate().rotation(open ? 180f : 0f)
                    .setDuration(Motion.duration(220)).setInterpolator(Motion.EMPHASIZED).start();
        });
        return head;
    }

    // 分组头和内容用普通 tag 关联，点击时切换内容的可见性。
    private static View bodyOf(View head) {
        Object body = head.getTag();
        return body instanceof View ? (View) body : null;
    }

    private static String series(String version) {
        int first = version.indexOf('.');
        if (first < 0) return version;
        int second = version.indexOf('.', first + 1);
        return second < 0 ? version : version.substring(0, second);
    }

    private static boolean containsVersion(List<Changelog.Entry> bucket, String version) {
        if (version == null || version.isEmpty()) return false;
        for (Changelog.Entry entry : bucket) {
            if (entry.version.equals(version)) return true;
        }
        return false;
    }
}
