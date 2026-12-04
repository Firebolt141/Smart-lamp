package com.lampbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;

/** Which lights this build controls: a Bluetooth ceiling light and a Tapo bulb. */
final class Targets {
    static final String FIRST_LABEL = "Ceiling light Device ID";
    static final String SECOND_LABEL = "Tapo Device ID (optional)";

    private Targets() { }

    /** Sinric Pro device ID -> light, from the saved settings. */
    static Map<String, Sinric.Target> build(Context context, SharedPreferences prefs) {
        Radio radio = Radio.get(context);
        Map<String, Sinric.Target> map = new LinkedHashMap<>();
        map.put(prefs.getString("deviceId", ""), new LampTarget(radio.state, radio::ready));
        String tapo = prefs.getString("ringId", "");
        if (!tapo.isEmpty()) map.put(tapo, new TapoTarget(Tapo.get(context)));
        return map;
    }

    /** The Tapo's address and the TP-Link login, typed on the phone and kept only there. */
    static void addSettings(SettingsActivity screen, Ui ui, LinearLayout root,
            SharedPreferences prefs) {
        LinearLayout range = ui.card(root);
        range.addView(ui.heading("Ceiling light colours", 16));
        range.addView(ui.text("The warmest and coolest white it can make, in kelvin. Check the box"
                + " or the product page. This makes the same number look the same on both lights.",
                13, Ui.MUTED));
        android.content.SharedPreferences lamp = screen.getSharedPreferences("lamp",
                android.content.Context.MODE_PRIVATE);
        android.widget.EditText warm = screen.field(range, R.id.warm_k, "Warmest (K)",
                String.valueOf(lamp.getInt("warmK", LampState.WARMEST_K)), false);
        android.widget.EditText cool = screen.field(range, R.id.cool_k, "Coolest (K)",
                String.valueOf(lamp.getInt("coolK", LampState.COOLEST_K)), false);
        warm.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        cool.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        range.addView(ui.button("Save colours", true, v -> {
            try {
                int w = Integer.parseInt(SettingsActivity.value(warm));
                int c = Integer.parseInt(SettingsActivity.value(cool));
                if (w < 1500 || c > 10000 || c <= w) throw new NumberFormatException();
                lamp.edit().putInt("warmK", w).putInt("coolK", c).apply();
                Radio.get(screen).state.configureMixing(true, w, c);
                warm.setError(null);
            } catch (NumberFormatException e) {
                warm.setError("Use something like 2700 and 6500");
            }
        }), ui.margins(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 12));

        LinearLayout card = ui.card(root);
        card.addView(ui.heading("Tapo bulb (on your network)", 16));
        card.addView(ui.text("Your TP-Link login is kept on this phone only.", 13, Ui.MUTED));
        android.widget.EditText host = screen.field(card, R.id.tapo_host, "Bulb IP address",
                prefs.getString("tapoHost", Defaults.TAPO_IP), false);
        android.widget.EditText email = screen.field(card, R.id.tapo_email, "TP-Link e-mail",
                prefs.getString("tapoEmail", ""), false);
        android.widget.EditText password = screen.field(card, R.id.tapo_pass, "TP-Link password",
                prefs.getString("tapoPass", ""), true);
        TextView result = ui.text("", 13, Ui.MUTED);
        result.setPadding(0, ui.dp(10), 0, 0);
        card.addView(result);
        card.addView(ui.button("Save and test", true, v -> {
            prefs.edit().putString("tapoHost", SettingsActivity.value(host))
                    .putString("tapoEmail", SettingsActivity.value(email))
                    .putString("tapoPass", SettingsActivity.value(password)).apply();
            result.setText("Checking...");
            new Thread(() -> {
                String text = Tapo.get(screen).check();
                screen.runOnUiThread(() -> result.setText(text));
            }).start();
        }), ui.margins(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 12));
    }
}
