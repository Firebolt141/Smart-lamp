package com.lampbridge;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The Sinric Pro connection and background permission. */
public class SettingsActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Ui ui;
    private TextView status, background, error;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            boolean connected = BridgeService.status.startsWith("Connected");
            status.setText("\u25cf " + BridgeService.status);
            status.setTextColor(connected ? Ui.GOOD : Ui.MUTED);
            boolean allowed = getSystemService(PowerManager.class)
                    .isIgnoringBatteryOptimizations(getPackageName());
            background.setText(allowed ? "Background running is allowed"
                    : "Allow running in background");
            background.setEnabled(!allowed);
            background.setAlpha(allowed ? 0.6f : 1f);
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new Ui(this);
        LinearLayout root = ui.page();

        TextView back = ui.heading("←  Settings", 21);
        back.setPadding(0, ui.dp(8), 0, ui.dp(8));
        back.setOnClickListener(v -> finish());
        root.addView(back);

        SharedPreferences prefs = BridgeService.settings(this);
        LinearLayout google = ui.card(root);
        google.addView(ui.heading("Google Assistant (Sinric Pro)", 16));
        status = ui.text("", 13, Ui.MUTED);
        google.addView(status);
        error = ui.text("", 13, Ui.ACCENT);
        EditText deviceId = field(google, R.id.device_id, Targets.FIRST_LABEL,
                prefs.getString("deviceId", ""), false);
        EditText ringId = field(google, R.id.ring_id, Targets.SECOND_LABEL,
                prefs.getString("ringId", ""), false);
        EditText appKey = field(google, R.id.app_key, "App Key", prefs.getString("appKey", ""), true);
        EditText appSecret = field(google, R.id.app_secret, "App Secret", prefs.getString("appSecret", ""), true);
        TextView reveal = ui.text("Show keys", 13, Ui.ACCENT);
        reveal.setPadding(0, ui.dp(12), 0, ui.dp(4));
        reveal.setOnClickListener(v -> {
            boolean show = appSecret.getTransformationMethod() != null;
            for (EditText field : new EditText[] {appKey, appSecret}) {
                field.setTransformationMethod(
                        show ? null : PasswordTransformationMethod.getInstance());
            }
            reveal.setText(show ? "Hide keys" : "Show keys");
        });
        google.addView(reveal);
        google.addView(error);
        google.addView(ui.button("Save and connect", true, v -> {
            String id = value(deviceId), key = value(appKey), secret = value(appSecret);
            if (id.isEmpty() || key.isEmpty() || secret.isEmpty()) {
                error.setText("Fill in the Device ID, App Key and App Secret");
                return;
            }
            error.setText("");
            prefs.edit().putString("deviceId", id).putString("ringId", value(ringId))
                    .putString("appKey", key).putString("appSecret", secret)
                    .putBoolean("enabled", true).apply();
            BridgeService.start(this, true);
        }), ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        google.addView(ui.button("Disconnect", false, v -> {
            prefs.edit().putBoolean("enabled", false).apply();
            stopService(new Intent(this, BridgeService.class));
        }), ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 10));

        Targets.addSettings(this, ui, root, prefs);

        LinearLayout phone = ui.card(root);
        phone.addView(ui.heading("This phone", 16));
        phone.addView(ui.text("Keep it near the light, with Bluetooth and internet on.",
                13, Ui.MUTED));
        background = ui.button("", false, v -> askBackground());
        phone.addView(background, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 12));
    }

    @Override
    protected void onResume() {
        super.onResume();
        BridgeService.start(this, false);
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @SuppressLint("BatteryLife")
    private void askBackground() {
        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName())));
    }

    static String value(EditText field) {
        return field.getText().toString().trim();
    }

    EditText field(LinearLayout parent, int id, String label, String current, boolean secret) {
        TextView caption = ui.text(label, 12.5f, Ui.MUTED);
        caption.setPadding(0, ui.dp(14), 0, ui.dp(6));
        caption.setLabelFor(id);
        parent.addView(caption);
        EditText field = new EditText(this);
        field.setId(id); // keeps typed text on rotation
        field.setText(current);
        field.setSingleLine(true);
        field.setTextSize(14);
        field.setTextColor(Ui.TEXT);
        field.setBackground(ui.rounded(Ui.RAISED, 12));
        field.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
        parent.addView(field, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 0));
        return field;
    }
}
