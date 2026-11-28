package com.lampbridge;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.function.BooleanSupplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Sinric Pro messages: checks the signature of a request, applies it to the
 * lamp and builds the signed reply. Wire format as in sinricpro/python-sdk.
 */
public final class Sinric {
    private static final String PAYLOAD = "\"payload\":";
    private static final String SIGNATURE = ",\"signature\"";

    private final String appSecret;
    private final String deviceId;
    private final String ringId;
    private final LampState lamp;
    /** Whether a command can reach the lamp now. */
    public BooleanSupplier ready = () -> true;
    /** Set when a message failed the signature check, usually a wrong App Secret. */
    public boolean badSignature;

    public Sinric(String appSecret, String deviceId, String ringId, LampState lamp) {
        this.appSecret = appSecret;
        this.deviceId = deviceId;
        this.ringId = ringId;
        this.lamp = lamp;
    }

    /** Returns the reply to send, or null if the message needs none. */
    public String handle(String raw) throws JSONException, GeneralSecurityException {
        JSONObject message = new JSONObject(raw);
        if (!message.has("payload")) return null;

        int begin = raw.indexOf(PAYLOAD);
        int end = raw.lastIndexOf(SIGNATURE);
        if (begin < 0 || end < begin) return null;
        String signed = raw.substring(begin + PAYLOAD.length(), end);
        String claimed = message.getJSONObject("signature").getString("HMAC");
        if (!MessageDigest.isEqual(claimed.getBytes(StandardCharsets.UTF_8),
                hmac(signed).getBytes(StandardCharsets.UTF_8))) {
            badSignature = true;
            return null;
        }
        badSignature = false;

        /* Act only on the exact text whose signature was checked. */
        JSONObject request = new JSONObject(signed);
        if (!"request".equals(request.optString("type"))) return null;
        String target = request.optString("deviceId");
        boolean ring = !ringId.isEmpty() && ringId.equals(target);
        if (!ring && !deviceId.equals(target)) return null;

        String action = request.optString("action");
        JSONObject value = request.optJSONObject("value");
        if (value == null) value = new JSONObject();
        boolean reachable = ready.getAsBoolean();
        JSONObject result = !reachable ? null
                : ring ? applyRing(action, value) : apply(action, value);

        JSONObject payload = new JSONObject()
                .put("action", action)
                .put("clientId", request.optString("clientId"))
                .put("createdAt", System.currentTimeMillis() / 1000)
                .put("deviceId", target)
                .put("message", result != null ? "OK" : reachable ? "not supported" : "Bluetooth is off")
                .put("replyToken", request.optString("replyToken"))
                .put("success", result != null)
                .put("type", "response")
                .put("value", result == null ? new JSONObject() : result);
        String text = payload.toString();
        return "{\"header\":{\"payloadVersion\":2,\"signatureVersion\":1},"
                + PAYLOAD + text + ",\"signature\":"
                + new JSONObject().put("HMAC", hmac(text)) + "}";
    }

    private JSONObject apply(String action, JSONObject value) throws JSONException {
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

    private JSONObject applyRing(String action, JSONObject value) throws JSONException {
        if (!action.equals("setPowerState")) return null;
        boolean on = value.getString("state").equalsIgnoreCase("on");
        lamp.setRing(on);
        return new JSONObject().put("state", on ? "On" : "Off");
    }

    private String hmac(String text) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }
}
