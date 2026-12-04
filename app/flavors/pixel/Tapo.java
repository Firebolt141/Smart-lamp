package com.lampbridge;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;

/**
 * The Tapo bulb as the app sees it: what we last asked for, and a background
 * thread that sends it. Newer requests replace waiting ones, so a slider drag
 * never builds a backlog, and the thread sleeps when there is nothing to send.
 */
public final class Tapo {
    private static Tapo instance;

    public volatile boolean on;
    public volatile int brightness = 100;
    public volatile int kelvin = 4000;
    public volatile String status = "";

    private final SharedPreferences prefs;
    private final Object lock = new Object();
    private boolean wantPower, wantLight, wantRead;
    private Thread worker;

    public static synchronized Tapo get(Context context) {
        if (instance == null) instance = new Tapo(context.getApplicationContext());
        return instance;
    }

    private Tapo(Context context) {
        prefs = BridgeService.settings(context);
        on = prefs.getBoolean("tapoOn", false);
        brightness = prefs.getInt("tapoBrightness", 100);
        kelvin = prefs.getInt("tapoKelvin", 4000);
        status = hasLogin() ? "" : "Enter your TP-Link login in Settings";
    }

    public boolean hasLogin() {
        return !prefs.getString("tapoEmail", "").isEmpty()
                && !prefs.getString("tapoPass", "").isEmpty()
                && !prefs.getString("tapoHost", Defaults.TAPO_IP).isEmpty();
    }

    public void setPower(boolean value) {
        on = value;
        request(true, false, false);
    }

    /** Percent, 1 to 100. Also switches the bulb on. */
    public int setBrightness(int percent) {
        brightness = Math.max(1, Math.min(100, percent));
        on = true;
        request(false, true, false);
        return brightness;
    }

    public int setKelvin(int value) {
        kelvin = Math.max(TapoBulb.MIN_KELVIN, Math.min(TapoBulb.MAX_KELVIN, value));
        on = true;
        request(false, true, false);
        return kelvin;
    }

    /** Asks the bulb what it is doing, e.g. after a change made in the Tapo app. */
    public void refresh() {
        if (hasLogin()) request(false, false, true);
    }

    private void request(boolean power, boolean light, boolean read) {
        prefs.edit().putBoolean("tapoOn", on).putInt("tapoBrightness", brightness)
                .putInt("tapoKelvin", kelvin).apply();
        synchronized (lock) {
            wantPower |= power;
            wantLight |= light;
            wantRead |= read;
            if (worker == null) {
                worker = new Thread(this::run, "tapo");
                worker.setDaemon(true);
                worker.start();
            }
            lock.notifyAll();
        }
    }

    private void run() {
        TapoBulb bulb = null;
        String loginKey = "";
        int failures = 0;
        while (true) {
            boolean power, light, read;
            boolean wantOn;
            int wantBrightness, wantKelvin;
            synchronized (lock) {
                while (!wantPower && !wantLight && !wantRead) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                power = wantPower;
                light = wantLight;
                read = wantRead;
                wantPower = wantLight = wantRead = false;
                wantOn = on;
                wantBrightness = brightness;
                wantKelvin = kelvin;
            }
            if (!hasLogin()) {
                status = "Enter your TP-Link login in Settings";
                continue;
            }
            try {
                String host = prefs.getString("tapoHost", Defaults.TAPO_IP);
                String email = prefs.getString("tapoEmail", "");
                String pass = prefs.getString("tapoPass", "");
                String key = host + "\n" + email + "\n" + pass;
                if (bulb == null || !key.equals(loginKey)) {
                    bulb = new TapoBulb(host, email, pass);
                    loginKey = key;
                }
                if (light) bulb.setLight(wantBrightness, wantKelvin);
                else if (power) bulb.setPower(wantOn);
                if (read) {
                    TapoBulb.State state = bulb.read();
                    boolean newer;
                    synchronized (lock) {
                        newer = wantPower || wantLight;
                    }
                    if (!newer) { // do not overwrite a change that is still on its way
                        on = state.on;
                        brightness = state.brightness;
                        if (state.kelvin > 0) kelvin = state.kelvin;
                    }
                }
                status = "Connected";
                failures = 0;
            } catch (Klap.WrongLogin e) {
                status = "TP-Link login not accepted";
                bulb = null;
            } catch (IOException e) {
                status = "Can't reach the bulb";
                bulb = null;
                if (++failures < 3) { // try the same thing again shortly
                    synchronized (lock) {
                        wantPower |= power;
                        wantLight |= light;
                        wantRead |= read;
                    }
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException interrupted) {
                        return;
                    }
                }
            } catch (Exception e) {
                status = "Tapo error: " + e.getClass().getSimpleName();
                bulb = null;
            }
        }
    }

    /** One blocking check of the saved login and address, for the Settings button. */
    public String check() {
        if (!hasLogin()) return "Fill in the address, e-mail and password first";
        try {
            TapoBulb bulb = new TapoBulb(prefs.getString("tapoHost", Defaults.TAPO_IP),
                    prefs.getString("tapoEmail", ""), prefs.getString("tapoPass", ""));
            TapoBulb.State state = bulb.read();
            on = state.on;
            brightness = state.brightness;
            if (state.kelvin > 0) kelvin = state.kelvin;
            status = "Connected";
            return "Connected: the bulb is " + (state.on ? "on at " + state.brightness + "%" : "off");
        } catch (Klap.WrongLogin e) {
            status = "TP-Link login not accepted";
            return "The bulb did not accept that e-mail and password";
        } catch (IOException e) {
            status = "Can't reach the bulb";
            return "Could not reach the bulb at that address";
        } catch (Exception e) {
            return "Unexpected error: " + e.getClass().getSimpleName();
        }
    }
}
