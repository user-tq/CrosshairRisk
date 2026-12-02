package com.crosshair.risk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;

/**
 * 悬浮窗服务：通过系统「显示在其他应用上层」权限承载悬浮窗，不依赖无障碍服务。
 * 自动识别按钮在无障碍服务可用时委托其读取页面元素并做 OCR 兜底；
 * 未启用无障碍时提示改用手动输入，悬浮窗本身照常工作。
 */
public final class OverlayService extends Service {
    private static final String CHANNEL_ID = "overlay_status";
    private static final int FOREGROUND_ID = 1002;

    private SharedPreferences preferences;
    private WindowManager windowManager;
    private WindowManager.LayoutParams overlayParams;
    private View overlayView;
    private LinearLayout overlayBody;
    private TextView stockValue;
    private TextView stopValue;
    private TextView buyValue;
    private TextView targetValue;
    private TextView breakEvenValue;
    private TextView sellValue;
    private TextView statusValue;
    private boolean collapsed;
    private boolean backtest;
    /** 展开状态下悬浮窗的完整宽度（像素）。 */
    private int expandedWidth;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (sharedPreferences, key) -> mainHandler.post(() -> {
                if (State.KEY_VISIBLE.equals(key)) {
                    boolean visible = sharedPreferences.getBoolean(State.KEY_VISIBLE, true);
                    if (visible) {
                        applyOverlayVisibility();
                    } else {
                        removeOverlay();
                        stopSelf();
                    }
                    return;
                }
                if (State.KEY_MODE.equals(key)) {
                    rebuildOverlay();
                    return;
                }
                if (State.KEY_STOP.equals(key) || State.KEY_BUY.equals(key)
                        || State.KEY_SELL.equals(key) || State.KEY_NAME.equals(key)
                        || State.KEY_CODE.equals(key) || State.KEY_MESSAGE.equals(key)
                        || State.KEY_MAX_LOSS_PERCENT.equals(key)) {
                    renderPrices();
                }
            });

    /** 按「是否可见 + 是否已授权」启动或停止悬浮窗服务。需在前台调用。 */
    static void sync(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(State.PREFS, MODE_PRIVATE);
        boolean visible = prefs.getBoolean(State.KEY_VISIBLE, true);
        Intent intent = new Intent(context, OverlayService.class);
        if (visible && Settings.canDrawOverlays(context)) {
            context.startForegroundService(intent);
        } else {
            context.stopService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        preferences = getSharedPreferences(State.PREFS, MODE_PRIVATE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        ensureChannel();
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(FOREGROUND_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(FOREGROUND_ID, notification);
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        applyOverlayVisibility();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        applyOverlayVisibility();
        return START_STICKY;
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "悬浮窗", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("悬浮窗运行中")
                .setContentText("点按打开主界面")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void applyOverlayVisibility() {
        if (preferences == null || windowManager == null) {
            return;
        }
        if (!preferences.getBoolean(State.KEY_VISIBLE, true)) {
            removeOverlay();
            stopSelf();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            preferences.edit().putString(State.KEY_MESSAGE,
                    "未授予悬浮窗权限，请回主界面开启").apply();
            stopSelf();
            return;
        }
        showOverlay();
    }

    private void showOverlay() {
        if (overlayView != null) {
            renderPrices();
            return;
        }
        buildOverlay();
        try {
            windowManager.addView(overlayView, overlayParams);
            renderPrices();
        } catch (RuntimeException error) {
            overlayView = null;
            preferences.edit().putString(State.KEY_MESSAGE,
                    "悬浮窗创建失败，请检查悬浮窗权限").apply();
        }
    }

    private void removeOverlay() {
        if (overlayView != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (IllegalArgumentException ignored) {
                // The window may already have been removed by the system.
            }
            overlayView = null;
        }
    }

    private void buildOverlay() {
        backtest = BacktestLog.MODE_BACKTEST.equals(
                preferences.getString(State.KEY_MODE, BacktestLog.MODE_COMPUTE));
        LinearLayout container = Ui.vertical(this);
        container.setPadding(Ui.dp(this, 8), Ui.dp(this, 5),
                Ui.dp(this, 8), Ui.dp(this, 5));
        container.setBackground(Ui.outlined(Color.argb(196, 20, 26, 32),
                Color.argb(150, 67, 83, 91), 14, this));
        container.setElevation(Ui.dp(this, 10));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        container.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 28)));

        TextView dragHandle = Ui.text(this, "⠿", 12, Ui.MUTED);
        dragHandle.setGravity(Gravity.CENTER);
        dragHandle.setContentDescription("拖动悬浮窗");
        header.addView(dragHandle, new LinearLayout.LayoutParams(Ui.dp(this, 18),
                ViewGroup.LayoutParams.MATCH_PARENT));

        stockValue = Ui.bold(this, "股票未识别", 12, Ui.WHITE);
        stockValue.setSingleLine(true);
        stockValue.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(stockValue, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        TextView modeChip = Ui.text(this, backtest ? "回测" : "计算", 10,
                backtest ? Ui.ACCENT : Ui.MUTED);
        modeChip.setGravity(Gravity.CENTER);
        modeChip.setContentDescription("切换计算模式与回测模式");
        modeChip.setBackground(Ui.rounded(Color.argb(70, 85, 214, 190), 7, this));
        modeChip.setOnClickListener(view -> toggleMode());
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(
                Ui.dp(this, 34), Ui.dp(this, 22));
        modeParams.rightMargin = Ui.dp(this, 4);
        header.addView(modeChip, modeParams);

        TextView copy = Ui.text(this, "复制", 11, Ui.ACCENT);
        copy.setGravity(Gravity.CENTER);
        copy.setContentDescription("复制交易信息");
        copy.setBackground(Ui.rounded(Color.argb(110, 85, 214, 190), 8, this));
        header.addView(copy, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 24)));

        TextView collapse = Ui.bold(this, collapsed ? "＋" : "－", 17, Ui.MUTED);
        collapse.setGravity(Gravity.CENTER);
        collapse.setContentDescription(collapsed ? "展开悬浮窗" : "收起悬浮窗");
        header.addView(collapse, new LinearLayout.LayoutParams(Ui.dp(this, 28),
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView close = Ui.bold(this, "×", 19, Ui.MUTED);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("隐藏悬浮窗");
        header.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 26),
                ViewGroup.LayoutParams.MATCH_PARENT));

        overlayBody = Ui.vertical(this);
        container.addView(overlayBody, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        overlayBody.setVisibility(collapsed ? View.GONE : View.VISIBLE);

        LinearLayout body = new LinearLayout(this);
        body.setGravity(Gravity.CENTER_VERTICAL);
        overlayBody.addView(body, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 50), 4, this));

        Button[] captures = new Button[3];
        if (backtest) {
            stopValue = addPriceCell(body, "止损", 8, 13, 1);
            buyValue = addPriceCell(body, "买入", 8, 13, 1);
            sellValue = addPriceCell(body, "卖出", 8, 13, 1);
            addTargetCell(body, 8, 13, 1.2f);
            captures[0] = compactButton("止损", false);
            captures[1] = compactButton("买入", true);
            captures[2] = compactButton("卖出", false);
            addCompactButton(body, captures[0], 54);
            addCompactButton(body, captures[1], 54);
            addCompactButton(body, captures[2], 54);
        } else {
            stopValue = addPriceCell(body, "止损", 9, 15, 1);
            buyValue = addPriceCell(body, "买入", 9, 15, 1);
            addTargetCell(body, 9, 15, 1.3f);
            captures[0] = compactButton("捕获止损", false);
            captures[1] = compactButton("捕获买入", true);
            addCompactButton(body, captures[0], 76);
            addCompactButton(body, captures[1], 76);
        }

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        overlayBody.addView(footer, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 16), 2, this));

        statusValue = Ui.text(this, "请先在通达信中调出十字光标", 10, Ui.MUTED);
        statusValue.setSingleLine(true);
        statusValue.setEllipsize(TextUtils.TruncateAt.END);
        footer.addView(statusValue, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1));

        TextView diagnose = Ui.text(this, "诊断", 10, Ui.ACCENT);
        diagnose.setPadding(Ui.dp(this, 5), 0, Ui.dp(this, 5), 0);
        footer.addView(diagnose, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView clear = Ui.text(this, "清空", 10, Ui.MUTED);
        clear.setPadding(Ui.dp(this, 5), 0, Ui.dp(this, 2), 0);
        footer.addView(clear, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        captures[0].setOnClickListener(view -> requestCapture("stop"));
        captures[1].setOnClickListener(view -> requestCapture("buy"));
        if (backtest) {
            captures[2].setOnClickListener(view -> requestCapture("sell"));
        }
        copy.setOnClickListener(view -> copyTradeInfo());
        diagnose.setOnClickListener(view -> requestDiagnose());
        clear.setOnClickListener(view -> {
            preferences.edit().remove(State.KEY_STOP).remove(State.KEY_BUY)
                    .remove(State.KEY_SELL).remove(State.KEY_SELL_DATE)
                    .remove(State.KEY_NAME).remove(State.KEY_CODE)
                    .remove(State.KEY_BUY_DATE).remove(State.KEY_HEADER_TEXT)
                    .putString(State.KEY_MESSAGE, "交易信息已清空").apply();
            renderPrices();
        });
        collapse.setOnClickListener(view -> {
            collapsed = !collapsed;
            overlayBody.setVisibility(collapsed ? View.GONE : View.VISIBLE);
            collapse.setText(collapsed ? "＋" : "－");
            collapse.setContentDescription(collapsed ? "展开悬浮窗" : "收起悬浮窗");
            if (overlayParams != null && overlayView != null && windowManager != null) {
                overlayParams.width = collapsed
                        ? ViewGroup.LayoutParams.WRAP_CONTENT
                        : expandedWidth;
                try {
                    windowManager.updateViewLayout(overlayView, overlayParams);
                } catch (IllegalArgumentException ignored) {
                    // The window may already have been removed by the system.
                }
            }
        });
        close.setOnClickListener(view -> {
            preferences.edit().putBoolean(State.KEY_VISIBLE, false).apply();
            removeOverlay();
        });
        enableDragging(container);

        expandedWidth = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 12);
        overlayParams = new WindowManager.LayoutParams(
                collapsed ? ViewGroup.LayoutParams.WRAP_CONTENT : expandedWidth,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.BOTTOM | Gravity.START;
        overlayParams.x = Ui.dp(this, 6);
        overlayParams.y = Ui.dp(this, 12);
        overlayView = container;
    }

    private TextView addPriceCell(LinearLayout parent, String label, int labelSize,
                                  float valueSize, float weight) {
        LinearLayout cell = Ui.vertical(this);
        cell.setGravity(Gravity.CENTER);
        TextView labelView = Ui.text(this, label, labelSize, Ui.MUTED);
        labelView.setGravity(Gravity.CENTER);
        cell.addView(labelView);
        TextView value = Ui.bold(this, "--", valueSize, Ui.WHITE);
        value.setGravity(Gravity.CENTER);
        value.setSingleLine(true);
        cell.addView(value);
        parent.addView(cell, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight));
        return value;
    }

    private void addTargetCell(LinearLayout parent, int labelSize, float valueSize,
                               float weight) {
        LinearLayout cell = Ui.vertical(this);
        cell.setGravity(Gravity.CENTER);
        TextView labelView = Ui.text(this, "2R卖出/1R保本/仓位", labelSize, Ui.ACCENT);
        labelView.setGravity(Gravity.CENTER);
        labelView.setSingleLine(true);
        cell.addView(labelView);
        LinearLayout values = Ui.vertical(this);
        values.setGravity(Gravity.CENTER);
        targetValue = Ui.bold(this, "--", valueSize, Ui.ACCENT);
        targetValue.setGravity(Gravity.CENTER);
        targetValue.setSingleLine(true);
        values.addView(targetValue);
        breakEvenValue = Ui.text(this, "", labelSize, Ui.MUTED);
        breakEvenValue.setGravity(Gravity.CENTER);
        breakEvenValue.setSingleLine(true);
        values.addView(breakEvenValue);
        cell.addView(values);
        parent.addView(cell, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, weight));
    }

    private Button compactButton(String text, boolean primary) {
        Button button = Ui.button(this, text, primary);
        button.setTextSize(11);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    private void addCompactButton(LinearLayout parent, Button button, int widthDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                Ui.dp(this, widthDp), Ui.dp(this, 36));
        params.leftMargin = Ui.dp(this, 4);
        parent.addView(button, params);
    }

    private void enableDragging(View handle) {
        final float[] initialTouch = new float[2];
        final int[] initialPosition = new int[2];
        final boolean[] dragging = new boolean[1];
        handle.setOnTouchListener((view, event) -> {
            if (overlayParams == null || overlayView == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    initialTouch[0] = event.getRawX();
                    initialTouch[1] = event.getRawY();
                    initialPosition[0] = overlayParams.x;
                    initialPosition[1] = overlayParams.y;
                    dragging[0] = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging[0]) {
                        return false;
                    }
                    moveOverlay(initialPosition[0] + Math.round(event.getRawX() - initialTouch[0]),
                            initialPosition[1] - Math.round(event.getRawY() - initialTouch[1]));
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    boolean wasDragging = dragging[0];
                    dragging[0] = false;
                    return wasDragging;
                default:
                    return dragging[0];
            }
        });
    }

    private void moveOverlay(int x, int y) {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        int maxX = Math.max(0, metrics.widthPixels - overlayView.getWidth());
        int maxY = Math.max(0, metrics.heightPixels - overlayView.getHeight());
        overlayParams.x = Math.max(0, Math.min(x, maxX));
        overlayParams.y = Math.max(0, Math.min(y, maxY));
        windowManager.updateViewLayout(overlayView, overlayParams);
    }

    /** 自动识别：委托无障碍服务读取元素，失败时由它回落 OCR 并在浮窗提示。 */
    private void requestCapture(String kind) {
        CrosshairAccessibilityService service = CrosshairAccessibilityService.getInstance();
        if (service == null) {
            saveMessage("自动识别需启用无障碍服务；未启用时请在主界面手动输入价格");
            renderPrices();
            return;
        }
        service.captureInto(kind);
    }

    private void requestDiagnose() {
        CrosshairAccessibilityService service = CrosshairAccessibilityService.getInstance();
        if (service == null) {
            saveMessage("诊断需启用无障碍服务");
            renderPrices();
            return;
        }
        service.diagnoseCurrentPage();
    }

    private void toggleMode() {
        String next = backtest ? BacktestLog.MODE_COMPUTE : BacktestLog.MODE_BACKTEST;
        preferences.edit().putString(State.KEY_MODE, next)
                .putString(State.KEY_MESSAGE, backtest
                        ? "已切换计算模式"
                        : "已切换回测：依次捕获止损、买入、卖出后自动记录")
                .apply();
        rebuildOverlay();
    }

    private void rebuildOverlay() {
        if (overlayView == null || overlayParams == null) {
            renderPrices();
            return;
        }
        int x = overlayParams.x;
        int y = overlayParams.y;
        removeOverlay();
        showOverlay();
        if (overlayParams != null && overlayView != null) {
            overlayParams.x = x;
            overlayParams.y = y;
            windowManager.updateViewLayout(overlayView, overlayParams);
        }
    }

    private void copyTradeInfo() {
        String stop = preferences.getString(State.KEY_STOP, "");
        String buy = preferences.getString(State.KEY_BUY, "");
        String name = preferences.getString(State.KEY_NAME, "");
        String code = preferences.getString(State.KEY_CODE, "");
        String date = preferences.getString(State.KEY_BUY_DATE, "");
        if (date.isEmpty()) {
            date = LocalDate.now().toString();
        }
        String text = TradeRecordFormatter.format(stop, buy, name, code, date);
        try {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("交易信息", text));
            }
            Toast.makeText(this, "交易信息已复制", Toast.LENGTH_SHORT).show();
            saveMessage("交易信息已复制到剪贴板");
        } catch (RuntimeException error) {
            saveMessage("复制失败，请重试");
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlayView != null && overlayParams != null && windowManager != null) {
            expandedWidth = getResources().getDisplayMetrics().widthPixels
                    - Ui.dp(this, 12);
            if (!collapsed) {
                overlayParams.width = expandedWidth;
            }
            overlayParams.y = Ui.dp(this, 12);
            try {
                windowManager.updateViewLayout(overlayView, overlayParams);
            } catch (IllegalArgumentException ignored) {
                // The overlay may have been removed while the configuration changed.
            }
        }
    }

    private void saveMessage(String message) {
        preferences.edit().putString(State.KEY_MESSAGE, message).apply();
    }

    private void renderPrices() {
        if (stopValue == null) {
            return;
        }
        String stop = preferences.getString(State.KEY_STOP, "");
        String buy = preferences.getString(State.KEY_BUY, "");
        String name = preferences.getString(State.KEY_NAME, "");
        String code = preferences.getString(State.KEY_CODE, "");
        String message = preferences.getString(State.KEY_MESSAGE, "等待捕获");
        stockValue.setText(name.isEmpty() && code.isEmpty()
                ? "股票未识别"
                : (name + (name.isEmpty() || code.isEmpty() ? "" : " ") + code));
        stopValue.setText(stop.isEmpty() ? "--" : stop);
        buyValue.setText(buy.isEmpty() ? "--" : buy);
        if (sellValue != null) {
            String sell = preferences.getString(State.KEY_SELL, "");
            sellValue.setText(sell.isEmpty() ? "--" : sell);
        }

        if (!stop.isEmpty() && !buy.isEmpty()) {
            try {
                float maxLoss = preferences.getFloat(State.KEY_MAX_LOSS_PERCENT,
                        (float) RiskCalculator.DEFAULT_MAX_LOSS_PERCENT);
                RiskCalculator.Calculation result =
                        RiskCalculator.calculate(stop, buy, maxLoss);
                targetValue.setText(result.target);
                targetValue.setTextColor(Ui.ACCENT);
                boolean overAllIn = Double.parseDouble(result.positionPercent) > 100;
                breakEvenValue.setText("保本 " + result.breakEven + " · 仓 "
                        + result.positionPercent + "%");
                breakEvenValue.setTextColor(overAllIn ? Ui.DANGER : Ui.MUTED);
            } catch (IllegalArgumentException error) {
                targetValue.setText("--");
                targetValue.setTextColor(Ui.DANGER);
                breakEvenValue.setText("");
                message = error.getMessage();
            }
        } else {
            targetValue.setText("--");
            targetValue.setTextColor(Ui.ACCENT);
            breakEvenValue.setText("");
        }
        statusValue.setText(message);
        statusValue.setTextColor(message.contains("失败") || message.contains("无法")
                || message.contains("未识别") || message.contains("未找到") ? Ui.DANGER : Ui.MUTED);
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (preferences != null) {
            preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        }
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
