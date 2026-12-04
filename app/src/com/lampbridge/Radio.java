package com.lampbridge;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.util.Log;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Broadcasts lamp commands over Bluetooth, one at a time.
 *
 * Phones have only a few advertising slots and other apps compete for them, so
 * one slot is claimed once and then reused for every command.
 */
public final class Radio {
    private static final String TAG = "LampBridge";
    private static final int SEND_MS = 600, GAP_MS = 100, RETRY_MS = 500, ATTEMPTS = 3;
    private static final String RESERVE = "reserve";

    private static Radio instance;

    public final LampState state;
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /* Values are {command, cool, warm}, or null to only claim the slot. */
    private final LinkedHashMap<String, int[]> pending = new LinkedHashMap<>();
    private final Random random = new Random();
    private boolean sending;
    public volatile String problem;

    private AdvertisingSetCallback slot; // non-null while we hold, or are claiming, a slot
    private AdvertisingSet set;
    private AdvertiseData data;
    private int[] current;
    private String currentKind;
    private BluetoothLeAdvertiser held; // the advertiser the slot was claimed from
    private final PowerManager.WakeLock awake;
    private final Runnable next = this::sendNext;
    private final Runnable retry = this::retryOrSkip;
    private int attempt, lastError;

    private final Runnable watchdog = () -> fail(-1);
    private final Runnable finish = () -> {
        Log.i(TAG, current == null ? "slot claimed" : "sent " + current[0]);
        problem = null;
        handler.postDelayed(next, GAP_MS);
    };

    public static synchronized Radio get(Context context) {
        if (instance == null) instance = new Radio(context.getApplicationContext());
        return instance;
    }

    private Radio(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("lamp", Context.MODE_PRIVATE);
        Lamp.configure(Defaults.LAMP_ID, Defaults.LAMP_INDEX.isEmpty() ? 0
                : Integer.parseInt(Defaults.LAMP_INDEX));
        state = new LampState(this::send);
        state.restore(prefs.getBoolean("on", false), prefs.getInt("brightness", 100),
                prefs.getInt("kelvin", 4600));
        state.restoreRing(prefs.getBoolean("ring", false));
        state.configureMixing("accurate".equals(Defaults.MIXING),
                prefs.getInt("warmK", LampState.WARMEST_K), prefs.getInt("coolK", LampState.COOLEST_K));
        /* Keeps the processor up only while a command is being sent. */
        awake = context.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LampBridge:send");
        awake.setReferenceCounted(false);
        context.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, Intent intent) {
                boolean on = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
                        == BluetoothAdapter.STATE_ON;
                reset();
                problem = on ? null : "Bluetooth is off";
                if (on) reserve();
            }
        }, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
    }

    /** Claims an advertising slot ahead of the first command. */
    public void reserve() {
        handler.post(() -> {
            if (slot != null || sending) return;
            pending.put(RESERVE, null);
            sendNext();
        });
    }

    /* Only the newest command of each kind waits, so a backlog never builds up. */
    private void send(int command, int cool, int warm) {
        handler.post(() -> {
            prefs.edit().putBoolean("on", state.isOn()).putInt("brightness", state.brightness())
                    .putInt("kelvin", state.kelvin()).putBoolean("ring", state.isRingOn()).apply();
            String kind = command == Lamp.DIM ? "level"
                    : command == Lamp.RING_ON || command == Lamp.RING_OFF ? "ring" : "power";
            if (command == Lamp.OFF) pending.remove("level");
            pending.put(kind, new int[] {command, cool, warm});
            Log.i(TAG, "command " + command + " cool " + cool + " warm " + warm);
            if (!sending) sendNext();
        });
    }

    /** Whether a command could be broadcast right now. */
    public boolean ready() {
        return advertiser() != null;
    }

    private void sendNext() {
        Iterator<Map.Entry<String, int[]>> waiting = pending.entrySet().iterator();
        if (!waiting.hasNext()) {
            sending = false;
            if (awake.isHeld()) awake.release();
            return;
        }
        Map.Entry<String, int[]> entry = waiting.next();
        currentKind = entry.getKey();
        current = entry.getValue();
        waiting.remove();
        sending = true;
        awake.acquire(15_000);
        attempt = 1;
        transmit();
    }

    /* Do not keep retrying something a newer command has replaced. */
    private void retryOrSkip() {
        boolean replaced = pending.containsKey(currentKind)
                || RESERVE.equals(currentKind) && !pending.isEmpty();
        if (replaced) sendNext();
        else transmit();
    }

    private void release() {
        if (slot != null && held != null) {
            try {
                held.stopAdvertisingSet(slot);
            } catch (RuntimeException e) {
                Log.w(TAG, "releasing the slot failed", e);
            }
        }
        slot = null;
        set = null;
        held = null;
    }

    /* Drops everything in flight, for when Bluetooth goes off or comes back. */
    private void reset() {
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(finish);
        handler.removeCallbacks(retry);
        handler.removeCallbacks(next);
        release();
        pending.clear();
        sending = false;
        if (awake.isHeld()) awake.release();
    }

    private BluetoothLeAdvertiser advertiser() {
        BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
        if (adapter == null || !adapter.isEnabled() || context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        return adapter.getBluetoothLeAdvertiser();
    }

    private void transmit() {
        BluetoothLeAdvertiser advertiser = advertiser();
        if (advertiser == null) {
            reset();
            problem = "Turn Bluetooth on and allow Nearby devices";
            Log.w(TAG, problem);
            return;
        }
        try {
            data = encode(current);
        } catch (Exception e) {
            Log.e(TAG, "encoding failed", e);
            sendNext();
            return;
        }
        handler.postDelayed(watchdog, 2000);
        try {
            if (set != null) {
                set.setAdvertisingData(data); // continues in onAdvertisingDataSet
                return;
            }
            /* Legacy, connectable and every 100 ms, as LampSmart Pro advertises. */
            AdvertisingSetParameters parameters = new AdvertisingSetParameters.Builder()
                    .setLegacyMode(true)
                    .setConnectable(true)
                    .setScannable(true)
                    .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                    .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                    .build();
            slot = newSlot();
            held = advertiser;
            advertiser.startAdvertisingSet(parameters, data, null, null, null,
                    SEND_MS / 10, 0, slot, handler);
        } catch (RuntimeException e) {
            Log.w(TAG, "advertising threw", e);
            handler.removeCallbacks(watchdog);
            fail(-1);
        }
    }

    private AdvertisingSetCallback newSlot() {
        return new AdvertisingSetCallback() {
            @Override
            public void onAdvertisingSetStarted(AdvertisingSet started, int txPower, int status) {
                if (slot != this) {
                    /* Too late to be wanted: give it back rather than lose track of it. */
                    BluetoothLeAdvertiser late = advertiser();
                    if (started != null && late != null) late.stopAdvertisingSet(this);
                    return;
                }
                if (status != ADVERTISE_SUCCESS) {
                    fail(status);
                    return;
                }
                set = started;
                succeed();
            }

            @Override
            public void onAdvertisingDataSet(AdvertisingSet changed, int status) {
                if (slot != this) return;
                if (status != ADVERTISE_SUCCESS) fail(status);
                else changed.enableAdvertising(true, SEND_MS / 10, 0);
            }

            @Override
            public void onAdvertisingEnabled(AdvertisingSet changed, boolean enabled, int status) {
                if (slot != this || !enabled) return; // the timed stop needs no action
                if (status != ADVERTISE_SUCCESS) fail(status);
                else succeed();
            }
        };
    }

    private void succeed() {
        handler.removeCallbacks(watchdog);
        handler.postDelayed(finish, SEND_MS + 50);
    }

    private void fail(int status) {
        handler.removeCallbacks(watchdog);
        lastError = status;
        Log.w(TAG, "advertising failed, code " + status + ", attempt " + attempt);
        release();
        if (attempt < ATTEMPTS) {
            handler.postDelayed(retry, RETRY_MS * attempt++);
        } else {
            problem = lastError == AdvertisingSetCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS
                    ? "Phone's Bluetooth is full. Turn it off and on"
                    : "Bluetooth send failed, code " + lastError;
            handler.postDelayed(next, GAP_MS);
        }
    }

    /* A new message counter and seed each time. The lamp accepts v3 alone. */
    private AdvertiseData encode(int[] frame) throws Exception {
        AdvertiseData.Builder builder = new AdvertiseData.Builder().setIncludeDeviceName(false);
        if (frame == null) return builder.build();
        int tx = prefs.getInt("tx", 100) % 255 + 1;
        prefs.edit().putInt("tx", tx).apply();
        /* Which channel drives which LEDs depends on the lamp: usually warm first, then cool. */
        boolean coolFirst = !Defaults.SWAP_CHANNELS.isEmpty();
        byte[] packet = coolFirst
                ? Lamp.v3(frame[0], frame[1], frame[2], tx, random.nextInt(0xffff))
                : Lamp.v3(frame[0], frame[2], frame[1], tx, random.nextInt(0xffff));
        /* The payload travels as a list of thirteen 16-bit service UUIDs. */
        for (int i = 0; i < packet.length; i += 2) {
            int uuid = (packet[i] & 0xff) | (packet[i + 1] & 0xff) << 8;
            builder.addServiceUuid(new ParcelUuid(UUID.fromString(
                    String.format("%08x-0000-1000-8000-00805f9b34fb", uuid))));
        }
        return builder.build();
    }
}
