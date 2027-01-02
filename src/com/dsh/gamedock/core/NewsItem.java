package com.dsh.gamedock.core;

/** 一条游戏资讯（官网公告 / 官方账号动态）。 */
public final class NewsItem {

    public String id = "";
    /** 关联的游戏包名，用于分组与跳转。 */
    public String pkg = "";
    public String game = "";
    /** 来源：官网 / B站 / 微博。 */
    public String source = "";
    public String title = "";
    /** 资讯摘要（B 站视频简介 / 专栏摘要 / 官网简介），无摘要时为空串。 */
    public String summary = "";
    /** 外接 AI 整理后的精炼标题（为空时展示原标题）。 */
    public String aiTitle = "";
    /** 外接 AI 整理后的摘要要点（为空时退回原始 summary）。 */
    public String aiSummary = "";
    public String url = "";
    /** 当前资讯自身的头图地址，没有合适头图时为空串（不拿轮播图硬凑）。 */
    public String imageUrl = "";
    /** 附加配图地址（换行分隔，如 B 站专栏自带多张预览图），用于多图横滑。 */
    public String extraImages = "";
    public long publishedAt;
    public long fetchedAt;
    public boolean read;

    public java.util.List<String> allImages() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        if (imageUrl != null && !imageUrl.trim().isEmpty()) {
            out.add(imageUrl.trim());
        }
        if (extraImages != null && !extraImages.isEmpty()) {
            for (String line : extraImages.split("\n")) {
                String u = line.trim();
                if (!u.isEmpty() && !out.contains(u)) out.add(u);
            }
        }
        return out;
    }
}
