package io.github.myyjh.photosamap;

import android.graphics.Bitmap;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** State collected from the obfuscated Google Maps wrapper used by Google Photos 8.4.0. */
final class MapRegistry {
    private MapRegistry() {}

    static final class CameraPos {
        final double lat, lng;
        final float zoom, tilt, bearing;

        CameraPos(double lat, double lng, float zoom, float tilt, float bearing) {
            this.lat = lat;
            this.lng = lng;
            this.zoom = zoom;
            this.tilt = tilt;
            this.bearing = bearing;
        }

        boolean valid() {
            return Double.isFinite(lat) && Double.isFinite(lng) && Float.isFinite(zoom)
                    && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 && zoom > 0.25f;
        }

        boolean same(CameraPos o) {
            return o != null && Math.abs(lat - o.lat) < 1e-7 && Math.abs(lng - o.lng) < 1e-7
                    && Math.abs(zoom - o.zoom) < 1e-4f && Math.abs(bearing - o.bearing) < 1e-2f
                    && Math.abs(tilt - o.tilt) < 1e-2f;
        }
    }

    static final class Pin {
        final MapState state;
        final WeakReference<Object> marker;
        volatile double lat, lng;
        volatile Bitmap icon;
        volatile boolean alive = true;

        Pin(MapState state, Object marker, double lat, double lng, Bitmap icon) {
            this.state = state;
            this.marker = new WeakReference<>(marker);
            this.lat = lat;
            this.lng = lng;
            this.icon = icon;
        }
    }

    static final class MapState {
        final WeakReference<Object> map;
        final long createdAt = SystemClock.uptimeMillis();
        final CopyOnWriteList pins = new CopyOnWriteList();
        volatile long activeAt = SystemClock.uptimeMillis();
        volatile int mapType = 1;
        volatile int padL, padT, padR, padB;
        volatile boolean ownedByPublicMapView;
        volatile boolean markerLogged;
        volatile boolean baseMapSuppressed;
        volatile boolean internalNoneCall;

        MapState(Object map) {
            this.map = new WeakReference<>(map);
        }

        void touch() {
            activeAt = SystemClock.uptimeMillis();
        }

        CameraPos camera() {
            Object m = map.get();
            if (m == null) return null;
            try {
                Object cam = Reflect.callMethod(m, "a");
                if (cam == null) return null;
                Object target = Reflect.getObjectField(cam, "a");
                if (target == null) return null;
                double lat = Reflect.getDoubleField(target, "a");
                double lng = Reflect.getDoubleField(target, "b");
                float zoom = Reflect.getFloatField(cam, "b");
                float tilt = Reflect.getFloatField(cam, "c");
                float bearing = Reflect.getFloatField(cam, "d");
                CameraPos p = new CameraPos(lat, lng, zoom, tilt, bearing);
                return p.valid() ? p : null;
            } catch (Throwable ignored) {
                return null;
            }
        }

        Pin addMarker(Object marker, double lat, double lng, Bitmap icon) {
            Pin p = new Pin(this, marker, lat, lng, icon);
            pins.add(p);
            synchronized (MARKER_TO_PIN) {
                MARKER_TO_PIN.put(marker, p);
            }
            touch();
            return p;
        }

        void clear() {
            for (Object o : pins.snapshot()) {
                Pin p = (Pin) o;
                p.alive = false;
                Object marker = p.marker.get();
                if (marker != null) {
                    synchronized (MARKER_TO_PIN) {
                        MARKER_TO_PIN.remove(marker);
                    }
                }
            }
            pins.clear();
            touch();
        }

        Object[] pinSnapshot() {
            return pins.snapshot();
        }
    }

    /** Tiny copy-on-write list; avoids a dependency on AndroidX and is safe to read from onDraw. */
    static final class CopyOnWriteList {
        private volatile Object[] items = new Object[0];

        synchronized void add(Object o) {
            if (items.length >= 600) return;
            Object[] next = new Object[items.length + 1];
            System.arraycopy(items, 0, next, 0, items.length);
            next[items.length] = o;
            items = next;
        }

        synchronized void clear() {
            items = new Object[0];
        }

        synchronized void remove(Object o) {
            int at = -1;
            for (int i = 0; i < items.length; i++) {
                if (items[i] == o) {
                    at = i;
                    break;
                }
            }
            if (at < 0) return;
            if (items.length == 1) {
                items = new Object[0];
                return;
            }
            Object[] next = new Object[items.length - 1];
            System.arraycopy(items, 0, next, 0, at);
            System.arraycopy(items, at + 1, next, at, items.length - at - 1);
            items = next;
        }

        Object[] snapshot() {
            return items;
        }
    }

    private static final Map<Object, MapState> BY_MAP =
            Collections.synchronizedMap(new WeakHashMap<Object, MapState>());
    private static final Map<Object, Pin> MARKER_TO_PIN =
            Collections.synchronizedMap(new WeakHashMap<Object, Pin>());
    private static final Map<Object, MapState> VIEW_TO_STATE =
            Collections.synchronizedMap(new WeakHashMap<Object, MapState>());
    private static volatile WeakReference<MapState> newest =
            new WeakReference<>(null);

    static MapState onMap(Object bxbk) {
        MapState state = new MapState(bxbk);
        BY_MAP.put(bxbk, state);
        newest = new WeakReference<>(state);
        return state;
    }

    static MapState stateFor(Object bxbk) {
        MapState s = BY_MAP.get(bxbk);
        if (s == null) {
            s = onMap(bxbk);
            HookEntry.log("GoogleMap wrapper created -> state@" + Integer.toHexString(System.identityHashCode(s)));
        }
        return s;
    }

    static MapState latest() {
        MapState s = newest.get();
        return s;
    }

    /** Newest map that is not owned by a public com.google.android.gms.maps.MapView. */
    static MapState latestUnbound() {
        MapState best = null;
        synchronized (BY_MAP) {
            for (MapState s : BY_MAP.values()) {
                if (s.ownedByPublicMapView) continue;
                if (best == null || s.createdAt > best.createdAt) best = s;
            }
        }
        return best;
    }

    static void bindMapView(Object mapView, MapState state) {
        if (mapView == null || state == null) return;
        state.ownedByPublicMapView = true;
        VIEW_TO_STATE.put(mapView, state);
    }

    /**
     * Switch the underlying GoogleMap to MAP_TYPE_NONE (0) after our AMap canvas exists.
     * This is Google's documented "no base map tiles" mode: camera, gestures and markers
     * keep working, but the SDK no longer downloads Google basemap tiles for this view.
     */
    static boolean disableGoogleBase(MapState state) {
        if (state == null || state.baseMapSuppressed || state.internalNoneCall) return false;
        Object map = state.map.get();
        if (map == null) return false;
        state.internalNoneCall = true;
        try {
            Reflect.callMethod(map, "e", 0);
            state.baseMapSuppressed = true;
            state.touch();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            state.internalNoneCall = false;
        }
    }

    static MapState stateForMapView(Object mapView) {
        return VIEW_TO_STATE.get(mapView);
    }

    static Pin pinFor(Object marker) {
        synchronized (MARKER_TO_PIN) {
            return MARKER_TO_PIN.get(marker);
        }
    }

    static Pin addMarker(MapState state, Object marker, double lat, double lng, Bitmap icon) {
        if (state == null || marker == null) return null;
        return state.addMarker(marker, lat, lng, icon);
    }

    static void clear(MapState state) {
        if (state != null) state.clear();
    }

    static void removeMarker(Object marker) {
        Pin p;
        synchronized (MARKER_TO_PIN) {
            p = MARKER_TO_PIN.remove(marker);
        }
        if (p != null && p.alive) {
            p.alive = false;
            p.state.pins.remove(p);
            p.state.touch();
        }
    }

    static void moveMarker(Object marker, double lat, double lng) {
        Pin p = pinFor(marker);
        if (p != null) {
            p.lat = lat;
            p.lng = lng;
            p.state.touch();
        }
    }

    static void updateIcon(Object marker, Bitmap bitmap) {
        Pin p = pinFor(marker);
        if (p != null) {
            p.icon = bitmap;
            p.state.touch();
        }
    }

    static List<MapState> all() {
        synchronized (BY_MAP) {
            return new ArrayList<>(BY_MAP.values());
        }
    }
}
