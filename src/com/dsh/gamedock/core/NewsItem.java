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
    public String url = "";
    /** 官方配图（宣传图 / 公告长图）地址，没有时为空串。 */
    public String imageUrl = "";
    public long publishedAt;
    public long fetchedAt;
    public boolean read;
}
