package io.github.myyjh.photosamap;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AMap canvas laid over the TextureView map renderer used by Photos' MapExplore page.
 *
 * Touch handling: this view deliberately does not consume gestures. Google's underlying
 * camera still handles pan/zoom and the app's photo callbacks keep firing, while this
 * view paints the map tiles and photo pins captured from the app.
 *
 * Map modes (byag.e(int), same values as GoogleMap.MAP_TYPE_*):
 *   1 normal  : AMap high-res road base + AMap transparent label overlay
 *   2 satellite: AMap satellite + AMap transparent label overlay
 *   3 terrain : AMap road base + global shaded relief + AMap label overlay
 *   4 hybrid  : same rendering as satellite + labels
 */
final class MapOverlay extends View {
    private static final int MAX_TILES = 48;
    private static final long ACTIVE_MS = 1200L;
    private static final long RETRY_MS = 7_000L;
    private static final String[] TILE_HOSTS = {"01", "02", "03", "04"};

    private static final int LAYER_ROAD = 0;
    private static final int LAYER_LABEL = 1;
    private static final int LAYER_SAT = 2;
    private static final int LAYER_TERRAIN = 3;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(4, new java.util.concurrent.ThreadFactory() {
        private final AtomicInteger n = new AtomicInteger();
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "PhotosAMap-tile-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });
    private static final Set<String> IN_FLIGHT = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final ConcurrentHashMap<String, Long> RETRY_AFTER = new ConcurrentHashMap<>();
    private static final LruCache<String, Bitmap> TILE_CACHE = new LruCache<String, Bitmap>(40 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint terrainPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint waitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();

    private final boolean autoSelect;
    private MapRegistry.MapState fixedState;
    private MapRegistry.MapState state;
    private MapRegistry.CameraPos lastCam;
    private int lastMapType;
    private long lastTouchAt = SystemClock.uptimeMillis();
    private boolean scheduled;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            scheduled = false;
            if (!isAttachedToWindow()) return;
            try {
                poll();
            } catch (Throwable ignored) {
                // Never take down the Photos process because of an overlay frame.
            }
            schedule(active() ? 16L : 150L);
        }
    };

    MapOverlay(Context context, boolean autoSelect) {
        super(context);
        this.autoSelect = autoSelect;
        density = context.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
        bgPaint.setColor(Color.rgb(240, 240, 236));
        waitPaint.setColor(Color.rgb(95, 103, 115));
        waitPaint.setTextSize(15f * density);
        waitPaint.setTextAlign(Paint.Align.CENTER);
        labelBgPaint.setColor(Color.argb(210, 255, 255, 255));
        labelPaint.setColor(Color.rgb(95, 103, 115));
        labelPaint.setTextSize(10.5f * density);
        terrainPaint.setAlpha(128); // 50% shaded relief over the AMap base
        pinFill.setColor(Color.rgb(25, 118, 210));
        pinStroke.setColor(Color.WHITE);
        pinStroke.setStyle(Paint.Style.STROKE);
        pinStroke.setStrokeWidth(2f * density);
    }

    /** Binds this overlay to the exact map callback that belongs to its MapView. */
    void bind(MapRegistry.MapState bound) {
        fixedState = bound;
        state = bound;
        lastCam = null;
        lastMapType = 0;
        wake();
    }

    private MapRegistry.MapState pickState() {
        return autoSelect ? MapRegistry.latestUnbound() : fixedState;
    }

    void wake() {
        lastTouchAt = SystemClock.uptimeMillis();
        MapRegistry.MapState s = state;
        if (s != null) s.touch();
        invalidate();
        schedule(0L);
    }

    private boolean active() {
        long now = SystemClock.uptimeMillis();
        long until = lastTouchAt;
        MapRegistry.MapState s = state;
        if (s != null) until = Math.max(until, s.activeAt);
        return now - until < ACTIVE_MS;
    }

    private void schedule(long delay) {
        if (!isAttachedToWindow()) return;
        if (scheduled) return;
        scheduled = true;
        if (delay <= 0L) handler.post(tick);
        else handler.postDelayed(tick, delay);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        wake();
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        scheduled = false;
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        wake();
        return false; // let the underlying Google camera receive the gesture
    }

    private void poll() {
        MapRegistry.MapState picked = pickState();
        if (picked != state) {
            state = picked;
            lastCam = null;
            lastMapType = 0;
            invalidate();
        }
        MapRegistry.MapState s = state;
        if (s == null) return;
        boolean dirty = false;
        if (s.mapType != lastMapType) {
            lastMapType = s.mapType;
            dirty = true;
        }
        MapRegistry.CameraPos cam = s.camera();
        if (cam != null && (lastCam == null || !cam.same(lastCam))) {
            lastCam = cam;
            dirty = true;
        }
        if (cam != null && !s.baseMapSuppressed) {
            // Some map surfaces (notably the photo-details MapView) never call
            // setMapType themselves. Disable their unused Google basemap once the
            // camera is ready; our AMap canvas is already painting on top.
            if (MapRegistry.disableGoogleBase(s)) {
                HookEntry.log("Google basemap suppressed (MAP_TYPE_NONE) for idle map state@"
                        + Integer.toHexString(System.identityHashCode(s)));
            }
        }
        if (dirty) {
            s.touch();
            lastTouchAt = SystemClock.uptimeMillis();
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), bgPaint);
        MapRegistry.MapState s = state;
        if (s == null) s = pickState();
        if (s != null && s != state) {
            state = s;
            lastCam = null;
            lastMapType = 0;
        }
        MapRegistry.CameraPos cam = lastCam;
        if (cam == null && s != null) {
            cam = s.camera();
            if (cam != null) lastCam = cam;
        }
        if (s == null || cam == null) {
            canvas.drawText("正在读取相册地图…", getWidth() / 2f, getHeight() / 2f, waitPaint);
            return;
        }
        try {
            drawBaseAndOverlays(canvas, s, cam);
            drawPins(canvas, s, cam);
            drawAttribution(canvas, s);
        } catch (Throwable ignored) {
            canvas.drawColor(Color.rgb(240, 240, 236));
        }
    }

    private void drawBaseAndOverlays(Canvas canvas, MapRegistry.MapState s, MapRegistry.CameraPos raw) {
        final double[] gcj = Geo.wgsToGcj(raw.lat, raw.lng);
        final int type = s.mapType;
        if (type == 2 || type == 4) {
            // AMap satellite imagery + its transparent AMap road/label overlay.
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_SAT, bitmapPaint);
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_LABEL, bitmapPaint);
        } else if (type == 3) {
            // AMap road base + global shaded relief (WGS-84 camera) + AMap labels.
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_ROAD, bitmapPaint);
            drawLayer(canvas, s, raw, raw.lat, raw.lng, LAYER_TERRAIN, terrainPaint);
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_LABEL, bitmapPaint);
        } else {
            // Default: crisp 2x AMap road base (labels stripped by the tile server at 2x)
            // plus a 1x transparent AMap label/road overlay, upscaled on the canvas.
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_ROAD, bitmapPaint);
            drawLayer(canvas, s, raw, gcj[0], gcj[1], LAYER_LABEL, bitmapPaint);
        }
    }

    private void drawLayer(Canvas canvas, MapRegistry.MapState s, MapRegistry.CameraPos raw,
                           double centerLat, double centerLng, int layer, Paint paint) {
        final double worldPx = 256.0 * density * Math.pow(2.0, raw.zoom);
        int z = (int) Math.floor(raw.zoom + 0.35);
        if (z < 3) z = 3;
        if (z > 18) z = 18;
        final int n = 1 << z;
        final double span = worldPx / n;
        final double camX = lonX(centerLng) * worldPx;
        final double camY = latY(centerLat) * worldPx;
        final float cx = s.padL + (getWidth() - s.padL - s.padR) / 2f;
        final float cy = s.padT + (getHeight() - s.padT - s.padB) / 2f;

        final int save = canvas.save();
        if (Math.abs(raw.bearing) > 0.05f) canvas.rotate(-raw.bearing, cx, cy);
        final double pad = Math.abs(raw.bearing) > 0.05f ? Math.max(getWidth(), getHeight()) * 0.35 : 0.0;
        final int minTx = (int) Math.floor((camX - cx - pad) / span);
        final int maxTx = (int) Math.ceil((camX + getWidth() - cx + pad) / span) - 1;
        final int minTy = Math.max(0, (int) Math.floor((camY - cy - pad) / span));
        final int maxTy = Math.min(n - 1, (int) Math.ceil((camY + getHeight() - cy + pad) / span) - 1);

        int count = 0;
        for (int ty = minTy; ty <= maxTy; ty++) {
            final float top = (float) (ty * span - camY + cy);
            final float bottom = (float) ((ty + 1) * span - camY + cy);
            for (int tx = minTx; tx <= maxTx; tx++) {
                if (count++ >= MAX_TILES) break;
                final int wx = ((tx % n) + n) % n;
                dst.set((float) (tx * span - camX + cx - 0.5), top - 0.5f,
                        (float) ((tx + 1) * span - camX + cx + 0.5), bottom + 0.5f);
                final String key = tileKey(layer, z, wx, ty);
                Bitmap bmp = TILE_CACHE.get(key);
                if (bmp != null && !bmp.isRecycled()) {
                    canvas.drawBitmap(bmp, null, dst, paint);
                } else {
                    drawParent(canvas, layer, z, wx, ty, dst, paint);
                    requestTile(layer, z, wx, ty);
                }
            }
        }
        canvas.restoreToCount(save);
    }

    private static String tileKey(int layer, int z, int x, int y) {
        return layer + "/" + z + "/" + x + "/" + y;
    }

    private void drawParent(Canvas canvas, int layer, int z, int x, int y, RectF out, Paint paint) {
        for (int step = 1; step <= 4; step++) {
            final int pz = z - step;
            if (pz < 3) break;
            final Bitmap p = TILE_CACHE.get(tileKey(layer, pz, x >> step, y >> step));
            if (p == null || p.isRecycled()) continue;
            final int divs = 1 << step;
            final int sx = x & (divs - 1);
            final int sy = y & (divs - 1);
            src.set((sx * p.getWidth()) / divs, (sy * p.getHeight()) / divs,
                    ((sx + 1) * p.getWidth()) / divs, ((sy + 1) * p.getHeight()) / divs);
            canvas.drawBitmap(p, src, out, paint);
            return;
        }
    }

    private void requestTile(final int layer, final int z, final int x, final int y) {
        final String key = tileKey(layer, z, x, y);
        long now = SystemClock.uptimeMillis();
        Long retry = RETRY_AFTER.get(key);
        if (retry != null && retry > now) return;
        if (!IN_FLIGHT.add(key)) return;
        POOL.execute(new Runnable() {
            @Override public void run() {
                Bitmap bitmap = null;
                try {
                    if (layer == LAYER_TERRAIN) {
                        String u = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Shaded_Relief/MapServer/tile/"
                                + z + "/" + y + "/" + x;
                        bitmap = download(u, false);
                    } else {
                        int start = Math.abs((x + y + z) % 4);
                        for (int i = 0; i < 4 && bitmap == null; i++) {
                            String hostNo = TILE_HOSTS[(start + i) % 4];
                            String u;
                            if (layer == LAYER_ROAD) {
                                u = "https://wprd" + hostNo + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scl=2&style=7"
                                        + "&x=" + x + "&y=" + y + "&z=" + z;
                            } else if (layer == LAYER_LABEL) {
                                u = "https://webst" + hostNo + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scl=1&style=8"
                                        + "&x=" + x + "&y=" + y + "&z=" + z;
                            } else {
                                u = "https://webst" + hostNo + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scl=1&style=6"
                                        + "&x=" + x + "&y=" + y + "&z=" + z;
                            }
                            bitmap = download(u, layer == LAYER_LABEL);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    IN_FLIGHT.remove(key);
                }
                if (bitmap != null) {
                    RETRY_AFTER.remove(key);
                    TILE_CACHE.put(key, bitmap);
                    handler.post(new Runnable() {
                        @Override public void run() { invalidate(); }
                    });
                } else {
                    RETRY_AFTER.put(key, SystemClock.uptimeMillis() + RETRY_MS);
                }
            }
        });
    }

    private static Bitmap download(String url, boolean preserveAlpha) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(9000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 17; Pixel 10 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36");
            conn.setRequestProperty("Accept", "image/png,image/*;q=0.8");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inPreferredConfig = preserveAlpha ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
            return BitmapFactory.decodeStream(conn.getInputStream(), null, opt);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private void drawPins(Canvas canvas, MapRegistry.MapState s, MapRegistry.CameraPos raw) {
        final double[] camGcj = Geo.wgsToGcj(raw.lat, raw.lng);
        final double worldPx = 256.0 * density * Math.pow(2.0, raw.zoom);
        final double camX = lonX(camGcj[1]) * worldPx;
        final double camY = latY(camGcj[0]) * worldPx;
        final float cx = s.padL + (getWidth() - s.padL - s.padR) / 2f;
        final float cy = s.padT + (getHeight() - s.padT - s.padB) / 2f;
        final double rad = Math.toRadians(raw.bearing);
        final double cos = Math.cos(rad);
        final double sin = Math.sin(rad);
        final float dotR = 5.5f * density;

        for (Object o : s.pinSnapshot()) {
            MapRegistry.Pin p = (MapRegistry.Pin) o;
            if (p == null || !p.alive) continue;
            double lat = p.lat, lng = p.lng;
            double[] gcj = Geo.wgsToGcj(lat, lng);
            double dx = lonX(gcj[1]) * worldPx - camX;
            if (dx > worldPx / 2.0) dx -= worldPx;
            else if (dx < -worldPx / 2.0) dx += worldPx;
            double dy = latY(gcj[0]) * worldPx - camY;
            float sx = (float) (cx + dx * cos + dy * sin);
            float sy = (float) (cy - dx * sin + dy * cos);
            if (sx < -80f || sx > getWidth() + 80f || sy < -80f || sy > getHeight() + 80f) continue;

            Bitmap icon = p.icon;
            if (icon != null && !icon.isRecycled()) {
                float w = icon.getWidth();
                float h = icon.getHeight();
                canvas.drawBitmap(icon, sx - w / 2f, sy - h / 2f, bitmapPaint);
            } else {
                canvas.drawCircle(sx, sy, dotR, pinFill);
                canvas.drawCircle(sx, sy, dotR, pinStroke);
            }
        }
    }

    private void drawAttribution(Canvas canvas, MapRegistry.MapState s) {
        if (getWidth() < 200) return;
        float x = 7f * density;
        float baseline = getHeight() - 7f * density;
        String text = s.mapType == 3 ? "高德地图 · 地形阴影 © Esri" : "高德地图";
        float tw = labelPaint.measureText(text);
        RectF box = new RectF(x - 3f * density, baseline - labelPaint.getTextSize() - 3f * density,
                x + tw + 4f * density, baseline + 3f * density);
        canvas.drawRoundRect(box, 4f * density, 4f * density, labelBgPaint);
        canvas.drawText(text, x, baseline, labelPaint);
    }

    private static double lonX(double lng) {
        return (lng + 180.0) / 360.0;
    }

    private static double latY(double lat) {
        double c = Math.max(-85.05112878, Math.min(85.05112878, lat));
        double s = Math.sin(Math.toRadians(c));
        return 0.5 - Math.log((1.0 + s) / (1.0 - s)) / (4.0 * Math.PI);
    }
}
