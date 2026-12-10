package com.crosshair.risk;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 把监控规则同步到 GitHub Gist，供手表端读取。 */
final class RelaySync {
    private static final String GIST_FILE = "stock-watch.json";
    private static final String API = "https://api.github.com/gists/";

    private RelaySync() {
    }

    /** UI 线程调用，避免网络阻塞界面。 */
    static void syncAsync(Context context) {
        final Context app = context.getApplicationContext();
        new Thread(() -> sync(app)).start();
    }

    /** 后台线程调用。仅在“移交手表提醒”开启且配置完整时上传。 */
    static void sync(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(State.PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(State.KEY_WATCH_HANDOFF, false)) {
            return;
        }
        String gistId = prefs.getString(State.KEY_WATCH_GIST_ID, "").trim();
        String token = prefs.getString(State.KEY_WATCH_TOKEN, "").trim();
        if (gistId.isEmpty() || token.isEmpty()) {
            return;
        }
        try {
            patchGist(gistId, token, buildConfigJson(prefs, gistId));
        } catch (Exception ignored) {
            // 静默失败：手机端仍保留兜底监控，不影响原有提醒逻辑。
        }
    }

    private static String buildConfigJson(SharedPreferences prefs, String gistId)
            throws Exception {
        List<AlertItem> items = AlertItem.parse(
                prefs.getString(State.KEY_ALERTS, ""));
        boolean fiveMin = prefs.getBoolean(State.KEY_FIVE_MIN_CLOSE_ONLY, false);

        JSONObject root = new JSONObject();
        root.put("version", 2);
        root.put("handoff", true);
        root.put("mode", fiveMin ? "five_min_close_only" : "realtime");
        root.put("fiveMinCloseOnly", fiveMin);
        root.put("tradingSession", "A_SHARE");
        root.put("updatedAt", System.currentTimeMillis());
        root.put("recordContent", true);
        root.put("syncUrl", API + gistId);

        JSONArray alerts = new JSONArray();
        JSONArray symbols = new JSONArray();
        JSONObject notes = new JSONObject();
        Set<String> seenSymbols = new HashSet<>();
        for (AlertItem item : items) {
            if (item.code.isEmpty()) {
                continue;
            }
            String symbol = item.marketSymbol();
            if (symbol.isEmpty() || !seenSymbols.add(symbol)) {
                continue;
            }
            JSONObject alert = new JSONObject();
            alert.put("symbol", symbol);
            alert.put("code", item.code);
            alert.put("name", item.name);
            alert.put("target", item.targetPrice);
            alert.put("direction", item.direction);
            alert.put("enabled", item.enabled);
            alert.put("note", item.note);
            alerts.put(alert);
            symbols.put(symbol);
            if (!item.note.isEmpty()) {
                notes.put(symbol, item.note);
            }
        }
        root.put("alerts", alerts);
        root.put("symbols", symbols);
        root.put("notes", notes);
        root.put("threshold", 2);
        return root.toString();
    }

    private static void patchGist(String gistId, String token, String content)
            throws Exception {
        HttpURLConnection connection = null;
        try {
            JSONObject file = new JSONObject();
            file.put("content", content);
            JSONObject files = new JSONObject();
            files.put(GIST_FILE, file);
            JSONObject body = new JSONObject();
            body.put("files", files);

            connection = (HttpURLConnection) new URL(API + gistId).openConnection();
            setPatchMethod(connection);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");

            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream out = connection.getOutputStream();
            out.write(data);
            out.flush();
            out.close();

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("gist patch failed: " + code);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** HttpURLConnection 在部分 Android 版本不允许直接 setRequestMethod("PATCH")。 */
    private static void setPatchMethod(HttpURLConnection connection) throws Exception {
        try {
            connection.setRequestMethod("PATCH");
        } catch (Exception ignored) {
            Field method = HttpURLConnection.class.getDeclaredField("method");
            method.setAccessible(true);
            method.set(connection, "PATCH");
        }
    }
}
