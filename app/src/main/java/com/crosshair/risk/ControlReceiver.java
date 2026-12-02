package com.crosshair.risk;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class ControlReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        SharedPreferences preferences = context.getSharedPreferences(State.PREFS, Context.MODE_PRIVATE);

        if (State.ACTION_CLEAR.equals(action)) {
            preferences.edit()
                    .remove(State.KEY_STOP)
                    .remove(State.KEY_BUY)
                    .putString(State.KEY_MESSAGE, "价格已清空")
                    .apply();
            return;
        }

        if (State.ACTION_TOGGLE_MODE.equals(action)) {
            String mode = preferences.getString(State.KEY_MODE, BacktestLog.MODE_COMPUTE);
            String next = BacktestLog.MODE_BACKTEST.equals(mode)
                    ? BacktestLog.MODE_COMPUTE : BacktestLog.MODE_BACKTEST;
            preferences.edit().putString(State.KEY_MODE, next).apply();
            return;
        }

        if (State.ACTION_TOGGLE.equals(action)) {
            boolean show = !preferences.getBoolean(State.KEY_VISIBLE, true);
            preferences.edit().putBoolean(State.KEY_VISIBLE, show).apply();
            OverlayService.sync(context);
        }
    }
}
