package com.crosshair.risk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int REQUEST_POST_NOTIFICATIONS = 42;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            refreshState();
            handler.postDelayed(this, 750);
        }
    };

    private TextView serviceStatus;
    private TextView quote;
    private TextView detail;
    private TextView foregroundPackage;
    private TextView diagnostics;
    private TextView headerOcr;
    private TextView backtestStats;
    private TextView backtestList;
    private Button overlayButton;
    private TextView overlayStatus;
    private Button overlayPermissionButton;
    private Button modeButton;
    private EditText maxLossInput;
    private LinearLayout alertList;
    private SharedPreferences preferences;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(State.PREFS, MODE_PRIVATE);
        buildContent();
    }

    private void buildContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(16, 19, 24));

        LinearLayout content = Ui.vertical(this);
        int padding = Ui.dp(this, 22);
        content.setPadding(padding, Ui.dp(this, 30), padding, Ui.dp(this, 36));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(Ui.bold(this, "十字光标 2R 助手", 28, Ui.WHITE));
        TextView subtitle = Ui.text(this, "悬浮窗 + 计算 + 监控无需无障碍 · 自动识别可选", 14, Ui.MUTED);
        content.addView(subtitle, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));

        LinearLayout statusCard = card();
        content.addView(statusCard, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 22, this));
        statusCard.addView(Ui.bold(this, "运行状态", 16, Ui.WHITE));
        serviceStatus = Ui.text(this, "", 14, Ui.MUTED);
        statusCard.addView(serviceStatus, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));
        foregroundPackage = Ui.text(this, "", 12, Ui.MUTED);
        foregroundPackage.setTextIsSelectable(true);
        statusCard.addView(foregroundPackage, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 5, this));

        overlayStatus = Ui.text(this, "", 13, Ui.MUTED);
        statusCard.addView(overlayStatus, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, this));

        overlayPermissionButton = Ui.button(this, "授权悬浮窗权限（显示浮窗必需）", true);
        overlayPermissionButton.setOnClickListener(view -> openOverlaySettings());
        statusCard.addView(overlayPermissionButton, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        overlayButton = Ui.button(this, "", false);
        overlayButton.setOnClickListener(view -> toggleOverlay());
        statusCard.addView(overlayButton, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        Button accessibility = Ui.button(this, "启用自动识别（无障碍，可选）", false);
        accessibility.setOnClickListener(view -> openAccessibilitySettings());
        statusCard.addView(accessibility, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        content.addView(buildManualCard(), Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 16, this));

        LinearLayout quoteCard = card();
        content.addView(quoteCard, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 16, this));
        quoteCard.addView(Ui.bold(this, "当前 2R 卖出价", 15, Ui.MUTED));
        quote = Ui.bold(this, "--", 34, Ui.ACCENT);
        quoteCard.addView(quote, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));
        detail = Ui.text(this, "尚未捕获完整价格", 14, Ui.WHITE);
        detail.setTextIsSelectable(true);
        quoteCard.addView(detail, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));
        TextView formula = Ui.text(this,
                "公式：卖出价 = 买入价 + 2 × (买入价 − 止损价)\n"
                        + "可用仓位 = 最大亏损% × 买入价 ÷ (买入价 − 止损价)\n"
                        + "仅适用于止损价低于买入价的做多交易。",
                13, Ui.MUTED);
        quoteCard.addView(formula, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        TextView lossLabel = Ui.text(this, "单笔最大亏损占总仓位（%）", 13, Ui.MUTED);
        quoteCard.addView(lossLabel, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, this));

        LinearLayout lossRow = new LinearLayout(this);
        lossRow.setGravity(Gravity.CENTER_VERTICAL);
        maxLossInput = new EditText(this);
        maxLossInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        maxLossInput.setSingleLine(true);
        maxLossInput.setTextSize(15);
        maxLossInput.setTextColor(Ui.WHITE);
        maxLossInput.setHint("2");
        maxLossInput.setHintTextColor(Ui.MUTED);
        maxLossInput.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        maxLossInput.setBackground(Ui.outlined(Ui.BUTTON, Color.rgb(43, 53, 62), 10, this));
        maxLossInput.setText(formatMaxLoss());
        lossRow.addView(maxLossInput, new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1));

        Button saveLoss = Ui.button(this, "保存", true);
        saveLoss.setTextSize(13);
        saveLoss.setMinHeight(0);
        saveLoss.setMinimumHeight(0);
        saveLoss.setOnClickListener(view -> saveMaxLossPercent());
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                Ui.dp(this, 76), Ui.dp(this, 42));
        saveParams.leftMargin = Ui.dp(this, 8);
        lossRow.addView(saveLoss, saveParams);
        quoteCard.addView(lossRow, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        Button clear = Ui.button(this, "清空已捕获价格", false);
        clear.setOnClickListener(view -> sendControl(State.ACTION_CLEAR));
        quoteCard.addView(clear, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        LinearLayout alertCard = card();
        content.addView(alertCard, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 16, this));
        alertCard.addView(Ui.bold(this, "价格监控清单", 16, Ui.WHITE));
        alertCard.addView(Ui.text(this,
                "勾选后联网监控行情。达到目标时发系统通知，提示一次后自动取消勾选。"
                        + "价格从腾讯行情接口获取，由独立服务运行，无需无障碍。",
                12, Ui.MUTED), Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));

        CheckBox fiveMinBox = new CheckBox(this);
        fiveMinBox.setText("只按 5 分钟K线收盘价判断");
        fiveMinBox.setTextColor(Ui.WHITE);
        fiveMinBox.setTextSize(14);
        fiveMinBox.setChecked(preferences.getBoolean(
                State.KEY_FIVE_MIN_CLOSE_ONLY, false));
        fiveMinBox.setOnCheckedChangeListener((buttonView, checked) -> {
            preferences.edit()
                    .putBoolean(State.KEY_FIVE_MIN_CLOSE_ONLY, checked).apply();
            Toast.makeText(this, checked
                    ? "已开启：每根 5 分钟K线收盘后 2 秒判断"
                    : "已关闭：每 30 秒按实时价判断", Toast.LENGTH_SHORT).show();
            RelaySync.syncAsync(this);
            renderAlertList();
        });
        alertCard.addView(fiveMinBox, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4, this));
        alertCard.addView(Ui.text(this,
                "开启后只在交易时段（09:30–11:30、13:00–15:00）的 5 分钟K线收盘时取收盘价判断，"
                        + "避免盘中跳动误触发；关闭则每 30 秒按实时价判断。",
                11, Ui.MUTED), Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 2, this));

        CheckBox handoffBox = new CheckBox(this);
        handoffBox.setText("移交手表提醒（手机静默兜底）");
        handoffBox.setTextColor(Ui.WHITE);
        handoffBox.setTextSize(14);
        handoffBox.setChecked(preferences.getBoolean(State.KEY_WATCH_HANDOFF, false));
        handoffBox.setOnCheckedChangeListener((buttonView, checked) -> {
            preferences.edit().putBoolean(State.KEY_WATCH_HANDOFF, checked).apply();
            if (checked && (preferences.getString(State.KEY_WATCH_GIST_ID, "").isEmpty()
                    || preferences.getString(State.KEY_WATCH_TOKEN, "").isEmpty())) {
                Toast.makeText(this, "请先填写 Gist ID 和 GitHub Token", Toast.LENGTH_LONG).show();
            }
            RelaySync.syncAsync(this);
            renderAlertList();
        });
        alertCard.addView(handoffBox, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 4, this));

        EditText gistInput = labeledEdit(alertCard, "Gist ID（公开 Gist，用于手表读取）", 42);
        gistInput.setText(preferences.getString(State.KEY_WATCH_GIST_ID, ""));
        EditText tokenInput = labeledEdit(alertCard, "GitHub Token（仅存本机，需 gist 权限）", 42);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setText(preferences.getString(State.KEY_WATCH_TOKEN, ""));
        Button saveRelay = Ui.button(this, "保存手表同步设置", false);
        saveRelay.setOnClickListener(view -> {
            String gistId = gistInput.getText().toString().trim();
            String token = tokenInput.getText().toString().trim();
            preferences.edit()
                    .putString(State.KEY_WATCH_GIST_ID, gistId)
                    .putString(State.KEY_WATCH_TOKEN, token)
                    .apply();
            Toast.makeText(this, "手表同步设置已保存", Toast.LENGTH_SHORT).show();
            RelaySync.syncAsync(this);
        });
        alertCard.addView(saveRelay, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));

        Button addFromCapture = Ui.button(this, "＋ 从已捕获股票添加", true);
        addFromCapture.setOnClickListener(view -> addAlertFromCapture());
        alertCard.addView(addFromCapture, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        Button addBlank = Ui.button(this, "＋ 新建空条目", false);
        addBlank.setOnClickListener(view -> addBlankAlert());
        alertCard.addView(addBlank, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        alertList = Ui.vertical(this);
        alertCard.addView(alertList, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        LinearLayout backtestCard = card();
        content.addView(backtestCard, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 16, this));
        backtestCard.addView(Ui.bold(this, "回测模式", 16, Ui.WHITE));
        backtestCard.addView(Ui.text(this,
                "在浮窗右上角切换“计算 / 回测”。回测中依次捕获止损、买入、卖出，"
                        + "卖出后自动记为一笔，并清空当前价格以便继续下一笔。",
                13, Ui.MUTED), Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        modeButton = Ui.button(this, "", false);
        modeButton.setOnClickListener(view -> sendControl(State.ACTION_TOGGLE_MODE));
        backtestCard.addView(modeButton, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        backtestStats = Ui.text(this, "暂无回测记录", 14, Ui.WHITE);
        backtestStats.setTextIsSelectable(true);
        backtestCard.addView(backtestStats, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        Button export = Ui.button(this, "导出记录到剪贴板", true);
        export.setOnClickListener(view -> exportBacktest());
        backtestCard.addView(export, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        Button undo = Ui.button(this, "撤销上一笔", false);
        undo.setOnClickListener(view -> undoBacktest());
        backtestCard.addView(undo, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        Button clearBacktest = Ui.button(this, "清空回测记录", false);
        clearBacktest.setOnClickListener(view -> {
            preferences.edit().remove(State.KEY_BACKTEST_LOG).apply();
            Toast.makeText(this, "回测记录已清空", Toast.LENGTH_SHORT).show();
            refreshState();
        });
        backtestCard.addView(clearBacktest, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 8, this));

        backtestList = Ui.text(this, "暂无回测记录", 12, Ui.MUTED);
        backtestList.setTextIsSelectable(true);
        backtestCard.addView(backtestList, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 12, this));

        LinearLayout helpCard = card();
        content.addView(helpCard, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 16, this));
        helpCard.addView(Ui.bold(this, "使用方法", 16, Ui.WHITE));
        TextView steps = Ui.text(this,
                "无需无障碍：\n"
                        + "1. 授予悬浮窗权限后点击“显示悬浮窗”，浮窗即可使用。\n"
                        + "2. 在“手动输入”卡片录入止损价和买入价，即可计算 2R 卖出价与仓位。\n"
                        + "3. 价格监控清单由独立服务运行，同样无需无障碍。\n\n"
                        + "自动识别（可选，需无障碍）：\n"
                        + "1. 启用“自动识别”无障碍服务。\n"
                        + "2. 打开通达信，长按 K 线调出十字光标。\n"
                        + "3. 分别点击浮窗中的“捕获止损”和“捕获买入”；先读页面元素，识别不到时自动使用无障碍截图 OCR 兜底。\n"
                        + "4. 核对两个价格后，查看实时计算的 2R 卖出价和可用仓位。\n"
                        + "5. 点击浮窗右上角“复制”，即可得到包含股票名称、代码、止损价、买入价和买入日期的记录。\n\n"
                        + "若提示无法识别，点击浮窗右下角“诊断”，再回本页查看元素结果；识别不到时可改用手动输入。",
                14, Ui.MUTED);
        helpCard.addView(steps, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        Button copyDiagnostics = Ui.button(this, "复制完整诊断结果", false);
        copyDiagnostics.setOnClickListener(view -> copyDiagnostics());
        helpCard.addView(copyDiagnostics, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, this));

        diagnostics = Ui.text(this, "暂无诊断结果", 12, Ui.MUTED);
        diagnostics.setTextIsSelectable(true);
        helpCard.addView(diagnostics, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 14, this));

        headerOcr = Ui.text(this, "标题区识别：暂无", 12, Ui.MUTED);
        headerOcr.setTextIsSelectable(true);
        helpCard.addView(headerOcr, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));

        TextView privacy = Ui.text(this,
                "说明：悬浮窗通过系统“显示在其他应用上层”权限实现，价格监控由独立前台服务运行，二者都不需要无障碍。"
                        + "无障碍服务仅在点击捕获按钮时读取通达信页面元素；元素识别失败时使用无障碍截图做本地 OCR 识别，"
                        + "截图仅在内存中处理、不保存。价格监控仅在勾选后联网获取腾讯行情。",
                12, Ui.MUTED);
        content.addView(privacy, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 20, this));

        setContentView(scroll);
    }

    /** 手动输入：不开无障碍也能完成 2R 计算，并可为价格监控提供股票代码。 */
    private LinearLayout buildManualCard() {
        LinearLayout manualCard = card();
        manualCard.addView(Ui.bold(this, "手动输入（无需无障碍）", 16, Ui.WHITE));
        manualCard.addView(Ui.text(this,
                "不开无障碍也能用：手动录入价格即可计算 2R，悬浮窗与价格监控也照常工作。",
                12, Ui.MUTED), Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));

        EditText nameInput = manualInput(manualCard, "股票名称（可选）",
                preferences.getString(State.KEY_NAME, ""), false);
        EditText codeInput = manualInput(manualCard, "股票代码（可选，6 位，用于价格监控）",
                preferences.getString(State.KEY_CODE, ""), false);
        EditText stopInput = manualInput(manualCard, "止损价",
                preferences.getString(State.KEY_STOP, ""), true);
        EditText buyInput = manualInput(manualCard, "买入价",
                preferences.getString(State.KEY_BUY, ""), true);

        Button save = Ui.button(this, "保存并计算", true);
        save.setOnClickListener(view ->
                saveManualInput(nameInput, codeInput, stopInput, buyInput));
        manualCard.addView(save, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 10, this));
        return manualCard;
    }

    private EditText manualInput(LinearLayout parent, String hint, String value, boolean numeric) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(15);
        input.setTextColor(Ui.WHITE);
        input.setHint(hint);
        input.setHintTextColor(Ui.MUTED);
        if (numeric) {
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        }
        input.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        input.setBackground(Ui.outlined(Ui.BUTTON, Color.rgb(43, 53, 62), 10, this));
        input.setText(value);
        parent.addView(input, Ui.params(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 42), 8, this));
        return input;
    }

    private void saveManualInput(EditText nameInput, EditText codeInput,
                                 EditText stopInput, EditText buyInput) {
        String stop = stopInput.getText().toString().trim();
        String buy = buyInput.getText().toString().trim();
        String code = codeInput.getText().toString().trim();
        if (!isValidPrice(stop) || !isValidPrice(buy)) {
            Toast.makeText(this, "止损价和买入价需为有效数字", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!code.isEmpty() && code.length() != 6) {
            Toast.makeText(this, "股票代码须为 6 位", Toast.LENGTH_SHORT).show();
            return;
        }
        preferences.edit()
                .putString(State.KEY_NAME, nameInput.getText().toString().trim())
                .putString(State.KEY_CODE, code)
                .putString(State.KEY_STOP, stop)
                .putString(State.KEY_BUY, buy)
                .putString(State.KEY_BUY_DATE, LocalDate.now().toString())
                .putString(State.KEY_MESSAGE, "手动输入已保存")
                .apply();
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        refreshState();
    }

    private boolean isValidPrice(String value) {
        if (value.isEmpty()) {
            // 允许先只填一个价格，另一个稍后补。
            return true;
        }
        try {
            return Double.parseDouble(value) > 0;
        } catch (NumberFormatException error) {
            return false;
        }
    }

    private LinearLayout card() {
        LinearLayout card = Ui.vertical(this);
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 18),
                Ui.dp(this, 18), Ui.dp(this, 18));
        card.setBackground(Ui.outlined(Ui.CARD, Color.rgb(43, 53, 62), 16, this));
        return card;
    }

    private float maxLossPercent() {
        return preferences.getFloat(State.KEY_MAX_LOSS_PERCENT,
                (float) RiskCalculator.DEFAULT_MAX_LOSS_PERCENT);
    }

    private String formatMaxLoss() {
        String value = String.valueOf(maxLossPercent());
        return value.endsWith(".0") ? value.substring(0, value.length() - 2) : value;
    }

    private void saveMaxLossPercent() {
        String raw = maxLossInput.getText().toString().trim();
        double value;
        try {
            value = Double.parseDouble(raw);
        } catch (NumberFormatException error) {
            Toast.makeText(this, "请输入 0~100 之间的数字", Toast.LENGTH_SHORT).show();
            return;
        }
        if (value <= 0 || value > 100) {
            Toast.makeText(this, "最大亏损比例需在 0~100 之间", Toast.LENGTH_SHORT).show();
            return;
        }
        preferences.edit().putFloat(State.KEY_MAX_LOSS_PERCENT, (float) value).apply();
        Toast.makeText(this, "已保存：单笔最大亏损 " + formatMaxLoss() + "%", Toast.LENGTH_SHORT)
                .show();
        refreshState();
    }

    // ---------- 价格监控清单 ----------

    private void addAlertFromCapture() {
        String name = preferences.getString(State.KEY_NAME, "");
        String code = preferences.getString(State.KEY_CODE, "");
        if (name.isEmpty() && code.isEmpty()) {
            Toast.makeText(this, "请先在通达信中捕获股票", Toast.LENGTH_SHORT).show();
            return;
        }
        String buy = preferences.getString(State.KEY_BUY, "");
        double defaultPrice;
        try {
            defaultPrice = Double.parseDouble(buy);
        } catch (NumberFormatException error) {
            defaultPrice = 0;
        }

        // 根据已捕获的止损价 / 买入价，把关键指标预填到备注里。
        StringBuilder note = new StringBuilder();
        String stop = preferences.getString(State.KEY_STOP, "");
        if (!stop.isEmpty()) {
            note.append("止损 ").append(stop).append("\n");
        }
        if (!stop.isEmpty() && !buy.isEmpty()) {
            try {
                RiskCalculator.Calculation calc = RiskCalculator.calculate(
                        stop, buy, maxLossPercent());
                note.append("2R卖出 ").append(calc.target).append("\n");
                note.append("1R保本 ").append(calc.breakEven).append("\n");
                note.append("可用仓位 ").append(calc.positionPercent).append("%");
            } catch (IllegalArgumentException ignored) {
                // 止损价 ≥ 买入价或格式异常，跳过 2R 相关字段，只保留已知价格。
            }
        }
        String savedNote = note.toString();

        AlertItem item = new AlertItem(name, code, defaultPrice,
                AlertItem.DIR_ABOVE, false, savedNote);
        editAlertItem(item, true);
    }

    private void addBlankAlert() {
        AlertItem item = new AlertItem("", "", 0, AlertItem.DIR_ABOVE, false, "");
        editAlertItem(item, true);
    }

    private void editAlertItem(AlertItem item, boolean isNew) {
        LinearLayout container = Ui.vertical(this);
        container.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, 16), Ui.dp(this, 10));

        EditText nameInput = labeledEdit(container, "股票名称", 180);
        nameInput.setText(item.name);

        EditText codeInput = labeledEdit(container, "股票代码（6 位）", 180);
        codeInput.setText(item.code);

        EditText priceInput = labeledEdit(container, "目标价", 180);
        priceInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        if (item.targetPrice > 0) {
            priceInput.setText(String.valueOf(item.targetPrice));
        }

        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setGravity(Gravity.CENTER_VERTICAL);
        dirRow.addView(Ui.text(this, "触发方向  ", 14, Ui.MUTED));
        CheckBox aboveBox = new CheckBox(this);
        aboveBox.setText("≥ 目标价");
        aboveBox.setTextColor(Ui.WHITE);
        aboveBox.setChecked(AlertItem.DIR_ABOVE.equals(item.direction));
        CheckBox belowBox = new CheckBox(this);
        belowBox.setText("≤ 目标价");
        belowBox.setTextColor(Ui.WHITE);
        belowBox.setChecked(AlertItem.DIR_BELOW.equals(item.direction));
        aboveBox.setOnCheckedChangeListener((buttonView, checked) -> {
            if (checked) {
                belowBox.setChecked(false);
            }
        });
        belowBox.setOnCheckedChangeListener((buttonView, checked) -> {
            if (checked) {
                aboveBox.setChecked(false);
            }
        });
        dirRow.addView(aboveBox);
        dirRow.addView(belowBox);
        container.addView(dirRow);

        LinearLayout enabledRow = new LinearLayout(this);
        enabledRow.setGravity(Gravity.CENTER_VERTICAL);
        enabledRow.addView(Ui.text(this, "勾选监控  ", 14, Ui.MUTED));
        CheckBox enabledBox = new CheckBox(this);
        enabledBox.setText("实时监控（勾选后联网轮询）");
        enabledBox.setTextColor(Ui.WHITE);
        enabledBox.setChecked(item.enabled);
        enabledRow.addView(enabledBox);
        container.addView(enabledRow);

        EditText noteInput = labeledEdit(container, "备注", 180);
        noteInput.setText(item.note);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(isNew ? "新增监控条目" : "编辑监控条目")
                .setView(container)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    String newName = nameInput.getText().toString().trim();
                    String newCode = codeInput.getText().toString().trim();
                    double newPrice;
                    try {
                        newPrice = Double.parseDouble(priceInput.getText().toString().trim());
                    } catch (NumberFormatException error) {
                        Toast.makeText(this, "目标价格式无效", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (newCode.length() != 6) {
                        Toast.makeText(this, "股票代码须为 6 位", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String newDir = aboveBox.isChecked()
                            ? AlertItem.DIR_ABOVE : AlertItem.DIR_BELOW;
                    String newNote = noteInput.getText().toString().trim();
                    boolean newEnabled = enabledBox.isChecked();
                    AlertItem saved = new AlertItem(
                            item.id, newName, newCode, newPrice, newDir,
                            newEnabled, newNote, item.createdAt);
                    saveAlertItem(saved, isNew);
                    if (newEnabled) {
                        requestNotificationsIfNeeded();
                    }
                    refreshState();
                });
        builder.show();
    }

    private EditText labeledEdit(LinearLayout container, String label, int inputMinHeight) {
        TextView labelView = Ui.text(this, label, 14, Ui.MUTED);
        container.addView(labelView);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(15);
        input.setTextColor(Ui.WHITE);
        input.setPadding(Ui.dp(this, 10), Ui.dp(this, 6),
                Ui.dp(this, 10), Ui.dp(this, 6));
        input.setBackground(Ui.outlined(Ui.BUTTON, Color.rgb(43, 53, 62), 8, this));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, 4);
        params.bottomMargin = Ui.dp(this, 12);
        container.addView(input, params);
        return input;
    }

    private void saveAlertItem(AlertItem item, boolean isNew) {
        List<AlertItem> items = AlertItem.parse(
                preferences.getString(State.KEY_ALERTS, ""));
        if (isNew) {
            items.add(item);
        } else {
            int index = -1;
            for (int i = 0; i < items.size(); i++) {
                if (item.id.equals(items.get(i).id)) {
                    index = i;
                    break;
                }
            }
            if (index >= 0) {
                items.set(index, item);
            } else {
                items.add(item);
            }
        }
        preferences.edit().putString(State.KEY_ALERTS, AlertItem.serialize(items))
                .apply();
        MonitorService.sync(this);
        RelaySync.syncAsync(this);
    }

    private void deleteAlertItem(AlertItem item) {
        List<AlertItem> items = AlertItem.parse(
                preferences.getString(State.KEY_ALERTS, ""));
        List<AlertItem> kept = new ArrayList<>();
        for (AlertItem existing : items) {
            if (!existing.id.equals(item.id)) {
                kept.add(existing);
            }
        }
        preferences.edit().putString(State.KEY_ALERTS, AlertItem.serialize(kept))
                .apply();
        MonitorService.sync(this);
        RelaySync.syncAsync(this);
        refreshState();
    }

    private void renderAlertList() {
        if (alertList == null) {
            return;
        }
        alertList.removeAllViews();
        List<AlertItem> items = AlertItem.parse(
                preferences.getString(State.KEY_ALERTS, ""));
        if (items.isEmpty()) {
            TextView empty = Ui.text(this,
                    "暂无监控条目。先在通达信中捕获股票，再点击“＋ 从已捕获股票添加”。",
                    13, Ui.MUTED);
            alertList.addView(empty);
            return;
        }
        for (AlertItem item : items) {
            alertList.addView(buildAlertRow(item), Ui.params(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 6, this));
        }
    }

    private View buildAlertRow(AlertItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.outlined(Ui.BUTTON, Color.rgb(43, 53, 62), 10, this));
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));

        CheckBox checkBox = new CheckBox(this);
        checkBox.setChecked(item.enabled);
        checkBox.setOnCheckedChangeListener((buttonView, checked) -> {
            saveAlertItem(item.withEnabled(checked), false);
            if (checked) {
                requestNotificationsIfNeeded();
            }
            refreshState();
        });
        row.addView(checkBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout mid = Ui.vertical(this);
        mid.setGravity(Gravity.CENTER_VERTICAL);

        String cond = AlertItem.DIR_ABOVE.equals(item.direction) ? "≥" : "≤";
        boolean fiveMinMode = preferences.getBoolean(
                State.KEY_FIVE_MIN_CLOSE_ONLY, false);
        String modeSuffix = fiveMinMode && item.enabled ? "  · 5分K收盘判断" : "";
        TextView title = Ui.text(this,
                item.display() + "   目标 " + cond + " " + item.targetPrice + modeSuffix,
                14, item.enabled ? Ui.WHITE : Ui.MUTED);
        mid.addView(title);

        if (!item.note.isEmpty()) {
            TextView note = Ui.text(this, item.note, 12, Ui.MUTED);
            mid.addView(note);
        }

        row.addView(mid, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        TextView editBtn = Ui.text(this, "编辑", 13, Ui.ACCENT);
        editBtn.setPadding(Ui.dp(this, 8), 0, 0, 0);
        editBtn.setOnClickListener(view -> editAlertItem(item, false));
        row.addView(editBtn);

        TextView delBtn = Ui.text(this, "删除", 13, Ui.DANGER);
        delBtn.setPadding(Ui.dp(this, 10), 0, 0, 0);
        delBtn.setOnClickListener(view -> new AlertDialog.Builder(this)
                .setTitle("删除监控")
                .setMessage("确定删除 " + item.display() + " 吗？")
                .setPositiveButton("删除", (d, w) -> deleteAlertItem(item))
                .setNegativeButton("取消", null)
                .show());
        row.addView(delBtn);

        row.setOnClickListener(view -> editAlertItem(item, false));
        return row;
    }

    private void requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                        REQUEST_POST_NOTIFICATIONS);
            }
        }
        AlertMonitor.ensureChannel(this);
    }

    private void copyDiagnostics() {
        String value = preferences.getString(State.KEY_DIAGNOSTICS, "");
        String headerText = preferences.getString(State.KEY_HEADER_TEXT, "");
        if (value.isEmpty() && headerText.isEmpty()) {
            Toast.makeText(this, "请先在通达信十字光标页面执行诊断", Toast.LENGTH_LONG).show();
            return;
        }
        StringBuilder report = new StringBuilder();
        if (!value.isEmpty()) {
            report.append(value);
        }
        if (!headerText.isEmpty()) {
            if (report.length() > 0) {
                report.append("\n\n");
            }
            report.append("标题区 OCR 原文：\n").append(headerText);
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("通达信页面元素诊断", report.toString()));
        Toast.makeText(this, "完整诊断结果已复制", Toast.LENGTH_SHORT).show();
    }

    private void exportBacktest() {
        List<BacktestLog.Entry> entries = BacktestLog.parse(
                preferences.getString(State.KEY_BACKTEST_LOG, ""));
        String name = preferences.getString(State.KEY_NAME, "");
        String code = preferences.getString(State.KEY_CODE, "");
        String text = BacktestLog.export(entries, name, code);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("回测记录", text));
        Toast.makeText(this, "回测记录已复制到剪贴板", Toast.LENGTH_SHORT).show();
    }

    private void undoBacktest() {
        List<BacktestLog.Entry> entries = BacktestLog.parse(
                preferences.getString(State.KEY_BACKTEST_LOG, ""));
        if (entries.isEmpty()) {
            Toast.makeText(this, "暂无回测记录", Toast.LENGTH_SHORT).show();
            return;
        }
        entries.remove(entries.size() - 1);
        preferences.edit().putString(State.KEY_BACKTEST_LOG,
                BacktestLog.serialize(entries)).apply();
        Toast.makeText(this, "已撤销上一笔", Toast.LENGTH_SHORT).show();
        refreshState();
    }

    private void toggleOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先允许“显示在其他应用上层”", Toast.LENGTH_LONG).show();
            openOverlaySettings();
            return;
        }
        sendControl(State.ACTION_TOGGLE);
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException error) {
            Toast.makeText(this, "无法打开悬浮窗权限设置，请手动进入系统设置", Toast.LENGTH_LONG).show();
        }
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException error) {
            Toast.makeText(this, "无法打开系统无障碍设置，请手动进入系统设置", Toast.LENGTH_LONG).show();
        }
    }

    private void sendControl(String action) {
        Intent intent = new Intent(this, ControlReceiver.class);
        intent.setAction(action);
        sendBroadcast(intent);
        handler.postDelayed(this::refreshState, 150);
    }

    private boolean isAccessibilityEnabled() {
        ComponentName expected = new ComponentName(this, CrosshairAccessibilityService.class);
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) {
            return false;
        }
        for (String component : enabled.split(":")) {
            ComponentName name = ComponentName.unflattenFromString(component);
            if (expected.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private void refreshState() {
        if (serviceStatus == null) {
            return;
        }
        boolean enabled = isAccessibilityEnabled();
        boolean running = CrosshairAccessibilityService.isRunning();
        serviceStatus.setText(enabled
                ? (running ? "● 自动识别已就绪（元素优先，失败时 OCR 兜底）"
                        : "● 无障碍已授权，等待系统连接")
                : "○ 未启用自动识别；手动输入、悬浮窗、价格监控均可正常使用");
        serviceStatus.setTextColor(enabled ? Ui.ACCENT : Ui.MUTED);

        boolean canDraw = Settings.canDrawOverlays(this);
        overlayStatus.setText(canDraw
                ? "● 悬浮窗权限已授权"
                : "○ 未授予悬浮窗权限，浮窗无法显示");
        overlayStatus.setTextColor(canDraw ? Ui.ACCENT : Ui.DANGER);
        overlayPermissionButton.setVisibility(canDraw ? View.GONE : View.VISIBLE);

        boolean visible = preferences.getBoolean(State.KEY_VISIBLE, true);
        overlayButton.setText(visible ? "隐藏悬浮窗" : "显示悬浮窗");

        String stop = preferences.getString(State.KEY_STOP, "");
        String buy = preferences.getString(State.KEY_BUY, "");
        String name = preferences.getString(State.KEY_NAME, "");
        String code = preferences.getString(State.KEY_CODE, "");
        String message = preferences.getString(State.KEY_MESSAGE, "尚未捕获完整价格");
        String packageName = preferences.getString(State.KEY_PACKAGE, "");
        String stockLine = name.isEmpty() && code.isEmpty()
                ? "" : name + (name.isEmpty() || code.isEmpty() ? "" : " ") + code + "\n";
        foregroundPackage.setText(packageName.isEmpty()
                ? "前台应用：等待识别" : "最近前台包名：" + packageName);

        if (!stop.isEmpty() && !buy.isEmpty()) {
            try {
                RiskCalculator.Calculation result =
                        RiskCalculator.calculate(stop, buy, maxLossPercent());
                quote.setText(result.target);
                quote.setTextColor(Ui.ACCENT);
                boolean overAllIn = Double.parseDouble(result.positionPercent) > 100;
                String positionLine = "可用仓位 " + result.positionPercent + "%"
                        + (overAllIn
                        ? "（超出可用资金）"
                        : "（单笔最大亏损 " + formatMaxLoss() + "%）");
                detail.setText(stockLine + "止损 " + result.stop + "  ·  买入 " + result.buy
                        + "\n每股风险 " + result.risk + "  ·  2R 收益 " + result.profit
                        + "\n" + positionLine
                        + "\n" + message);
            } catch (IllegalArgumentException error) {
                quote.setText("--");
                quote.setTextColor(Ui.DANGER);
                detail.setText(stockLine + "止损 " + stop + "  ·  买入 " + buy
                        + "\n" + error.getMessage());
            }
        } else {
            quote.setText("--");
            quote.setTextColor(Ui.ACCENT);
            detail.setText(stockLine + (stop.isEmpty() ? "止损 --" : "止损 " + stop)
                    + "  ·  " + (buy.isEmpty() ? "买入 --" : "买入 " + buy)
                    + "\n" + message);
        }

        String diagnosticText = preferences.getString(State.KEY_DIAGNOSTICS, "");
        diagnostics.setText(diagnosticText.isEmpty() ? "暂无诊断结果" : diagnosticText);
        String headerText = preferences.getString(State.KEY_HEADER_TEXT, "");
        headerOcr.setText(headerText.isEmpty()
                ? "标题区识别：暂无" : "标题区识别原文：\n" + headerText);

        boolean backtestMode = BacktestLog.MODE_BACKTEST.equals(
                preferences.getString(State.KEY_MODE, BacktestLog.MODE_COMPUTE));
        modeButton.setText(backtestMode
                ? "当前：回测模式（点按切回计算）" : "当前：计算模式（点按切回回测）");
        List<BacktestLog.Entry> entries = BacktestLog.parse(
                preferences.getString(State.KEY_BACKTEST_LOG, ""));
        BacktestLog.Stats stats = BacktestLog.stats(entries, name, code);
        String scope = name.isEmpty() && code.isEmpty() ? "全部记录" : "当前股票";
        backtestStats.setText(scope + " · 已记录 " + stats.count + " 笔 · 胜率 "
                + stats.winRate + "% · 总R " + stats.totalR
                + " · 平均R " + stats.averageR);
        backtestList.setText(entries.isEmpty()
                ? "暂无回测记录" : BacktestLog.export(entries, name, code));

        renderAlertList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MonitorService.sync(this);
        OverlayService.sync(this);
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }
}
