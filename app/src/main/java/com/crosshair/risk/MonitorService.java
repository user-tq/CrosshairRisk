package com.crosshair.risk;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.List;

/**
 * 价格监控前台服务：独立于无障碍服务运行。
 * 只要监控清单里有勾选的条目即启动，轮询行情并在达到目标价时发通知；
 * 未启用无障碍或无障碍被系统回收时，监控依然工作。
 */
public final class MonitorService extends Service {
    private static final int FOREGROUND_ID = 1001;

    private SharedPreferences preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            new Thread(() -> AlertMonitor.runOnce(MonitorService.this, preferences)).start();
            scheduleNext();
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (sharedPreferences, key) -> {
                if (State.KEY_FIVE_MIN_CLOSE_ONLY.equals(key)) {
                    handler.post(this::scheduleNext);
                } else if (State.KEY_ALERTS.equals(key)) {
                    if (!hasActiveAlerts(sharedPreferences)) {
                        // 全部条目都停止监控后（含触发后自动取消勾选），退出前台服务。
                        stopSelf();
                    } else {
                        handler.post(this::scheduleNext);
                    }
                }
            };

    /** 按当前是否有勾选的监控条目启动或停止服务。需在前台调用。 */
    static void sync(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(State.PREFS, Context.MODE_PRIVATE);
        Intent intent = new Intent(context, MonitorService.class);
        if (hasActiveAlerts(prefs)) {
            context.startForegroundService(intent);
        } else {
            context.stopService(intent);
        }
    }

    private static boolean hasActiveAlerts(SharedPreferences prefs) {
        List<AlertItem> items = AlertItem.parse(prefs.getString(State.KEY_ALERTS, ""));
        for (AlertItem item : items) {
            if (item.enabled && !item.code.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        preferences = getSharedPreferences(State.PREFS, MODE_PRIVATE);
        AlertMonitor.ensureChannel(this);
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(FOREGROUND_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(FOREGROUND_ID, notification);
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        // 启动后立即执行一轮，再进入 30 秒 / 5 分钟K线收盘的轮询节奏。
        handler.post(poll);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, AlertMonitor.CHANNEL_ID)
                : new Notification.Builder(this);
        boolean handedOff = preferences != null
                && preferences.getBoolean(State.KEY_WATCH_HANDOFF, false);
        return builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(handedOff ? "价格监控运行中 · 已移交手表" : "价格监控运行中")
                .setContentText(handedOff
                        ? "手机静默兜底，触发后仅同步状态到手表"
                        : "按监控清单轮询行情，达到目标价时提醒")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void scheduleNext() {
        long delay = AlertMonitor.POLL_INTERVAL_MS;
        if (AlertMonitor.fiveMinCloseOnly(preferences)) {
            delay = AlertMonitor.millisUntilNextBarClose(System.currentTimeMillis());
        }
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, delay);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (preferences != null) {
            preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
