package com.crosshair.risk;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 无障碍服务：只负责「读取通达信页面元素」和「元素识别失败时的 OCR 兜底」。
 * 悬浮窗、价格监控、计算、回测等已拆到独立服务/界面，不依赖本服务。
 */
public final class CrosshairAccessibilityService extends AccessibilityService {
    private static volatile CrosshairAccessibilityService instance;
    private static volatile boolean running;

    private SharedPreferences preferences;
    private boolean captureInFlight;
    private OfflineScreenshotRecognizer offlineRecognizer;
    private String lastForegroundPackage = "";

    public static CrosshairAccessibilityService getInstance() {
        return instance;
    }

    public static boolean isRunning() {
        return running;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        running = true;
        preferences = getSharedPreferences(State.PREFS, MODE_PRIVATE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) {
            return;
        }
        String packageName = event.getPackageName().toString();
        if (getPackageName().equals(packageName) || packageName.equals(lastForegroundPackage)) {
            return;
        }
        lastForegroundPackage = packageName;
        if (preferences != null) {
            preferences.edit().putString(State.KEY_PACKAGE, packageName).apply();
        }
    }

    @Override
    public void onInterrupt() {
        // No continuous capture is performed, so there is nothing to interrupt.
    }

    public void captureInto(String kind) {
        if (captureInFlight) {
            saveMessage("正在识别，请稍候");
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            // 读不到节点时直接走 OCR 兜底（消息会提示使用无障碍 OCR）。
            startOfflineCapture(kind);
            return;
        }
        try {
            String packageName = root.getPackageName() == null
                    ? lastForegroundPackage : root.getPackageName().toString();
            if (!isTongDaXin(packageName)) {
                saveMessage("当前应用未识别为通达信：" + packageName + "，未读取价格");
                return;
            }
            List<PriceCaptureEngine.Node> nodes = snapshot(root);
            StockInfoEngine.Result info = StockInfoEngine.find(nodes);
            saveStockInfo(info.name, info.code);
            PriceCaptureEngine.Result result = PriceCaptureEngine.capture(nodes);
            saveDiagnostics(packageName, nodes.size(), result.diagnostics);
            if (result.isSuccess()) {
                applyCapturedPrice(kind, result.price, "页面元素");
                if (!info.hasName() || !info.hasCode()) {
                    startOfflineInfoCapture();
                }
                return;
            }
            startOfflineCapture(kind);
        } catch (RuntimeException error) {
            startOfflineCapture(kind);
        } finally {
            root.recycle();
        }
    }

    private void startOfflineCapture(String kind) {
        if (!prepareOfflineCapture("元素未识别，正在使用无障碍截图 OCR 识别…")) {
            return;
        }
        offlineRecognizer.capture(new OfflineScreenshotRecognizer.Callback() {
            @Override
            public void onResult(String price, String name, String code, String headerText,
                                 String errorMessage) {
                captureInFlight = false;
                saveStockInfo(name, code);
                saveHeaderText(headerText);
                if (price != null) {
                    applyCapturedPrice(kind, price, "OCR 图像识别");
                } else {
                    saveMessage(errorMessage);
                }
            }
        });
    }

    private void startOfflineInfoCapture() {
        if (Build.VERSION.SDK_INT < 30) {
            return;
        }
        if (!prepareOfflineCapture("价格已捕获，正在用 OCR 识别股票名称和代码…")) {
            return;
        }
        offlineRecognizer.capture(new OfflineScreenshotRecognizer.Callback() {
            @Override
            public void onResult(String price, String name, String code, String headerText,
                                 String errorMessage) {
                captureInFlight = false;
                saveStockInfo(name, code);
                saveHeaderText(headerText);
                if (name == null && code == null) {
                    saveMessage("价格已捕获，但未识别到股票信息，请保持顶部标题可见后重试");
                }
            }
        });
    }

    private boolean prepareOfflineCapture(String message) {
        if (Build.VERSION.SDK_INT < 30) {
            saveMessage("元素未识别；OCR 兜底需要 Android 11 及以上，请手动输入");
            return false;
        }
        try {
            if (offlineRecognizer == null) {
                offlineRecognizer = new OfflineScreenshotRecognizer(this);
            }
        } catch (RuntimeException error) {
            saveMessage("OCR 模型启动失败，请手动输入价格");
            return false;
        }
        captureInFlight = true;
        saveMessage(message);
        return true;
    }

    private void saveHeaderText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        String value = text.trim();
        if (value.length() > 600) {
            value = value.substring(0, 600) + "…";
        }
        preferences.edit().putString(State.KEY_HEADER_TEXT, value).apply();
    }

    private void applyCapturedPrice(String kind, String price, String source) {
        boolean isStop = "stop".equals(kind);
        boolean isSell = "sell".equals(kind);
        String key = isStop ? State.KEY_STOP : isSell ? State.KEY_SELL : State.KEY_BUY;
        String label = isStop ? "止损价" : isSell ? "卖出价" : "买入价";
        SharedPreferences.Editor editor = preferences.edit().putString(key, price)
                .putString(State.KEY_MESSAGE,
                        label + "已捕获 " + price + " · " + source);
        if ("buy".equals(kind)) {
            editor.putString(State.KEY_BUY_DATE, LocalDate.now().toString());
        }
        if (isSell) {
            editor.putString(State.KEY_SELL_DATE, LocalDate.now().toString());
        }
        editor.apply();
        if (isSell) {
            commitBacktestTrade();
        }
    }

    private void commitBacktestTrade() {
        String stop = preferences.getString(State.KEY_STOP, "");
        String buy = preferences.getString(State.KEY_BUY, "");
        String sell = preferences.getString(State.KEY_SELL, "");
        if (stop.isEmpty() || buy.isEmpty() || sell.isEmpty()) {
            saveMessage("卖出价已捕获，请先补齐止损价和买入价");
            return;
        }
        String multiple;
        try {
            multiple = BacktestLog.rMultiple(stop, buy, sell);
        } catch (IllegalArgumentException error) {
            saveMessage("无法记录：" + error.getMessage());
            return;
        }
        List<BacktestLog.Entry> entries = BacktestLog.parse(
                preferences.getString(State.KEY_BACKTEST_LOG, ""));
        entries.add(new BacktestLog.Entry(
                preferences.getString(State.KEY_NAME, ""),
                preferences.getString(State.KEY_CODE, ""),
                stop, buy, sell,
                preferences.getString(State.KEY_BUY_DATE, ""),
                preferences.getString(State.KEY_SELL_DATE, "")));
        preferences.edit().putString(State.KEY_BACKTEST_LOG, BacktestLog.serialize(entries))
                .remove(State.KEY_STOP).remove(State.KEY_BUY)
                .remove(State.KEY_SELL).remove(State.KEY_SELL_DATE)
                .remove(State.KEY_BUY_DATE)
                .putString(State.KEY_MESSAGE,
                        "已记录第 " + entries.size() + " 笔 · R " + multiple).apply();
    }

    private void saveStockInfo(String name, String code) {
        if ((name == null || name.isEmpty()) && (code == null || code.isEmpty())) {
            return;
        }
        SharedPreferences.Editor editor = preferences.edit();
        if (name != null && !name.isEmpty()) {
            editor.putString(State.KEY_NAME, name);
        }
        if (code != null && !code.isEmpty()) {
            editor.putString(State.KEY_CODE, code);
        }
        editor.apply();
    }

    public void diagnoseCurrentPage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            saveMessage("诊断失败：未取得前台页面");
            return;
        }
        try {
            String packageName = root.getPackageName() == null
                    ? "未知" : root.getPackageName().toString();
            List<PriceCaptureEngine.Node> nodes = snapshot(root);
            saveDiagnostics(packageName, nodes.size(), PriceCaptureEngine.diagnostics(nodes));
            saveMessage("诊断完成，请回主界面查看结果");
        } catch (RuntimeException error) {
            saveMessage("诊断失败：系统未允许读取该页面");
        } finally {
            root.recycle();
        }
    }

    private List<PriceCaptureEngine.Node> snapshot(AccessibilityNodeInfo root) {
        List<PriceCaptureEngine.Node> nodes = new ArrayList<>();
        appendNode(root, nodes, 0);
        return nodes;
    }

    private void appendNode(AccessibilityNodeInfo node, List<PriceCaptureEngine.Node> output,
                            int depth) {
        if (node == null || depth > 80 || output.size() >= 4000) {
            return;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        output.add(new PriceCaptureEngine.Node(
                string(node.getText()),
                string(node.getContentDescription()),
                safeViewId(node),
                string(node.getClassName()),
                bounds.toShortString(),
                node.isVisibleToUser(),
                node.isSelected(),
                node.isAccessibilityFocused()
        ));
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child != null) {
                try {
                    appendNode(child, output, depth + 1);
                } finally {
                    child.recycle();
                }
            }
        }
    }

    private String safeViewId(AccessibilityNodeInfo node) {
        try {
            return node.getViewIdResourceName();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void saveDiagnostics(String packageName, int nodeCount, String details) {
        preferences.edit().putString(State.KEY_PACKAGE, packageName)
                .putString(State.KEY_DIAGNOSTICS,
                        "前台包名：" + packageName + "\n遍历节点：" + nodeCount
                                + "（含无文本容器）\n" + details)
                .apply();
    }

    private boolean isTongDaXin(String packageName) {
        if (packageName == null) {
            return false;
        }
        String value = packageName.toLowerCase(Locale.ROOT);
        return value.contains("tdx") || value.contains("tongdaxin");
    }

    private void saveMessage(String message) {
        preferences.edit().putString(State.KEY_MESSAGE, message).apply();
    }

    private static String string(CharSequence value) {
        return value == null ? null : value.toString();
    }

    @Override
    public void onDestroy() {
        running = false;
        captureInFlight = false;
        if (offlineRecognizer != null) {
            offlineRecognizer.close();
            offlineRecognizer = null;
        }
        instance = null;
        super.onDestroy();
    }
}
