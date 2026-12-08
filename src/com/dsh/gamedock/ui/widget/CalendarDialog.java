package com.dsh.gamedock.ui.widget;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.dsh.gamedock.R;
import com.dsh.gamedock.ui.M3E;
import com.dsh.gamedock.ui.Ui;
import com.dsh.gamedock.ui.theme.Theme;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;

/** 软件主题的月历弹窗：切换月份、有截图的日期高亮，点日期回调。 */
public final class CalendarDialog extends Dialog {

    public interface OnPick {
        void onPick(int year, int month, int day);
    }

    private final Theme theme;
    private final Set<LocalDate> marked;
    private final OnPick pick;
    private final LinearLayout grid;
    private final TextView title;
    private int year;
    private int month;
    /** true 时显示年份网格（点标题切换）。 */
    private boolean yearMode;

    public CalendarDialog(Context context, Theme theme, Set<LocalDate> marked, OnPick pick) {
        super(context, R.style.Theme_GameDock_Dialog);
        this.theme = theme;
        this.marked = marked;
        this.pick = pick;
        LocalDate today = LocalDate.now();
        year = today.getYear();
        month = today.getMonthValue();

        LinearLayout card = Ui.column(context);
        card.setBackground(Ui.rounded(context, theme.surfaceContainerHigh, M3E.SHAPE_XL));
        card.setPadding(Ui.dp(context, 16), Ui.dp(context, 14),
                Ui.dp(context, 16), Ui.dp(context, 8));

        LinearLayout header = Ui.row(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView prev = monthButton("‹", -1);
        header.addView(prev, new LinearLayout.LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44)));
        title = Ui.text(context, "", 16f, theme.onSurface, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setClickable(true);
        title.setFocusable(true);
        title.setContentDescription("切换年份");
        title.setOnClickListener(v -> {
            yearMode = !yearMode;
            refreshGrid();
        });
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView next = monthButton("›", 1);
        header.addView(next, new LinearLayout.LayoutParams(Ui.dp(context, 44), Ui.dp(context, 44)));
        card.addView(header);

        LinearLayout week = Ui.row(context);
        String[] names = {"一", "二", "三", "四", "五", "六", "日"};
        for (String name : names) {
            TextView w = Ui.text(context, name, 11f, theme.onSurfaceVariant, Typeface.NORMAL);
            w.setGravity(Gravity.CENTER);
            week.addView(w, new LinearLayout.LayoutParams(
                    0, Ui.dp(context, 26), 1f));
        }
        card.addView(week);

        grid = Ui.column(context);
        card.addView(grid);

        TextView cancel = Ui.text(context, "取消", 13f, theme.primary, Typeface.BOLD);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 4));
        cancel.setClickable(true);
        cancel.setFocusable(true);
        cancel.setOnClickListener(v -> dismiss());
        card.addView(cancel);

        setContentView(card);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.34f);
            window.setGravity(Gravity.CENTER);
            window.setWindowAnimations(0);
            window.setLayout(Ui.dp(context, 340), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        refreshGrid();
    }

    private TextView monthButton(String glyph, int delta) {
        TextView button = Ui.text(getContext(), glyph, 24f, theme.primary, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setClickable(true);
        button.setFocusable(true);
        button.setBackground(Ui.circleRipple(theme, theme.primary));
        button.setOnClickListener(v -> shiftMonth(delta));
        return button;
    }

    private void shiftMonth(int delta) {
        if (yearMode) {
            year += delta;
            refreshGrid();
            return;
        }
        month += delta;
        if (month < 1) {
            month = 12;
            year--;
        } else if (month > 12) {
            month = 1;
            year++;
        }
        refreshGrid();
    }

    private void refreshGrid() {
        grid.removeAllViews();
        if (yearMode) {
            refreshYears();
            return;
        }
        YearMonth yearMonth = YearMonth.of(year, month);
        LocalDate first = yearMonth.atDay(1);
        int leading = first.getDayOfWeek().getValue() - 1;
        int days = yearMonth.lengthOfMonth();
        LocalDate today = LocalDate.now();
        int index = 0;
        int rows = (leading + days + 6) / 7;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = Ui.row(getContext());
            for (int c = 0; c < 7; c++) {
                int day = index - leading + 1;
                if (day >= 1 && day <= days) {
                    LocalDate date = yearMonth.atDay(day);
                    TextView cell = Ui.text(getContext(), String.valueOf(day), 13f,
                            theme.onSurface, Typeface.NORMAL);
                    cell.setGravity(Gravity.CENTER);
                    boolean hasShot = marked != null && marked.contains(date);
                    if (hasShot) {
                        cell.setBackground(Ui.rounded(getContext(),
                                theme.primaryContainer, M3E.SHAPE_FULL));
                        cell.setTextColor(theme.onPrimaryContainer);
                        cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                    } else if (date.equals(today)) {
                        cell.setTextColor(theme.primary);
                        cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                    }
                    final int pickYear = year;
                    final int pickMonth = month;
                    final int pickDay = day;
                    cell.setClickable(true);
                    cell.setFocusable(true);
                    cell.setOnClickListener(v -> {
                        if (pick != null) pick.onPick(pickYear, pickMonth, pickDay);
                        dismiss();
                    });
                    row.addView(cell, new LinearLayout.LayoutParams(
                            0, Ui.dp(getContext(), 40), 1f));
                } else {
                    TextView empty = Ui.text(getContext(), "", 13f,
                            theme.onSurface, Typeface.NORMAL);
                    row.addView(empty, new LinearLayout.LayoutParams(
                            0, Ui.dp(getContext(), 40), 1f));
                }
                index++;
            }
            grid.addView(row);
        }
        title.setText(year + "年" + month + "月");
    }

    /** 年份网格：最近 16 年，四列；点年份回到月视图。 */
    private void refreshYears() {
        int start = year - 15;
        int columns = 4;
        int rows = 16 / columns;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = Ui.row(getContext());
            for (int c = 0; c < columns; c++) {
                final int y = start + r * columns + c;
                TextView cell = Ui.text(getContext(), String.valueOf(y), 13f,
                        theme.onSurface, Typeface.NORMAL);
                cell.setGravity(Gravity.CENTER);
                if (y == year) {
                    cell.setBackground(Ui.rounded(getContext(),
                            theme.primaryContainer, M3E.SHAPE_FULL));
                    cell.setTextColor(theme.onPrimaryContainer);
                    cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                }
                cell.setClickable(true);
                cell.setFocusable(true);
                cell.setOnClickListener(v -> {
                    year = y;
                    yearMode = false;
                    refreshGrid();
                });
                row.addView(cell, new LinearLayout.LayoutParams(
                        0, Ui.dp(getContext(), 40), 1f));
            }
            grid.addView(row);
        }
        title.setText("选择年份");
    }
}
