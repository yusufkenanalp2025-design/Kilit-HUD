package com.yusuf.kilithud;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class HudSettingsActivity extends Activity {

    private float d;
    private HudStore store;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.d = getResources().getDisplayMetrics().density;
        this.store = new HudStore(this);
        if (store.isHudEnabled()) {
            HudService.start(this);
        }
        HudDataManager.refreshIfStale(this, null);
        buildUi();
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(0xFF050811);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(48), dp(20), dp(32));

        TextView title = new TextView(this);
        title.setText("Kilit HUD • Eko Pil");
        title.setTextColor(Color.WHITE);
        title.setTextSize(23f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("vivo V70 Sağlıklı Pil Mimarisi • Sıfır Arka Plan Sensör & GPS Tüketimi");
        sub.setTextColor(0xFF00E676);
        sub.setTextSize(12f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(4); sLp.bottomMargin = dp(16);
        root.addView(sub, sLp);

        // Sağlıklı pil durum özeti kartı
        LinearLayout healthCard = new LinearLayout(this);
        healthCard.setOrientation(LinearLayout.VERTICAL);
        healthCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        healthCard.setBackground(cardBg(0xFF071A12, 0x6600E676, 16));
        TextView hcTitle = new TextView(this);
        hcTitle.setText("🌱  Pil Koruma Kalkanı Aktif");
        hcTitle.setTextColor(0xFF00E676);
        hcTitle.setTextSize(14f);
        hcTitle.setTypeface(Typeface.DEFAULT_BOLD);
        TextView hcDesc = new TextView(this);
        hcDesc.setText("• 7/24 ekran açık tutma kapatıldı (" + store.getDurationSec() + " sn otomatik uyku)\n"
            + "• Arka plan yakınlık sensörü ve sürekli GPS tamamen kapatıldı\n"
            + "• 10 sn'lik ağ döngüsü 20 dk akıllı önbelleğe alındı\n"
            + "• 120Hz sonsuz animasyon 0 FPS statik AMOLED moda geçirildi");
        hcDesc.setTextColor(0xFFB9F6CA);
        hcDesc.setTextSize(11.5f);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hdLp.topMargin = dp(6);
        healthCard.addView(hcTitle);
        healthCard.addView(hcDesc, hdLp);
        LinearLayout.LayoutParams hcLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hcLp.bottomMargin = dp(16);
        root.addView(healthCard, hcLp);

        TextView previewBtn = new TextView(this);
        previewBtn.setText("▶  Eko Kilit Ekranı HUD'unu Önizle");
        previewBtn.setTextColor(0xFF040711);
        previewBtn.setTextSize(14.5f);
        previewBtn.setTypeface(Typeface.DEFAULT_BOLD);
        previewBtn.setGravity(Gravity.CENTER);
        previewBtn.setPadding(dp(16), dp(14), dp(16), dp(14));
        previewBtn.setBackground(cardBg(0xFF00E676, 0xFF00E676, 18));
        previewBtn.setOnClickListener(v -> {
            Intent i = new Intent(this, LockHudActivity.class);
            i.putExtra(LockHudActivity.EXTRA_IS_PREVIEW, true);
            startActivity(i);
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pLp.bottomMargin = dp(16);
        root.addView(previewBtn, pLp);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(cardBg(0xFF0C1322, 0x26FFFFFF, 18));

        box.addView(makeSwitch("Kilit Ekranı HUD Aktif", store.isHudEnabled(), v -> {
            store.setHudEnabled(v);
            if (v) HudService.start(this);
            else HudService.stop(this);
        }));

        box.addView(makeAction("Pil Sağlığı & Güç Profili", powerModeLabel(), this::pickPowerMode));
        box.addView(makeAction("Ekran Açık Kalma Süresi (Pilde)", store.getDurationSec() + " Saniye sonra ekran uyur", this::pickDuration));

        box.addView(makeSwitch("AMOLED Eko Düşük Parlaklık (%18)", store.isEcoDimEnabled(), v -> store.setEcoDimEnabled(v)));
        box.addView(makeSwitch("Sadece Ekran Uyandırılınca Göster", store.isOnWake(), v -> store.setOnWake(v)));
        box.addView(makeSwitch("Kilitlenince Kısa Göster (Pilde önerilmez)", store.isAutoOnLock(), v -> store.setAutoOnLock(v)));
        box.addView(makeSwitch("Önbellekli Mini Harita", store.isMapEnabled(), v -> store.setMapEnabled(v)));

        box.addView(makeAction("Harita Görünümü", mapLabel(), this::pickMap));
        box.addView(makeAction("Verileri Şimdi Manuel Güncelle", "Konum, hava durumu, kur ve harita önbelleği", () -> {
            HudDataManager.refreshNow(this, () -> runOnUiThread(() ->
                Toast.makeText(this, "Veriler önbelleğe güncellendi", Toast.LENGTH_SHORT).show()));
        }));
        box.addView(makeAction("vivo Sistem Pil Ayarı", "Pil -> Arka Plan Güç Tüketimi -> 'Akıllı Kontrol' seçin", () -> {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }));
        root.addView(box);

        sv.addView(root);
        setContentView(sv);
    }

    private String powerModeLabel() {
        String m = store.getPowerMode();
        if (HudStore.POWER_BALANCED.equals(m)) return "⚖️ Dengeli Akıllı Mod (15 sn)";
        if (HudStore.POWER_DOCK.equals(m)) return "🔌 Yalnızca Şarjdayken Sabit / Pilde 12 sn";
        return "🌱 Maksimum Pil Sağlığı (10 sn • Ultra Eko)";
    }

    private void pickPowerMode() {
        String[] labels = {
            "🌱 Maksimum Pil Sağlığı (Önerilen • 10 sn)",
            "⚖️ Dengeli Akıllı Mod (15 sn)",
            "🔌 Masaüstü Modu (Şarjda Sabit • Pilde 12 sn)"
        };
        String[] vals = { HudStore.POWER_ECO, HudStore.POWER_BALANCED, HudStore.POWER_DOCK };
        new AlertDialog.Builder(this).setTitle("Pil Sağlığı Profili").setItems(labels, (d, w) -> {
            store.setPowerMode(vals[w]);
            Toast.makeText(this, "Pil profili uygulandı", Toast.LENGTH_SHORT).show();
            buildUi();
        }).show();
    }

    private void pickDuration() {
        String[] labels = {
            "8 Saniye (Maksimum Tasarruf)",
            "10 Saniye (Önerilen Sağlıklı Nokta)",
            "15 Saniye (Dengeli)",
            "25 Saniye"
        };
        int[] secs = { 8, 10, 15, 25 };
        new AlertDialog.Builder(this).setTitle("Ekran Açık Kalma Süresi").setItems(labels, (d, w) -> {
            store.setDurationSec(secs[w]);
            buildUi();
        }).show();
    }

    private String mapLabel() {
        String s = store.getMapStyle();
        if (HudStore.MAP_GOOGLE_HYBRID.equals(s)) return "Google Uydu + Sokak";
        if (HudStore.MAP_DARK.equals(s)) return "Koyu AMOLED Harita (En Az Pil Harcar)";
        return "Google Standart Harita";
    }

    private void pickMap() {
        String[] labels = {
            "Koyu AMOLED Harita (Önerilen - Pil Dostu)",
            "Google Standart Harita",
            "Google Uydu + Sokak"
        };
        String[] vals = { HudStore.MAP_DARK, HudStore.MAP_GOOGLE_STANDARD, HudStore.MAP_GOOGLE_HYBRID };
        new AlertDialog.Builder(this).setTitle("Harita Görünümü").setItems(labels, (d, w) -> {
            store.setMapStyle(vals[w]);
            HudDataManager.refreshNow(this, null);
            buildUi();
        }).show();
    }

    private LinearLayout makeSwitch(String title, boolean checked, java.util.function.Consumer<Boolean> cb) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView tv = new TextView(this); tv.setText(title); tv.setTextColor(Color.WHITE); tv.setTextSize(14f);
        r.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this); sw.setChecked(checked);
        sw.setOnCheckedChangeListener((b, v) -> cb.accept(v));
        r.addView(sw);
        return r;
    }

    private LinearLayout makeAction(String title, String sub, Runnable act) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL); r.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView t = new TextView(this); t.setText(title); t.setTextColor(Color.WHITE); t.setTextSize(14f); t.setTypeface(Typeface.DEFAULT_BOLD);
        TextView s = new TextView(this); s.setText(sub); s.setTextColor(0xFF00E676); s.setTextSize(12f);
        r.addView(t); r.addView(s);
        r.setOnClickListener(v -> act.run());
        return r;
    }

    private GradientDrawable cardBg(int fill, int stroke, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(r)); g.setStroke(dp(1), stroke);
        return g;
    }

    private int dp(int v) { return Math.round(v * d); }
}
