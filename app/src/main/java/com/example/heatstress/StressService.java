package com.example.heatstress;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

public class StressService extends Service {

    public static final String ACTION_START = "com.example.heatstress.START";
    public static final String ACTION_STOP = "com.example.heatstress.STOP";
    private static final String CHANNEL_ID = "heat_stress_channel";
    private static final int NOTIF_ID = 101;

    public static volatile boolean isRunning = false;

    private PowerManager.WakeLock wakeLock;
    private final List<Thread> workers = new ArrayList<>();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopStress();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!isRunning) {
            startForegroundCompat();
            startStress();
        }
        return START_STICKY;
    }

    private void startForegroundCompat() {
        createNotificationChannel();

        Intent openIntent = new Intent(this, MainActivity.class);
        int pendingFlags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                : PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, openIntent, pendingFlags);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        Notification notification = builder
                .setContentTitle("Heat Stress активен")
                .setContentText("Нагрузка CPU + RAM запущена")
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();

        try {
            startForeground(NOTIF_ID, notification);
        } catch (Throwable ignored) {
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Heat Stress Background",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void startStress() {
        isRunning = true;

        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HeatStress::CpuWakeLock");
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {
        }

        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        final int perThreadInts = 262144;

        workers.clear();
        for (int i = 0; i < cores; i++) {
            final int threadIndex = i;
            Thread t = new Thread(() -> {
                int[] memBlock = null;
                try {
                    memBlock = new int[perThreadInts];
                } catch (Throwable ignored) {
                }

                double x = 1.0001 + threadIndex * 0.13;
                int idx = 0;

                while (isRunning && !Thread.currentThread().isInterrupted()) {
                    try {
                        for (int k = 0; k < 500; k++) {
                            x = Math.sin(x) * Math.cos(x) + Math.sqrt(Math.abs(x) + 1.12345);
                            if (x > 1e6 || Double.isNaN(x)) {
                                x = 1.0001;
                            }
                        }
                        if (memBlock != null && memBlock.length > 0) {
                            memBlock[idx] = (int) (x * 1000);
                            idx = (idx + 64) % memBlock.length;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, "StressWorker-" + i);
            t.setPriority(Thread.NORM_PRIORITY);
            t.start();
            workers.add(t);
        }
    }

    private void stopStress() {
        isRunning = false;
        for (Thread t : workers) {
            t.interrupt();
        }
        workers.clear();

        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                wakeLock = null;
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onDestroy() {
        stopStress();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
