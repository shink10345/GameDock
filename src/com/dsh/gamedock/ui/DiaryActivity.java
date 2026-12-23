package com.dsh.gamedock.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.core.DiaryEntry;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.util.ShotThumbs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 游戏日记：时间线混合游玩日记、自动里程碑与还没写字的游玩记录。 */
public final class DiaryActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_SESSION_START = "session_start";

    private static final int FILTER_ALL = 0;
    private static final int FILTER_DIARY = 1;
    private static final int FILTER_MILESTONE = 2;

    private static final long[] MARKS = {
            10L * 3600_000L, 50L * 3600_000L, 100L * 3600_000L,
            200L * 3600_000L, 500L * 3600_000L, 1000L * 3600_000L};

    private Theme theme;
    private String pkg;
    private String gameTitle = "游戏日记";
    private long focusSession;
    private LinearLayout bar;
    private LinearLayout content;
    private ScrollView scroll;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private List<SessionRow> sessions = new ArrayList<>();
    private Map<Long, DiaryEntry> diary = new HashMap<>();
    private List<Screenshots.Shot> shots = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private long totalMs;
    private int filter = FILTER_ALL;
    private boolean loaded;

    private static final class Row {
        int kind;          // 0 日记 / 1 未写记录 / 2 里程碑
        long time;
        long sessionStart;
        long sessionEnd;
        long duration;
        String text;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        focusSession = getIntent().getLongExtra(EXTRA_SESSION_START, 0L);
        if (pkg == null) {
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.surface);
        setContentView(root);

        LinearLayout column = Ui.column(this);
        column.setBackgroundColor(theme.surface);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 16), 0);
        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> closePage());
        back.setContentDescription("返回");
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        TextView title = Ui.text(this, "游戏日记", 20f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 12);
        bar.addView(title, titleLp);
        column.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                Ui.dp(this, 16), Ui.dp(this, 32));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(Ui.dp(this, 12), top, Ui.dp(this, 16), 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                    Ui.dp(this, 16), bottom + Ui.dp(this, 32));
        });

        load();
    }

    private void load() {
        io.execute(() -> {
            Db db = Db.get(this);
            Game game = null;
            for (Game g : db.allGames()) {
                if (pkg.equals(g.pkg)) {
                    game = g;
                    break;
                }
            }
            long now = System.currentTimeMillis();
            ArrayList<SessionRow> ss = new ArrayList<>();
            for (SessionRow row : db.sessionsBetween(0, now)) {
                if (pkg.equals(row.pkg)) ss.add(row);
            }
            java.util.Map<Long, DiaryEntry> dm = db.diaryMap(pkg);
            ArrayList<Screenshots.Shot> shotList = new ArrayList<>();
            for (Screenshots.Group group : Screenshots.load(this, true)) {
                if (pkg.equals(group.pkg)) {
                    shotList.addAll(group.shots);
                    break;
                }
            }
            final Game found = game;
            runOnUiThread(() -> {
                gameTitle = found == null ? "游戏日记" : found.title;
                sessions = ss;
                diary = dm;
                shots = shotList;
                buildRows(now);
                loaded = true;
                render();
            });
        });
    }

    private void buildRows(long now) {
        rows.clear();
        totalMs = 0;
        ArrayList<SessionRow> asc = new ArrayList<>(sessions);
        asc.sort((a, b) -> Long.compare(a.start, b.start));
        long cum = 0;
        int markIndex = 0;
        boolean first = true;
        for (SessionRow s : asc) {
            long end = Math.min(now, s.effectiveEnd(now));
            long duration = Math.max(0, end - s.start);
            cum += duration;
            if (first) {
                first = false;
                Row mile = new Row();
                mile.kind = 2;
                mile.time = s.start;
                mile.text = "第一次玩《" + gameTitle + "》";
                rows.add(mile);
            }
            while (markIndex < MARKS.length && cum >= MARKS[markIndex]) {
                Row mile = new Row();
                mile.kind = 2;
                mile.time = end;
                mile.text = "累计游玩 " + (MARKS[markIndex] / 3600_000L) + " 小时";
                rows.add(mile);
                markIndex++;
            }
            DiaryEntry entry = diary.get(s.start);
            Row row = new Row();
            row.sessionStart = s.start;
            row.sessionEnd = end;
            row.duration = duration;
            row.time = s.start;
            if (entry != null && !entry.text.trim().isEmpty()) {
                row.kind = 0;
                row.text = entry.text.trim();
            } else {
                row.kind = 1;
            }
            rows.add(row);
        }
        totalMs = cum;
        rows.sort((a, b) -> Long.compare(b.time, a.time));
    }

    private void render() {
        content.removeAllViews();
        buildSummary();
        buildFilter();
        long now = System.currentTimeMillis();
        int shown = 0;
        for (Row row : rows) {
            if (filter == FILTER_DIARY && row.kind != 0) continue;
            if (filter == FILTER_MILESTONE && row.kind != 2) continue;
            View card = row.kind == 2 ? milestoneCard(row) : sessionCard(row, now);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            content.addView(card, lp);
            shown++;
        }
        if (shown == 0) {
            TextView empty = Ui.text(this, filter == FILTER_DIARY ? "还没有写过日记" : "还没有记录",
                    13f, theme.onSurfaceVariant, Typeface.NORMAL);
            empty.setPadding(0, Ui.dp(this, 28), 0, 0);
            empty.setGravity(Gravity.CENTER);
            content.addView(empty);
        }
        if (loaded && focusSession > 0) {
            long target = focusSession;
            focusSession = 0L;
            scroll.post(() -> openFocus(target));
        }
    }

    private void buildSummary() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, gameTitle, 16f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);
        LinearLayout stats = Ui.row(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 12);
        card.addView(stats, slp);
        int count = 0;
        for (DiaryEntry e : diary.values()) {
            if (e.text != null && !e.text.trim().isEmpty()) count++;
        }
        stats.addView(stat("累计时长", TimeText.compact(totalMs)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(stat("日记", count + " 篇"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(stat("关联截图", shots.size() + " 张"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(card);
    }

    private View stat(String label, String value) {
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(Ui.text(this, value, 15f, theme.onSurface, Typeface.BOLD));
        TextView l = Ui.text(this, label, 11f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 2);
        box.addView(l, lp);
        return box;
    }

    private void buildFilter() {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 12), 0, 0);
        String[] names = {"全部", "只看日记", "里程碑"};
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            TextView chip = Ui.text(this, names[i], 12f,
                    filter == mode ? theme.onSecondaryContainer : theme.onSurfaceVariant,
                    filter == mode ? Typeface.BOLD : Typeface.NORMAL);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
            chip.setBackground(filter == mode
                    ? Ui.rounded(this, theme.secondaryContainer, com.dsh.gamedock.ui.M3E.SHAPE_FULL)
                    : Ui.rounded(this, theme.surfaceContainerHigh, com.dsh.gamedock.ui.M3E.SHAPE_FULL));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> {
                filter = mode;
                render();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Ui.dp(this, 8);
            row.addView(chip, lp);
        }
        content.addView(row);
    }

    private View milestoneCard(Row row) {
        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(Ui.icon(this, Icons.of("check"), 18, theme.primary));
        LinearLayout texts = Ui.column(this);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 10);
        card.addView(texts, tlp);
        texts.addView(Ui.text(this, row.text, 13f, theme.onSurface, Typeface.BOLD));
        texts.addView(Ui.text(this, TimeText.dateTime(row.time), 11f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        return card;
    }

    private View sessionCard(Row row, long now) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String when = TimeText.dateTime(row.sessionStart);
        head.addView(Ui.text(this, when, 12f, theme.primary, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.text(this, TimeText.duration(row.duration), 11f,
                theme.onSurfaceVariant, Typeface.NORMAL));
        card.addView(head);

        if (row.kind == 0) {
            card.setTag(row.sessionStart);
            TextView text = Ui.text(this, row.text, 14f, theme.onSurface, Typeface.NORMAL);
            text.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(this, 8);
            card.addView(text, tlp);
            addShots(card, row);
            return card;
        }

        // 还没写字：安静的「写一句」按钮，点开在当前卡片里展开编辑区。
        card.setTag(row.sessionStart);
        LinearLayout editor = Ui.column(this);
        editor.setVisibility(View.GONE);
        EditText input = new EditText(this);
        input.setHint("写一句这次游玩的感觉…");
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(14f);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setBackground(Ui.rounded(this, theme.surfaceContainerHighest,
                com.dsh.gamedock.ui.M3E.SHAPE_M));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        input.setMinLines(2);
        input.setGravity(Gravity.TOP | Gravity.START);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 8);
        editor.addView(input, ilp);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(this, 6);
        editor.addView(actions, alp);
        TextView cancel = Ui.text(this, "取消", 13f, theme.onSurfaceVariant, Typeface.BOLD);
        cancel.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        cancel.setClickable(true);
        cancel.setFocusable(true);
        cancel.setOnClickListener(v -> {
            editor.setVisibility(View.GONE);
            hideKeyboard(input);
        });
        actions.addView(cancel);
        TextView save = Ui.text(this, "保存", 13f, theme.primary, Typeface.BOLD);
        save.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        save.setClickable(true);
        save.setFocusable(true);
        save.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty()) return;
            try {
                Db.get(this).saveDiary(pkg, row.sessionStart, text);
            } catch (Throwable ignored) {
            }
            hideKeyboard(input);
            load();
        });
        actions.addView(save);

        TextView write = Ui.text(this, "写一句", 13f, theme.primary, Typeface.BOLD);
        write.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        write.setClickable(true);
        write.setFocusable(true);
        write.setBackground(Ui.circleRipple(theme, theme.primary));
        write.setTag("write");
        write.setOnClickListener(v -> {
            editor.setVisibility(View.VISIBLE);
            input.requestFocus();
            input.post(() -> {
                Object im = getSystemService(INPUT_METHOD_SERVICE);
                if (im instanceof InputMethodManager) {
                    ((InputMethodManager) im).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(this, 4);
        wlp.gravity = Gravity.START;
        card.addView(write, wlp);
        card.addView(editor);
        return card;
    }

    private void addShots(LinearLayout card, Row row) {
        ArrayList<Screenshots.Shot> in = new ArrayList<>();
        long from = row.sessionStart - 120_000L;
        long to = row.sessionEnd + 120_000L;
        for (Screenshots.Shot shot : shots) {
            if (shot.date >= from && shot.date <= to) in.add(shot);
        }
        if (in.isEmpty()) return;
        LinearLayout strip = Ui.row(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 10);
        card.addView(strip, slp);
        int size = Ui.dp(this, 72);
        for (int i = 0; i < in.size() && i < 4; i++) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, 8));
            image.setClipToOutline(true);
            ShotThumbs.load(image, in.get(i), size);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(size, size);
            if (i > 0) ilp.leftMargin = Ui.dp(this, 6);
            if (i == 3) {
                TextView more = Ui.text(this, "+" + (in.size() - 3), 13f,
                        theme.onSurface, Typeface.BOLD);
                more.setGravity(Gravity.CENTER);
                more.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, 8));
                strip.addView(more, new LinearLayout.LayoutParams(size, size));
                break;
            }
            strip.addView(image, ilp);
        }
    }

    private void openFocus(long sessionStart) {
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (!(child instanceof LinearLayout)) continue;
            Object tag = child.getTag();
            if (tag instanceof Long && (Long) tag == sessionStart) {
                int[] loc = new int[2];
                child.getLocationInWindow(loc);
                scroll.scrollTo(0, Math.max(0, loc[1] - Ui.dp(this, 80)));
                // 从通知点开：直接展开这张卡的编辑区，用户可以马上写。
                View write = child.findViewWithTag("write");
                if (write != null) write.performClick();
                break;
            }
        }
    }

    private void hideKeyboard(View view) {
        Object im = getSystemService(INPUT_METHOD_SERVICE);
        if (im instanceof InputMethodManager) {
            ((InputMethodManager) im).hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private void closePage() {
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        closePage();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        io.shutdownNow();
    }
}
