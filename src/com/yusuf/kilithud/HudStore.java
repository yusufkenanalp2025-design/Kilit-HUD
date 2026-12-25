package com.yusuf.kilithud;

import android.content.Context;
import android.content.SharedPreferences;

public class HudStore {
    public static final String MAP_GOOGLE_STANDARD = "GOOGLE_STD";
    public static final String MAP_GOOGLE_HYBRID = "GOOGLE_HYBRID";
    public static final String MAP_DARK = "CARTO_DARK";

    public static final String TYPE_FAST = "FAST";
    public static final String TYPE_BALANCED = "BALANCED";
    public static final String TYPE_CINEMATIC = "CINEMATIC";

    public static final String POWER_ECO = "ECO";           // Maksimum Pil Sağlığı (Varsayılan)
    public static final String POWER_BALANCED = "BALANCED"; // Dengeli Akıllı Mod
    public static final String POWER_DOCK = "DOCK";         // Şarjda Sabit / Pilde Eko

    private static final int CURRENT_MIGRATION_VER = 2;
    private final SharedPreferences sp;

    public HudStore(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences("kilit_hud_prefs", Context.MODE_PRIVATE);
        ensureEcoMigration();
    }

    /**
     * Eski sürümdeki (v1) sonsuz ekran açık tutma (dur_sec=0, auto_lock=true) ayarlarını
     * otomatik olarak sağlıklı pil profiline taşır.
     */
    private void ensureEcoMigration() {
        int ver = sp.getInt("eco_schema_ver", 0);
        if (ver < CURRENT_MIGRATION_VER) {
            SharedPreferences.Editor ed = sp.edit();
            ed.putInt("eco_schema_ver", CURRENT_MIGRATION_VER);
            ed.putString("power_mode", POWER_ECO);
            ed.putBoolean("auto_lock", false); // Tuş kilitleyince ekran gerçekten kapansın, derin uykuya geçsin
            ed.putBoolean("on_wake", true);    // Sadece ekran uyandırıldığında kilit ekranında gösterilsin
            int prevDur = sp.getInt("dur_sec", 0);
            if (prevDur <= 0 || prevDur > 30) {
                ed.putInt("dur_sec", 10);      // 10 saniye sonra ekranı kapatıp uykuya dön
            }
            ed.putBoolean("eco_dim", true);    // AMOLED düşük güç parlaklığı
            ed.putBoolean("only_charge_aod", true);
            if (!sp.contains("map_style")) {
                ed.putString("map_style", MAP_DARK); // AMOLED koyu harita daha az güç harcar
            }
            ed.putString("type_spd", TYPE_FAST);
            ed.apply();
        }
    }

    public boolean isHudEnabled() { return sp.getBoolean("enabled", true); }
    public void setHudEnabled(boolean v) { sp.edit().putBoolean("enabled", v).apply(); }

    public String getPowerMode() { return sp.getString("power_mode", POWER_ECO); }
    public void setPowerMode(String mode) {
        SharedPreferences.Editor ed = sp.edit();
        ed.putString("power_mode", mode);
        if (POWER_ECO.equals(mode)) {
            ed.putBoolean("auto_lock", false);
            ed.putBoolean("on_wake", true);
            ed.putInt("dur_sec", 10);
            ed.putBoolean("eco_dim", true);
            ed.putBoolean("only_charge_aod", true);
            ed.putString("map_style", MAP_DARK);
            ed.putString("type_spd", TYPE_FAST);
        } else if (POWER_BALANCED.equals(mode)) {
            ed.putBoolean("auto_lock", false);
            ed.putBoolean("on_wake", true);
            ed.putInt("dur_sec", 15);
            ed.putBoolean("eco_dim", true);
            ed.putBoolean("only_charge_aod", true);
            ed.putString("type_spd", TYPE_BALANCED);
        } else if (POWER_DOCK.equals(mode)) {
            ed.putBoolean("auto_lock", true);
            ed.putBoolean("on_wake", true);
            ed.putInt("dur_sec", 12); // Pildeyken 12 sn, şarjdayken sabit açık
            ed.putBoolean("eco_dim", false);
            ed.putBoolean("only_charge_aod", true);
        }
        ed.apply();
    }

    public boolean isAutoOnLock() { return sp.getBoolean("auto_lock", false); }
    public void setAutoOnLock(boolean v) { sp.edit().putBoolean("auto_lock", v).apply(); }

    public boolean isOnWake() { return sp.getBoolean("on_wake", true); }
    public void setOnWake(boolean v) { sp.edit().putBoolean("on_wake", v).apply(); }

    public boolean isMapEnabled() { return sp.getBoolean("map_on", true); }
    public void setMapEnabled(boolean v) { sp.edit().putBoolean("map_on", v).apply(); }

    public int getDurationSec() {
        int d = sp.getInt("dur_sec", 10);
        return d < 0 ? 10 : d;
    }
    public void setDurationSec(int s) { sp.edit().putInt("dur_sec", s).apply(); }

    public boolean isEcoDimEnabled() { return sp.getBoolean("eco_dim", true); }
    public void setEcoDimEnabled(boolean v) { sp.edit().putBoolean("eco_dim", v).apply(); }

    public boolean isOnlyChargeAlwaysOn() { return sp.getBoolean("only_charge_aod", true); }
    public void setOnlyChargeAlwaysOn(boolean v) { sp.edit().putBoolean("only_charge_aod", v).apply(); }

    public String getMapStyle() { return sp.getString("map_style", MAP_DARK); }
    public void setMapStyle(String s) { sp.edit().putString("map_style", s).apply(); }

    public String getTypeSpeed() { return sp.getString("type_spd", TYPE_FAST); }
    public void setTypeSpeed(String s) { sp.edit().putString("type_spd", s).apply(); }
}
