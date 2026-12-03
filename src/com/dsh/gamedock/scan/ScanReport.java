package com.dsh.gamedock.scan;

import com.dsh.gamedock.core.Game;

import java.util.ArrayList;
import java.util.List;

/** 一次自动扫描的结果。 */
public final class ScanReport {

    public final List<Game> games = new ArrayList<>();
    /** 所有已安装应用的包名，用于把已卸载的游戏标记为失效（不删除历史记录）。 */
    public final ArrayList<String> installedPkgs = new ArrayList<>();
    public int scannedApps;
    public long durationMs;
    public String error;
}
