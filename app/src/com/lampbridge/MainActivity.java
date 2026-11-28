package com.lampbridge;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Home screen: the light itself. */
public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Ui ui;
    private Radio radio;
    private LampView picture;
    private TextView status, mainTile, ringTile, brightnessValue, colourValue;
    private LinearLayout levels;
    private Runnable unsent;
    private TextView[] presetViews;
    private SeekBar brightness, warmth;
    private boolean dragging;

    /** Redraws from the shared state, so Google Assistant's changes show up too. */
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        seedSettings();
        ui = new Ui(this);
        radio = Radio.get(this);
        LinearLayout root = ui.page();

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setBackground(ui.rounded(Ui.CARD, 14));
        logo.setClipToOutline(true);
        logo.setScaleX(1f);
        header.addView(logo, new LinearLayout.LayoutParams(ui.dp(50), ui.dp(50)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        titles.addView(ui.heading("Lamp Bridge", 21));
        status = ui.text("", 12.5f, Ui.MUTED);
        titles.addView(status);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView settings = new ImageView(this);
        settings.setImageResource(R.drawable.ic_settings);
        settings.setBackground(ui.rounded(Ui.CARD, 14));
        settings.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
        settings.setContentDescription("Settings");
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        root.addView(header);

        picture = new LampView(this);
        picture.setContentDescription("Switch the main light");
        picture.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            toggleMain();
        });
        root.addView(picture, ui.margins(ui.dp(250), 10));

        LinearLayout tiles = new LinearLayout(this);
        mainTile = ui.button("", false, v -> toggleMain());
        ringTile = ui.button("", false, v -> {
            radio.state.setRing(!radio.state.isRingOn());
            render();
        });
        tiles.addView(mainTile, side(0, 6));
        tiles.addView(ringTile, side(6, 0));
        root.addView(tiles, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 6));

        levels = ui.card(root);
        LinearLayout title = new LinearLayout(this);
        title.addView(ui.heading("Brightness", 15), new LinearLayout.LayoutParams(0, -2, 1));
        brightnessValue = ui.text("", 14, Ui.MUTED);
        title.addView(brightnessValue);
        levels.addView(title);
        brightness = slider(levels, LampState.MIN_BRIGHTNESS, 100, false,
                radio.state::setBrightness);
        LinearLayout colourTitle = new LinearLayout(this);
        colourTitle.setPadding(0, ui.dp(14), 0, 0);
        colourTitle.addView(ui.heading("Colour", 15), new LinearLayout.LayoutParams(0, -2, 1));
        colourValue = ui.text("", 14, Ui.MUTED);
        colourTitle.addView(colourValue);
        levels.addView(colourTitle);
        warmth = slider(levels, LampState.WARMEST_K, LampState.COOLEST_K, true,
                radio.state::setKelvin);

        LinearLayout presets = new LinearLayout(this);
        presets.addView(preset("Warm", 0, LampState.WARMEST_K), side(0, 4));
        presets.addView(preset("Neutral", 0, 4600), side(4, 4));
        presets.addView(preset("Cool", 0, LampState.COOLEST_K), side(4, 4));
        presets.addView(preset("Night", LampState.MIN_BRIGHTNESS, LampState.WARMEST_K),
                side(4, 0));
        root.addView(presets, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 14));
        presetViews = new TextView[presets.getChildCount()];
        for (int i = 0; i < presetViews.length; i++) presetViews[i] = (TextView) presets.getChildAt(i);

        requestPermissions(new String[] {Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
    }

    /** Fills settings from the values built into the app, without overwriting typed ones. */
    private void seedSettings() {
        SharedPreferences prefs = BridgeService.settings(this);
        if (!prefs.contains("appSecret") && !Defaults.APP_SECRET.isEmpty()) {
            prefs.edit().putString("deviceId", Defaults.DEVICE_ID)
                    .putString("ringId", Defaults.RING_ID).putString("appKey", Defaults.APP_KEY)
                    .putString("appSecret", Defaults.APP_SECRET).putBoolean("enabled", true).apply();
        }
        if (!prefs.contains("ringId") && !Defaults.RING_ID.isEmpty()) {
            prefs.edit().putString("ringId", Defaults.RING_ID).apply();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        BridgeService.start(this, false);
        radio.reserve();
        handler.post(refresh);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        BridgeService.start(this, false);
        radio.reserve();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    private void toggleMain() {
        radio.state.setPower(!radio.state.isOn());
        render();
    }

    private void render() {
        LampState state = radio.state;
        picture.show(state.isOn(), state.isRingOn(), state.brightness(), state.kelvin());
        tile(mainTile, "Main light", state.isOn());
        tile(ringTile, "Ring light", state.isRingOn());
        if (!dragging) {
            brightness.setProgress(state.brightness());
            warmth.setProgress(state.kelvin());
            brightnessValue.setText(state.brightness() + "%");
            colourValue.setText(colourName(state.kelvin()));
        }
        levels.setAlpha(state.isOn() ? 1f : 0.6f);
        highlightPreset(state);
        String problem = radio.ready() ? radio.problem
                : "Turn Bluetooth on and allow Nearby devices";
        String link = BridgeService.status;
        boolean connected = link.startsWith("Connected");
        status.setText(problem != null ? problem
                : connected ? "● Google Assistant ready" : link);
        status.setTextColor(problem != null ? Ui.ACCENT : connected ? Ui.GOOD : Ui.MUTED);
    }

    private void tile(TextView tile, String name, boolean on) {
        /* Only restyle on a change, or the touch ripple is cut off twice a second. */
        if (Boolean.valueOf(on).equals(tile.getTag())) return;
        tile.setTag(on);
        tile.setText(name + (on ? "\nOn" : "\nOff"));
        tile.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
        tile.setBackground(ui.pressable(on ? Ui.ACCENT : Ui.CARD, 20));
        tile.setPadding(0, ui.dp(16), 0, ui.dp(16));
    }

    private LinearLayout.LayoutParams side(int left, int right) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(ui.dp(left), 0, ui.dp(right), 0);
        return params;
    }

    private TextView preset(String name, int level, int kelvin) {
        TextView view = ui.button(name, false, v -> {
            if (level > 0) radio.state.setLevels(level, kelvin);
            else radio.state.setKelvin(kelvin);
            render();
        });
        view.setTextSize(13.5f);
        view.setPadding(0, ui.dp(14), 0, ui.dp(14));
        return view;
    }

    /* Order: Warm, Neutral, Cool, Night. */
    private void highlightPreset(LampState state) {
        int active = -1;
        if (state.isOn()) {
            boolean night = state.brightness() == LampState.MIN_BRIGHTNESS
                    && state.kelvin() == LampState.WARMEST_K;
            if (night) active = 3;
            else if (state.kelvin() == LampState.WARMEST_K) active = 0;
            else if (state.kelvin() == 4600) active = 1;
            else if (state.kelvin() == LampState.COOLEST_K) active = 2;
        }
        for (int i = 0; i < presetViews.length; i++) {
            boolean selected = i == active;
            if (Boolean.valueOf(selected).equals(presetViews[i].getTag())) continue;
            presetViews[i].setTag(selected);
            presetViews[i].setSelected(selected);
            presetViews[i].setTextColor(selected ? Ui.ON_ACCENT : Ui.TEXT);
            presetViews[i].setBackground(ui.pressable(selected ? Ui.ACCENT : Ui.RAISED, 16));
        }
    }

    private static String colourName(int kelvin) {
        String name = kelvin < 3600 ? "Warm" : kelvin <= 5500 ? "Neutral" : "Cool";
        return name + " \u00b7 " + Math.round(kelvin / 100f) * 100 + " K";
    }

    /** A thick slider; the colour one shows warm-to-cool along its track. */
    private SeekBar slider(LinearLayout parent, int min, int max, boolean colours,
            IntConsumer apply) {
        GradientDrawable track = ui.rounded(Ui.RAISED, 15);
        if (colours) {
            track.setColors(new int[] {0xffffa743, 0xffffe9c4, 0xffd6e8ff});
            track.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        }
        Drawable[] parts = colours
                ? new Drawable[] {track}
                : new Drawable[] {track, new ClipDrawable(ui.rounded(Ui.ACCENT, 15),
                        Gravity.START, ClipDrawable.HORIZONTAL)};
        LayerDrawable layers = new LayerDrawable(parts);
        layers.setId(0, android.R.id.background);
        if (!colours) layers.setId(1, android.R.id.progress);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setSize(ui.dp(30), ui.dp(30));
        thumb.setColor(0xffffffff);
        thumb.setStroke(ui.dp(4), Ui.CARD);

        SeekBar bar = new SeekBar(this);
        bar.setMax(max); // before setMin: the default maximum of 100 would clamp it
        bar.setMin(min);
        bar.setMinHeight(ui.dp(30));
        bar.setMaxHeight(ui.dp(30));
        bar.setProgressDrawable(layers);
        bar.setThumb(thumb);
        bar.setThumbTintList((ColorStateList) null);
        bar.setSplitTrack(false);
        bar.setBackground(null);
        bar.setPadding(ui.dp(15), ui.dp(9), ui.dp(15), ui.dp(9));
        bar.setContentDescription(colours ? "Colour" : "Brightness");
        /* Send once on release, so dragging does not queue dozens of broadcasts. */
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (colours) colourValue.setText(colourName(progress));
                else brightnessValue.setText(progress + "%");
                if (unsent != null) handler.removeCallbacks(unsent);
                /* TalkBack and keyboards change the value without a drag. */
                if (!dragging) {
                    unsent = () -> apply.accept(seekBar.getProgress());
                    handler.postDelayed(unsent, 600);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                dragging = false;
                apply.accept(seekBar.getProgress());
                render();
            }
        });
        parent.addView(bar, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        return bar;
    }
}
