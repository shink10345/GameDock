package com.dsh.gamedock.ui;

import com.dsh.gamedock.core.Game;
import com.dsh.gamedock.data.LibraryRepository;
import com.dsh.gamedock.ui.theme.Theme;

/** 页面与 Activity 之间的最小契约，便于单独预览/测试页面。 */
public interface Host {

    Theme theme();

    LibraryRepository repo();

    void openDetail(Game game);

    void launchGame(Game game);

    void requestScan();

    void requestUsageAccess();

    void requestNotifications();

    void grantBatteryExemption();

    void onThemeChanged();

    /** 切换内置/莫奈配色并同步桌面图标；返回同一 Tab/滚动位置。 */
    void switchIconColor(boolean monet, int colorIndex, float centerX, float centerY);

    void snack(String message);

    void openAddGames();

    void openHiddenGames();

    void openDiagnostics();

    /** 打开「系统进程」面板（LSPosed 模块 / root 备用通道）。 */
    void openSysProc();

    /** 打开「资讯」页（官网公告 + 官方账号动态）。 */
    void openNews();

    void syncHistory();

    void checkUpdates();

    void openUpdates();

    void openStoreUpdates();

    void simulateUpdate();

    void simulateStoreUpdate();

    void clearStats();

    void backupData();

    void restoreData();

    void exportCsv();

    void openDataHealth();

    void openChangelog();

    /** 选择自动备份目录（SAF tree）。 */
    void chooseBackupFolder();

    /** 立即写一份自动备份。 */
    void backupNow();

    /** 更新自动备份周期（0 关闭 / 1 每天 / 2 每周）。 */
    void setAutoBackupMode(int mode);

    /** 打开月度/年度报告。 */
    void openReport();

    void reloadLibrary();

    /** 外观设置里的“显示继续游玩分类”开关。 */
    void setHeroEnabled(boolean enabled);

    /** 头版背景：0 图标取色，1 跟随主题。 */
    void setHeroStyle(int style);

    /** 「封面图与模糊」切换后：缺封面就抓一次，已有图则刷新头版。 */
    void refreshHeroCoverIfNeeded();

    /** 从相册为某款游戏手动指定封面。 */
    void pickCover(com.dsh.gamedock.core.Game game);

    /** 外观设置里的“悬浮底栏”开关。 */
    void setFloatingNav(boolean enabled);

    /** 悬浮底栏高度/圆角变化后重排底栏与页面留白。 */
    void refreshNavStyle();

    /** 统计页右上角“记录”按钮：打开 设置 → 记录 子页。 */
    void openRecordSettings();

    /** 从 设置 → 记录 返回统计页。 */
    void openStats();

    boolean usageGranted();
}
