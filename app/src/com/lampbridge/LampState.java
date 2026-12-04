package com.lampbridge;

/**
 * What the lamp should look like, and the commands that get it there. The lamp
 * never reports back, so this is only what we last asked for.
 */
public class LampState {
    public static final int MIN_BRIGHTNESS = 10;
    public static final int WARMEST_K = 2700, COOLEST_K = 6500;

    /** Where encoded commands go. Cool and warm are physical colours, 0..255. */
    public interface Output {
        void send(int command, int cool, int warm);
    }

    private final Output output;
    private boolean on;
    private int brightness = 100;
    private int kelvin = 4600;
    private boolean ringOn;
    /* Optional accurate mixing: the two LED colours blended in mireds (1,000,000 / kelvin). */
    private boolean accurate;
    private int warmK = WARMEST_K, coolK = COOLEST_K;

    public LampState(Output output) {
        this.output = output;
    }

    public synchronized boolean isOn() { return on; }
    public synchronized int brightness() { return brightness; }
    public synchronized int kelvin() { return kelvin; }

    public synchronized void restore(boolean on, int brightness, int kelvin) {
        this.on = on;
        this.brightness = clamp(brightness, MIN_BRIGHTNESS, 100);
        this.kelvin = clamp(kelvin, WARMEST_K, COOLEST_K);
    }

    public synchronized void setPower(boolean value) {
        on = value;
        output.send(value ? Lamp.ON : Lamp.OFF, 0, 0);
    }

    /** Returns the brightness actually applied; 0 switches the lamp off. */
    public synchronized int setBrightness(int percent) {
        if (percent <= 0) {
            setPower(false);
            return 0;
        }
        brightness = clamp(percent, MIN_BRIGHTNESS, 100);
        applyLevels();
        return brightness;
    }

    public synchronized int setKelvin(int value) {
        kelvin = clamp(value, WARMEST_K, COOLEST_K);
        applyLevels();
        return kelvin;
    }

    /** The ring light above the main light: on and off only. */
    public synchronized void setRing(boolean value) {
        ringOn = value;
        output.send(value ? Lamp.RING_ON : Lamp.RING_OFF, 0, 0);
    }

    public synchronized boolean isRingOn() { return ringOn; }

    public synchronized void restoreRing(boolean value) { ringOn = value; }

    /** Brightness and colour together, as one command. */
    public synchronized void setLevels(int percent, int value) {
        brightness = clamp(percent, MIN_BRIGHTNESS, 100);
        kelvin = clamp(value, WARMEST_K, COOLEST_K);
        applyLevels();
    }

    /**
     * Sets how colour temperature becomes warm and cool LED levels. With accurate mixing
     * the lamp's real warmest and coolest LED temperatures are blended the way eyes see it.
     */
    public synchronized void configureMixing(boolean accurate, int warm, int cool) {
        this.accurate = accurate;
        if (warm > 1000 && cool > warm) {
            warmK = warm;
            coolK = cool;
        }
    }

    /** Warm and cool LED levels, 0 to 255, for a temperature and brightness. */
    public synchronized int[] levels(int kelvin, int brightnessPercent) {
        double level = brightnessPercent * 255 / 100.0;
        if (accurate) {
            double mired = 1e6 / Math.max(warmK, Math.min(coolK, kelvin));
            double cool = (1e6 / warmK - mired) / (1e6 / warmK - 1e6 / coolK); // 0 warm .. 1 cool
            double warmLevel = cool <= 0.5 ? 1 : (1 - cool) / cool;
            double coolLevel = cool >= 0.5 ? 1 : cool / (1 - cool);
            return new int[] {(int) Math.round(level * warmLevel), (int) Math.round(level * coolLevel)};
        }
        double coolness = (double) (kelvin - WARMEST_K) / (COOLEST_K - WARMEST_K);
        /* In the middle both sets of LEDs are fully on, as LampSmart's neutral preset does. */
        return new int[] {(int) (level * Math.min(1, 2 * (1 - coolness))),
                (int) (level * Math.min(1, 2 * coolness))};
    }

    private void applyLevels() {
        if (!on) setPower(true);
        int[] mix = levels(kelvin, brightness);
        output.send(Lamp.DIM, mix[1], mix[0]);
    }

    private static int clamp(int value, int low, int high) {
        return Math.max(low, Math.min(high, value));
    }
}
