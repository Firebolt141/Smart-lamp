package com.lampbridge;

import java.util.function.BooleanSupplier;
import org.json.JSONException;
import org.json.JSONObject;

/** The Bluetooth ceiling light as seen by Google Assistant. */
public final class LampTarget implements Sinric.Target {
    private final LampState lamp;
    private final BooleanSupplier ready;

    public LampTarget(LampState lamp, BooleanSupplier ready) {
        this.lamp = lamp;
        this.ready = ready;
    }

    @Override
    public boolean ready() {
        return ready.getAsBoolean();
    }

    @Override
    public JSONObject apply(String action, JSONObject value) throws JSONException {
        switch (action) {
            case "setPowerState": {
                boolean on = value.getString("state").equalsIgnoreCase("on");
                lamp.setPower(on);
                return new JSONObject().put("state", on ? "On" : "Off");
            }
            case "setBrightness":
                return new JSONObject().put("brightness",
                        lamp.setBrightness(value.getInt("brightness")));
            case "adjustBrightness": {
                int target = lamp.brightness() + value.getInt("brightnessDelta");
                return new JSONObject().put("brightness",
                        lamp.setBrightness(Math.max(LampState.MIN_BRIGHTNESS, target)));
            }
            case "setColorTemperature":
                return new JSONObject().put("colorTemperature",
                        lamp.setKelvin(value.getInt("colorTemperature")));
            case "increaseColorTemperature":
                return new JSONObject().put("colorTemperature", lamp.setKelvin(lamp.kelvin() + 950));
            case "decreaseColorTemperature":
                return new JSONObject().put("colorTemperature", lamp.setKelvin(lamp.kelvin() - 950));
            default:
                return null; // e.g. setColor: this lamp has no RGB LEDs
        }
    }
}
