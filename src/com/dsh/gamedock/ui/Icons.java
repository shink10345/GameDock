package com.dsh.gamedock.ui;

import com.dsh.gamedock.R;

/** Material Symbols 图标名 → 矢量资源。想换图标时只改这里。 */
public final class Icons {

    private Icons() {
    }

    public static int of(String name) {
        switch (name) {
            case "gamepad": return R.drawable.ic_sports_esports;
            case "stats": return R.drawable.ic_bar_chart;
            case "settings": return R.drawable.ic_settings;
            case "search": return R.drawable.ic_search;
            case "play": return R.drawable.ic_play_arrow;
            case "back": return R.drawable.ic_arrow_back;
            case "refresh": return R.drawable.ic_refresh;
            case "close": return R.drawable.ic_close;
            case "more": return R.drawable.ic_more_vert;
            case "clock": return R.drawable.ic_schedule;
            case "launch": return R.drawable.ic_rocket_launch;
            case "check": return R.drawable.ic_check_circle;
            case "info": return R.drawable.ic_info;
            case "add": return R.drawable.ic_add;
            case "apps": return R.drawable.ic_apps;
            case "phone": return R.drawable.ic_smartphone;
            case "error": return R.drawable.ic_error;
            case "hide": return R.drawable.ic_visibility_off;
            case "delete": return R.drawable.ic_delete;
            case "calendar": return R.drawable.ic_calendar_month;
            case "expand": return R.drawable.ic_expand_more;
            case "chevron": return R.drawable.ic_chevron_right;
            case "star": return R.drawable.ic_star;
            case "pin": return R.drawable.ic_push_pin;
            case "dark": return R.drawable.ic_dark_mode;
            case "bell": return R.drawable.ic_notifications;
            case "tune": return R.drawable.ic_tune;
            case "history": return R.drawable.ic_history;
            case "timer": return R.drawable.ic_timer;
            case "pause": return R.drawable.ic_pause;
            case "battery": return R.drawable.ic_battery_alert;
            case "open": return R.drawable.ic_open_in_new;
            case "download": return R.drawable.ic_download;
            case "upload": return R.drawable.ic_upload_file;
            case "grid": return R.drawable.ic_grid_view;
            case "tag": return R.drawable.ic_tag;
            case "cardstyle": return R.drawable.ic_card_style;
            case "bolt": return R.drawable.ic_bolt;
            case "verified": return R.drawable.ic_verified;
            case "sync": return R.drawable.ic_sync;
            case "remove": return R.drawable.ic_remove;
            case "edit": return R.drawable.ic_edit;
            case "diary": return R.drawable.ic_edit;
            case "photo": return R.drawable.ic_photo_library;
            case "lock": return R.drawable.ic_lock;
            case "share": return R.drawable.ic_share;
            case "clean": return R.drawable.ic_cleaning_services;
            case "bug": return R.drawable.ic_bug_report;
            case "news": return R.drawable.ic_article;
            case "menu": return R.drawable.ic_menu;
            case "sparkle": return R.drawable.ic_auto_awesome;
            default: return R.drawable.ic_sports_esports;
        }
    }
}
