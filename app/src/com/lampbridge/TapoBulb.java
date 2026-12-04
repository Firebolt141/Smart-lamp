package com.lampbridge;

import java.io.IOException;
import java.security.GeneralSecurityException;
import org.json.JSONException;
import org.json.JSONObject;

/** A Tapo colour-temperature bulb (L530, L535 and similar) on the local network. */
public final class TapoBulb {
    /** The bulb's white range; the ceiling light covers 2700 to 6500. */
    public static final int MIN_KELVIN = 2500, MAX_KELVIN = 6500;

    private final Klap link;

    public TapoBulb(String host, String email, String password) throws GeneralSecurityException {
        link = Klap.forHost(host, email, password);
    }

    TapoBulb(Klap link) {
        this.link = link;
    }

    /** What the bulb is doing now. */
    public static final class State {
        public boolean on;
        public int brightness, kelvin;
    }

    public State read() throws IOException, GeneralSecurityException, JSONException {
        JSONObject info = call("get_device_info", null);
        State state = new State();
        state.on = info.getBoolean("device_on");
        state.brightness = info.optInt("brightness", 100);
        state.kelvin = info.optInt("color_temp", 0);
        return state;
    }

    public void setPower(boolean on) throws IOException, GeneralSecurityException, JSONException {
        call("set_device_info", new JSONObject().put("device_on", on));
    }

    /** Sets brightness (1-100) and, when given, the white temperature, in one command. */
    public void setLight(int brightness, int kelvin)
            throws IOException, GeneralSecurityException, JSONException {
        JSONObject params = new JSONObject().put("device_on", true)
                .put("brightness", Math.max(1, Math.min(100, brightness)));
        if (kelvin > 0) {
            params.put("color_temp", Math.max(MIN_KELVIN, Math.min(MAX_KELVIN, kelvin)));
        }
        call("set_device_info", params);
    }

    private JSONObject call(String method, JSONObject params)
            throws IOException, GeneralSecurityException, JSONException {
        JSONObject request = new JSONObject().put("method", method)
                .put("request_time_milliseconds", System.currentTimeMillis());
        if (params != null) request.put("params", params);
        JSONObject reply = new JSONObject(link.query(request.toString()));
        int error = reply.optInt("error_code", -1);
        if (error != 0) throw new IOException("the bulb answered with error " + error);
        JSONObject result = reply.optJSONObject("result");
        return result == null ? new JSONObject() : result;
    }
}
