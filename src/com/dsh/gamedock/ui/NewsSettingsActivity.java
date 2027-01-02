package com.dsh.gamedock.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;
import com.dsh.gamedock.track.NewsAiSummarizer;
import com.dsh.gamedock.ui.theme.Theme;
import com.dsh.gamedock.ui.widget.FlowLayout;
import com.dsh.gamedock.ui.widget.M3Button;
import com.dsh.gamedock.ui.widget.M3Dialog;
import com.dsh.gamedock.ui.widget.M3Switch;
import com.dsh.gamedock.ui.widget.SegmentedControl;

/** 资讯设置：通知、默认打开渠道、B 站登录与外接 AI 整理接口（OpenAI 兼容协议）。 */
public final class NewsSettingsActivity extends Activity {

    private Theme theme;
    private FrameLayout sceneRoot;
    private LinearLayout bar;
    private EditText baseUrlInput;
    private EditText apiKeyInput;
    private EditText modelInput;
    private EditText promptInput;
    private TextView aiStatusText;
    private M3Button testBtn;
    private boolean keyVisible;
    private boolean testing;
    private boolean closing;
    private volatile boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.get(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        setContentView(root);
        Ui.edgeToEdge(this, theme);

        sceneRoot = new FrameLayout(this);
        sceneRoot.setBackgroundColor(theme.surface);
        sceneRoot.setAlpha(0f);
        sceneRoot.setScaleX(0.985f);
        sceneRoot.setScaleY(0.985f);
        root.addView(sceneRoot, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout column = Ui.column(this);
        sceneRoot.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bar = Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 16), 0);
        View back = Ui.iconButton(this, theme, Icons.of("back"), 22, theme.onSurface,
                v -> closePage());
        back.setContentDescription("返回");
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        TextView title = Ui.text(this, "资讯设置", 20f, theme.onSurface, Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Ui.dp(this, 12);
        bar.addView(title, titleLp);
        column.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content = Ui.column(this);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                Ui.dp(this, 20), Ui.dp(this, 28));

        // 1. 基础资讯设置卡
        LinearLayout basicCard = Ui.column(this);
        basicCard.setBackground(Ui.card(this, theme));
        basicCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));

        basicCard.addView(toggleRow("新资讯通知", null, Prefs.get().newsNotify(),
                checked -> Prefs.get().setNewsNotify(checked)));
        basicCard.addView(Ui.divider(this, theme));
        basicCard.addView(toggleRow("详情页显示资讯", null, Prefs.get().detailNews(),
                checked -> Prefs.get().setDetailNews(checked)));
        basicCard.addView(Ui.divider(this, theme));

        LinearLayout openRow = Ui.row(this);
        openRow.setGravity(Gravity.CENTER_VERTICAL);
        openRow.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        openRow.addView(Ui.text(this, "默认打开", 13.5f, theme.onSurface, Typeface.NORMAL),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        SegmentedControl openSeg = new SegmentedControl(this, theme,
                new String[]{"官网", "B站"}, Prefs.get().newsOpenBili() ? 1 : 0,
                index -> Prefs.get().setNewsOpenBili(index == 1));
        openRow.addView(openSeg, new LinearLayout.LayoutParams(
                Ui.dp(this, 150), Ui.dp(this, 44)));
        basicCard.addView(openRow);
        basicCard.addView(Ui.divider(this, theme));

        boolean biliLoggedIn = !Prefs.get().biliCookie().isEmpty();
        com.dsh.gamedock.ui.widget.ListRow biliRow = new com.dsh.gamedock.ui.widget.ListRow(this, theme)
                .icon(Icons.of("verified"), biliLoggedIn ? theme.primary : theme.onSurfaceVariant)
                .title(biliLoggedIn ? "B 站账号已登录" : "登录 B 站账号")
                .subtitle(biliLoggedIn ? "抓取不受匿名风控限制，点击可重新登录" : "解除匿名风控，补全视频简介与封面")
                .chevron()
                .clickable(() -> BiliLoginActivity.open(this));
        basicCard.addView(biliRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(basicCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. 外接 AI 整理接口设置卡
        TextView aiHeader = Ui.text(this, "外接 AI 资讯整理", 12.5f, theme.primary, Typeface.BOLD);
        LinearLayout.LayoutParams ahlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ahlp.topMargin = Ui.dp(this, 20);
        ahlp.bottomMargin = Ui.dp(this, 8);
        ahlp.leftMargin = Ui.dp(this, 4);
        content.addView(aiHeader, ahlp);

        LinearLayout aiCard = Ui.column(this);
        aiCard.setBackground(Ui.card(this, theme));
        aiCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 16));

        aiCard.addView(toggleRow("启用 AI 整理",
                "使用兼容 OpenAI 协议的外接接口提炼短标题与摘要",
                Prefs.get().aiEnabled(),
                checked -> {
                    Prefs.get().setAiEnabled(checked);
                    updateAiStatusHint();
                }));
        aiCard.addView(Ui.divider(this, theme));

        aiCard.addView(toggleRow("新资讯自动整理",
                "抓取到新动态时在后台自动整理，结果本地缓存不重复计费",
                Prefs.get().aiAutoSummarize(),
                checked -> Prefs.get().setAiAutoSummarize(checked)));
        aiCard.addView(Ui.divider(this, theme));

        // 快捷预设
        TextView presetLabel = Ui.text(this, "快捷填充常用接口", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 12);
        plp.bottomMargin = Ui.dp(this, 8);
        aiCard.addView(presetLabel, plp);

        FlowLayout presetsFlow = new FlowLayout(this);
        for (final NewsAiSummarizer.Preset preset : NewsAiSummarizer.PRESETS) {
            TextView chip = Ui.text(this, preset.name, 12f, theme.onSecondaryContainer, Typeface.BOLD);
            chip.setBackground(Ui.rounded(this, theme.secondaryContainer, M3E.SHAPE_FULL));
            chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
            chip.setClickable(true);
            chip.setFocusable(true);
            Ui.setRipple(chip, theme.onSecondaryContainer, M3E.SHAPE_FULL);
            Ui.pressScale(chip);
            chip.setOnClickListener(v -> {
                baseUrlInput.setText(preset.baseUrl);
                modelInput.setText(preset.model);
                saveAiConfig(false);
                showStatus("已填充 " + preset.name + "，请补全 API Key 后测试连接", theme.primary);
            });
            presetsFlow.addView(chip);
        }
        aiCard.addView(presetsFlow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Base URL
        aiCard.addView(fieldLabel("API 地址（Base URL，兼容 /v1/chat/completions）"));
        baseUrlInput = makeInput("https://api.deepseek.com/v1", Prefs.get().aiBaseUrl(), false, false);
        aiCard.addView(baseUrlInput, fieldParams());

        // API Key（带显隐切换）
        aiCard.addView(fieldLabel("API Key（仅存本机，不写入日志与备份）"));
        LinearLayout keyRow = Ui.row(this);
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        apiKeyInput = makeInput("sk-...", Prefs.get().aiApiKey(), true, false);
        keyRow.addView(apiKeyInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView toggleKey = Ui.text(this, "显示", 12f, theme.primary, Typeface.BOLD);
        toggleKey.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));
        toggleKey.setClickable(true);
        toggleKey.setOnClickListener(v -> {
            keyVisible = !keyVisible;
            int sel = apiKeyInput.getSelectionEnd();
            apiKeyInput.setInputType(keyVisible
                    ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                    : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
            apiKeyInput.setTypeface(Typeface.MONOSPACE);
            if (sel >= 0) apiKeyInput.setSelection(Math.min(sel, apiKeyInput.length()));
            toggleKey.setText(keyVisible ? "隐藏" : "显示");
        });
        keyRow.addView(toggleKey);
        aiCard.addView(keyRow, fieldParams());

        // Model
        aiCard.addView(fieldLabel("模型名称（Model）"));
        modelInput = makeInput("deepseek-chat", Prefs.get().aiModel(), false, false);
        aiCard.addView(modelInput, fieldParams());

        // Prompt
        aiCard.addView(fieldLabel("自定义整理提示词（留空使用内置精炼模板）"));
        promptInput = makeInput("例如：用简短口语总结核心福利与时间…", Prefs.get().aiPrompt(), false, true);
        aiCard.addView(promptInput, fieldParams());

        // 状态反馈
        aiStatusText = Ui.text(this, "", 12f, theme.onSurfaceVariant, Typeface.NORMAL);
        aiStatusText.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 10);
        aiCard.addView(aiStatusText, slp);
        updateAiStatusHint();

        // 按钮行：保存 + 测试连接
        LinearLayout btnRow = Ui.row(this);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = Ui.dp(this, 12);

        M3Button saveBtn = new M3Button(this, theme, "保存配置", Icons.of("check"), M3Button.FILLED);
        saveBtn.setOnClickListener(v -> saveAiConfig(true));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        b1.rightMargin = Ui.dp(this, 8);
        btnRow.addView(saveBtn, b1);

        testBtn = new M3Button(this, theme, "测试连接", Icons.of("bolt"), M3Button.TONAL);
        testBtn.setOnClickListener(v -> runConnectionTest());
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(testBtn, b2);
        aiCard.addView(btnRow, brlp);

        // 清空 AI 缓存
        TextView clearBtn = Ui.text(this, "清空已生成的 AI 整理缓存", 12.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 4));
        clearBtn.setClickable(true);
        clearBtn.setOnClickListener(v -> confirmClearAiCache());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(this, 6);
        aiCard.addView(clearBtn, clp);

        content.addView(aiCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.listenInsets(root, (top, bottom) -> {
            bar.setPadding(Ui.dp(this, 12), top, Ui.dp(this, 16), 0);
            bar.getLayoutParams().height = Ui.dp(this, 56) + top;
            content.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                    Ui.dp(this, 20), bottom + Ui.dp(this, 28));
        });

        sceneRoot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(Motion.duration(220))
                .setInterpolator(Motion.EMPHASIZED).start();
    }

    @Override
    protected void onPause() {
        saveAiConfig(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private TextView fieldLabel(String text) {
        TextView tv = Ui.text(this, text, 11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        lp.bottomMargin = Ui.dp(this, 5);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout.LayoutParams fieldParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private EditText makeInput(String hint, String value, boolean password, boolean multiLine) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextSize(13.5f);
        et.setTextColor(theme.onSurface);
        et.setHintTextColor(Theme.alpha(theme.onSurfaceVariant, 0.6f));
        et.setBackground(Ui.roundedStroke(this, theme.surfaceContainerLow, M3E.SHAPE_S,
                Theme.alpha(theme.outlineVariant, 0.8f), 1f));
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        if (multiLine) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            et.setMinLines(2);
            et.setMaxLines(4);
            et.setGravity(Gravity.TOP | Gravity.START);
        } else if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            et.setSingleLine(true);
            et.setTypeface(Typeface.MONOSPACE);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            et.setSingleLine(true);
        }
        return et;
    }

    private void saveAiConfig(boolean showFeedback) {
        if (baseUrlInput == null) return;
        Prefs p = Prefs.get();
        p.setAiBaseUrl(baseUrlInput.getText().toString());
        p.setAiApiKey(apiKeyInput.getText().toString());
        p.setAiModel(modelInput.getText().toString());
        p.setAiPrompt(promptInput.getText().toString());
        if (showFeedback) {
            String endpoint = NewsAiSummarizer.resolveEndpoint(p.aiBaseUrl());
            if (NewsAiSummarizer.isConfigured()) {
                showStatus("已保存 · 请求地址：" + endpoint, theme.primary);
            } else {
                showStatus("已保存（仍缺少地址、Key 或模型名）", theme.onSurfaceVariant);
            }
        }
    }

    private void updateAiStatusHint() {
        if (aiStatusText == null) return;
        Prefs p = Prefs.get();
        if (!p.aiEnabled()) {
            showStatus("当前未启用 AI 整理，资讯页直接展示官方原标题与自带摘要。", theme.onSurfaceVariant);
        } else if (NewsAiSummarizer.isConfigured()) {
            showStatus("已就绪 · " + p.aiModel() + " · "
                    + NewsAiSummarizer.resolveEndpoint(p.aiBaseUrl()), theme.primary);
        } else {
            showStatus("已开启开关，请补全 API 地址、Key 与模型名称。", theme.error);
        }
    }

    private void showStatus(String text, int color) {
        if (aiStatusText == null) return;
        aiStatusText.setText(text);
        aiStatusText.setTextColor(color);
    }

    private void runConnectionTest() {
        if (testing) return;
        saveAiConfig(false);
        final String base = baseUrlInput.getText().toString();
        final String key = apiKeyInput.getText().toString();
        final String model = modelInput.getText().toString();
        testing = true;
        if (testBtn != null) testBtn.setEnabled(false);
        showStatus("正在测试连接…", theme.onSurfaceVariant);
        new Thread(() -> {
            NewsAiSummarizer.Result res = NewsAiSummarizer.testConnection(base, key, model);
            runOnUiThread(() -> {
                testing = false;
                if (destroyed || isFinishing()) return;
                if (testBtn != null) testBtn.setEnabled(true);
                showStatus(res.message, res.ok ? theme.primary : theme.error);
            });
        }, "news-ai-test").start();
    }

    private void confirmClearAiCache() {
        new M3Dialog(this, theme, "清空 AI 整理缓存？",
                "会移除本地已生成的 AI 标题和摘要，保留原始资讯内容，之后可重新整理。",
                "取消", "清空", () -> new Thread(() -> {
                    Db.get(this).clearNewsAi();
                    try {
                        sendBroadcast(new Intent("com.dsh.gamedock.action.NEWS_UPDATED")
                                .setPackage(getPackageName()));
                    } catch (Throwable ignored) {
                    }
                    runOnUiThread(() -> {
                        if (!destroyed && !isFinishing()) {
                            showStatus("已清空本地 AI 整理缓存", theme.primary);
                        }
                    });
                }, "news-ai-clear").start()).show();
    }

    private View toggleRow(String label, String sub, boolean checked, M3Switch.OnCheckedChange onChange) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        LinearLayout textCol = Ui.column(this);
        textCol.addView(Ui.text(this, label, 13.5f, theme.onSurface, Typeface.NORMAL));
        if (sub != null && !sub.isEmpty()) {
            TextView subTv = Ui.text(this, sub, 11.5f, theme.onSurfaceVariant, Typeface.NORMAL);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 2);
            textCol.addView(subTv, slp);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = Ui.dp(this, 12);
        row.addView(textCol, tlp);
        M3Switch sw = new M3Switch(this, theme, checked);
        sw.setOnCheckedChange(onChange);
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 26)));
        return row;
    }

    private void closePage() {
        saveAiConfig(false);
        if (closing || sceneRoot == null) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        closing = true;
        long outMs = Motion.duration(170);
        if (outMs <= 0) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        sceneRoot.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            finish();
            overridePendingTransition(0, 0);
        }, outMs + 60);
        sceneRoot.animate().cancel();
        sceneRoot.animate().alpha(0f).scaleX(0.985f).scaleY(0.985f)
                .setDuration(outMs)
                .setInterpolator(Motion.STANDARD)
                .withEndAction(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    finish();
                    overridePendingTransition(0, 0);
                }).start();
    }

    @Override
    public void onBackPressed() {
        closePage();
    }
}
