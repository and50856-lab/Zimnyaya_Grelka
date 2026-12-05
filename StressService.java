package com.example.heatstress;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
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

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Heat Stress Background",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void startStress() {
        isRunning = true;

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HeatStress::CpuWakeLock");
            wakeLock.acquire();
        }

        int cores = Math.max(2, Runtime.getRuntime().availableProcessors());
        // Берём 25% от доступной heap-памяти под массив для прогрева контроллера ОЗУ
        long maxMem = Runtime.getRuntime().maxMemory();
        final int bufferInts = (int) Math.min(16 * 1024 * 1024, Math.max(256 * 1024, (maxMem / 4) / 4));

        workers.clear();
        for (int i = 0; i < cores; i++) {
            final int threadIndex = i;
            Thread t = new Thread(() -> {
                int[] memBlock = null;
                try {
                    memBlock = new int[bufferInts / cores];
                } catch (OutOfMemoryError ignored) {
                    // На совсем старых девайсах с мизерным heap работаем без большого массива
                }

                double x = 1.0001 + threadIndex * 0.13;
                int idx = 0;

                while (isRunning) {
                    // Тяжёлая плавающая точка + тригонометрия
                    for (int k = 0; k < 500; k++) {
                        x = Math.sin(x) * Math.cos(x) + Math.sqrt(Math.abs(x) + 1.12345);
                        if (x > 1e6 || Double.isNaN(x)) {
                            x = 1.0001;
                        }
                    }
                    // Прогон по памяти (промах мимо L1/L2 кэша)
                    if (memBlock != null && memBlock.length > 0) {
                        memBlock[idx] = (int) (x * 1000);
                        idx = (idx + 64) % memBlock.length;
                    }
                }
            }, "StressWorker-" + i);
            t.setPriority(Thread.MAX_PRIORITY);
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

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
            wakeLock = null;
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
