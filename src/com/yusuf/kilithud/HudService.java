package com.yusuf.kilithud;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.telephony.TelephonyManager;

public class HudService extends Service {

    private static final String CHANNEL_ID = "kilit_hud_eco_core";
    private static final int NOTIF_ID = 4101;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean receiverRegistered = false;
    private volatile boolean armedForLockCycle = true;
    private volatile long lastScreenOffMs = 0L;

    public static void start(Context context) {
        try {
            HudStore store = new HudStore(context);
            if (!store.isHudEnabled()) return;
            context.getApplicationContext().startForegroundService(
                new Intent(context.getApplicationContext(), HudService.class));
        } catch (Exception ignored) {}
    }

    public static void stop(Context context) {
        try {
            LockHudActivity.dismissIfShowing();
            context.getApplicationContext().stopService(
                new Intent(context.getApplicationContext(), HudService.class));
        } catch (Exception ignored) {}
    }

    private final Runnable autoLaunchOnLock = () -> {
        HudStore store = new HudStore(this);
        if (!store.isHudEnabled()) return;
        boolean charging = isCharging(this);
        // Pildeyken güç tasarrufu modundaysa veya otomatik kilit açma kapalıysa ekranı uyandırma
        if (!store.isAutoOnLock()) return;
        if (!charging && isSystemPowerSaveMode()) return;
        if (isInCall() || !isBatterySafe(this)) return;
        // Masaüstü/Şarj modunda sadece şarjdayken otomatik uyandır (veya kullanıcı özellikle açtıysa)
        if (HudStore.POWER_DOCK.equals(store.getPowerMode()) && !charging) {
            armedForLockCycle = true;
            return;
        }
        launchHud(true);
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                long now = System.currentTimeMillis();
                lastScreenOffMs = now;
                handler.removeCallbacks(autoLaunchOnLock);
                boolean wasShowing = LockHudActivity.isShowing()
                    || (now - LockHudActivity.getLastClosedOnSleepMs() < 1800L);
                LockHudActivity.dismissOnScreenOff();

                // ÖNEMLİ PİL OPTİMİZASYONU: Ekran kapanırken ASLA ağ veya GPS isteği başlatma!
                // Cihazın anında Android Deep Doze uykusuna girmesine izin ver.
                HudStore store = new HudStore(HudService.this);
                boolean charging = isCharging(HudService.this);
                boolean allowAutoWake = store.isHudEnabled()
                    && store.isAutoOnLock()
                    && (!HudStore.POWER_DOCK.equals(store.getPowerMode()) || charging)
                    && (charging || !isSystemPowerSaveMode());

                if (allowAutoWake && !wasShowing && !isInCall() && isBatterySafe(HudService.this)) {
                    armedForLockCycle = false;
                    handler.postDelayed(autoLaunchOnLock, 500L);
                } else {
                    armedForLockCycle = true;
                }
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                handler.removeCallbacks(autoLaunchOnLock);
                HudStore store = new HudStore(HudService.this);
                if (!store.isHudEnabled() || !store.isOnWake() || !armedForLockCycle) return;
                if (!isCharging(HudService.this) && !isBatterySafe(HudService.this)) return;
                long now = System.currentTimeMillis();
                if (now - lastScreenOffMs < 350L || now - LockHudActivity.getLastDismissedAtMs() < 1500L) return;
                if (LockHudActivity.isShowing() || isInCall()) return;
                KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
                if (km != null && km.isKeyguardLocked()) {
                    armedForLockCycle = false;
                    launchHud(false);
                }
            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                armedForLockCycle = false;
                handler.removeCallbacks(autoLaunchOnLock);
                LockHudActivity.dismissIfShowing();
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        // Eski ayarları otomatik Eko moda geçir
        new HudStore(this);
        promoteToForeground();
        // ÖNEMLİ PİL OPTİMİZASYONU: Yakınlık sensörü artık arka planda 7/24 açık TUTULMUYOR!
        // Yalnızca LockHudActivity ekranda görünürken aktif olur, kapanınca sıfır güç tüketir.
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screenReceiver, f);
            receiverRegistered = true;
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        HudStore store = new HudStore(this);
        if (!store.isHudEnabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        promoteToForeground();
        return START_STICKY;
    }

    private void promoteToForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Kilit HUD Eko Servisi", NotificationManager.IMPORTANCE_MIN);
                ch.setShowBadge(false); ch.setSound(null, null); ch.enableVibration(false); ch.enableLights(false);
                nm.createNotificationChannel(ch);
            }
            PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, HudSettingsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification notif = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_hud)
                .setContentTitle("Kilit HUD • Eko Pil Modu")
                .setContentText("Sıfır arka plan tüketimi • Yalnızca uyandırmada aktif")
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(pi).build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTIF_ID, notif);
        } catch (Exception ignored) {}
    }

    @SuppressWarnings("deprecation")
    private void launchHud(boolean wakeScreen) {
        try {
            if (wakeScreen) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null && !pm.isInteractive()) {
                    PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.SCREEN_DIM_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "KilitHUD:EcoWake");
                    wl.acquire(1500L);
                }
            }
            Intent i = new Intent(getApplicationContext(), LockHudActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Exception ignored) {}
    }

    public static boolean isCharging(Context ctx) {
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int plugged = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                return plugged != 0 || st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static boolean isBatterySafe(Context ctx) {
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, 50);
                int sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int plugged = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                if (plugged != 0 || st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL) {
                    return true;
                }
                return Math.round((lvl * 100f) / Math.max(1, sc)) >= 20;
            }
        } catch (Exception ignored) {}
        return true;
    }

    private boolean isSystemPowerSaveMode() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Exception ignored) { return false; }
    }

    private boolean isInCall() {
        try {
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) return tm.getCallState() != TelephonyManager.CALL_STATE_IDLE;
        } catch (Exception ignored) {}
        return false;
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(autoLaunchOnLock);
        if (receiverRegistered) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
