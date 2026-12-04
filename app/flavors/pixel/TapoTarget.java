package com.lampbridge;

import org.json.JSONException;
import org.json.JSONObject;

/** The Tapo bulb as seen by Google Assistant (through Sinric Pro). */
public final class TapoTarget implements Sinric.Target {
    private final Tapo tapo;

    public TapoTarget(Tapo tapo) {
        this.tapo = tapo;
    }

    @Override
    public boolean ready() {
        return tapo.hasLogin();
    }

    @Override
    public JSONObject apply(String action, JSONObject value) throws JSONException {
        switch (action) {
            case "setPowerState": {
                boolean on = value.getString("state").equalsIgnoreCase("on");
                tapo.setPower(on);
                return new JSONObject().put("state", on ? "On" : "Off");
            }
            case "setBrightness":
                return new JSONObject().put("brightness", tapo.setBrightness(value.getInt("brightness")));
            case "adjustBrightness":
                return new JSONObject().put("brightness",
                        tapo.setBrightness(tapo.brightness + value.getInt("brightnessDelta")));
            case "setColorTemperature":
                return new JSONObject().put("colorTemperature",
                        tapo.setKelvin(value.getInt("colorTemperature")));
            case "increaseColorTemperature":
                return new JSONObject().put("colorTemperature", tapo.setKelvin(tapo.kelvin + 500));
            case "decreaseColorTemperature":
                return new JSONObject().put("colorTemperature", tapo.setKelvin(tapo.kelvin - 500));
            default:
                return null;
        }
    }
}
