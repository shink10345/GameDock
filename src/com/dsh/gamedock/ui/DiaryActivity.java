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
    private String lastRenderedMonth = "";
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
        Ui.applyWindowBackdrop(window, theme);
        setContentView(window);
        Ui.edgeToEdge(this, theme);

        LinearLayout root = Ui.column(this);
        window.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout bar = new FrameLayout(this);
        Ui.applyHeaderSurface(bar, theme);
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

        // 统一概览卡：游戏图标 + 名称/标语 + 「记一笔」快捷按钮 + 3 列带分隔线核心指标
        LinearLayout overview = Ui.column(this);
        overview.setBackground(Ui.card(this, theme));
        overview.setPadding(Ui.dp(this, 16), Ui.dp(this, 15),
                Ui.dp(this, 16), Ui.dp(this, 14));

        LinearLayout heroRow = Ui.row(this);
        heroRow.setGravity(Gravity.CENTER_VERTICAL);
        int iconSize = Ui.dp(this, 42);
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(Ui.rounded(this, theme.surfaceContainerLowest, M3E.SHAPE_S));
        iconBox.setClipToOutline(true);
        android.graphics.Bitmap bmp = com.dsh.gamedock.util.AppIcons.load(this, game.pkg, iconSize);
        if (bmp != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iconBox.addView(iv, new FrameLayout.LayoutParams(iconSize, iconSize));
        } else {
            TextView ch = Ui.text(this, game.title.isEmpty() ? "?" : game.title.substring(0, 1),
                    18f, theme.primary, Typeface.BOLD);
            ch.setGravity(Gravity.CENTER);
            iconBox.addView(ch, new FrameLayout.LayoutParams(iconSize, iconSize));
        }
        heroRow.addView(iconBox, new LinearLayout.LayoutParams(iconSize, iconSize));

        LinearLayout heroTexts = Ui.column(this);
        TextView gameName = Ui.text(this, game.title, 15.5f, theme.onSurface, Typeface.BOLD);
        gameName.setSingleLine(true);
        heroTexts.addView(gameName);
        TextView desc = Ui.text(this, "把每一次游玩，留成以后能回看的故事",
                11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        desc.setSingleLine(true);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = Ui.dp(this, 2);
        heroTexts.addView(desc, descLp);
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htlp.leftMargin = Ui.dp(this, 12);
        htlp.rightMargin = Ui.dp(this, 8);
        heroRow.addView(heroTexts, htlp);

        if (!data.sessions.isEmpty()) {
            LinearLayout quickWrite = Ui.row(this);
            quickWrite.setGravity(Gravity.CENTER_VERTICAL);
            quickWrite.setBackground(Ui.rounded(this, theme.primaryContainer, M3E.SHAPE_FULL));
            quickWrite.setPadding(Ui.dp(this, 12), Ui.dp(this, 7),
                    Ui.dp(this, 13), Ui.dp(this, 7));
            quickWrite.setClickable(true);
            quickWrite.setFocusable(true);
            Ui.setRipple(quickWrite, theme.onPrimaryContainer, M3E.SHAPE_FULL);
            Ui.pressScale(quickWrite);
            quickWrite.addView(Ui.icon(this, Icons.of("edit"), 14, theme.onPrimaryContainer));
            TextView qwLabel = Ui.text(this, "记一笔", 12f, theme.onPrimaryContainer, Typeface.BOLD);
            LinearLayout.LayoutParams qwLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qwLp.leftMargin = Ui.dp(this, 4);
            quickWrite.addView(qwLabel, qwLp);
            quickWrite.setOnClickListener(v -> {
                SessionRow latest = data.sessions.get(data.sessions.size() - 1);
                if (filter == FILTER_MILESTONE || (filter == FILTER_DIARY
                        && !data.diaryByStart.containsKey(latest.start))) {
                    filter = FILTER_ALL;
                    editingStart = latest.start;
                    render();
                    return;
                }
                openEditor(latest.start);
            });
            heroRow.addView(quickWrite);
        }
        overview.addView(heroRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View ovDiv = Ui.divider(this, theme);
        LinearLayout.LayoutParams ovDivLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f)));
        ovDivLp.topMargin = Ui.dp(this, 13);
        ovDivLp.bottomMargin = Ui.dp(this, 12);
        overview.addView(ovDiv, ovDivLp);

        LinearLayout stats = Ui.row(this);
        stats.setGravity(Gravity.CENTER_VERTICAL);
        stats.addView(statCol(data.totalMs > 0 ? TimeText.steam(data.totalMs) : "—", "累计游玩"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statDivider());
        LinearLayout diaryCol = statCol(data.diaryByStart.size() + " 篇", "已写日记");
        diaryCountView = (TextView) diaryCol.getChildAt(0);
        stats.addView(diaryCol,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stats.addView(statDivider());
        stats.addView(statCol(data.associatedShots + " 张", "关联截图"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        overview.addView(stats, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statsLp.topMargin = Ui.dp(this, 4);
        content.addView(overview, statsLp);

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

        long scrollTarget = 0L;
        if (!targetHandled && targetStart > 0 && findSession(targetStart) != null) {
            targetHandled = true;
            scrollTarget = targetStart;
            if (openEditorTarget) editingStart = targetStart;
        }
        renderTimeline();
        if (editingStart > 0) {
            content.post(() -> {
                scrollToSession(editingStart);
                focusEditor();
            });
        } else if (scrollTarget > 0) {
            final long jump = scrollTarget;
            content.post(() -> scrollToSession(jump));
        }
    }

    private View statDivider() {
        View v = new View(this);
        v.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.36f : 0.55f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Math.max(1, Ui.dp(this, 0.5f)), Ui.dp(this, 24));
        lp.leftMargin = Ui.dp(this, 4);
        lp.rightMargin = Ui.dp(this, 4);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout statCol(String value, String label) {
        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER);
        TextView valueView = Ui.text(this, value, 16.5f, theme.onSurface, Typeface.BOLD);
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
        lastRenderedMonth = "";

        renderedItems = buildItems();
        if (renderedItems.isEmpty()) {
            timeline.addView(emptyCard());
        } else {
            // 正在编辑或直达定位的那条必须在已渲染范围内。
            long focusStart = editingStart > 0 ? editingStart : targetStart;
            if (focusStart > 0) {
                for (int i = 0; i < renderedItems.size(); i++) {
                    Item item = renderedItems.get(i);
                    if (item.session != null && item.session.start == focusStart
                            && i >= visibleItemLimit) {
                        visibleItemLimit = i + 1;
                        break;
                    }
                }
            }
            int shown = Math.min(visibleItemLimit, renderedItems.size());
            appendItemsRange(0, shown, -1);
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
        appendItemsRange(renderedCount, nextEnd, insertAt);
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

    private void appendItemsRange(int startIndex, int endIndex, int insertAt) {
        int cursor = insertAt;
        for (int i = startIndex; i < endIndex; i++) {
            Item item = renderedItems.get(i);
            String month = monthKey(item.sortTime());
            boolean firstInMonth = !month.equals(lastRenderedMonth);
            if (firstInMonth) {
                View header = monthHeader(month, i == 0);
                if (cursor < 0) timeline.addView(header);
                else timeline.addView(header, cursor++);
                lastRenderedMonth = month;
            }
            boolean lastInMonth = (i + 1 >= renderedItems.size())
                    || !month.equals(monthKey(renderedItems.get(i + 1).sortTime()));
            View row = item.milestone != null
                    ? milestoneRow(item.milestone, firstInMonth, lastInMonth)
                    : sessionRow(item.session, firstInMonth, lastInMonth);
            if (cursor < 0) timeline.addView(row);
            else timeline.addView(row, cursor++);
        }
    }

    private String monthKey(long ts) {
        java.time.ZonedDateTime z = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
        return z.getYear() + " 年 " + z.getMonthValue() + " 月";
    }

    private View monthHeader(String month, boolean first) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = Ui.text(this, month, 12.5f, theme.primary, Typeface.BOLD);
        row.addView(label);
        View line = new View(this);
        line.setBackgroundColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.35f : 0.55f));
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                0, Math.max(1, Ui.dp(this, 0.5f)), 1f);
        lineLp.leftMargin = Ui.dp(this, 10);
        row.addView(line, lineLp);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, first ? 2 : 12);
        rlp.bottomMargin = Ui.dp(this, 10);
        row.setLayoutParams(rlp);
        return row;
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
        card.setPadding(Ui.dp(this, 20), Ui.dp(this, 22),
                Ui.dp(this, 20), Ui.dp(this, 22));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(Ui.icon(this, Icons.of("diary"), 30, Theme.alpha(theme.primary, 0.72f)));
        String title;
        String body;
        if (filter == FILTER_DIARY) {
            title = "还没有写过日记";
            body = "点上方「记一笔」，或在全部记录里点「写一句」，这里就会慢慢长出故事。";
        } else if (filter == FILTER_MILESTONE) {
            title = "还没有里程碑";
            body = "开始游玩后，第一次游玩和累计时长节点会自动出现在这里。";
        } else {
            title = "还没有游玩记录";
            body = "玩过一次之后，这里会出现可以写日记的时间线。";
        }
        TextView titleTv = Ui.text(this, title, 15.5f, theme.onSurface, Typeface.BOLD);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 10);
        card.addView(titleTv, tlp);
        TextView text = Ui.text(this, body, 12.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(Ui.dp(this, 3), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        card.addView(text, lp);
        return card;
    }

    private View milestoneRow(Milestone milestone, boolean firstInMonth, boolean lastInMonth) {
        LinearLayout card = Ui.column(this);
        card.setBackground(theme.liquidGlass
                ? com.dsh.gamedock.ui.theme.LiquidGlass.tintedCardDrawable(
                        this, theme, M3E.SHAPE_XL, theme.primary, 0.28f)
                : Ui.rounded(this, theme.primaryContainer, M3E.SHAPE_XL));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        int fg = theme.liquidGlass ? theme.onSurface : theme.onPrimaryContainer;
        int fgSub = theme.liquidGlass ? theme.onSurfaceVariant
                : Theme.alpha(theme.onPrimaryContainer, 0.82f);

        LinearLayout meta = Ui.row(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tag = Ui.row(this);
        tag.setGravity(Gravity.CENTER_VERTICAL);
        tag.setBackground(Ui.rounded(this,
                theme.liquidGlass ? Theme.alpha(theme.primary, 0.18f)
                        : Theme.alpha(theme.onPrimaryContainer, 0.12f),
                M3E.SHAPE_FULL));
        tag.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 9), Ui.dp(this, 3));
        tag.addView(Ui.icon(this, Icons.of("star"), 13, theme.liquidGlass ? theme.primary : fg));
        TextView tagText = Ui.text(this, "里程碑", 11f, theme.liquidGlass ? theme.primary : fg, Typeface.BOLD);
        LinearLayout.LayoutParams ttlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ttlp.leftMargin = Ui.dp(this, 4);
        tag.addView(tagText, ttlp);
        meta.addView(tag);

        View sp = new View(this);
        meta.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        meta.addView(Ui.text(this, dateLabel(milestone.at), 11.5f, fgSub, Typeface.NORMAL));
        card.addView(meta);

        TextView title = Ui.text(this, milestone.title, 15.5f, fg, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(this, 9);
        card.addView(title, titleLp);

        TextView sub = Ui.text(this, milestone.subtitle, 12f, fgSub, Typeface.NORMAL);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = Ui.dp(this, 3);
        card.addView(sub, subLp);

        return timelineRow(card, DOT_MILESTONE, firstInMonth, lastInMonth, false);
    }

    private View sessionRow(SessionRow session, boolean firstInMonth, boolean lastInMonth) {
        DiaryEntry entry = data.diaryByStart.get(session.start);
        List<Screenshots.Shot> shots = data.shotsByStart.get(session.start);
        boolean hasShots = shots != null && !shots.isEmpty();
        boolean editing = editingStart == session.start;
        long now = System.currentTimeMillis();
        long end = session.effectiveEnd(now);
        long duration = Math.max(0L, end - session.start);
        boolean open = session.open();

        // 轻量态：无日记、无截图、未在编辑的普通游玩记录压成紧凑单行卡，不再满屏刷“还没有留下文字”
        if (entry == null && !hasShots && !editing) {
            LinearLayout card = Ui.row(this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(Ui.card(this, theme));
            card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                    Ui.dp(this, 12), Ui.dp(this, 12));

            LinearLayout left = Ui.column(this);
            LinearLayout topLine = Ui.row(this);
            topLine.setGravity(Gravity.CENTER_VERTICAL);
            topLine.addView(Ui.text(this, shortDayLabel(session.start), 13f,
                    theme.onSurface, Typeface.BOLD));
            TextView durTag = Ui.text(this, " · " + TimeText.brief(duration),
                    12f, open ? theme.success : theme.primary, Typeface.BOLD);
            topLine.addView(durTag);
            left.addView(topLine);

            TextView spanTv = Ui.text(this, TimeText.span(session.start, end, open),
                    11.5f, open ? theme.success : theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 2);
            left.addView(spanTv, slp);
            card.addView(left, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout writePill = Ui.row(this);
            writePill.setGravity(Gravity.CENTER_VERTICAL);
            writePill.setBackground(Ui.rounded(this,
                    Theme.alpha(theme.primary, theme.dark ? 0.16f : 0.10f), M3E.SHAPE_FULL));
            writePill.setPadding(Ui.dp(this, 11), Ui.dp(this, 7),
                    Ui.dp(this, 12), Ui.dp(this, 7));
            writePill.setClickable(true);
            writePill.setFocusable(true);
            Ui.setRipple(writePill, theme.primary, M3E.SHAPE_FULL);
            Ui.pressScale(writePill);
            writePill.addView(Ui.icon(this, Icons.of("edit"), 13, theme.primary));
            TextView wt = Ui.text(this, "写一句", 12f, theme.primary, Typeface.BOLD);
            LinearLayout.LayoutParams wtlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wtlp.leftMargin = Ui.dp(this, 4);
            writePill.addView(wt, wtlp);
            writePill.setOnClickListener(v -> openEditor(session.start));
            card.addView(writePill);

            View row = timelineRow(card, DOT_SESSION, firstInMonth, lastInMonth, true);
            sessionCardRows.put(session.start, row);
            return row;
        }

        // 完整日记卡（已写日记 / 含关联截图 / 正在编辑）
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.card(this, theme));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));

        LinearLayout meta = Ui.row(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout dateCol = Ui.column(this);
        dateCol.addView(Ui.text(this, shortDayLabel(session.start), 13.5f,
                theme.onSurface, Typeface.BOLD));
        TextView spanView = Ui.text(this, TimeText.span(session.start, end, open),
                11.5f, open ? theme.success : theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svlp.topMargin = Ui.dp(this, 1);
        dateCol.addView(spanView, svlp);
        meta.addView(dateCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView durBadge = Ui.text(this, TimeText.brief(duration), 11.5f,
                open ? theme.onSuccessContainer : theme.onSecondaryContainer, Typeface.BOLD);
        durBadge.setBackground(Ui.rounded(this,
                open ? theme.successContainer : theme.secondaryContainer, M3E.SHAPE_FULL));
        durBadge.setPadding(Ui.dp(this, 10), Ui.dp(this, 4),
                Ui.dp(this, 10), Ui.dp(this, 4));
        meta.addView(durBadge);
        card.addView(meta);

        if (entry != null) {
            // 左侧主色引线 + 正文：让手写记忆在视觉上立刻与普通游玩记录拉开层次
            LinearLayout quote = Ui.row(this);
            quote.setBaselineAligned(false);
            quote.setGravity(Gravity.TOP);
            View accent = new View(this);
            accent.setBackground(Ui.rounded(this, Theme.alpha(theme.primary, 0.72f), M3E.SHAPE_FULL));
            LinearLayout.LayoutParams accLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 3), ViewGroup.LayoutParams.MATCH_PARENT);
            accLp.topMargin = Ui.dp(this, 2);
            accLp.bottomMargin = Ui.dp(this, 2);
            accLp.rightMargin = Ui.dp(this, 11);
            quote.addView(accent, accLp);

            TextView body = Ui.text(this, entry.body, 15f, theme.onSurface, Typeface.NORMAL);
            body.setLineSpacing(Ui.dp(this, 5), 1f);
            quote.addView(body, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.topMargin = Ui.dp(this, 11);
            card.addView(quote, qlp);
        }

        if (hasShots) {
            card.addView(shotsRow(shots));
        }

        if (editing) {
            card.addView(editor(session, entry));
        } else {
            LinearLayout actions = Ui.row(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            if (entry == null) {
                actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                TextView write = pillButton("写一句", false, v -> openEditor(session.start));
                actions.addView(write);
            } else {
                TextView editedHint = Ui.text(this,
                        entry.updatedAt > entry.createdAt ? "已编辑" : "日记",
                        11f, Theme.alpha(theme.onSurfaceVariant, 0.75f), Typeface.NORMAL);
                actions.addView(editedHint, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                actions.addView(quietAction("删除", theme.onSurfaceVariant, v -> confirmDelete(session)));
                View gap = new View(this);
                actions.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
                actions.addView(pillButton("编辑", false, v -> openEditor(session.start)));
            }
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionsLp.topMargin = Ui.dp(this, 12);
            card.addView(actions, actionsLp);
        }

        View row = timelineRow(card, entry != null ? DOT_DIARY : DOT_SESSION,
                firstInMonth, lastInMonth, false);
        sessionCardRows.put(session.start, row);
        return row;
    }

    private TextView quietAction(String text, int color, View.OnClickListener listener) {
        TextView tv = Ui.text(this, text, 12.5f, color, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(Ui.dp(this, 36));
        tv.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        tv.setClickable(true);
        tv.setFocusable(true);
        Ui.setRipple(tv, theme, M3E.SHAPE_FULL);
        Ui.pressScale(tv);
        tv.setOnClickListener(listener);
        return tv;
    }

    private static final int DOT_SESSION = 0;
    private static final int DOT_DIARY = 1;
    private static final int DOT_MILESTONE = 2;

    private View timelineRow(View card, int dotKind, boolean firstInMonth, boolean lastInMonth,
                             boolean compact) {
        LinearLayout row = Ui.row(this);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.TOP);

        TimelineRailView rail = new TimelineRailView(this, theme, dotKind,
                !firstInMonth, !lastInMonth, Ui.dp(this, compact ? 22 : 24));
        row.addView(rail, new LinearLayout.LayoutParams(
                Ui.dp(this, 22), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cardLp.leftMargin = Ui.dp(this, 4);
        cardLp.bottomMargin = Ui.dp(this, compact ? 9 : 12);
        row.addView(card, cardLp);
        return row;
    }

    /** 自绘时间线轨道：首项无上冒线、末项无下垂线，并用实心/空心/双环区分日记、普通记录与里程碑。 */
    private static final class TimelineRailView extends View {
        private final Theme theme;
        private final int dotKind;
        private final boolean drawTop;
        private final boolean drawBottom;
        private final float dotY;
        private final android.graphics.Paint linePaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint dotPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint ringPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        TimelineRailView(Context context, Theme theme, int dotKind,
                         boolean drawTop, boolean drawBottom, int dotY) {
            super(context);
            this.theme = theme;
            this.dotKind = dotKind;
            this.drawTop = drawTop;
            this.drawBottom = drawBottom;
            this.dotY = dotY;
            linePaint.setStrokeWidth(Math.max(1f, Ui.dpF(context, 1.5f)));
            linePaint.setColor(Theme.alpha(theme.outlineVariant, theme.dark ? 0.55f : 0.78f));
            ringPaint.setStyle(android.graphics.Paint.Style.STROKE);
            ringPaint.setStrokeWidth(Ui.dpF(context, 1.8f));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float cx = getWidth() / 2f;
            float h = getHeight();
            float r = Ui.dpF(getContext(), dotKind == DOT_MILESTONE ? 5.5f
                    : (dotKind == DOT_DIARY ? 4.5f : 3.8f));
            float gap = r + Ui.dpF(getContext(), 3.5f);

            if (drawTop && dotY - gap > 0f) {
                canvas.drawLine(cx, 0f, cx, dotY - gap, linePaint);
            }
            if (drawBottom && dotY + gap < h) {
                canvas.drawLine(cx, dotY + gap, cx, h, linePaint);
            }

            if (dotKind == DOT_MILESTONE) {
                dotPaint.setColor(Theme.alpha(theme.primary, 0.22f));
                canvas.drawCircle(cx, dotY, r + Ui.dpF(getContext(), 3.5f), dotPaint);
                dotPaint.setColor(theme.primary);
                canvas.drawCircle(cx, dotY, r, dotPaint);
            } else if (dotKind == DOT_DIARY) {
                dotPaint.setColor(Theme.alpha(theme.primary, 0.16f));
                canvas.drawCircle(cx, dotY, r + Ui.dpF(getContext(), 2.5f), dotPaint);
                dotPaint.setColor(theme.primary);
                canvas.drawCircle(cx, dotY, r, dotPaint);
            } else {
                ringPaint.setColor(Theme.alpha(theme.outline, theme.dark ? 0.75f : 0.65f));
                canvas.drawCircle(cx, dotY, r, ringPaint);
            }
        }
    }

    /** 截图数量自适应比例：1 张宽幅预览、2 张双列平衡、3+ 张三列紧凑并带 +N 角标。 */
    private View shotsRow(List<Screenshots.Shot> shots) {
        LinearLayout row = Ui.row(this);
        int shown = Math.min(3, shots.size());
        int heightDp = shown == 1 ? 148 : (shown == 2 ? 108 : 88);
        int gapDp = shown == 2 ? 8 : 6;
        int thumbPx = Ui.dp(this, shown == 1 ? 360 : 180);
        for (int i = 0; i < shown; i++) {
            final Screenshots.Shot shot = shots.get(i);
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(Ui.rounded(this, theme.surfaceContainerHighest, M3E.SHAPE_M));
            cell.setClipToOutline(true);
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ShotThumbs.load(image, shot, thumbPx);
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
            Ui.pressScale(cell);
            cell.setContentDescription("查看这次游玩的截图");
            cell.setOnClickListener(v -> {
                Intent intent = new Intent(this, GameScreenshotsActivity.class)
                        .putExtra(GameScreenshotsActivity.EXTRA_PKG, pkg);
                startActivity(intent);
                overridePendingTransition(0, 0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, heightDp), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, gapDp);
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
        box.setBackground(Ui.rounded(this,
                Theme.alpha(theme.surfaceContainerLow, theme.liquidGlass ? 0.72f : 1f),
                M3E.SHAPE_L));
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 12),
                Ui.dp(this, 12), Ui.dp(this, 12));

        String initial = draftStart == session.start && draftText != null
                ? draftText : (entry == null ? "" : entry.body);

        LinearLayout edHead = Ui.row(this);
        edHead.setGravity(Gravity.CENTER_VERTICAL);
        edHead.addView(Ui.text(this, entry == null ? "给这一局留一句话" : "编辑日记",
                13f, theme.onSurface, Typeface.BOLD),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView counter = Ui.text(this, initial.length() + " / 2000",
                11f, theme.onSurfaceVariant, Typeface.NORMAL);
        edHead.addView(counter);
        box.addView(edHead);

        EditText input = new EditText(this);
        editorInput = input;
        input.setBackground(Ui.roundedStroke(this,
                Theme.alpha(theme.surfaceContainerHigh, theme.liquidGlass ? 0.78f : 1f),
                M3E.SHAPE_M, Theme.alpha(theme.outlineVariant, 0.55f), 0.75f));
        input.setHint("比如：今晚终于通关了……");
        input.setHintTextColor(theme.onSurfaceVariant);
        input.setTextColor(theme.onSurface);
        input.setTextSize(14f);
        input.setText(initial);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                draftStart = session.start;
                draftText = s.toString();
                counter.setText(s.length() + " / 2000");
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
            actions.addView(quietAction("删除", theme.error, v -> confirmDelete(session)));
            View gap = new View(this);
            actions.addView(gap, new LinearLayout.LayoutParams(Ui.dp(this, 6), 1));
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

    private String shortDayLabel(long ts) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        int year = Instant.ofEpochMilli(ts).atZone(zone).getYear();
        int thisYear = Instant.ofEpochMilli(now).atZone(zone).getYear();
        if (year != thisYear) return TimeText.fullDate(ts);
        return TimeText.todayOrDate(ts, now);
    }

    private TextView pillButton(String text, boolean filled, View.OnClickListener listener) {
        TextView button = Ui.text(this, text, 12.5f,
                filled ? theme.onPrimary : theme.primary, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(Ui.dp(this, 36));
        button.setPadding(Ui.dp(this, 15), Ui.dp(this, 7),
                Ui.dp(this, 15), Ui.dp(this, 7));
        button.setBackground(Ui.rounded(this,
                filled ? theme.primary : Theme.alpha(theme.primary, theme.dark ? 0.16f : 0.11f),
                M3E.SHAPE_FULL));
        button.setClickable(true);
        button.setFocusable(true);
        button.setContentDescription(text);
        Ui.setRipple(button, filled ? theme.onPrimary : theme.primary, M3E.SHAPE_FULL);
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
