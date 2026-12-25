package com.yusuf.kilithud;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class HudDataManager {

    private static final String PREFS = "kilit_hud_cache";
    private static final String MAP_FILE = "kilit_hud_map.png";

    // Sağlıklı pil önbellek süreleri (Eski 10 saniyelik sürekli sorgu tamamen kaldırıldı)
    private static final long FX_TTL_BATTERY_MS = 20 * 60 * 1000L;     // Pilde 20 dakikada bir
    private static final long FX_TTL_CHARGING_MS = 3 * 60 * 1000L;     // Şarjda 3 dakikada bir
    private static final long WEATHER_TTL_MS = 45 * 60 * 1000L;        // Hava durumu & konum 45 dakikada bir
    private static final float MAP_MOVE_THRESHOLD_M = 500f;            // 500m altı sapmalarda harita indirme

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final ExecutorService fxExecutor = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean refreshing = new AtomicBoolean(false);
    private static final AtomicBoolean fxRefreshing = new AtomicBoolean(false);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static LocationManager liveLm;
    private static LocationListener singleShotListener;
    private static Runnable stopLocTimeoutTask;
    private static Runnable periodicChargingTask;
    private static Runnable activeCallback;
    private static Context liveAppCtx;

    private static Bitmap memMapCache;
    private static long memMapLastMod = -1L;

    public static class HudSnapshot {
        public String locationName;
        public String weatherText;
        public String currencyText;
        public String fxTimeLabel;
        public double usdPrice, usdChgPct;
        public double eurPrice, eurChgPct;
        public double gbpPrice, gbpChgPct;
        public boolean hasDetailedFx;
        public String syncTimeLabel;
        public double lat, lon;
        public boolean hasCoords;
        public long updatedAtMs;
        public long fxUpdatedAtMs;
        public float pinRelX, pinRelY;
    }

    public static HudSnapshot getCached(Context context) {
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        HudSnapshot s = new HudSnapshot();
        s.locationName = sp.getString("loc_name", "Konum hazır bekleniyor");
        s.weatherText = sp.getString("weather", "Hava durumu önbellekte");
        s.currencyText = sp.getString("currency", "USD —  •  EUR —  •  GBP —");
        s.fxTimeLabel = sp.getString("fx_hms", "--:--");
        s.usdPrice = Double.longBitsToDouble(sp.getLong("usd_p", Double.doubleToLongBits(0.0)));
        s.usdChgPct = Double.longBitsToDouble(sp.getLong("usd_c", Double.doubleToLongBits(0.0)));
        s.eurPrice = Double.longBitsToDouble(sp.getLong("eur_p", Double.doubleToLongBits(0.0)));
        s.eurChgPct = Double.longBitsToDouble(sp.getLong("eur_c", Double.doubleToLongBits(0.0)));
        s.gbpPrice = Double.longBitsToDouble(sp.getLong("gbp_p", Double.doubleToLongBits(0.0)));
        s.gbpChgPct = Double.longBitsToDouble(sp.getLong("gbp_c", Double.doubleToLongBits(0.0)));
        s.hasDetailedFx = sp.getBoolean("has_det_fx", false);
        s.syncTimeLabel = sp.getString("sync_hm", "--:--");
        s.lat = Double.longBitsToDouble(sp.getLong("lat", Double.doubleToLongBits(0.0)));
        s.lon = Double.longBitsToDouble(sp.getLong("lon", Double.doubleToLongBits(0.0)));
        s.hasCoords = sp.getBoolean("has_coords", false);
        s.updatedAtMs = sp.getLong("updated_at", 0L);
        s.fxUpdatedAtMs = sp.getLong("fx_updated_at", 0L);
        s.pinRelX = sp.getFloat("pin_x", 0.5f);
        s.pinRelY = sp.getFloat("pin_y", 0.5f);
        return s;
    }

    public static Bitmap loadCachedMap(Context context) {
        try {
            File f = new File(context.getApplicationContext().getFilesDir(), MAP_FILE);
            if (f.exists() && f.length() > 100) {
                long mod = f.lastModified();
                if (memMapCache != null && !memMapCache.isRecycled() && mod == memMapLastMod) {
                    return memMapCache;
                }
                Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bm != null) {
                    memMapCache = bm;
                    memMapLastMod = mod;
                    return bm;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static void startLiveSync(Context context, Runnable onUpdated) {
        stopLiveSync();
        liveAppCtx = context.getApplicationContext();
        activeCallback = onUpdated;

        boolean charging = HudService.isCharging(liveAppCtx);
        PowerManager pm = (PowerManager) liveAppCtx.getSystemService(Context.POWER_SERVICE);
        boolean powerSave = pm != null && pm.isPowerSaveMode();

        // Pil tasarrufu modundaysa ve şarjda değilse hiç ağ/konum uyandırma, doğrudan önbelleği göster
        if (powerSave && !charging) {
            return;
        }

        HudSnapshot snap = getCached(liveAppCtx);
        long now = System.currentTimeMillis();
        long fxTtl = charging ? FX_TTL_CHARGING_MS : FX_TTL_BATTERY_MS;

        if (!snap.hasDetailedFx || (now - snap.fxUpdatedAtMs) > fxTtl) {
            refreshFxIfOnline(liveAppCtx, () -> {
                Runnable cb = activeCallback;
                if (cb != null) mainHandler.post(cb);
            });
        }

        refreshIfStale(liveAppCtx, () -> {
            Runnable cb = activeCallback;
            if (cb != null) mainHandler.post(cb);
        });

        // YALNIZCA konum hiç yoksa veya 45 dakikadan eskiyse tek seferlik düşük güçlü ağ konumu iste (GPS'i açık bırakma!)
        if (!snap.hasCoords || (now - snap.updatedAtMs) > WEATHER_TTL_MS) {
            requestSingleLowPowerLocation(liveAppCtx);
        }

        // Yalnızca cihaz ŞARJDAYKEN ve sabit masaüstü modundayken 3 dakikada bir kur yenile
        if (charging) {
            periodicChargingTask = new Runnable() {
                @Override public void run() {
                    if (liveAppCtx == null || !HudService.isCharging(liveAppCtx)) return;
                    refreshFxIfOnline(liveAppCtx, () -> {
                        Runnable cb = activeCallback;
                        if (cb != null) mainHandler.post(cb);
                    });
                    mainHandler.postDelayed(this, FX_TTL_CHARGING_MS);
                }
            };
            mainHandler.postDelayed(periodicChargingTask, FX_TTL_CHARGING_MS);
        }
    }

    private static void requestSingleLowPowerLocation(Context appCtx) {
        try {
            liveLm = (LocationManager) appCtx.getSystemService(Context.LOCATION_SERVICE);
            if (liveLm == null) return;

            // Önce son bilinen pasif konuma bak — yeterince yeniyse radyoyu hiç açma
            Location last = findBestLastLocation(appCtx);
            if (last != null && (System.currentTimeMillis() - last.getTime()) < 30 * 60 * 1000L) {
                return;
            }

            String provider = null;
            if (Build.VERSION.SDK_INT >= 31 && liveLm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                provider = LocationManager.FUSED_PROVIDER;
            } else if (liveLm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                provider = LocationManager.NETWORK_PROVIDER;
            }
            // Donanımsal GPS_PROVIDER kilit ekranında pil sağlığı için ASLA otomatik açılmaz!
            if (provider == null) return;

            singleShotListener = new LocationListener() {
                @Override public void onLocationChanged(Location location) {
                    stopLocationUpdatesOnly();
                    if (location == null || liveAppCtx == null) return;
                    syncForLocation(liveAppCtx, location.getLatitude(), location.getLongitude(), () -> {
                        Runnable cb = activeCallback;
                        if (cb != null) mainHandler.post(cb);
                    });
                }
                @Override public void onStatusChanged(String p, int status, Bundle extras) {}
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
            };

            liveLm.requestLocationUpdates(provider, 0L, 0f, singleShotListener, Looper.getMainLooper());
            // En fazla 6 saniye içinde yanıt gelmezse dinleyiciyi kapat (pil sızıntısını sıfırla)
            stopLocTimeoutTask = HudDataManager::stopLocationUpdatesOnly;
            mainHandler.postDelayed(stopLocTimeoutTask, 6000L);
        } catch (Exception ignored) {}
    }

    private static void stopLocationUpdatesOnly() {
        if (stopLocTimeoutTask != null) {
            mainHandler.removeCallbacks(stopLocTimeoutTask);
            stopLocTimeoutTask = null;
        }
        if (liveLm != null && singleShotListener != null) {
            try { liveLm.removeUpdates(singleShotListener); } catch (Exception ignored) {}
        }
        singleShotListener = null;
        liveLm = null;
    }

    public static void stopLiveSync() {
        activeCallback = null;
        if (periodicChargingTask != null) {
            mainHandler.removeCallbacks(periodicChargingTask);
            periodicChargingTask = null;
        }
        stopLocationUpdatesOnly();
        liveAppCtx = null;
    }

    public static void refreshIfStale(Context context, Runnable onDone) {
        if (!isNetworkAvailable(context)) return;
        HudSnapshot snap = getCached(context);
        SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String desiredStyle = new HudStore(context).getMapStyle();
        String cachedStyle = sp.getString("map_style_cached", "");
        long ageMs = System.currentTimeMillis() - snap.updatedAtMs;
        boolean mapNeeded = new HudStore(context).isMapEnabled()
            && (loadCachedMap(context) == null || !desiredStyle.equals(cachedStyle));
        if (!snap.hasCoords || ageMs > WEATHER_TTL_MS || mapNeeded) {
            refreshNow(context, onDone);
        }
    }

    public static void refreshFxIfOnline(Context context, Runnable onDone) {
        if (!isNetworkAvailable(context)) return;
        if (!fxRefreshing.compareAndSet(false, true)) return;
        final Context appCtx = context.getApplicationContext();
        fxExecutor.execute(() -> {
            try {
                SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                SharedPreferences.Editor ed = sp.edit();
                if (fetchAndStoreRealTimeForex(ed)) {
                    ed.putLong("fx_updated_at", System.currentTimeMillis());
                    ed.apply();
                }
            } catch (Exception ignored) {
            } finally {
                fxRefreshing.set(false);
                if (onDone != null) { try { onDone.run(); } catch (Exception ignored) {} }
            }
        });
    }

    private static boolean isNetworkAvailable(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean fetchAndStoreRealTimeForex(SharedPreferences.Editor ed) {
        try {
            double[] usd = fetchYahooSpot("TRY=X");
            double[] eur = fetchYahooSpot("EURTRY=X");
            double[] gbp = fetchYahooSpot("GBPTRY=X");
            if (usd != null && eur != null && gbp != null) {
                Locale tr = new Locale("tr", "TR");
                String line = String.format(tr, "$ ₺%.2f%s  •  € ₺%.2f%s  •  £ ₺%.2f%s",
                    usd[0], usd[1] >= 0 ? "▲" : "▼", eur[0], eur[1] >= 0 ? "▲" : "▼", gbp[0], gbp[1] >= 0 ? "▲" : "▼");
                String hm = new SimpleDateFormat("HH:mm", tr).format(new Date());
                ed.putString("currency", line);
                ed.putString("fx_hms", hm);
                ed.putLong("usd_p", Double.doubleToLongBits(usd[0]));
                ed.putLong("usd_c", Double.doubleToLongBits(usd[2]));
                ed.putLong("eur_p", Double.doubleToLongBits(eur[0]));
                ed.putLong("eur_c", Double.doubleToLongBits(eur[2]));
                ed.putLong("gbp_p", Double.doubleToLongBits(gbp[0]));
                ed.putLong("gbp_c", Double.doubleToLongBits(gbp[2]));
                ed.putBoolean("has_det_fx", true);
                return true;
            }
        } catch (Exception ignored) {}

        try {
            String fxRaw = httpGet("https://open.er-api.com/v6/latest/TRY");
            if (fxRaw != null) {
                JSONObject rates = new JSONObject(fxRaw).optJSONObject("rates");
                if (rates != null) {
                    double uInv = rates.optDouble("USD", 0), eInv = rates.optDouble("EUR", 0), gInv = rates.optDouble("GBP", 0);
                    if (uInv > 0 && eInv > 0 && gInv > 0) {
                        double u = 1.0 / uInv, e = 1.0 / eInv, g = 1.0 / gInv;
                        Locale tr = new Locale("tr", "TR");
                        ed.putString("currency", String.format(tr, "$ ₺%.2f  •  € ₺%.2f  •  £ ₺%.2f", u, e, g));
                        ed.putString("fx_hms", new SimpleDateFormat("HH:mm", tr).format(new Date()));
                        ed.putLong("usd_p", Double.doubleToLongBits(u)); ed.putLong("usd_c", Double.doubleToLongBits(0.0));
                        ed.putLong("eur_p", Double.doubleToLongBits(e)); ed.putLong("eur_c", Double.doubleToLongBits(0.0));
                        ed.putLong("gbp_p", Double.doubleToLongBits(g)); ed.putLong("gbp_c", Double.doubleToLongBits(0.0));
                        ed.putBoolean("has_det_fx", true);
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static double[] fetchYahooSpot(String symbol) {
        String raw = httpGet("https://query1.finance.yahoo.com/v8/finance/chart/" + symbol + "?interval=1d&range=1d");
        if (raw == null) return null;
        try {
            JSONObject meta = new JSONObject(raw).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta");
            double price = meta.optDouble("regularMarketPrice", 0);
            double prev = meta.optDouble("chartPreviousClose", price);
            if (price <= 0) return null;
            double diff = price - prev;
            return new double[]{ price, diff, prev > 0 ? (diff / prev) * 100.0 : 0.0 };
        } catch (Exception e) { return null; }
    }

    public static void refreshNow(Context context, Runnable onDone) { syncInternal(context, false, 0, 0, onDone); }
    public static void syncForLocation(Context context, double lat, double lon, Runnable onDone) { syncInternal(context, true, lat, lon, onDone); }

    private static void syncInternal(Context context, boolean forcedCoords, double forcedLat, double forcedLon, Runnable onDone) {
        if (!isNetworkAvailable(context)) {
            if (onDone != null) { try { onDone.run(); } catch (Exception ignored) {} }
            return;
        }
        if (!refreshing.compareAndSet(false, true)) return;
        final Context appCtx = context.getApplicationContext();
        executor.execute(() -> {
            try {
                SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                double prevLat = Double.longBitsToDouble(sp.getLong("lat", Double.doubleToLongBits(0.0)));
                double prevLon = Double.longBitsToDouble(sp.getLong("lon", Double.doubleToLongBits(0.0)));
                boolean prevHasCoords = sp.getBoolean("has_coords", false);
                long prevWeatherMs = sp.getLong("weather_at", 0L);
                long prevFxMs = sp.getLong("fx_updated_at", 0L);
                SharedPreferences.Editor ed = sp.edit();

                double lat = forcedLat, lon = forcedLon;
                boolean hasCoords = forcedCoords;
                String ipCityLabel = null;

                if (!hasCoords) {
                    Location bestLoc = findBestLastLocation(appCtx);
                    if (bestLoc != null) { lat = bestLoc.getLatitude(); lon = bestLoc.getLongitude(); hasCoords = true; }
                }
                if (!hasCoords && prevHasCoords) {
                    lat = prevLat; lon = prevLon; hasCoords = true;
                }
                if (!hasCoords) {
                    try {
                        String rawIp = httpGet("https://ipwho.is/?lang=tr");
                        if (rawIp != null) {
                            JSONObject o = new JSONObject(rawIp);
                            if (o.optBoolean("success", false)) {
                                lat = o.optDouble("latitude", 0); lon = o.optDouble("longitude", 0);
                                if (lat != 0 || lon != 0) hasCoords = true;
                                String city = o.optString("city", ""), reg = o.optString("region", "");
                                if (!city.isEmpty()) ipCityLabel = (!reg.isEmpty() && !city.equalsIgnoreCase(reg)) ? city + ", " + reg : city;
                            }
                        }
                    } catch (Exception ignored) {}
                }

                float moved = (hasCoords && prevHasCoords) ? distanceMeters(prevLat, prevLon, lat, lon) : 99999f;
                long now = System.currentTimeMillis();

                if (hasCoords && (moved > MAP_MOVE_THRESHOLD_M || !sp.contains("loc_name"))) {
                    String geo = reverseGeocode(appCtx, lat, lon);
                    if (geo != null && !geo.isEmpty()) ed.putString("loc_name", geo);
                    else if (ipCityLabel != null && !ipCityLabel.isEmpty()) ed.putString("loc_name", ipCityLabel);
                    else if (!sp.contains("loc_name")) ed.putString("loc_name", String.format(Locale.US, "%.4f°K, %.4f°D", lat, lon));
                    ed.putLong("lat", Double.doubleToLongBits(lat));
                    ed.putLong("lon", Double.doubleToLongBits(lon));
                    ed.putBoolean("has_coords", true);
                }

                if (hasCoords && (moved > MAP_MOVE_THRESHOLD_M || (now - prevWeatherMs) > WEATHER_TTL_MS || !sp.contains("weather"))) {
                    try {
                        String wRaw = httpGet(String.format(Locale.US,
                            "https://api.open-meteo.com/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&timezone=auto",
                            lat, lon));
                        if (wRaw != null) {
                            JSONObject cur = new JSONObject(wRaw).getJSONObject("current");
                            int temp = (int) Math.round(cur.optDouble("temperature_2m", 0));
                            int feels = (int) Math.round(cur.optDouble("apparent_temperature", temp));
                            int hum = cur.optInt("relative_humidity_2m", 0);
                            int wind = (int) Math.round(cur.optDouble("wind_speed_10m", 0));
                            String cond = weatherCodeToTurkish(cur.optInt("weather_code", 0));
                            ed.putString("weather", temp + "°C  •  " + cond + "  •  Hissedilen " + feels + "°  •  Nem %" + hum + "  •  " + wind + " km/s");
                            ed.putLong("weather_at", now);
                        }
                    } catch (Exception ignored) {}
                }

                if ((now - prevFxMs) > 60_000L || !sp.getBoolean("has_det_fx", false)) {
                    if (fetchAndStoreRealTimeForex(ed)) {
                        ed.putLong("fx_updated_at", now);
                    }
                }

                HudStore store = new HudStore(appCtx);
                if (store.isMapEnabled()) {
                    String desiredStyle = store.getMapStyle();
                    boolean mapMissing = loadCachedMap(appCtx) == null || !desiredStyle.equals(sp.getString("map_style_cached", ""));
                    if (hasCoords && (moved > MAP_MOVE_THRESHOLD_M || mapMissing)) {
                        float[] pinPos = downloadAndSaveMap(appCtx, lat, lon, 16, desiredStyle);
                        if (pinPos != null) {
                            ed.putFloat("pin_x", pinPos[0]);
                            ed.putFloat("pin_y", pinPos[1]);
                            ed.putString("map_style_cached", desiredStyle);
                            memMapLastMod = -1L; // Önbelleği yenile
                        }
                    }
                }

                ed.putString("sync_hm", new SimpleDateFormat("HH:mm", new Locale("tr", "TR")).format(new Date(now)));
                ed.putLong("updated_at", now);
                ed.apply();
            } catch (Exception ignored) {
            } finally {
                refreshing.set(false);
                if (onDone != null) { try { onDone.run(); } catch (Exception ignored) {} }
            }
        });
    }

    private static float distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        float[] r = new float[1]; Location.distanceBetween(lat1, lon1, lat2, lon2, r); return r[0];
    }

    private static Location findBestLastLocation(Context ctx) {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location best = null;
            for (String p : lm.getProviders(false)) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (SecurityException ignored) {}
            }
            return best;
        } catch (Exception e) { return null; }
    }

    private static String reverseGeocode(Context ctx, double lat, double lon) {
        try {
            List<Address> list = new Geocoder(ctx, new Locale("tr", "TR")).getFromLocation(lat, lon, 1);
            if (list != null && !list.isEmpty()) {
                Address a = list.get(0);
                StringBuilder sb = new StringBuilder();
                String sub = a.getSubLocality();
                String dist = (a.getSubAdminArea() != null && !a.getSubAdminArea().isEmpty()) ? a.getSubAdminArea() : a.getLocality();
                String city = a.getAdminArea();
                if (sub != null && !sub.isEmpty()) sb.append(sub);
                if (dist != null && !dist.isEmpty() && !dist.equalsIgnoreCase(sub)) { if (sb.length() > 0) sb.append(", "); sb.append(dist); }
                if (city != null && !city.isEmpty() && !city.equalsIgnoreCase(dist)) { if (sb.length() > 0) sb.append(" / "); sb.append(city); }
                if (sb.length() > 0) return sb.toString();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static float[] downloadAndSaveMap(Context ctx, double lat, double lon, int zoom, String style) {
        try {
            double n = Math.pow(2.0, zoom);
            double xExact = (lon + 180.0) / 360.0 * n;
            double latRad = Math.toRadians(lat);
            double yExact = (1.0 - Math.log(Math.tan(latRad) + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n;
            int cx = (int) Math.floor(xExact), cy = (int) Math.floor(yExact);
            double fracX = xExact - cx, fracY = yExact - cy;

            boolean isGoogle = !HudStore.MAP_DARK.equals(style);
            int tileSize = isGoogle ? 512 : 256;
            Bitmap full = Bitmap.createBitmap(tileSize * 3, tileSize * 3, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(full);
            canvas.drawColor(0xFF0A0E16);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            android.graphics.Rect dst = new android.graphics.Rect();
            int loaded = 0;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    Bitmap tile = fetchTile(zoom, cx + dx, cy + dy, style);
                    if (tile != null) {
                        int left = (dx + 1) * tileSize, top = (dy + 1) * tileSize;
                        dst.set(left, top, left + tileSize, top + tileSize);
                        canvas.drawBitmap(tile, null, dst, p);
                        tile.recycle();
                        loaded++;
                    }
                }
            }
            if (loaded == 0) { full.recycle(); return null; }
            int px = (int) Math.round((1.0 + fracX) * tileSize);
            int py = (int) Math.round((1.0 + fracY) * tileSize);
            int cropW = isGoogle ? 960 : 600, cropH = isGoogle ? 520 : 340;
            int left = Math.max(0, Math.min(full.getWidth() - cropW, px - cropW / 2));
            int top = Math.max(0, Math.min(full.getHeight() - cropH, py - cropH / 2));
            Bitmap cropped = Bitmap.createBitmap(full, left, top, cropW, cropH);
            full.recycle();
            try (FileOutputStream fos = new FileOutputStream(new File(ctx.getFilesDir(), MAP_FILE))) {
                cropped.compress(Bitmap.CompressFormat.PNG, 90, fos);
            }
            cropped.recycle();
            return new float[]{ (px - left) / (float) cropW, (py - top) / (float) cropH };
        } catch (Exception e) { return null; }
    }

    private static Bitmap fetchTile(int z, int x, int y, String style) {
        String[] urls;
        if (HudStore.MAP_GOOGLE_HYBRID.equals(style)) {
            urls = new String[]{
                "https://mt1.google.com/vt/lyrs=y&hl=tr&scale=2&x=" + x + "&y=" + y + "&z=" + z,
                "https://mt0.google.com/vt/lyrs=y&hl=tr&scale=2&x=" + x + "&y=" + y + "&z=" + z
            };
        } else if (HudStore.MAP_DARK.equals(style)) {
            urls = new String[]{
                "https://a.basemaps.cartocdn.com/dark_all/" + z + "/" + x + "/" + y + ".png",
                "https://b.basemaps.cartocdn.com/dark_all/" + z + "/" + x + "/" + y + ".png"
            };
        } else {
            urls = new String[]{
                "https://mt1.google.com/vt/lyrs=m&hl=tr&scale=2&x=" + x + "&y=" + y + "&z=" + z,
                "https://mt0.google.com/vt/lyrs=m&hl=tr&scale=2&x=" + x + "&y=" + y + "&z=" + z
            };
        }
        for (String u : urls) {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(u).openConnection();
                conn.setConnectTimeout(4500); conn.setReadTimeout(4500);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 17; V2550)");
                if (conn.getResponseCode() == 200) {
                    try (InputStream is = conn.getInputStream()) {
                        Bitmap bm = BitmapFactory.decodeStream(is);
                        if (bm != null) return bm;
                    }
                }
            } catch (Exception ignored) {
            } finally { if (conn != null) conn.disconnect(); }
        }
        return null;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4500); conn.setReadTimeout(4500);
            conn.setRequestProperty("User-Agent", "KilitHUD/1.1-eco");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                String line; while ((line = br.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) { return null; } finally { if (conn != null) conn.disconnect(); }
    }

    private static String weatherCodeToTurkish(int code) {
        if (code == 0) return "Açık";
        if (code == 1) return "Az Bulutlu";
        if (code == 2) return "Parçalı Bulutlu";
        if (code == 3) return "Kapalı";
        if (code == 45 || code == 48) return "Sisli";
        if (code >= 51 && code <= 57) return "Çiseleyen Yağmur";
        if (code >= 61 && code <= 67) return "Yağmurlu";
        if (code >= 71 && code <= 77) return "Kar Yağışlı";
        if (code >= 80 && code <= 82) return "Sağanak Yağışlı";
        if (code >= 95) return "Gök Gürültülü Fırtına";
        return "Güncel";
    }
}
