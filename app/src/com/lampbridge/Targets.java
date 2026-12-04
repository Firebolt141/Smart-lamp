package com.lampbridge;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import java.util.LinkedHashMap;
import java.util.Map;

/** Which lights this build controls: a ceiling light and its ring. */
final class Targets {
    static final String FIRST_LABEL = "Main light Device ID";
    static final String SECOND_LABEL = "Ring light Device ID (optional)";

    private Targets() { }

    /** Sinric Pro device ID -> light, from the saved settings. */
    static Map<String, Sinric.Target> build(Context context, SharedPreferences prefs) {
        Radio radio = Radio.get(context);
        Map<String, Sinric.Target> map = new LinkedHashMap<>();
        map.put(prefs.getString("deviceId", ""), new LampTarget(radio.state, radio::ready));
        String ring = prefs.getString("ringId", "");
        if (!ring.isEmpty()) map.put(ring, new RingTarget(radio.state, radio::ready));
        return map;
    }

    /** Extra settings for this build; none here. */
    static void addSettings(SettingsActivity screen, Ui ui, LinearLayout root,
            SharedPreferences prefs) { }
}
