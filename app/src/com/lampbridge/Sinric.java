package com.lampbridge;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Sinric Pro messages: checks the signature of a request, passes it to the
 * light it is for and builds the signed reply. Wire format as in sinricpro/python-sdk.
 */
public final class Sinric {
    private static final String PAYLOAD = "\"payload\":";
    private static final String SIGNATURE = ",\"signature\"";

    /** A light that Google Assistant can control through Sinric Pro. */
    public interface Target {
        /** Applies the action and returns the reply value, or null if it is not supported. */
        JSONObject apply(String action, JSONObject value) throws JSONException;

        /** Whether a command can reach the light right now. */
        default boolean ready() {
            return true;
        }
    }

    private final String appSecret;
    private final Map<String, Target> targets;
    /** Set when a message failed the signature check, usually a wrong App Secret. */
    public boolean badSignature;

    /** Sinric Pro device ID -> the light it controls. */
    public Sinric(String appSecret, Map<String, Target> targets) {
        this.appSecret = appSecret;
        this.targets = targets;
    }

    /** The original pair: a main light and an optional ring light. */
    public Sinric(String appSecret, String deviceId, String ringId, LampState lamp) {
        this(appSecret, pair(deviceId, ringId, lamp));
    }

    private static Map<String, Target> pair(String deviceId, String ringId, LampState lamp) {
        BooleanSupplier always = () -> true;
        Map<String, Target> map = new LinkedHashMap<>();
        map.put(deviceId, new LampTarget(lamp, always));
        if (!ringId.isEmpty()) map.put(ringId, new RingTarget(lamp, always));
        return map;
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
        String deviceId = request.optString("deviceId");
        Target target = targets.get(deviceId);
        if (target == null) return null;

        String action = request.optString("action");
        JSONObject value = request.optJSONObject("value");
        if (value == null) value = new JSONObject();
        boolean reachable = target.ready();
        JSONObject result = reachable ? target.apply(action, value) : null;

        JSONObject payload = new JSONObject()
                .put("action", action)
                .put("clientId", request.optString("clientId"))
                .put("createdAt", System.currentTimeMillis() / 1000)
                .put("deviceId", deviceId)
                .put("message", result != null ? "OK" : reachable ? "not supported" : "not reachable")
                .put("replyToken", request.optString("replyToken"))
                .put("success", result != null)
                .put("type", "response")
                .put("value", result == null ? new JSONObject() : result);
        String text = payload.toString();
        return "{\"header\":{\"payloadVersion\":2,\"signatureVersion\":1},"
                + PAYLOAD + text + ",\"signature\":"
                + new JSONObject().put("HMAC", hmac(text)) + "}";
    }

    private String hmac(String text) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
    }
}
