package com.crosshair.risk;

final class State {
    static final String PREFS = "crosshair_risk_state";
    static final String KEY_VISIBLE = "overlay_visible";
    static final String KEY_STOP = "stop_price";
    static final String KEY_BUY = "buy_price";
    static final String KEY_NAME = "stock_name";
    static final String KEY_CODE = "stock_code";
    static final String KEY_BUY_DATE = "buy_date";
    static final String KEY_MESSAGE = "last_message";
    static final String KEY_PACKAGE = "foreground_package";
    static final String KEY_DIAGNOSTICS = "diagnostics";
    static final String KEY_HEADER_TEXT = "header_ocr_text";
    static final String KEY_SELL = "sell_price";
    static final String KEY_SELL_DATE = "sell_date";
    static final String KEY_MODE = "app_mode";
    static final String KEY_BACKTEST_LOG = "backtest_log";
    static final String KEY_MAX_LOSS_PERCENT = "max_loss_percent";
    static final String KEY_ALERTS = "alerts";
    static final String KEY_FIVE_MIN_CLOSE_ONLY = "five_min_close_only";
    static final String KEY_WATCH_HANDOFF = "watch_handoff";
    static final String KEY_WATCH_GIST_ID = "watch_gist_id";
    static final String KEY_WATCH_TOKEN = "watch_token";

    static final String ACTION_TOGGLE = "com.crosshair.risk.action.TOGGLE";
    static final String ACTION_CLEAR = "com.crosshair.risk.action.CLEAR";
    static final String ACTION_TOGGLE_MODE = "com.crosshair.risk.action.TOGGLE_MODE";

    private State() {
    }
}
