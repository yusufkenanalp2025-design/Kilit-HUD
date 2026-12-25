package com.yusuf.kilithud;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

public class LockHudActivity extends Activity {

    public static final String EXTRA_IS_PREVIEW = "is_preview";
    private static LockHudActivity activeInstance;
    private static volatile long lastDismissedAtMs = 0L;
    private static volatile long lastClosedOnSleepMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LockHudLayout hudLayout;
    private Runnable autoFinishTask;
    private Runnable releaseKeepScreenTask;
    private boolean isPreviewMode = false;
    private float downY = 0f;
    private long lastTapMs = 0L;

    private SensorManager sensorManager;
    private Sensor proximitySensor;
    private boolean proxRegistered = false;
    private boolean powerReceiverRegistered = false;

    private final SensorEventListener pocketGuardListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (isPreviewMode) return;
            if (event.values != null && event.values.length > 0 && proximitySensor != null) {
                boolean near = event.values[0] < Math.min(3.0f, proximitySensor.getMaximumRange());
                if (near) {
                    // Cepte veya yüzüstü ise ekranı anında kapat
                    lastClosedOnSleepMs = System.currentTimeMillis();
                    finishGracefully();
                }
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private final BroadcastReceiver powerStateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            if (Intent.ACTION_POWER_DISCONNECTED.equals(intent.getAction())) {
                // Şarjdan çıkarıldığı an sonsuz açık kalmayı iptal et, Eko zamanlayıcıya geç
                scheduleDisplayTimeout();
            } else if (Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())) {
                scheduleDisplayTimeout();
            }
        }
    };

    public static boolean isShowing() { return activeInstance != null; }
    public static long getLastDismissedAtMs() { return lastDismissedAtMs; }
    public static long getLastClosedOnSleepMs() { return lastClosedOnSleepMs; }

    public static void dismissOnScreenOff() {
        LockHudActivity inst = activeInstance;
        if (inst != null) {
            lastClosedOnSleepMs = System.currentTimeMillis();
            inst.runOnUiThread(inst::finishGracefully);
        }
    }

    public static void dismissIfShowing() {
        LockHudActivity inst = activeInstance;
        if (inst != null) inst.runOnUiThread(inst::finishGracefully);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        overridePendingTransition(0, 0);
        activeInstance = this;
        isPreviewMode = getIntent() != null && getIntent().getBooleanExtra(EXTRA_IS_PREVIEW, false);
        setShowWhenLocked(true);
        // Sadece açıkça uyandırma gerektiğinde turnScreenOn kullan, normalde sistemi zorlama
        setTurnScreenOn(false);
        hideSystemBars();

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        }

        final float d = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        hudLayout = new LockHudLayout(this);
        hudLayout.setPreviewMode(isPreviewMode);
        root.addView(hudLayout, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.setOnTouchListener((v, event) -> {
            if (isPreviewMode) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) { finishGracefully(); return true; }
                return false;
            }
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                downY = event.getY();
                long now = System.currentTimeMillis();
                if (now - lastTapMs < 380L) { finishGracefully(); return true; }
                lastTapMs = now;
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP) {
                if (event.getY() - downY < -70f * d) finishGracefully();
                return true;
            }
            return false;
        });
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isInteractive()) {
            HudStore store = new HudStore(this);
            isPreviewMode = getIntent() != null && getIntent().getBooleanExtra(EXTRA_IS_PREVIEW, false);
            if (!isPreviewMode && !store.isHudEnabled()) { finishGracefully(); return; }

            registerPocketGuard();
            registerPowerStateReceiver();
            applyEcoBrightness(store);

            hudLayout.setPreviewMode(isPreviewMode);
            hudLayout.startHudSequence(this);
            HudDataManager.startLiveSync(this, () -> hudLayout.onLiveDataSynchronized(LockHudActivity.this));

            scheduleDisplayTimeout();
        } else {
            finishGracefully();
        }
    }

    private void applyEcoBrightness(HudStore store) {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            boolean charging = HudService.isCharging(this);
            // Kilit ekranı HUD açıkken ekranı 120Hz yerine 60Hz'e düşürerek panel gücünü %30 azalt
            lp.preferredRefreshRate = 60.0f;
            if (!isPreviewMode && store.isEcoDimEnabled() && !charging) {
                // AMOLED koyu tema için %18 parlaklık mükemmel okunabilirlik + çok düşük güç sağlar
                lp.screenBrightness = 0.18f;
            } else {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            }
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }

    private void scheduleDisplayTimeout() {
        if (autoFinishTask != null) handler.removeCallbacks(autoFinishTask);
        if (releaseKeepScreenTask != null) handler.removeCallbacks(releaseKeepScreenTask);

        HudStore store = new HudStore(this);
        boolean charging = HudService.isCharging(this);
        boolean keepAlwaysOn = charging
            && (HudStore.POWER_DOCK.equals(store.getPowerMode()) || store.getDurationSec() == 0);

        if (isPreviewMode) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            autoFinishTask = this::finishGracefully;
            handler.postDelayed(autoFinishTask, 30_000L);
            return;
        }

        if (keepAlwaysOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            return;
        }

        // PİLDEYKEN ASLA SONSUZ AÇIK BIRAKMA! Maksimum 30 sn, varsayılan 10 sn.
        int durSec = store.getDurationSec();
        if (durSec <= 0 || durSec > 30) durSec = 10;

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isPowerSaveMode()) {
            durSec = Math.min(durSec, 8);
        }

        if (durSec > 8) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            releaseKeepScreenTask = () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            handler.postDelayed(releaseKeepScreenTask, Math.max(3000L, (durSec - 3) * 1000L));
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        autoFinishTask = this::finishGracefully;
        handler.postDelayed(autoFinishTask, durSec * 1000L);
    }

    private void registerPocketGuard() {
        if (!proxRegistered && sensorManager != null && proximitySensor != null && !isPreviewMode) {
            try {
                sensorManager.registerListener(pocketGuardListener, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
                proxRegistered = true;
            } catch (Exception ignored) {}
        }
    }

    private void unregisterPocketGuard() {
        if (proxRegistered && sensorManager != null) {
            try { sensorManager.unregisterListener(pocketGuardListener); } catch (Exception ignored) {}
            proxRegistered = false;
        }
    }

    private void registerPowerStateReceiver() {
        if (!powerReceiverRegistered) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction(Intent.ACTION_POWER_CONNECTED);
                f.addAction(Intent.ACTION_POWER_DISCONNECTED);
                registerReceiver(powerStateReceiver, f);
                powerReceiverRegistered = true;
            } catch (Exception ignored) {}
        }
    }

    private void unregisterPowerStateReceiver() {
        if (powerReceiverRegistered) {
            try { unregisterReceiver(powerStateReceiver); } catch (Exception ignored) {}
            powerReceiverRegistered = false;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (autoFinishTask != null) handler.removeCallbacks(autoFinishTask);
        if (releaseKeepScreenTask != null) handler.removeCallbacks(releaseKeepScreenTask);
        unregisterPocketGuard();
        unregisterPowerStateReceiver();
        HudDataManager.stopLiveSync();
        if (hudLayout != null) hudLayout.stopHudSequence();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void finishGracefully() {
        lastDismissedAtMs = System.currentTimeMillis();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!isFinishing()) { finish(); overridePendingTransition(0, 0); }
    }

    @Override
    protected void onDestroy() {
        if (autoFinishTask != null) handler.removeCallbacks(autoFinishTask);
        if (releaseKeepScreenTask != null) handler.removeCallbacks(releaseKeepScreenTask);
        unregisterPocketGuard();
        unregisterPowerStateReceiver();
        HudDataManager.stopLiveSync();
        if (hudLayout != null) hudLayout.stopHudSequence();
        if (activeInstance == this) activeInstance = null;
        super.onDestroy();
    }
}
