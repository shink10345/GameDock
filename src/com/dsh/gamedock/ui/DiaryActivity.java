package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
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
import android.widget.Toast;

import com.dsh.gamedock.core.DiaryEntry;
import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.core.SessionRow;
import com.dsh.gamedock.core.TimeText;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Screenshots;
import com.dsh.gamedock.track.DiaryReminder;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.SegmentedControl;
import com.dsh.gamedock.util.ShotThumbs;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 游戏日记时间线：游玩记录、用户写下的一句话、关联截图与自动里程碑。
 *
 * <p>编辑区在当前卡片内展开，不跳页；未写记录只留安静的「写一句」，
 * 不做成未完成任务。无相册权限时只隐藏截图，页面其余功能照常可用。</p>
 */
public final class DiaryActivity extends Activity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_SESSION_START = "session_start";
    public static final String EXTRA_OPEN_EDITOR = "open_editor";

    private static final int FILTER_ALL = 0;
    private static final int FILTER_DIARY = 1;
    private static final int FILTER_MILESTONE = 2;
    private static final int DISPLAY_SESSION_LIMIT = 200;
    /** 时间线增量渲染：先画最近一页，点「加载更多」再追加，避免几年数据一次建几百张卡。 */
    private static final int PAGE_SIZE = 60;
    private static final long SHOT_GRACE_MS = 120_000L;
    private static final long[] MILESTONE_HOURS = {10L, 50L, 100L, 200L, 500L, 1000L};

    private Theme theme;
    private String pkg;
    private long targetStart;
    private boolean openEditorTarget;
    private boolean targetHandled;
    private int filter = FILTER_ALL;
    private int visibleItemLimit = PAGE_SIZE;
    private long editingStart;
    private long draftStart;
    private String draftText;
    private boolean loadedOnce;
    private boolean destroyed;

    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout timeline;
    private TextView subtitle;
    private TextView diaryCountView;
    private Data data;
    private List<Item> renderedItems = new ArrayList<>();
    private int renderedCount;
    private View loadMoreView;
    private final Map<Long, View> sessionCardRows = new HashMap<>();
    private EditText editorInput;
    private android.animation.ValueAnimator skeletonAnim;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    public static void open(Context context, String pkg) {
        Intent intent = new Intent(context, DiaryActivity.class).putExtra(EXTRA_PKG, pkg);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
        if (context instanceof Activity) {
            ((Activity) context).overridePendingTransition(0, 0);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        targetStart = getIntent().getLongExtra(EXTRA_SESSION_START, 0L);
        openEditorTarget = getIntent().getBooleanExtra(EXTRA_OPEN_EDITOR, false);
        if (savedInstanceState != null) {
            filter = savedInstanceState.getInt("filter", FILTER_ALL);
            editingStart = savedInstanceState.getLong("editing_start", 0L);
            draftStart = savedInstanceState.getLong("draft_start", 0L);
            draftText = savedInstanceState.getString("draft_text");
            if (editingStart > 0) targetHandled = true;
        }
        if (pkg == null || pkg.isEmpty()) {
            finish();
            return;
        }
        buildShell();
        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("filter", filter);
        outState.putLong("editing_start", editingStart);
        outState.putLong("draft_start", draftStart);
        outState.putString("draft_text", draftText);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从截图页返回时刷新关联图；正在编辑时不重载，避免文字丢失。
        if (loadedOnce && editingStart <= 0) load();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        stopSkeleton();
        io.shutdownNow();
        super.onDestroy();
    }

    private void stopSkeleton() {
        if (skeletonAnim != null) {
            skeletonAnim.cancel();
            skeletonAnim = null;
        }
    }

    private void buildShell() {
        FrameLayout window = new FrameLayout(this);
        window.setBackgroundColor(theme.surface);
        setContentView(window);
        Ui.edgeToEdge(this, theme);

        LinearLayout root = Ui.column(this);
        window.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout bar = new FrameLayout(this);
        bar.setBackgroundColor(theme.surface);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> finish());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44), Gravity.START | Gravity.CENTER_VERTICAL);
        backLp.leftMargin = Ui.dp(this, 8);
        back.setContentDescription("返回");
        bar.addView(back, backLp);

        LinearLayout titles = Ui.column(this);
        titles.setGravity(Gravity.CENTER_VERTICAL);
        titles.addView(Ui.text(this, "游戏日记", 20f, theme.onSurface, Typeface.BOLD));
        subtitle = Ui.text(this, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(subtitle);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        titleLp.leftMargin = Ui.dp(this, 60);
        titleLp.rightMargin = Ui.dp(this, 20);
        bar.addView(titles, titleLp);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                Ui.dp(this, 20), Ui.dp(this, 28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        showSkeleton();

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(0, top, 0, 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                    Ui.dp(this, 20), bottom + Ui.dp(this, 28));
        });
    }

    private void showSkeleton() {
        stopSkeleton();
        content.removeAllViews();
        LinearLayout wrap = Ui.column(this);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_XS),
                new LinearLayout.LayoutParams(Ui.dp(this, 160), Ui.dp(this, 28)));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 220), Ui.dp(this, 14));
        subLp.topMargin = Ui.dp(this, 10);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, M3E.SHAPE_XS), subLp);
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 76));
        statsLp.topMargin = Ui.dp(this, 16);
        wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, Ui.RADIUS_SECTION), statsLp);
        for (int i = 0; i < 3; i++) {
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, i == 0 ? 116 : 92));
            cardLp.topMargin = Ui.dp(this, 12);
            wrap.addView(com.dsh.gamedock.ui.widget.Skeleton.block(this, theme, Ui.RADIUS_SECTION), cardLp);
        }
        content.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        skeletonAnim = com.dsh.gamedock.ui.widget.Skeleton.pulse(wrap);
    }

    private void load() {
        final String targetPkg = pkg;
        io.execute(() -> {
            Data loaded = loadData(targetPkg);
            runOnUiThread(() -> {
                if (destroyed || isFinishing() || !targetPkg.equals(pkg)) return;
                data = loaded;
                loadedOnce = true;
                render();
            });
        });
    }

    private Data loadData(String targetPkg) {
        Db db = Db.get(this);
        long now = System.currentTimeMillis();
        db.closeStale(now, 120_000L);
        Data out = new Data();
        out.game = db.findGame(targetPkg);
        if (out.game == null) return out;
        out.sessions = db.sessionsForPkg(targetPkg);
        out.totalMs = db.totalPlayed(targetPkg, now) + Math.max(0L, out.game.externalMs);
        for (DiaryEntry entry : db.diaryEntries(targetPkg)) {
            out.diaryByStart.put(entry.sessionStart, entry);
        }
        assignScreenshots(out, now);
        buildMilestones(out, now);
        return out;
    }

    /** 截图按游玩区间归属：区间内优先，区间外 2 分钟宽限内归到最近的一段。 */
    private void assignScreenshots(Data out, long now) {
        try {
            if (!Screenshots.hasPermission(this) || out.sessions.isEmpty()) return;
            Screenshots.Group group = null;
            for (Screenshots.Group candidate : Screenshots.load(this, false)) {
                if (pkg.equals(candidate.pkg)) {
                    group = candidate;
                    break;
                }
            }
            if (group == null) return;
            for (Screenshots.Shot shot : group.shots) {
                SessionRow best = null;
                long bestDistance = Long.MAX_VALUE;
                // 会话按开始时间升序且基本不重叠，只需看截图时刻前后的相邻会话。
                int lo = 0;
                int hi = out.sessions.size() - 1;
                int next = out.sessions.size();
                while (lo <= hi) {
                    int mid = (lo + hi) >>> 1;
                    if (out.sessions.get(mid).start <= shot.date) {
                        lo = mid + 1;
                    } else {
                        next = mid;
                        hi = mid - 1;
                    }
                }
                for (int i = Math.max(0, next - 2);
                     i < Math.min(out.sessions.size(), next + 1); i++) {
                    SessionRow session = out.sessions.get(i);
                    long end = session.effectiveEnd(now);
                    if (shot.date < session.start - SHOT_GRACE_MS
                            || shot.date > end + SHOT_GRACE_MS) {
                        continue;
                    }
                    long distance = shot.date < session.start
                            ? session.start - shot.date
                            : (shot.date > end ? shot.date - end : 0L);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = session;
                    }
                }
                if (best != null) {
                    List<Screenshots.Shot> shots = out.shotsByStart.get(best.start);
                    if (shots == null) {
                        shots = new ArrayList<>();
                        out.shotsByStart.put(best.start, shots);
                    }
                    shots.add(shot);
                    out.associatedShots++;
                }
            }
            for (List<Screenshots.Shot> shots : out.shotsByStart.values()) {
                Collections.sort(shots, (a, b) -> Long.compare(a.date, b.date));
            }
        } catch (Throwable ignored) {
            // 相册不可读时按无截图处理，日记本身不受影响。
            out.shotsByStart.clear();
            out.associatedShots = 0;
        }
    }

    private void buildMilestones(Data out, long now) {
        if (out.sessions.isEmpty()) return;
        SessionRow first = out.sessions.get(0);
        out.milestones.add(new Milestone(first.start, "第一次游玩", "这段故事从这里开始"));
        long cumulative = 0L;
        int next = 0;
        for (SessionRow session : out.sessions) {
            long end = session.effectiveEnd(now);
            long duration = Math.max(0L, end - session.start);
            while (next < MILESTONE_HOURS.length) {
                long threshold = MILESTONE_HOURS[next] * 3600_000L;
                if (cumulative + duration < threshold) break;
                long at = session.start + Math.max(0L, threshold - cumulative);
                out.milestones.add(new Milestone(at,
                        "累计游玩达到 " + MILESTONE_HOURS[next] + " 小时", "新的里程碑"));
                next++;
            }
            cumulative += duration;
        }
    }

    private void render() {
        stopSkeleton();
        content.removeAllViews();
        sessionCardRows.clear();
        editorInput = null;
        diaryCountView = null;
        if (data == null || data.game == null) {
            subtitle.setText("");
            content.addView(Ui.text(this, "找不到这个游戏", 16f,
                    theme.onSurfaceVariant, Typeface.NORMAL));
            return;
        }

        Game game = data.game;
        subtitle.setText(game.title);
        // 游戏名已在顶栏副标题里，正文不再重复一个大标题。
        TextView desc = Ui.text(this, "把每一次游玩，留成以后能回看的故事。",
                13f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = Ui.dp(this, 2);
        content.addView(desc, descLp);

        LinearLayout stats = Ui.row(this);
        stats.setBackground(Ui.card(this, theme));
        stats.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        stats.addView(statCol(data.totalMs > 0 ? TimeText.steam(data.totalMs) : "—", "累计游玩"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout diaryCol = statCol(data.diaryByStart.size() + " 篇", "日记");
        diaryCountView = (TextView) diaryCol.getChildAt(0);
        stats.addView(diaryCol,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statCol(data.associatedShots + " 张", "关联截图"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(this, 16);
        content.addView(stats, statsLp);

        SegmentedControl segmented = new SegmentedControl(this, theme,
                new String[]{"全部", "只看日记", "里程碑"}, filter, index -> {
            if (editingStart > 0 && index != filter) {
                Toast.makeText(this, "先保存或取消正在写的日记", Toast.LENGTH_SHORT).show();
                render();
                return;
            }
            filter = index;
            visibleItemLimit = PAGE_SIZE;
            renderTimeline();
        });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        segLp.topMargin = Ui.dp(this, 14);
        content.addView(segmented, segLp);

        timeline = Ui.column(this);
        LinearLayout.LayoutParams timelineLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timelineLp.topMargin = Ui.dp(this, 14);
        content.addView(timeline, timelineLp);

        if (openEditorTarget && !targetHandled && targetStart > 0
                && findSession(targetStart) != null) {
            editingStart = targetStart;
            targetHandled = true;
        }
        renderTimeline();
        if (editingStart > 0) {
            content.post(() -> {
                scrollToSession(editingStart);
                focusEditor();
            });
        }
    }

    private LinearLayout statCol(String value, String label) {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER);
        TextView valueView = Ui.text(this, value, 17f, theme.onSurface, Typeface.BOLD);
        valueView.setGravity(Gravity.CENTER);
        valueView.setSingleLine(true);
        valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(valueView);
        TextView labelView = Ui.text(this, label, 11f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        labelView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 3);
        col.addView(labelView, lp);
        return col;
    }

    private void renderTimeline() {
        if (timeline == null || data == null || data.game == null) return;
        int scrollY = scroll == null ? 0 : scroll.getScrollY();
        timeline.removeAllViews();
        sessionCardRows.clear();
        editorInput = null;
        loadMoreView = null;
        renderedCount = 0;

        renderedItems = buildItems();
        if (renderedItems.isEmpty()) {
            timeline.addView(emptyCard());
        } else {
            // 正在编辑的那条必须在已渲染范围内（通知点开的旧会话可能排得很后面）。
            if (editingStart > 0) {
                for (int i = 0; i < renderedItems.size(); i++) {
                    Item item = renderedItems.get(i);
                    if (item.session != null && item.session.start == editingStart
                            && i >= visibleItemLimit) {
                        visibleItemLimit = i + 1;
                        break;
                    }
                }
            }
            int shown = Math.min(visibleItemLimit, renderedItems.size());
            for (int i = 0; i < shown; i++) {
                Item item = renderedItems.get(i);
                timeline.addView(item.milestone != null
                        ? milestoneRow(item.milestone)
                        : sessionRow(item.session));
            }
            renderedCount = shown;
            if (renderedCount < renderedItems.size()) {
                addLoadMoreButton();
            }
            if (filter == FILTER_ALL && data.sessions.size() > DISPLAY_SESSION_LIMIT) {
                TextView note = Ui.text(this,
                        "显示最近 " + DISPLAY_SESSION_LIMIT + " 条游玩记录；写过日记的更早记录也会保留。",
                        11f, theme.onSurfaceVariant, Typeface.NORMAL);
                note.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(this, 4);
                lp.bottomMargin = Ui.dp(this, 8);
                timeline.addView(note, lp);
            }
        }
        if (scroll != null && scrollY > 0) {
            scroll.post(() -> scroll.scrollTo(0, scrollY));
        }
    }

    /** 增量追加下一页卡片：不清空已渲染视图，避免滚动位置跳动与缩略图重载。 */
    private void appendNextPage() {
        if (timeline == null || renderedItems == null || renderedCount >= renderedItems.size()) return;
        visibleItemLimit += PAGE_SIZE;
        int insertAt = loadMoreView != null ? timeline.indexOfChild(loadMoreView) : timeline.getChildCount();
        if (insertAt < 0) insertAt = timeline.getChildCount();
        int nextEnd = Math.min(visibleItemLimit, renderedItems.size());
        for (int i = renderedCount; i < nextEnd; i++) {
            Item item = renderedItems.get(i);
            View row = item.milestone != null
                    ? milestoneRow(item.milestone)
                    : sessionRow(item.session);
            timeline.addView(row, insertAt++);
        }
        renderedCount = nextEnd;
        if (renderedCount >= renderedItems.size()) {
            if (loadMoreView != null) {
                timeline.removeView(loadMoreView);
                loadMoreView = null;
            }
        } else if (loadMoreView instanceof TextView) {
            ((TextView) loadMoreView).setText(
                    "加载更多（还有 " + (renderedItems.size() - renderedCount) + " 条）");
        }
    }

    private void addLoadMoreButton() {
        TextView more = pillButton(
                "加载更多（还有 " + (renderedItems.size() - renderedCount) + " 条）", true,
                v -> appendNextPage());
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        moreLp.topMargin = Ui.dp(this, 4);
        moreLp.bottomMargin = Ui.dp(this, 12);
        loadMoreView = more;
        timeline.addView(more, moreLp);
    }

    private List<Item> buildItems() {
        ArrayList<Item> items = new ArrayList<>();
        Set<Long> displayStarts = new HashSet<>();
        int from = Math.max(0, data.sessions.size() - DISPLAY_SESSION_LIMIT);
        for (int i = from; i < data.sessions.size(); i++) {
            displayStarts.add(data.sessions.get(i).start);
        }
        displayStarts.addAll(data.diaryByStart.keySet());
        if (targetStart > 0) displayStarts.add(targetStart);

        for (SessionRow session : data.sessions) {
            boolean hasDiary = data.diaryByStart.containsKey(session.start);
            if (filter == FILTER_MILESTONE) continue;
            if (filter == FILTER_DIARY && !hasDiary) continue;
            if (filter == FILTER_ALL && !displayStarts.contains(session.start)) continue;
            items.add(Item.session(session));
        }
        if (filter != FILTER_DIARY) {
            for (Milestone milestone : data.milestones) items.add(Item.milestone(milestone));
        }
        Collections.sort(items, (a, b) -> {
            int byTime = Long.compare(b.sortTime(), a.sortTime());
            if (byTime != 0) return byTime;
            // 同一时刻里程碑排在会话前面，先看到“到达了什么”，再看那一局。
            return Boolean.compare(b.milestone != null, a.milestone != null);
        });
        return items;
    }

    private View emptyCard() {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18),
                Ui.dp(this, 18), Ui.dp(this, 18));
        String title;
        String body;
        if (filter == FILTER_DIARY) {
            title = "还没有写过日记";
            body = "下次玩完，或者在全部记录里点“写一句”，这里就会慢慢长出故事。";
        } else if (filter == FILTER_MILESTONE) {
            title = "还没有里程碑";
            body = "开始游玩后，第一次游玩和累计时长节点会自动出现在这里。";
        } else {
            title = "还没有游玩记录";
            body = "玩过一次之后，这里会出现可以写日记的时间线。";
        }
        card.addView(Ui.text(this, title, 15f, theme.onSurface, Typeface.BOLD));
        TextView text = Ui.text(this, body, 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        text.setLineSpacing(Ui.dp(this, 3), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        card.addView(text, lp);
        return card;
    }

    private View milestoneRow(Milestone milestone) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.rounded(this, theme.primaryContainer, M3E.SHAPE_XL));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout meta = Ui.row(this);
        meta.addView(Ui.icon(this, Icons.of("verified"), 17, theme.onPrimaryContainer));
        TextView when = Ui.text(this, dateLabel(milestone.at), 12f,
                theme.onPrimaryContainer, Typeface.NORMAL);
        LinearLayout.LayoutParams whenLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        whenLp.leftMargin = Ui.dp(this, 8);
        meta.addView(when, whenLp);
        meta.addView(Ui.text(this, "里程碑", 11f,
                theme.onPrimaryContainer, Typeface.BOLD));
        card.addView(meta);
        TextView title = Ui.text(this, milestone.title, 15f,
                theme.onPrimaryContainer, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(this, 8);
        card.addView(title, titleLp);
        TextView sub = Ui.text(this, milestone.subtitle, 12f,
                Theme.alpha(theme.onPrimaryContainer, 0.82f), Typeface.NORMAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dp(this, 3);
        card.addView(sub, subLp);
        return timelineRow(card, theme.primary);
    }

    private View sessionRow(SessionRow session) {
        DiaryEntry entry = data.diaryByStart.get(session.start);
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));

        long now = System.currentTimeMillis();
        long duration = Math.max(0L, session.effectiveEnd(now) - session.start);
        LinearLayout meta = Ui.row(this);
        TextView when = Ui.text(this, dateLabel(session.start), 12f,
                theme.onSurfaceVariant, Typeface.NORMAL);
        meta.addView(when, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String durationText = (session.open() ? "进行中 · " : "")
                + TimeText.compact(duration);
        meta.addView(Ui.text(this, durationText, 12f, theme.primary, Typeface.BOLD));
        card.addView(meta);

        if (entry != null) {
            TextView body = Ui.text(this, entry.body, 15f, theme.onSurface, Typeface.NORMAL);
            body.setLineSpacing(Ui.dp(this, 4), 1f);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyLp.topMargin = Ui.dp(this, 9);
            card.addView(body, bodyLp);
        } else if (editingStart != session.start) {
            TextView empty = Ui.text(this, "还没有留下文字", 12.5f,
                    Theme.alpha(theme.onSurfaceVariant, 0.75f), Typeface.NORMAL);
            LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            emptyLp.topMargin = Ui.dp(this, 9);
            card.addView(empty, emptyLp);
        }

        List<Screenshots.Shot> shots = data.shotsByStart.get(session.start);
        if (shots != null && !shots.isEmpty()) {
            card.addView(shotsRow(shots));
        }

        if (editingStart == session.start) {
            card.addView(editor(session, entry));
        } else {
            LinearLayout actions = Ui.row(this);
            actions.setGravity(Gravity.END);
            if (entry == null) {
                // 空记录只留安静的文字按钮，避免一屏全是实心按钮。
                TextView write = pillButton("写一句", false, v -> openEditor(session.start));
                write.setBackground(null);
                Ui.setRipple(write, theme, M3E.SHAPE_FULL);
                actions.addView(write);
            } else {
                actions.addView(pillButton("删除", false, v -> confirmDelete(session)));
                View gap = new View(this);
                actions.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
                actions.addView(pillButton("编辑", true, v -> openEditor(session.start)));
            }
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionsLp.topMargin = Ui.dp(this, 12);
            card.addView(actions, actionsLp);
        }

        View row = timelineRow(card, entry != null ? theme.primary : theme.outline);
        sessionCardRows.put(session.start, row);
        return row;
    }

    private View timelineRow(View card, int dotColor) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);

        FrameLayout rail = new FrameLayout(this);
        View line = new View(this);
        line.setBackgroundColor(Theme.alpha(theme.outlineVariant, 0.9f));
        FrameLayout.LayoutParams lineLp = new FrameLayout.LayoutParams(
                Math.max(1, Ui.dp(this, 2)), ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL);
        rail.addView(line, lineLp);
        View dot = new View(this);
        dot.setBackground(Ui.rounded(this, dotColor, M3E.SHAPE_FULL));
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 11), Ui.dp(this, 11), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        dotLp.topMargin = Ui.dp(this, 18);
        rail.addView(dot, dotLp);
        row.addView(rail, new LinearLayout.LayoutParams(
                Ui.dp(this, 24), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cardLp.bottomMargin = Ui.dp(this, 12);
        row.addView(card, cardLp);
        return row;
    }

    private View shotsRow(List<Screenshots.Shot> shots) {
        LinearLayout row = Ui.row(this);
        int shown = Math.min(3, shots.size());
        for (int i = 0; i < shown; i++) {
            final Screenshots.Shot shot = shots.get(i);
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, M3E.SHAPE_M));
            cell.setClipToOutline(true);
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ShotThumbs.load(image, shot, Ui.dp(this, 160));
            if (i == shown - 1 && shots.size() > shown) {
                TextView more = Ui.text(this, "+" + (shots.size() - shown), 15f,
                        android.graphics.Color.WHITE, Typeface.BOLD);
                more.setGravity(Gravity.CENTER);
                more.setBackgroundColor(Theme.alpha(android.graphics.Color.BLACK, 0.42f));
                cell.addView(more, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setContentDescription("查看这次游玩的截图");
            cell.setOnClickListener(v -> {
                Intent intent = new Intent(this, GameScreenshotsActivity.class)
                        .putExtra(GameScreenshotsActivity.EXTRA_PKG, pkg);
                startActivity(intent);
                overridePendingTransition(0, 0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 76), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            row.addView(cell, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = Ui.dp(this, 12);
        row.setLayoutParams(rowLp);
        return row;
    }

    private View editor(SessionRow session, DiaryEntry entry) {
        LinearLayout box = Ui.column(this);
        box.setBackground(Ui.rounded(this, theme.surfaceContainerLow, M3E.SHAPE_L));
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 12),
                Ui.dp(this, 12), Ui.dp(this, 12));

        box.addView(Ui.text(this, entry == null ? "给这一局留一句话" : "编辑日记",
                13f, theme.onSurface, Typeface.BOLD));

        EditText input = new EditText(this);
        editorInput = input;
        input.setBackground(Ui.rounded(this, theme.surfaceContainerHigh, M3E.SHAPE_M));
        input.setHint("比如：今晚终于通关了……");
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(14f);
        String initial = draftStart == session.start && draftText != null
                ? draftText : (entry == null ? "" : entry.body);
        input.setText(initial);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                draftStart = session.start;
                draftText = s.toString();
            }
        });
        input.setSelection(input.getText().length());
        input.setSingleLine(false);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 11),
                Ui.dp(this, 14), Ui.dp(this, 11));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = Ui.dp(this, 10);
        box.addView(input, inputLp);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END);
        if (entry != null) {
            actions.addView(pillButton("删除", false, v -> confirmDelete(session)));
            View gap = new View(this);
            actions.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        }
        actions.addView(pillButton("取消", false, v -> closeEditor()));
        View gap = new View(this);
        actions.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
        actions.addView(pillButton("保存", true, v -> saveEditor(session, input)));
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = Ui.dp(this, 10);
        box.addView(actions, actionsLp);

        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        boxLp.topMargin = Ui.dp(this, 12);
        box.setLayoutParams(boxLp);
        box.setAlpha(0f);
        box.setTranslationY(Ui.dpF(this, 6));
        box.post(() -> box.animate().alpha(1f).translationY(0f)
                .setDuration(Motion.duration(180))
                .setInterpolator(Motion.STANDARD).start());
        return box;
    }

    private TextView pillButton(String text, boolean filled, View.OnClickListener listener) {
        TextView button = Ui.text(this, text, 13f,
                filled ? theme.onPrimary : theme.primary, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(Ui.dp(this, 40));
        button.setPadding(Ui.dp(this, 16), Ui.dp(this, 8),
                Ui.dp(this, 16), Ui.dp(this, 8));
        button.setBackground(Ui.rounded(this,
                filled ? theme.primary : theme.surfaceContainerLow,
                M3E.SHAPE_FULL));
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription(text);
        Ui.setRipple(button, theme, M3E.SHAPE_FULL);
        Ui.pressScale(button);
        button.setOnClickListener(listener);
        return button;
    }

    private void openEditor(long start) {
        if (draftStart != start) {
            draftStart = 0L;
            draftText = null;
        }
        editingStart = start;
        renderTimeline();
        content.post(() -> {
            scrollToSession(start);
            focusEditor();
        });
    }

    private void closeEditor() {
        editingStart = 0L;
        draftStart = 0L;
        draftText = null;
        hideKeyboard();
        renderTimeline();
    }

    private void saveEditor(SessionRow session, EditText input) {
        final String body = input.getText().toString().trim();
        if (body.isEmpty()) {
            Toast.makeText(this, "写一句再保存吧", Toast.LENGTH_SHORT).show();
            input.requestFocus();
            return;
        }
        final String targetPkg = pkg;
        final long sessionStart = session.start;
        final long now = System.currentTimeMillis();
        io.execute(() -> {
            boolean saved = Db.get(this).upsertDiaryEntry(targetPkg, sessionStart, body, now);
            if (saved) DiaryReminder.onDiarySaved(this, targetPkg, sessionStart);
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (!saved) {
                    Toast.makeText(this, "保存失败", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (data != null) {
                    DiaryEntry old = data.diaryByStart.get(sessionStart);
                    long created = old != null ? old.createdAt : now;
                    data.diaryByStart.put(sessionStart,
                            new DiaryEntry(targetPkg, sessionStart, body, created, now));
                    if (diaryCountView != null) {
                        diaryCountView.setText(data.diaryByStart.size() + " 篇");
                    }
                }
                editingStart = 0L;
                draftStart = 0L;
                draftText = null;
                hideKeyboard();
                Toast.makeText(this, "已记下", Toast.LENGTH_SHORT).show();
                renderTimeline();
            });
        });
    }

    private void confirmDelete(SessionRow session) {
        final String targetPkg = pkg;
        final long sessionStart = session.start;
        new M3Dialog(this, theme, "删除这篇日记？",
                "游玩记录和截图不会受影响，只是删掉写下的文字。",
                "取消", "删除", theme.error, () -> io.execute(() -> {
            Db.get(this).deleteDiaryEntry(targetPkg, sessionStart);
            runOnUiThread(() -> {
                if (destroyed || isFinishing()) return;
                if (data != null) {
                    data.diaryByStart.remove(sessionStart);
                    if (diaryCountView != null) {
                        diaryCountView.setText(data.diaryByStart.size() + " 篇");
                    }
                }
                editingStart = 0L;
                draftStart = 0L;
                draftText = null;
                hideKeyboard();
                Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                renderTimeline();
            });
        })).show();
    }

    private void focusEditor() {
        if (editorInput == null) return;
        editorInput.requestFocus();
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.showSoftInput(editorInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) return;
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
    }

    private void scrollToSession(long start) {
        View row = sessionCardRows.get(start);
        if (row == null || scroll == null) return;
        int[] rowLocation = new int[2];
        int[] scrollLocation = new int[2];
        row.getLocationOnScreen(rowLocation);
        scroll.getLocationOnScreen(scrollLocation);
        int targetY = scroll.getScrollY() + rowLocation[1] - scrollLocation[1]
                - Ui.dp(this, 12);
        scroll.smoothScrollTo(0, Math.max(0, targetY));
    }

    private SessionRow findSession(long start) {
        if (data == null) return null;
        for (SessionRow session : data.sessions) {
            if (session.start == start) return session;
        }
        return null;
    }

    private String dateLabel(long ts) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        int year = Instant.ofEpochMilli(ts).atZone(zone).getYear();
        int thisYear = Instant.ofEpochMilli(now).atZone(zone).getYear();
        String time = TimeText.dateTime(ts).replaceAll("^.*?\\s", "");
        if (year != thisYear) return TimeText.fullDate(ts) + " " + time;
        return TimeText.todayOrDate(ts, now) + " " + time;
    }

    private static final class Data {
        Game game;
        List<SessionRow> sessions = new ArrayList<>();
        final Map<Long, DiaryEntry> diaryByStart = new HashMap<>();
        final Map<Long, List<Screenshots.Shot>> shotsByStart = new HashMap<>();
        final List<Milestone> milestones = new ArrayList<>();
        long totalMs;
        int associatedShots;
    }

    private static final class Milestone {
        final long at;
        final String title;
        final String subtitle;

        Milestone(long at, String title, String subtitle) {
            this.at = at;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private static final class Item {
        final SessionRow session;
        final Milestone milestone;

        private Item(SessionRow session, Milestone milestone) {
            this.session = session;
            this.milestone = milestone;
        }

        static Item session(SessionRow session) {
            return new Item(session, null);
        }

        static Item milestone(Milestone milestone) {
            return new Item(null, milestone);
        }

        long sortTime() {
            return milestone != null ? milestone.at : session.start;
        }
    }
}
