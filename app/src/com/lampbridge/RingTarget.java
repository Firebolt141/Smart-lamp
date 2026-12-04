package com.lampbridge;

import java.util.function.BooleanSupplier;
import org.json.JSONException;
import org.json.JSONObject;

/** The ring light around the ceiling light: on and off only. */
public final class RingTarget implements Sinric.Target {
    private final LampState lamp;
    private final BooleanSupplier ready;

    public RingTarget(LampState lamp, BooleanSupplier ready) {
        this.lamp = lamp;
        this.ready = ready;
    }

    @Override
    public boolean ready() {
        return ready.getAsBoolean();
    }

    @Override
    public JSONObject apply(String action, JSONObject value) throws JSONException {
        if (!action.equals("setPowerState")) return null;
        boolean on = value.getString("state").equalsIgnoreCase("on");
        lamp.setRing(on);
        return new JSONObject().put("state", on ? "On" : "Off");
    }
}
