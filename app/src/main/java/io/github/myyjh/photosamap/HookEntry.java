package io.github.myyjh.photosamap;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * libxposed API 102 entry point. The module has a static scope (scope.list) containing only
 * com.google.android.apps.photos, so LSPosed / Vector never lets the user select other apps.
 *
 * Google Photos 8.4.0.1038368332 uses R8-obfuscated Maps wrapper classes:
 *   byag = GoogleMap wrapper, byau = IGoogleMapDelegate proxy,
 *   bybh = MarkerOptions, bybg = Marker, bybb = BitmapDescriptorFactory.
 */
public final class HookEntry extends XposedModule {
    private static final String TAG = "PhotosAMap";
    private static final String PKG = "com.google.android.apps.photos";
    private static final long TESTED_VERSION_CODE = 52841751L;
    private static final String OVERLAY_TAG = "photos_amap_overlay_v1";

    // Never create a Handler in <clinit>; module classes can be loaded in framework processes.
    private static volatile Handler mainHandler;
    private static volatile XposedInterface sXposed;
    private static volatile boolean loggedAttach;
    private static volatile boolean loggedDetailAttach;
    private boolean processEnabled;
    private boolean hooksInstalled;

    private static Handler mainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            synchronized (HookEntry.class) {
                h = mainHandler;
                if (h == null) mainHandler = h = new Handler(Looper.getMainLooper());
            }
        }
        return h;
    }

    static void log(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {}
        XposedInterface x = sXposed;
        if (x != null) {
            try {
                x.log(Log.INFO, TAG, message);
            } catch (Throwable ignored) {}
        }
    }

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        sXposed = this;
        processEnabled = PKG.equals(param.getProcessName());
        if (processEnabled) {
            log("loaded Google Photos process; targetVersionCode=" + TESTED_VERSION_CODE);
        }
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam pkg) {
        if (!processEnabled || hooksInstalled || !PKG.equals(pkg.getPackageName())) return;
        hooksInstalled = true;
        installHooks(pkg.getClassLoader());
    }

    private void installHooks(final ClassLoader cl) {
        try {
            final Class<?> byau = Reflect.findClass("byau", cl);
            final Class<?> byag = Reflect.findClass("byag", cl);
            final Class<?> bybh = Reflect.findClass("bybh", cl);
            final Class<?> bybg = Reflect.findClass("bybg", cl);
            final Class<?> bxbj = Reflect.findClass("bxbj", cl);
            final Class<?> bybb = Reflect.findClass("bybb", cl);
            final Class<?> latLng = Reflect.findClass("com.google.android.gms.maps.model.LatLng", cl);
            final Class<?> anev = Reflect.findClass("Laoag", cl);
            log("map classes resolved: byag=" + byag.getName() + " bybg=" + bybg.getName());

            // marker options → byag.b(bybh) returns bybg (Marker)
            final Method mAddMarker = Reflect.method(byag, "b", bybh);
            hook(mAddMarker).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object marker = result;
                    Object options = chain.getArg(0);
                    if (marker != null && options != null) {
                        Object ll = Reflect.getObjectField(options, "a");
                        if (ll != null) {
                            double lat = Reflect.getDoubleField(ll, "a");
                            double lng = Reflect.getDoubleField(ll, "b");
                            Object descriptor = Reflect.getObjectField(options, "q");
                            Bitmap icon = IconUtil.fromDescriptor(descriptor);
                            MapRegistry.MapState state = MapRegistry.stateFor(chain.getThisObject());
                            MapRegistry.addMarker(state, marker, lat, lng, icon);
                            if (!state.markerLogged) {
                                state.markerLogged = true;
                                log("first marker captured; state@"
                                        + Integer.toHexString(System.identityHashCode(state)));
                            }
                        }
                    }
                } catch (Throwable t) {
                    log("addMarker hook: " + t);
                }
                return result;
            });

            final Method mClear = Reflect.method(byag, "c");
            hook(mClear).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    MapRegistry.clear(MapRegistry.stateFor(chain.getThisObject()));
                } catch (Throwable t) {
                    log("clear hook: " + t);
                }
                return result;
            });

            final Method mPadding = Reflect.method(byag, "m", int.class, int.class, int.class, int.class);
            hook(mPadding).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    MapRegistry.MapState s = MapRegistry.stateFor(chain.getThisObject());
                    s.padL = (Integer) chain.getArg(0);
                    s.padT = (Integer) chain.getArg(1);
                    s.padR = (Integer) chain.getArg(2);
                    s.padB = (Integer) chain.getArg(3);
                    s.touch();
                } catch (Throwable ignored) {}
                return result;
            });

            final Method mSetType = Reflect.method(byag, "e", int.class);
            hook(mSetType).intercept(chain -> {
                try {
                    Object self = chain.getThisObject();
                    int type = (Integer) chain.getArg(0);
                    MapRegistry.MapState s = MapRegistry.stateFor(self);
                    if (s.internalNoneCall) return chain.proceed();
                    if (s.mapType != type) log("map type -> " + type);
                    s.mapType = type;
                    s.touch();
                    if (type != 0) {
                        // Never let Google load its own basemap under our AMap canvas.
                        // 0 == GoogleMap.MAP_TYPE_NONE: camera and markers keep working,
                        // but the SDK displays no Google basemap tiles.
                        if (!s.baseMapSuppressed) {
                            s.baseMapSuppressed = true;
                            log("Google basemap suppressed (MAP_TYPE_NONE), requested type=" + type);
                        }
                        return chain.proceed(new Object[]{0});
                    }
                } catch (Throwable t) {
                    log("map-type hook: " + t);
                }
                return chain.proceed();
            });

            final Method mRemove = Reflect.method(bybg, "d");
            hook(mRemove).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    MapRegistry.removeMarker(chain.getThisObject());
                } catch (Throwable ignored) {}
                return result;
            });

            final Method mMove = Reflect.method(bybg, "f", latLng);
            hook(mMove).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object ll = chain.getArg(0);
                    if (ll != null) {
                        MapRegistry.moveMarker(chain.getThisObject(),
                                Reflect.getDoubleField(ll, "a"),
                                Reflect.getDoubleField(ll, "b"));
                    }
                } catch (Throwable ignored) {}
                return result;
            });

            final Method mIcon = Reflect.method(bybg, "j", bxbj);
            hook(mIcon).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    MapRegistry.updateIcon(chain.getThisObject(),
                            IconUtil.fromDescriptor(chain.getArg(0)));
                } catch (Throwable ignored) {}
                return result;
            });

            // BitmapDescriptorFactory.fromBitmap(Bitmap): remember the local bitmap under the
            // returned BitmapDescriptor wrapper so our marker redraw can show the real thumbnail.
            final Method fromBitmap = Reflect.method(bybb, "o", Bitmap.class);
            hook(fromBitmap).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object arg = chain.getArg(0);
                    if (arg instanceof Bitmap && result != null) {
                        IconUtil.register(result, (Bitmap) arg);
                    }
                } catch (Throwable ignored) {}
                return result;
            });

            // Register the MapExplore wrapper as soon as the app's onMapReady callback runs.
            // Even without this hook addMarker() would lazily create the same state, but this
            // also covers maps that do not add a marker yet.
            try {
                final Method mMapReady = Reflect.method(anev, "aY", byag, Bundle.class);
                hook(mMapReady).intercept(chain -> {
                    try {
                        Object map = chain.getArg(0);
                        if (map != null) MapRegistry.stateFor(map);
                    } catch (Throwable t) {
                        log("MapExplore map-ready hook: " + t);
                    }
                    return chain.proceed();
                });
                log("MapExplore map-ready hook installed");
            } catch (Throwable t) {
                log("MapExplore map-ready hook failed: " + t);
            }

            // Photo details uses public com.google.android.gms.maps.MapView. Wrap its
            // obfuscated callback byam.a(byag) so each MapView gets its own MapState.
            try {
                final Class<?> gmsMapView = Reflect.findClass("com.google.android.gms.maps.MapView", cl);
                final Class<?> byam = Reflect.findClass("byam", cl);
                final Method mGetMapAsync = Reflect.method(gmsMapView, "a", byam);
                hook(mGetMapAsync).intercept(chain -> {
                    try {
                        Object callback = chain.getArg(0);
                        if (callback != null && !Proxy.isProxyClass(callback.getClass())) {
                            Object wrapped = Proxy.newProxyInstance(byam.getClassLoader(),
                                    new Class<?>[]{byam}, new MapViewReadyHandler(chain.getThisObject(), callback));
                            return chain.proceed(new Object[]{wrapped});
                        }
                    } catch (Throwable t) {
                        log("MapView callback wrap: " + t);
                    }
                    return chain.proceed();
                });
                log("photo-detail MapView hook installed");
            } catch (Throwable t) {
                log("photo-detail MapView hook failed: " + t);
            }

            final Method onResume = Reflect.method(Activity.class, "onResume");
            hook(onResume).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    scheduleScan((Activity) chain.getThisObject());
                } catch (Throwable t) {
                    log("onResume hook: " + t);
                }
                return result;
            });

            log("hooks installed");
        } catch (Throwable t) {
            log("INSTALL FAILED: " + t + "\n" + Log.getStackTraceString(t));
        }
    }

    private static void scheduleScan(Activity activity) {
        final WeakReference<Activity> ref = new WeakReference<>(activity);
        long[] delays = {0L, 150L, 400L, 900L, 1800L, 3000L, 5000L};
        for (final long delay : delays) {
            mainHandler().postDelayed(new Runnable() {
                @Override public void run() {
                    Activity a = ref.get();
                    if (a == null || a.isFinishing() || a.isDestroyed()) return;
                    try {
                        attachToMap(a);
                    } catch (Throwable t) {
                        log("attach: " + t);
                    }
                }
            }, delay);
        }
    }

    private static void attachToMap(Activity activity) {
        attachExploreMap(activity);
        attachPhotoDetailMaps(activity);
    }

    private static void attachExploreMap(Activity activity) {
        int mapId = activity.getResources().getIdentifier("map", "id", PKG);
        if (mapId == 0) return;
        View mapRoot = activity.findViewById(mapId);
        if (mapRoot == null) return;
        TextureView renderer = findMapTexture(mapRoot, 0);
        if (renderer == null) return;
        ViewParent vp = renderer.getParent();
        if (!(vp instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) vp;
        MapOverlay overlay = null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c instanceof MapOverlay) {
                overlay = (MapOverlay) c;
                break;
            }
        }
        if (overlay == null) {
            overlay = new MapOverlay(parent.getContext(), true);
            overlay.setTag(OVERLAY_TAG);
            parent.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!loggedAttach) {
                loggedAttach = true;
                log("AMap overlay attached: renderer=" + renderer.getClass().getName()
                        + " parent=" + parent.getClass().getName()
                        + " size=" + parent.getWidth() + "x" + parent.getHeight());
            }
        }
        overlay.wake();
    }

    private static void attachPhotoDetailMaps(Activity activity) {
        List<View> views = new ArrayList<>();
        collectPublicMapViews(activity.getWindow().getDecorView(), views, 0);
        for (View v : views) {
            MapRegistry.MapState state = MapRegistry.stateForMapView(v);
            if (state != null) attachMapViewOverlay(v, state);
        }
    }

    private static void collectPublicMapViews(View v, List<View> out, int depth) {
        if (depth > 30) return;
        if ("com.google.android.gms.maps.MapView".equals(v.getClass().getName())) {
            out.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                collectPublicMapViews(g.getChildAt(i), out, depth + 1);
            }
        }
    }

    /** Adds one AMap canvas inside the public MapView that already got its GMS callback. */
    private static void attachMapViewOverlay(Object mapViewObject, MapRegistry.MapState state) {
        if (state == null || !(mapViewObject instanceof ViewGroup)) return;
        ViewGroup mapView = (ViewGroup) mapViewObject;
        MapOverlay overlay = null;
        for (int i = 0; i < mapView.getChildCount(); i++) {
            View c = mapView.getChildAt(i);
            if (c instanceof MapOverlay) {
                overlay = (MapOverlay) c;
                break;
            }
        }
        if (overlay == null) {
            overlay = new MapOverlay(mapView.getContext(), false);
            overlay.setTag(OVERLAY_TAG);
            mapView.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!loggedDetailAttach) {
                loggedDetailAttach = true;
                log("photo-detail AMap overlay attached: " + mapView.getWidth() + "x" + mapView.getHeight());
            }
        }
        overlay.bind(state);
    }

    /** Proxy for byam.a(byag) which keeps the association between MapView and map state. */
    private static final class MapViewReadyHandler implements InvocationHandler {
        private final Object mapView;
        private final Object original;

        MapViewReadyHandler(Object mapView, Object original) {
            this.mapView = mapView;
            this.original = original;
        }

        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                if ("toString".equals(method.getName())) return "PhotosAMapMapReady(" + original + ")";
            }
            final MapRegistry.MapState state;
            if ("a".equals(method.getName()) && args != null && args.length == 1 && args[0] != null) {
                state = MapRegistry.stateFor(args[0]);
                MapRegistry.bindMapView(mapView, state);
            } else {
                state = null;
            }
            try {
                return method.invoke(original, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            } finally {
                if (state != null) {
                    Runnable attach = new Runnable() {
                        @Override public void run() {
                            try {
                                attachMapViewOverlay(mapView, state);
                            } catch (Throwable t) {
                                log("photo-detail attach: " + t);
                            }
                        }
                    };
                    if (Looper.myLooper() == Looper.getMainLooper()) attach.run();
                    else mainHandler().post(attach);
                }
            }
        }
    }

    private static TextureView findMapTexture(View v, int depth) {
        if (depth > 12) return null;
        if (v instanceof TextureView) {
            String cn = v.getClass().getName();
            if (cn.startsWith("m140.") || cn.startsWith("com.google.maps.")
                    || cn.startsWith("com.google.android.gms.maps.") || cn.equals("android.view.TextureView")) {
                return (TextureView) v;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextureView t = findMapTexture(g.getChildAt(i), depth + 1);
                if (t != null) return t;
            }
        }
        return null;
    }
}
