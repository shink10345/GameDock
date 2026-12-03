package com.dsh.gamedock.core;

/** 渠道识别结果。source 记录命中的规则，便于诊断。 */
public final class ChannelInfo {

    public final String id;
    public final String label;
    public final String source;

    public ChannelInfo(String id, String label, String source) {
        this.id = id;
        this.label = label;
        this.source = source;
    }

    public static ChannelInfo unknown() {
        return new ChannelInfo("", "", "");
    }

    public boolean known() {
        return label != null && !label.isEmpty();
    }

    /** 显示在卡片上的短名称。 */
    public String chip() {
        return known() ? label : "未知渠道";
    }
}
