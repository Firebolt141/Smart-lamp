package com.lampbridge;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Home screen for the Pixel: the ceiling light and the Tapo bulb, each on its own. */
public class MainActivity extends Activity {
    /** One light as the screen sees it. */
    private interface Light {
        String name();
        int icon();
        boolean isOn();
        int brightness();
        int kelvin();
        int minBrightness();
        int minKelvin();
        int maxKelvin();
        void setPower(boolean on);
        void setBrightness(int percent);
        void setKelvin(int kelvin);
        String note();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Panel> panels = new ArrayList<>();
    private Ui ui;
    private Radio radio;
    private Tapo tapo;
    private TextView status;
    private Light ceiling, bulb;
    private int ticks;

    /** Redraws from the shared state, so Google Assistant's changes show up too. */
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            for (Panel panel : panels) panel.render();
            renderStatus();
            if (ticks++ % 10 == 0) tapo.refresh(); // pick up changes made in the Tapo app
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        seedSettings();
        ui = new Ui(this);
        radio = Radio.get(this);
        tapo = Tapo.get(this);
        LinearLayout root = ui.page();

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setBackground(ui.rounded(Ui.CARD, 14));
        logo.setClipToOutline(true);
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

        ceiling = new Light() {
            final LampState lamp = radio.state;
            public String name() { return "Asuka light"; }
            public int icon() { return R.drawable.ic_ceiling; }
            public boolean isOn() { return lamp.isOn(); }
            public int brightness() { return lamp.brightness(); }
            public int kelvin() { return lamp.kelvin(); }
            public int minBrightness() { return LampState.MIN_BRIGHTNESS; }
            public int minKelvin() { return LampState.WARMEST_K; }
            public int maxKelvin() { return LampState.COOLEST_K; }
            public void setPower(boolean on) { lamp.setPower(on); }
            public void setBrightness(int percent) { lamp.setBrightness(percent); }
            public void setKelvin(int kelvin) { lamp.setKelvin(kelvin); }
            public String note() { return radio.ready() ? radio.problem : "Turn Bluetooth on"; }
        };
        bulb = new Light() {
            public String name() { return "Shota light"; }
            public int icon() { return R.drawable.ic_pendant; }
            public boolean isOn() { return tapo.on; }
            public int brightness() { return tapo.brightness; }
            public int kelvin() { return tapo.kelvin; }
            public int minBrightness() { return 1; }
            public int minKelvin() { return TapoBulb.MIN_KELVIN; }
            public int maxKelvin() { return TapoBulb.MAX_KELVIN; }
            public void setPower(boolean on) { tapo.setPower(on); }
            public void setBrightness(int percent) { tapo.setBrightness(percent); }
            public void setKelvin(int kelvin) { tapo.setKelvin(kelvin); }
            public String note() {
                return tapo.status.equals("Connected") ? null : tapo.status;
            }
        };
        panels.add(new Panel(root, ceiling));
        panels.add(new Panel(root, bulb));

        LinearLayout together = ui.card(root);
        together.addView(ui.heading("Together", 15));
        LinearLayout power = new LinearLayout(this);
        power.addView(ui.button("On", false, v -> setBoth(true)), side(0, 6));
        power.addView(ui.button("Off", false, v -> setBoth(false)), side(6, 0));
        together.addView(power, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 10));
        LinearLayout looks = new LinearLayout(this);
        looks.addView(ui.button("Warm", false, v -> setBothLook(0, LampState.WARMEST_K)),
                side(0, 6));
        looks.addView(ui.button("Neutral", false, v -> setBothLook(0, 4600)), side(6, 0));
        together.addView(looks, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        LinearLayout levels = new LinearLayout(this);
        levels.addView(ui.button("10%", false, v -> setBothLook(10, 0)), side(0, 4));
        levels.addView(ui.button("50%", false, v -> setBothLook(50, 0)), side(4, 4));
        levels.addView(ui.button("100%", false, v -> setBothLook(100, 0)), side(4, 0));
        together.addView(levels, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 8));
        TextView match = ui.text("Same colour temperature", 13, Ui.MUTED);
        match.setPadding(0, ui.dp(14), 0, 0);
        together.addView(match);
        LinearLayout colours = new LinearLayout(this);
        colours.addView(ui.button("Shota Like Asuka", false, v -> {
            bulb.setKelvin(ceiling.kelvin());
            renderAll();
        }), side(0, 6));
        colours.addView(ui.button("Asuka Like Shota", false, v -> {
            ceiling.setKelvin(bulb.kelvin());
            renderAll();
        }), side(6, 0));
        together.addView(colours, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 8));

        requestPermissions(new String[] {Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
    }

    /** Fills settings from the values built into the app, without overwriting typed ones. */
    private void seedSettings() {
        android.content.SharedPreferences prefs = BridgeService.settings(this);
        if (!prefs.contains("appSecret") && !Defaults.APP_SECRET.isEmpty()) {
            prefs.edit().putString("deviceId", Defaults.DEVICE_ID)
                    .putString("ringId", Defaults.RING_ID).putString("appKey", Defaults.APP_KEY)
                    .putString("appSecret", Defaults.APP_SECRET).putBoolean("enabled", true).apply();
        }
        if (!prefs.contains("tapoHost")) {
            prefs.edit().putString("tapoHost", Defaults.TAPO_IP).apply();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        BridgeService.start(this, false);
        radio.reserve();
        ticks = 0;
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        BridgeService.start(this, false);
        radio.reserve();
    }

    private void setBoth(boolean on) {
        ceiling.setPower(on);
        bulb.setPower(on);
        renderAll();
    }

    /** Gives both lights the same brightness and/or colour temperature (0 leaves it alone). */
    private void setBothLook(int percent, int kelvin) {
        for (Light light : new Light[] {ceiling, bulb}) {
            if (percent > 0) light.setBrightness(percent);
            if (kelvin > 0) light.setKelvin(kelvin);
        }
        renderAll();
    }

    private void renderAll() {
        for (Panel panel : panels) panel.render();
    }

    private void renderStatus() {
        String problem = ceiling.note();
        String bulbNote = bulb.note();
        String link = BridgeService.status;
        boolean connected = link.startsWith("Connected");
        if (problem != null) {
            status.setText("Asuka light: " + problem);
            status.setTextColor(Ui.ACCENT);
        } else if (bulbNote != null && !bulbNote.isEmpty()) {
            status.setText("Shota light: " + bulbNote);
            status.setTextColor(Ui.ACCENT);
        } else {
            status.setText(connected ? "● Google Assistant ready" : link);
            status.setTextColor(connected ? Ui.GOOD : Ui.MUTED);
        }
    }

    private LinearLayout.LayoutParams side(int left, int right) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(ui.dp(left), 0, ui.dp(right), 0);
        return params;
    }

    private static String colourName(int kelvin) {
        String name = kelvin < 3600 ? "Warm" : kelvin <= 5500 ? "Neutral" : "Cool";
        return name + " · " + Math.round(kelvin / 100f) * 100 + " K";
    }

    /** One light's card: a picture, a power button and two sliders. */
    private final class Panel {
        private final Light light;
        private final LampView picture;
        private final TextView power, note, brightnessValue, colourValue;
        private final SeekBar brightness, warmth;
        private final LinearLayout card;
        private boolean dragging;
        private Runnable unsent;

        Panel(LinearLayout root, Light light) {
            this.light = light;
            card = ui.card(root);
            LinearLayout top = new LinearLayout(MainActivity.this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(MainActivity.this);
            icon.setImageResource(light.icon());
            icon.setBackground(ui.rounded(Ui.RAISED, 14));
            icon.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
            top.addView(icon, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
            LinearLayout names = new LinearLayout(MainActivity.this);
            names.setOrientation(LinearLayout.VERTICAL);
            names.setPadding(ui.dp(12), 0, ui.dp(8), 0);
            names.addView(ui.heading(light.name(), 17));
            note = ui.text("", 12, Ui.MUTED);
            names.addView(note);
            top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
            power = ui.button("", false, v -> {
                light.setPower(!light.isOn());
                render();
            });
            power.setMinWidth(ui.dp(96));
            power.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_power, 0, 0, 0);
            power.setCompoundDrawablePadding(ui.dp(6));
            top.addView(power, new LinearLayout.LayoutParams(-2, ui.dp(44)));
            card.addView(top);

            picture = new LampView(MainActivity.this);
            picture.setRingVisible(false);
            picture.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
                light.setPower(!light.isOn());
                render();
            });
            card.addView(picture, ui.margins(ui.dp(120), 6));

            LinearLayout title = new LinearLayout(MainActivity.this);
            title.addView(ui.heading("Brightness", 14), new LinearLayout.LayoutParams(0, -2, 1));
            brightnessValue = ui.text("", 13, Ui.MUTED);
            title.addView(brightnessValue);
            card.addView(title);
            brightness = slider(light.minBrightness(), 100, false, light::setBrightness);

            LinearLayout colourTitle = new LinearLayout(MainActivity.this);
            colourTitle.setPadding(0, ui.dp(10), 0, 0);
            colourTitle.addView(ui.heading("Colour", 14), new LinearLayout.LayoutParams(0, -2, 1));
            colourValue = ui.text("", 13, Ui.MUTED);
            colourTitle.addView(colourValue);
            card.addView(colourTitle);
            warmth = slider(light.minKelvin(), light.maxKelvin(), true, light::setKelvin);
        }

        void render() {
            boolean on = light.isOn();
            picture.show(on, false, light.brightness(), light.kelvin());
            power.setText(on ? "On" : "Off");
            power.setTextColor(on ? Ui.ON_ACCENT : Ui.TEXT);
            power.setCompoundDrawableTintList(ColorStateList.valueOf(on ? Ui.ON_ACCENT : Ui.TEXT));
            power.setBackground(ui.pressable(on ? Ui.ACCENT : Ui.RAISED, 16));
            String text = light.note();
            note.setText(text == null || text.isEmpty() ? (on ? "On" : "Off") : text);
            card.setAlpha(on ? 1f : 0.75f);
            if (!dragging) {
                brightness.setProgress(light.brightness());
                warmth.setProgress(light.kelvin());
                brightnessValue.setText(light.brightness() + "%");
                colourValue.setText(colourName(light.kelvin()));
            }
        }

        private SeekBar slider(int min, int max, boolean colours, IntConsumer apply) {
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

            SeekBar bar = new SeekBar(MainActivity.this);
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
            bar.setContentDescription(light.name() + (colours ? " colour" : " brightness"));
            /* Send once on release, so dragging does not queue dozens of commands. */
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    if (colours) colourValue.setText(colourName(progress));
                    else brightnessValue.setText(progress + "%");
                    if (unsent != null) handler.removeCallbacks(unsent);
                    if (!dragging) { // TalkBack and keyboards change the value without a drag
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
            card.addView(bar, ui.margins(ViewGroup.LayoutParams.WRAP_CONTENT, 6));
            return bar;
        }
    }
}
