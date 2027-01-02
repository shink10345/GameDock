package com.dsh.gamedock.track;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import com.dsh.gamedock.core.ErrorLog;
import com.dsh.gamedock.core.NewsItem;
import com.dsh.gamedock.data.Db;
import com.dsh.gamedock.data.Prefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 资讯外接 AI 整理模块（标准 OpenAI Chat Completions 兼容协议）。
 *
 * <p>兼容 DeepSeek / OpenAI / 硅基流动 / 智谱 GLM / Gemini OpenAI 兼容接口 /
 * OpenRouter / 本地 Ollama / One-API 等任意兼容 {@code /chat/completions} 的接口。
 * 整理结果持久化在本地 SQLite，不重复消耗额度；API Key 仅存于本地 Prefs，绝不写入日志。</p>
 */
public final class NewsAiSummarizer {

    public static final String DEFAULT_PROMPT =
            "你是游戏资讯编辑。请根据给定的游戏官方公告或动态列表，逐条提炼：\n"
                    + "1) title：清晰自然的中文短标题（不超过 28 字，保留版本/活动/角色专有名词，去掉冗余括号与前缀）；\n"
                    + "2) summary：2～3 句精炼中文摘要（40～110 字），直说核心内容、时间节点或主要看点，绝不编造未提及信息；若原文信息极少则客观简述即可。\n"
                    + "只输出严格 JSON 数组：[{\"idx\":0,\"title\":\"...\",\"summary\":\"...\"}]，不要输出 Markdown 代码块或任何解释。";

    public static final class Preset {
        public final String name;
        public final String baseUrl;
        public final String model;

        public Preset(String name, String baseUrl, String model) {
            this.name = name;
            this.baseUrl = baseUrl;
            this.model = model;
        }
    }

    public static final Preset[] PRESETS = {
            new Preset("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
            new Preset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
            new Preset("硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct"),
            new Preset("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
            new Preset("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash")
    };

    public static final class Result {
        public final boolean ok;
        public final int updatedCount;
        public final String message;
        public final long elapsedMs;

        Result(boolean ok, int updatedCount, String message, long elapsedMs) {
            this.ok = ok;
            this.updatedCount = updatedCount;
            this.message = message;
            this.elapsedMs = elapsedMs;
        }
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private NewsAiSummarizer() {
    }

    /** 是否已配置完整可用的外接 AI 参数（不检查开关，便于设置页提示）。 */
    public static boolean isConfigured() {
        Prefs p = Prefs.get();
        return !p.aiBaseUrl().trim().isEmpty()
                && !p.aiApiKey().trim().isEmpty()
                && !p.aiModel().trim().isEmpty();
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** 把用户填写的 Base URL 规范成完整的 /chat/completions 地址。 */
    public static String resolveEndpoint(String rawBaseUrl) {
        if (rawBaseUrl == null) return "";
        String url = rawBaseUrl.trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        if (url.isEmpty()) return "";
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        String lower = url.toLowerCase(java.util.Locale.US);
        if (lower.endsWith("/chat/completions")) return url;
        if (lower.endsWith("/v1") || lower.endsWith("/v2") || lower.endsWith("/v3")
                || lower.endsWith("/v4") || lower.endsWith("/openai") || lower.endsWith("/beta")) {
            return url + "/chat/completions";
        }
        if (lower.contains("/v1/") || lower.contains("/v4/") || lower.contains("/openai/")) {
            return url + "/chat/completions";
        }
        return url + "/v1/chat/completions";
    }

    /** 测试外接接口连通性（发送极短请求验证 URL / Key / Model）。 */
    public static Result testConnection(String baseUrl, String apiKey, String model) {
        String endpoint = resolveEndpoint(baseUrl);
        if (endpoint.isEmpty()) return new Result(false, 0, "请先填写 API 地址", 0);
        if (apiKey == null || apiKey.trim().isEmpty()) return new Result(false, 0, "请先填写 API Key", 0);
        if (model == null || model.trim().isEmpty()) return new Result(false, 0, "请先填写模型名称", 0);

        long t0 = SystemClock.elapsedRealtime();
        try {
            JSONObject body = new JSONObject();
            body.put("model", model.trim());
            body.put("temperature", 0.1);
            body.put("max_tokens", 16);
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "user").put("content", "Reply OK"));
            body.put("messages", msgs);

            HttpResponse resp = postJson(endpoint, apiKey.trim(), body.toString(), 15000);
            long elapsed = SystemClock.elapsedRealtime() - t0;
            if (resp.code >= 200 && resp.code < 300) {
                String reply = extractAssistantContent(resp.body);
                if (reply != null && !reply.isEmpty()) {
                    return new Result(true, 0, "连接成功（" + elapsed + "ms）", elapsed);
                }
                return new Result(false, 0, "接口返回格式非 OpenAI 兼容结构", elapsed);
            }
            return new Result(false, 0, formatHttpError(resp.code, resp.body), elapsed);
        } catch (Throwable t) {
            long elapsed = SystemClock.elapsedRealtime() - t0;
            return new Result(false, 0, "请求失败：" + safeMessage(t), elapsed);
        }
    }

    /** 后台静默整理最近尚未整理的资讯（供抓取完成后调用）。 */
    public static void summarizePendingAsync(Context context, int maxGroups) {
        final Context app = context.getApplicationContext();
        new Thread(() -> summarizePending(app, maxGroups, false), "news-ai-auto").start();
    }

    /**
     * 批量整理尚未生成 AI 摘要的资讯分组。
     *
     * @param forceAll true 时重新整理最近 maxGroups 组（忽略已有 AI 缓存）
     */
    public static Result summarizePending(Context context, int maxGroups, boolean forceAll) {
        Prefs prefs = Prefs.get();
        if (!prefs.aiEnabled()) return new Result(false, 0, "请先在资讯设置中启用 AI 整理", 0);
        if (!isConfigured()) return new Result(false, 0, "请先完善 AI 接口地址、Key 与模型", 0);
        if (!RUNNING.compareAndSet(false, true)) {
            return new Result(false, 0, "正在整理中，请稍候", 0);
        }
        long t0 = SystemClock.elapsedRealtime();
        try {
            Db db = Db.get(context);
            List<NewsItem> all = db.latestNews(120);
            List<NewsDigest.Group> groups = NewsDigest.group(all);
            List<NewsDigest.Group> targets = new ArrayList<>();
            for (NewsDigest.Group g : groups) {
                if (targets.size() >= Math.max(1, maxGroups)) break;
                if (!forceAll && hasAiSummary(g)) continue;
                targets.add(g);
            }
            if (targets.isEmpty()) {
                return new Result(true, 0, "近期资讯已全部整理完成",
                        SystemClock.elapsedRealtime() - t0);
            }
            Result r = callAndStore(context, targets, t0);
            if (r.ok && r.updatedCount > 0) notifyUpdated(context);
            return r;
        } finally {
            RUNNING.set(false);
        }
    }

    /** 单条资讯按需 AI 整理（或重新整理）。 */
    public static Result summarizeSingle(Context context, NewsDigest.Group group) {
        if (group == null || group.items.isEmpty()) {
            return new Result(false, 0, "无效条目", 0);
        }
        Prefs prefs = Prefs.get();
        if (!prefs.aiEnabled() || !isConfigured()) {
            return new Result(false, 0, "请先在资讯设置中配置并启用 AI 接口", 0);
        }
        if (!RUNNING.compareAndSet(false, true)) {
            return new Result(false, 0, "正在整理中，请稍候", 0);
        }
        long t0 = SystemClock.elapsedRealtime();
        try {
            List<NewsDigest.Group> one = new ArrayList<>(1);
            one.add(group);
            Result r = callAndStore(context, one, t0);
            if (r.ok && r.updatedCount > 0) notifyUpdated(context);
            return r;
        } finally {
            RUNNING.set(false);
        }
    }

    private static Result callAndStore(Context context, List<NewsDigest.Group> targets, long t0) {
        Prefs prefs = Prefs.get();
        String endpoint = resolveEndpoint(prefs.aiBaseUrl());
        String apiKey = prefs.aiApiKey();
        String model = prefs.aiModel();
        String systemPrompt = prefs.aiPrompt().isEmpty() ? DEFAULT_PROMPT : prefs.aiPrompt();

        try {
            JSONArray input = new JSONArray();
            for (int i = 0; i < targets.size(); i++) {
                NewsDigest.Group g = targets.get(i);
                JSONObject o = new JSONObject();
                o.put("idx", i);
                o.put("game", g.game == null ? "" : g.game);
                o.put("source", g.sources == null ? "" : g.sources);
                o.put("title", g.title == null ? "" : g.title);
                String rawSum = rawSummaryOf(g);
                if (!rawSum.isEmpty()) o.put("raw_summary", rawSum);
                input.put(o);
            }

            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("temperature", 0.25);
            body.put("max_tokens", Math.min(2048, 220 * targets.size() + 180));
            JSONArray msgs = new JSONArray();
            msgs.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            msgs.put(new JSONObject().put("role", "user").put("content",
                    "待整理的游戏资讯列表（JSON）：\n" + input.toString()));
            body.put("messages", msgs);

            HttpResponse resp = postJson(endpoint, apiKey, body.toString(), 45000);
            long elapsed = SystemClock.elapsedRealtime() - t0;
            if (resp.code < 200 || resp.code >= 300) {
                return new Result(false, 0, formatHttpError(resp.code, resp.body), elapsed);
            }

            String content = extractAssistantContent(resp.body);
            if (content == null || content.trim().isEmpty()) {
                return new Result(false, 0, "AI 未返回有效内容", elapsed);
            }
            JSONArray parsed = extractJsonArray(content);
            if (parsed == null || parsed.length() == 0) {
                return new Result(false, 0, "AI 返回内容未能解析为 JSON 列表", elapsed);
            }

            Db db = Db.get(context);
            int updated = 0;
            for (int i = 0; i < parsed.length(); i++) {
                JSONObject row = parsed.optJSONObject(i);
                if (row == null) continue;
                int idx = row.optInt("idx", i);
                if (idx < 0 || idx >= targets.size()) continue;
                String aiTitle = cleanAiText(row.optString("title", ""), 48);
                String aiSummary = cleanAiText(row.optString("summary", ""), 220);
                if (aiSummary.isEmpty() && aiTitle.isEmpty()) continue;

                NewsDigest.Group g = targets.get(idx);
                List<String> ids = new ArrayList<>(g.items.size());
                for (NewsItem item : g.items) {
                    if (item.id != null && !item.id.isEmpty()) ids.add(item.id);
                    item.aiTitle = aiTitle;
                    item.aiSummary = aiSummary;
                }
                db.updateNewsAi(ids, aiTitle, aiSummary);
                updated++;
            }
            if (updated == 0) {
                return new Result(false, 0, "未解析到可用摘要", elapsed);
            }
            return new Result(true, updated, "已完成 " + updated + " 条资讯整理", elapsed);
        } catch (Throwable t) {
            // 不记录完整异常消息里可能附带的请求头，只记录类型与安全描述。
            ErrorLog.record("NewsAiSummarizer", t);
            return new Result(false, 0, "整理失败：" + safeMessage(t),
                    SystemClock.elapsedRealtime() - t0);
        }
    }

    private static boolean hasAiSummary(NewsDigest.Group g) {
        for (NewsItem item : g.items) {
            if (item.aiSummary != null && !item.aiSummary.trim().isEmpty()) return true;
        }
        return false;
    }

    private static String rawSummaryOf(NewsDigest.Group g) {
        for (NewsItem item : g.items) {
            if (item.summary != null && !item.summary.trim().isEmpty()) return item.summary.trim();
        }
        return "";
    }

    private static String cleanAiText(String raw, int maxLen) {
        if (raw == null) return "";
        String s = raw.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
        return s.length() > maxLen ? s.substring(0, maxLen) + "…" : s;
    }

    private static void notifyUpdated(Context context) {
        try {
            context.sendBroadcast(new Intent("com.dsh.gamedock.action.NEWS_UPDATED")
                    .setPackage(context.getPackageName()));
        } catch (Throwable ignored) {
        }
    }

    private static String extractAssistantContent(String jsonBody) {
        if (jsonBody == null || jsonBody.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(jsonBody);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) return null;
            JSONObject first = choices.optJSONObject(0);
            if (first == null) return null;
            JSONObject msg = first.optJSONObject("message");
            if (msg != null) {
                String content = msg.optString("content", "");
                if (!content.trim().isEmpty()) return content;
            }
            String text = first.optString("text", "");
            return text.trim().isEmpty() ? null : text;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 兼容模型输出包裹 ```json ... ``` 或附带前后说明文字的情况。 */
    private static JSONArray extractJsonArray(String text) {
        String s = text.trim();
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(nl + 1).trim();
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3).trim();
        }
        try {
            if (s.startsWith("[")) return new JSONArray(s);
            if (s.startsWith("{")) {
                JSONObject obj = new JSONObject(s);
                JSONArray items = obj.optJSONArray("items");
                if (items != null) return items;
                JSONArray data = obj.optJSONArray("data");
                if (data != null) return data;
                JSONArray single = new JSONArray();
                single.put(obj);
                return single;
            }
        } catch (Throwable ignored) {
        }
        int start = s.indexOf('[');
        int end = s.lastIndexOf(']');
        if (start >= 0 && end > start) {
            try {
                return new JSONArray(s.substring(start, end + 1));
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static final class HttpResponse {
        final int code;
        final String body;

        HttpResponse(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static HttpResponse postJson(String endpoint, String apiKey, String jsonPayload,
                                         int readTimeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(readTimeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            byte[] data = jsonPayload.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(data);
                out.flush();
            }
            int code = conn.getResponseCode();
            InputStream stream = (code >= 200 && code < 400)
                    ? conn.getInputStream() : conn.getErrorStream();
            String respBody = readStream(stream, 512 * 1024);
            return new HttpResponse(code, respBody);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readStream(InputStream in, int maxBytes) throws Exception {
        if (in == null) return "";
        try (InputStream src = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = src.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) break;
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String formatHttpError(int code, String body) {
        if (code == 401) return "HTTP 401：API Key 无效或无权限";
        if (code == 404) return "HTTP 404：接口地址或模型不存在";
        if (code == 429) return "HTTP 429：请求过于频繁或额度不足";
        String detail = "";
        if (body != null && !body.trim().isEmpty()) {
            try {
                JSONObject obj = new JSONObject(body);
                JSONObject err = obj.optJSONObject("error");
                if (err != null) detail = err.optString("message", "");
                if (detail.isEmpty()) detail = obj.optString("message", "");
            } catch (Throwable ignored) {
            }
        }
        if (detail.length() > 80) detail = detail.substring(0, 80) + "…";
        return detail.isEmpty() ? "HTTP " + code : "HTTP " + code + "：" + detail;
    }

    private static String safeMessage(Throwable t) {
        String msg = t.getMessage();
        if (msg == null || msg.trim().isEmpty()) return t.getClass().getSimpleName();
        return msg.length() > 70 ? msg.substring(0, 70) + "…" : msg;
    }
}
