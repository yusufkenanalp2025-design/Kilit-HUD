package com.yusuf.kilithud;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class LockHudLayout extends LinearLayout {

    private final float d;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final TextView sysLeft, sysHeaderRight, locVal, weatherVal, clockVal, dateVal, fxTagLabel, bottomHint;
    private final LinearLayout fxTilesRow, usdCard, eurCard, gbpCard;
    private final TextView usdSymTv, usdPriceTv, usdPctTv;
    private final TextView eurSymTv, eurPriceTv, eurPctTv;
    private final TextView gbpSymTv, gbpPriceTv, gbpPctTv;
    private final MiniMapCardView mapCard;
    private final View mapContainer;

    private final SimpleDateFormat timeEcoFmt = new SimpleDateFormat("HH:mm", new Locale("tr", "TR"));
    private final SimpleDateFormat timeFullFmt = new SimpleDateFormat("HH:mm:ss", new Locale("tr", "TR"));
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("d MMMM yyyy, EEEE", new Locale("tr", "TR"));

    private String targetLoc = "", targetWeather = "", targetClock = "", targetDate = "", targetFx = "";
    private int stepIndex = 0, charIndex = 0, burnInStep = 0;
    private boolean cursorOn = true, clockLive = false, showMiniMap = true, running = false;
    private boolean ecoClockMinuteOnly = true;
    private long charDelayMs = 15L;

    private final Runnable clockTicker = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (clockLive) {
                long nowMs = System.currentTimeMillis();
                Date now = new Date(nowMs);
                clockVal.setText(ecoClockMinuteOnly ? timeEcoFmt.format(now) : timeFullFmt.format(now));
                dateVal.setText(dateFmt.format(now));
                if (ecoClockMinuteOnly) {
                    // Dakika başına yalnızca 1 kez güncelle — ekran yenileme hızını (LTPO) minimuma indirir
                    long nextMinDelay = 60_000L - (nowMs % 60_000L) + 50L;
                    handler.postDelayed(this, nextMinDelay);
                    return;
                }
            }
            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable burnInShifter = new Runnable() {
        @Override public void run() {
            if (!running) return;
            burnInStep = (burnInStep + 1) % 8;
            float dx = (float) Math.cos(burnInStep * Math.PI / 4.0) * (3.5f * d);
            float dy = (float) Math.sin(burnInStep * Math.PI / 4.0) * (3.5f * d);
            animate().translationX(dx).translationY(dy).setDuration(900L).start();
            sysHeaderRight.setText(getBatteryTag(getContext()));
            handler.postDelayed(this, 60000L);
        }
    };

    private final Runnable cursorBlink = new Runnable() {
        @Override public void run() {
            if (!running || stepIndex >= 4) return; // Yazım bittiği an imleç döngüsünü tamamen durdur
            cursorOn = !cursorOn;
            handler.postDelayed(this, 320L);
        }
    };

    private final Runnable typeStep = new Runnable() {
        @Override public void run() {
            if (!running) return;
            String cur = cursorOn ? " ▌" : "  ";
            switch (stepIndex) {
                case 0:
                    if (charIndex <= targetLoc.length()) {
                        locVal.setText(targetLoc.substring(0, charIndex) + (charIndex < targetLoc.length() ? cur : ""));
                        charIndex += 2;
                        handler.postDelayed(this, charDelayMs);
                    } else { locVal.setText(targetLoc); stepIndex = 1; charIndex = 0; handler.postDelayed(this, 60L); }
                    break;
                case 1:
                    if (charIndex <= targetWeather.length()) {
                        weatherVal.setText(targetWeather.substring(0, charIndex) + (charIndex < targetWeather.length() ? cur : ""));
                        charIndex += 3;
                        handler.postDelayed(this, Math.max(10L, charDelayMs - 4L));
                    } else { weatherVal.setText(targetWeather); stepIndex = 2; charIndex = 0; handler.postDelayed(this, 60L); }
                    break;
                case 2:
                    clockVal.setText(targetClock);
                    clockLive = true;
                    handler.removeCallbacks(clockTicker);
                    handler.post(clockTicker);
                    stepIndex = 3; charIndex = 0;
                    handler.postDelayed(this, 50L);
                    break;
                case 3:
                    dateVal.setText(targetDate);
                    handler.removeCallbacks(cursorBlink); // İmleç zamanlayıcısını sıfırla
                    stepIndex = 4; charIndex = 0;
                    handler.postDelayed(this, 70L);
                    break;
                case 4:
                    fxTilesRow.setVisibility(VISIBLE);
                    animateFxTileReveal(usdCard);
                    animateFxTileReveal(eurCard);
                    animateFxTileReveal(gbpCard);
                    stepIndex = 5; charIndex = 0;
                    handler.postDelayed(this, 120L);
                    break;
                case 5:
                    if (showMiniMap) revealMiniMap();
                    stepIndex = 6;
                    break;
            }
        }
    };

    public LockHudLayout(Context context) {
        super(context);
        this.d = context.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setPadding(dp(22), dp(52), dp(22), dp(26));
        setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(HORIZONTAL); topBar.setGravity(Gravity.CENTER_VERTICAL);
        sysLeft = new TextView(context);
        sysLeft.setText("●  EKO PIL MODU  //  SENKRON");
        sysLeft.setTextColor(0xFF00E676); sysLeft.setTextSize(10.5f);
        sysLeft.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); sysLeft.setLetterSpacing(0.12f);
        sysLeft.setLayoutParams(new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        topBar.addView(sysLeft);

        sysHeaderRight = new TextView(context);
        sysHeaderRight.setText(getBatteryTag(context));
        sysHeaderRight.setTextColor(0xFF8C9BB8); sysHeaderRight.setTextSize(10.5f);
        sysHeaderRight.setTypeface(Typeface.MONOSPACE); sysHeaderRight.setLetterSpacing(0.1f);
        topBar.addView(sysHeaderRight);
        addView(topBar);
        addHairlineDivider(context, 10, 18);

        addView(makeTagRow(context, "01", "KONUM", 0xFF00E5FF));
        locVal = makeMonoValue(context, 19f, Color.WHITE, Typeface.BOLD);
        addView(locVal, marginBottom(14));

        addView(makeTagRow(context, "02", "HAVA DURUMU", 0xFF7C4DFF));
        weatherVal = makeMonoValue(context, 13.5f, 0xFFD9E4FF, Typeface.NORMAL);
        addView(weatherVal, marginBottom(18));

        addView(makeTagRow(context, "03", "SAAT", 0xFF00E676));
        clockVal = new TextView(context);
        clockVal.setTextColor(Color.WHITE); clockVal.setTextSize(48f);
        clockVal.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        clockVal.setLetterSpacing(0.06f);
        addView(clockVal);
        dateVal = makeMonoValue(context, 12.5f, 0xFF93A5C6, Typeface.NORMAL);
        addView(dateVal, marginBottom(18));

        LinearLayout fxTagRow = new LinearLayout(context);
        fxTagRow.setOrientation(HORIZONTAL); fxTagRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView fxNum = new TextView(context);
        fxNum.setText("04"); fxNum.setTextColor(0xFFFFCA28); fxNum.setTextSize(10f);
        fxNum.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); fxNum.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable fnBg = new GradientDrawable();
        fnBg.setColor(0x26FFCA28); fnBg.setCornerRadius(dp(5)); fnBg.setStroke(dp(1), 0x78FFCA28);
        fxNum.setBackground(fnBg);
        fxTagRow.addView(fxNum);
        fxTagLabel = new TextView(context);
        fxTagLabel.setText("  //  DÖVİZ KURU  •  EKO");
        fxTagLabel.setTextColor(0xFF7D8BA6); fxTagLabel.setTextSize(10.5f);
        fxTagLabel.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); fxTagLabel.setLetterSpacing(0.14f);
        fxTagRow.addView(fxTagLabel);
        LayoutParams ftrLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        ftrLp.bottomMargin = dp(6);
        addView(fxTagRow, ftrLp);

        fxTilesRow = new LinearLayout(context);
        fxTilesRow.setOrientation(HORIZONTAL);
        TextView[] uV = new TextView[3]; usdCard = makeFxTile(context, "$ USD", uV); usdSymTv = uV[0]; usdPriceTv = uV[1]; usdPctTv = uV[2];
        TextView[] eV = new TextView[3]; eurCard = makeFxTile(context, "€ EUR", eV); eurSymTv = eV[0]; eurPriceTv = eV[1]; eurPctTv = eV[2];
        TextView[] gV = new TextView[3]; gbpCard = makeFxTile(context, "£ GBP", gV); gbpSymTv = gV[0]; gbpPriceTv = gbpVCheck(gV); gbpPctTv = gV[2];
        LayoutParams t1 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); t1.rightMargin = dp(6);
        LayoutParams t2 = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f); t2.rightMargin = dp(6);
        fxTilesRow.addView(usdCard, t1); fxTilesRow.addView(eurCard, t2);
        fxTilesRow.addView(gbpCard, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        addView(fxTilesRow, marginBottom(16));

        LinearLayout mapWrap = new LinearLayout(context);
        mapWrap.setOrientation(VERTICAL);
        mapWrap.addView(makeTagRow(context, "05", "SON KONUM HARİTASI", 0xFFFF3CAC));
        mapCard = new MiniMapCardView(context);
        LayoutParams mapLp = new LayoutParams(LayoutParams.MATCH_PARENT, dp(210)); mapLp.topMargin = dp(6);
        mapWrap.addView(mapCard, mapLp);
        mapContainer = mapWrap;
        mapContainer.setVisibility(INVISIBLE); mapContainer.setAlpha(0f); mapContainer.setScaleX(0.94f); mapContainer.setScaleY(0.94f);
        addView(mapContainer);

        bottomHint = new TextView(context);
        bottomHint.setText("▲  kilidi açmak için yukarı kaydırın veya çift dokunun");
        bottomHint.setTextColor(0x6693A5C6); bottomHint.setTextSize(10.5f);
        bottomHint.setTypeface(Typeface.MONOSPACE); bottomHint.setGravity(Gravity.CENTER);
        LayoutParams hLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); hLp.topMargin = dp(18);
        addView(bottomHint, hLp);
    }

    private static TextView gbpVCheck(TextView[] gV) { return gV[1]; }

    public void setPreviewMode(boolean preview) {
        bottomHint.setText(preview ? "önizlemeyi kapatmak için dokunun" : "▲  kilidi açmak için yukarı kaydırın veya çift dokunun");
    }

    public void startHudSequence(Context context) {
        stopHudSequence();
        running = true;
        HudStore store = new HudStore(context);
        boolean charging = HudService.isCharging(context);
        boolean isEco = HudStore.POWER_ECO.equals(store.getPowerMode());

        // Pildeyken saniye tikini kapatarak her saniye ekran yenilemesini engelle
        ecoClockMinuteOnly = !charging;
        showMiniMap = store.isMapEnabled();
        String spd = store.getTypeSpeed();
        charDelayMs = HudStore.TYPE_FAST.equals(spd) ? 12L : (HudStore.TYPE_CINEMATIC.equals(spd) ? 26L : 18L);
        sysHeaderRight.setText(getBatteryTag(context));

        HudDataManager.HudSnapshot snap = HudDataManager.getCached(context);
        Date now = new Date();
        targetLoc = snap.locationName != null ? snap.locationName.toUpperCase(new Locale("tr", "TR")) : "KONUM HAZIR";
        targetWeather = snap.weatherText != null ? snap.weatherText : "Hava durumu önbellekte";
        targetClock = ecoClockMinuteOnly ? timeEcoFmt.format(now) : timeFullFmt.format(now);
        targetDate = dateFmt.format(now);
        targetFx = snap.currencyText != null ? snap.currencyText : "";

        String modeBadge = isEco ? "●  EKO PIL MODU  //  " : "●  OS 21  //  SENKRON  ";
        sysLeft.setText(modeBadge + snap.syncTimeLabel);
        fxTagLabel.setText("  //  DÖVİZ KURU  •  " + snap.fxTimeLabel);
        if (showMiniMap) {
            mapCard.setMapData(HudDataManager.loadCachedMap(context), snap.pinRelX, snap.pinRelY, snap.lat, snap.lon, snap.hasCoords);
        }

        bindFxTiles(snap, false);
        setTranslationX(0f); setTranslationY(0f);

        if (isEco && !charging) {
            // Maksimum Pil Sağlığı Modunda daktilo animasyonuyla CPU yormadan anında sıfır gecikmeli göster
            locVal.setText(targetLoc);
            weatherVal.setText(targetWeather);
            clockVal.setText(targetClock);
            dateVal.setText(targetDate);
            usdCard.setAlpha(1f); usdCard.setScaleX(1f); usdCard.setScaleY(1f);
            eurCard.setAlpha(1f); eurCard.setScaleX(1f); eurCard.setScaleY(1f);
            gbpCard.setAlpha(1f); gbpCard.setScaleX(1f); gbpCard.setScaleY(1f);
            fxTilesRow.setVisibility(VISIBLE);
            if (showMiniMap) {
                mapContainer.setVisibility(VISIBLE);
                mapContainer.setAlpha(1f); mapContainer.setScaleX(1f); mapContainer.setScaleY(1f);
                mapCard.startRadar(); // Yalnızca 2 dalga çizer ve 0 FPS'e geçer
            } else {
                mapContainer.setVisibility(GONE);
            }
            stepIndex = 6;
            clockLive = true;
            handler.post(clockTicker);
        } else {
            locVal.setText(""); weatherVal.setText(""); clockVal.setText(""); dateVal.setText("");
            usdCard.setAlpha(0f); usdCard.setScaleX(0.94f); usdCard.setScaleY(0.94f);
            eurCard.setAlpha(0f); eurCard.setScaleX(0.94f); eurCard.setScaleY(0.94f);
            gbpCard.setAlpha(0f); gbpCard.setScaleX(0.94f); gbpCard.setScaleY(0.94f);
            fxTilesRow.setVisibility(INVISIBLE);
            clockLive = false; stepIndex = 0; charIndex = 0;
            mapContainer.setVisibility(showMiniMap ? INVISIBLE : GONE);
            mapContainer.setAlpha(0f); mapContainer.setScaleX(0.94f); mapContainer.setScaleY(0.94f);
            handler.post(cursorBlink);
            handler.postDelayed(typeStep, 40L);
        }

        // Burn-in kaydırıcı yalnızca şarjda uzun süre açık kalırken gereklidir
        if (charging) {
            handler.postDelayed(burnInShifter, 60000L);
        }
    }

    public void onLiveDataSynchronized(Context context) {
        if (!running) return;
        HudDataManager.HudSnapshot fresh = HudDataManager.getCached(context);
        String newLoc = fresh.locationName != null ? fresh.locationName.toUpperCase(new Locale("tr", "TR")) : targetLoc;
        String newWeather = fresh.weatherText != null ? fresh.weatherText : targetWeather;
        String newFx = fresh.currencyText != null ? fresh.currencyText : targetFx;
        boolean locChg = !newLoc.equals(targetLoc), wChg = !newWeather.equals(targetWeather), fxChg = !newFx.equals(targetFx);
        targetLoc = newLoc; targetWeather = newWeather; targetFx = newFx;

        boolean isEco = HudStore.POWER_ECO.equals(new HudStore(context).getPowerMode());
        sysLeft.setText((isEco ? "●  EKO PIL MODU  //  " : "●  OS 21  //  SENKRON  ") + fresh.syncTimeLabel);
        fxTagLabel.setText("  //  DÖVİZ KURU  •  " + fresh.fxTimeLabel);
        sysHeaderRight.setText(getBatteryTag(context));

        if (stepIndex >= 6) {
            if (locChg) locVal.setText(targetLoc);
            if (wChg) weatherVal.setText(targetWeather);
            bindFxTiles(fresh, fxChg);
        } else {
            bindFxTiles(fresh, false);
        }
        if (showMiniMap) {
            mapCard.setMapData(HudDataManager.loadCachedMap(context), fresh.pinRelX, fresh.pinRelY, fresh.lat, fresh.lon, fresh.hasCoords);
        }
    }

    private void revealMiniMap() {
        mapContainer.setVisibility(VISIBLE);
        mapContainer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320L).setInterpolator(new OvershootInterpolator(0.8f)).start();
        mapCard.startRadar();
    }

    private LinearLayout makeFxTile(Context ctx, String symLabel, TextView[] out) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(VERTICAL); card.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xB3080C14); bg.setCornerRadius(dp(12)); bg.setStroke(dp(1), 0x448C9BB8);
        card.setBackground(bg);

        TextView sym = new TextView(ctx); sym.setText(symLabel); sym.setTextColor(0xFFAAB8D3);
        sym.setTextSize(10.5f); sym.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        card.addView(sym);

        TextView price = new TextView(ctx); price.setText("₺—"); price.setTextColor(Color.WHITE);
        price.setTextSize(15.5f); price.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        card.addView(price);

        TextView pct = new TextView(ctx); pct.setText("• 0,00%"); pct.setTextColor(0xFFFFD54F);
        pct.setTextSize(10f); pct.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        card.addView(pct);
        out[0] = sym; out[1] = price; out[2] = pct;
        return card;
    }

    private void animateFxTileReveal(View card) {
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L).start();
    }

    private void bindFxTiles(HudDataManager.HudSnapshot snap, boolean pulse) {
        if (!snap.hasDetailedFx) return;
        updateTile(usdCard, usdSymTv, usdPriceTv, usdPctTv, "$ USD", snap.usdPrice, snap.usdChgPct, pulse);
        updateTile(eurCard, eurSymTv, eurPriceTv, eurPctTv, "€ EUR", snap.eurPrice, snap.eurChgPct, pulse);
        updateTile(gbpCard, gbpSymTv, gbpPriceTv, gbpPctTv, "£ GBP", snap.gbpPrice, snap.gbpChgPct, pulse);
    }

    private void updateTile(LinearLayout card, TextView symTv, TextView priceTv, TextView pctTv,
                            String name, double price, double chgPct, boolean pulse) {
        if (price <= 0) return;
        Locale tr = new Locale("tr", "TR");
        String pStr = String.format(tr, "₺%.2f", price);
        boolean changed = !pStr.equals(priceTv.getText().toString());
        int accent, bgCol, stroke; String arrow;
        if (chgPct > 0.0001) { accent = 0xFF00E676; bgCol = 0xB806150E; stroke = 0x8800E676; arrow = "▲"; }
        else if (chgPct < -0.0001) { accent = 0xFFFF3B5C; bgCol = 0xB818070D; stroke = 0x88FF3B5C; arrow = "▼"; }
        else { accent = 0xFFFFD54F; bgCol = 0xB3121008; stroke = 0x66FFD54F; arrow = "•"; }

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgCol); bg.setCornerRadius(dp(12)); bg.setStroke(dp(1), stroke);
        card.setBackground(bg);
        symTv.setText(name + " " + arrow); symTv.setTextColor(accent);
        priceTv.setText(pStr); priceTv.setTextColor(accent);
        pctTv.setText(String.format(tr, "%s %s%.2f%%", arrow, chgPct > 0 ? "+" : "", chgPct));
        pctTv.setTextColor(Color.argb(220, Color.red(accent), Color.green(accent), Color.blue(accent)));
        if (pulse && changed) {
            card.animate().scaleX(1.04f).scaleY(1.04f).setDuration(120L).withEndAction(() ->
                card.animate().scaleX(1f).scaleY(1f).setDuration(150L).start()).start();
        }
    }

    public void stopHudSequence() {
        running = false;
        clockLive = false;
        handler.removeCallbacksAndMessages(null);
        mapCard.stopRadar();
    }

    @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); stopHudSequence(); }

    private View makeTagRow(Context ctx, String num, String label, int accent) {
        LinearLayout row = new LinearLayout(ctx); row.setOrientation(HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = new TextView(ctx); n.setText(num); n.setTextColor(accent); n.setTextSize(10f);
        n.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); n.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable nBg = new GradientDrawable();
        nBg.setColor(Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent)));
        nBg.setCornerRadius(dp(5)); nBg.setStroke(dp(1), Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)));
        n.setBackground(nBg); row.addView(n);
        TextView l = new TextView(ctx); l.setText("  //  " + label); l.setTextColor(0xFF7D8BA6);
        l.setTextSize(10.5f); l.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); l.setLetterSpacing(0.16f);
        row.addView(l);
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); lp.bottomMargin = dp(4);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView makeMonoValue(Context ctx, float sp, int color, int style) {
        TextView tv = new TextView(ctx); tv.setTextColor(color); tv.setTextSize(sp); tv.setTypeface(Typeface.MONOSPACE, style); return tv;
    }

    private void addHairlineDivider(Context ctx, int topDp, int bottomDp) {
        View line = new View(ctx);
        line.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{ 0x9900E676, 0x7700E5FF, 0x447C4DFF, 0x00000000 }));
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(topDp); lp.bottomMargin = dp(bottomDp);
        addView(line, lp);
    }

    private LayoutParams marginBottom(int b) {
        LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); lp.bottomMargin = dp(b); return lp;
    }

    private String getBatteryTag(Context ctx) {
        try {
            Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (bi != null) {
                int lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
                if (lvl >= 0 && sc > 0) return "PİL %" + Math.round((lvl * 100f) / sc) + (chg ? " ⚡" : " 🌱");
            }
        } catch (Exception ignored) {}
        return "V70 FE";
    }

    private int dp(int v) { return Math.round(v * d); }
}
