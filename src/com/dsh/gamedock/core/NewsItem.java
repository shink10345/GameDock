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
    public String url = "";
    /** 当前资讯自身的头图地址，没有合适头图时为空串（不拿轮播图硬凑）。 */
    public String imageUrl = "";
    public long publishedAt;
    public long fetchedAt;
    public boolean read;
}
