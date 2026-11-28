package com.lampbridge;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stays connected to Sinric Pro so Google Assistant can reach the lamp.
 *
 * To save battery the processor is allowed to sleep: an arriving message wakes
 * it, and an alarm checks every few minutes that the connection is still alive.
 */
public class BridgeService extends Service {
    private static final String TAG = "LampBridge";
    private static final String CHECK = "check", FORCE = "force";
    private static final int CHECK_MS = 5 * 60_000, PONG_MS = 10_000;

    public static volatile String status = "Not connected";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Object pause = new Object();
    private volatile Thread worker;
    private volatile WsClient client;
    private String running;
    private PowerManager.WakeLock awake;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Network network;

    public static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("sinric", Context.MODE_PRIVATE);
    }

    /** Starts the bridge if it is switched on and allowed to run. */
    public static void start(Context context, boolean reconnect) {
        if (!settings(context).getBoolean("enabled", false)) return;
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
                != PackageManager.PERMISSION_GRANTED) {
            status = "Allow Nearby devices to connect";
            return;
        }
        try {
            context.startForegroundService(
                    new Intent(context, BridgeService.class).putExtra(FORCE, reconnect));
        } catch (RuntimeException e) {
            Log.w(TAG, "could not start the bridge", e);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        awake = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LampBridge:link");
        awake.setReferenceCounted(false);
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network available) {
                if (network != null && !network.equals(available)) drop();
                network = available;
                wake();
            }

            @Override
            public void onLost(Network lost) {
                drop();
            }
        };
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        /* Android requires this notification; without the permission it is never shown. */
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                "bridge", "Google Assistant bridge", NotificationManager.IMPORTANCE_MIN));
        Notification notification = new Notification.Builder(this, "bridge")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Lamp Bridge")
                .build();
        try {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException e) {
            Log.w(TAG, "not allowed to run", e);
            status = "Allow Nearby devices to connect";
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && CHECK.equals(intent.getAction())) check();
        String config = settings(this).getAll().toString();
        boolean force = intent != null && intent.getBooleanExtra(FORCE, false);
        if (worker == null || !worker.isAlive() || force || !config.equals(running)) {
            disconnect();
            running = config;
            worker = new Thread(this::run, "sinric");
            worker.start();
            schedule();
        }
        Radio.get(this).reserve();
        return START_STICKY;
    }

    private PendingIntent alarm() {
        return PendingIntent.getForegroundService(this, 1,
                new Intent(this, BridgeService.class).setAction(CHECK),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private void schedule() {
        getSystemService(AlarmManager.class).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + CHECK_MS, alarm());
    }

    /* Pings the server and reconnects if nothing at all comes back. */
    private void check() {
        schedule();
        awake.acquire(PONG_MS + 5_000);
        WsClient socket = client;
        if (socket == null) {
            wake();
            return;
        }
        int before = socket.frames;
        new Thread(() -> {
            try {
                socket.ping();
            } catch (Exception e) {
                socket.close();
            }
        }).start();
        handler.postDelayed(() -> {
            if (client == socket && socket.frames == before) drop();
        }, PONG_MS);
    }

    private void run() {
        Thread me = Thread.currentThread();
        SharedPreferences prefs = settings(this);
        String appKey = prefs.getString("appKey", "");
        String deviceId = prefs.getString("deviceId", "");
        String ringId = prefs.getString("ringId", "");
        Radio radio = Radio.get(this);
        Sinric sinric = new Sinric(prefs.getString("appSecret", ""), deviceId, ringId, radio.state);
        sinric.ready = radio::ready;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("appkey", appKey);
        headers.put("deviceids", ringId.isEmpty() ? deviceId : deviceId + ";" + ringId);
        headers.put("platform", "Android");
        headers.put("SDKVersion", "1.0.0");
        headers.put("mac", "00:00:00:00:00:00");

        int delay = 5_000;
        while (worker == me) {
            publish(me, "Connecting...");
            awake.acquire(30_000);
            long connectedAt = 0;
            try (WsClient socket = new WsClient("wss://ws.sinric.pro/", headers, 0)) {
                synchronized (this) {
                    if (worker != me) return;
                    client = socket;
                    status = "Connected to Sinric Pro";
                }
                Log.i(TAG, "Connected to Sinric Pro");
                connectedAt = SystemClock.elapsedRealtime();
                awake.release();
                while (worker == me) {
                    String message = socket.receive();
                    awake.acquire(10_000);
                    try {
                        String reply = sinric.handle(message);
                        if (reply != null) {
                            socket.send(reply);
                            Log.i(TAG, "request handled");
                        }
                        if (sinric.badSignature) publish(me, "App Secret does not match");
                        else if (reply != null) publish(me, "Connected to Sinric Pro");
                    } catch (org.json.JSONException e) {
                        Log.w(TAG, "ignored an unreadable message", e);
                    }
                }
            } catch (Exception e) {
                if (worker != me) return;
                publish(me, "Offline, retrying");
                Log.w(TAG, "connection lost: " + e.getMessage());
            } finally {
                synchronized (this) {
                    if (worker == me) client = null;
                }
            }
            /* Back off, unless the last connection held for a while. */
            if (connectedAt > 0 && SystemClock.elapsedRealtime() - connectedAt > 60_000) {
                delay = 5_000;
            }
            synchronized (pause) {
                try {
                    pause.wait(delay);
                } catch (InterruptedException e) {
                    return;
                }
            }
            delay = Math.min(delay * 2, 60_000);
        }
    }

    private synchronized void publish(Thread from, String text) {
        if (worker == from) status = text;
    }

    private void wake() {
        synchronized (pause) {
            pause.notifyAll();
        }
    }

    /* Closes the socket; the reading thread notices and reconnects. */
    private void drop() {
        WsClient socket = client;
        if (socket != null) new Thread(socket::close).start();
    }

    private synchronized void disconnect() {
        Thread old = worker;
        worker = null;
        if (old != null) old.interrupt();
        drop();
        client = null;
    }

    @Override
    public void onDestroy() {
        disconnect();
        getSystemService(AlarmManager.class).cancel(alarm());
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        if (awake.isHeld()) awake.release();
        status = "Not connected";
        super.onDestroy();
    }
}
