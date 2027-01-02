package com.dsh.gamedock.core;

import java.util.ArrayList;
import java.util.List;

/** Miuix 版更新历史（从 1.0.0 起算）。 */
public final class Changelog {

    public static final class Entry {
        public final String version;
        public final String date;
        /** 该版本的 versionCode。 */
        public final int code;
        public final String[] changes;

        Entry(String version, String date, int code, String... changes) {
            this.version = version;
            this.date = date;
            this.code = code;
            this.changes = changes;
        }
    }

    private Changelog() {
    }

    /** 新版本在最前。 */
    public static List<Entry> all() {
        List<Entry> list = new ArrayList<>();
        list.add(new Entry("1.0.0", "2027-01-02", 10000,
                "全新 Miuix 正式版从 1.0.0 起航：彻底移除原生 Material 3 主题，纯官方 compose-miuix-ui 0.9.5-rc08 驱动",
                "新增独立「系统」页：集中展示当前版本、运行环境、GitHub 仓库链接、Miuix 专属更新检查与完整更新历史",
                "采用独立包名 com.dsh.gamedock.miuix，与原生主题版（com.dsh.gamedock）在同一仓库分开分发、互不覆盖且支持 JSON 无损互通",
                "全套澎湃玻璃控件落地：居中悬浮玻璃底栏、渐进模糊顶栏、玻璃弹窗与底栏抽屉、G2 超椭圆几何与平滑弹簧动效",
                "全面修复首屏闪烁、统计页 24 小时刻度显示与点按高亮、资讯流来源排版、详情页操作栏与 7 天柱状图交互、日记游戏切换与设置自动保存等细节问题",
                "完整继承游迹本地计时引擎、UsagePlus / Root 增强、资讯动态流与外接 AI 整理、游戏日记、相册截图与 JSON/CSV 备份"));
        return list;
    }
}
