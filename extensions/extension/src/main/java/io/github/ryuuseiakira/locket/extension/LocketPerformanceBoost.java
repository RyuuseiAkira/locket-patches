// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPerformanceBoost.java
// Java / Android API 26+ / OkHttp concurrency, Glide 768 MiB disk cache & App Check stall suppression
//
// Upstream concept & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (OkHttp Dispatcher, Glide disk cache & App Check auto-refresh boost)

package io.github.ryuuseiakira.locket.extension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runtime hooks for {@link LocketPatchFeature#HISTORY_SPEED_BOOST}:
 * <ol>
 *   <li>Raises OkHttp {@code Dispatcher} parallelism ({@code maxRequests=64},
 *       {@code maxRequestsPerHost=24}) via structural reflection so History grids download
 *       thumbnails concurrently without blocking on OkHttp's default 5-per-host cap.</li>
 *   <li>Expands Glide's internal disk cache from 250 MiB to 768 MiB so 100+ friend Histories stay
 *       warm locally across restarts.</li>
 *   <li>Suppresses Firebase App Check background token auto-refresh loops that stall History
 *       requests on non-root re-signed APKs.</li>
 * </ol>
 */
@SuppressWarnings("unused")
public final class LocketPerformanceBoost {

    public static final int BOOST_MAX_REQUESTS = 64;
    public static final int BOOST_MAX_REQUESTS_PER_HOST = 24;
    public static final long BOOST_GLIDE_DISK_CACHE_BYTES = 768L * 1024L * 1024L;

    private LocketPerformanceBoost() {
    }

    public static boolean isBoostActive() {
        return !LocketPatchesSettings.isPaused()
                && LocketPatchesSettings.isApplied(LocketPatchFeature.HISTORY_SPEED_BOOST)
                && LocketPatchesSettings.isActive(LocketPatchFeature.HISTORY_SPEED_BOOST);
    }

    /**
     * Hooked right before {@code return-void} in {@code okhttp3.Dispatcher.<init>()}.
     * Adjusts {@code maxRequests} and {@code maxRequestsPerHost} safely across obfuscated or
     * unobfuscated OkHttp builds.
     */
    public static void configureOkHttpDispatcher(Object dispatcher) {
        if (dispatcher == null || !isBoostActive()) {
            return;
        }
        try {
            Class<?> cls = dispatcher.getClass();
            boolean applied = false;
            // Try public setters first if preserved.
            try {
                Method setMax = cls.getMethod("setMaxRequests", int.class);
                Method setHost = cls.getMethod("setMaxRequestsPerHost", int.class);
                setMax.invoke(dispatcher, Integer.valueOf(BOOST_MAX_REQUESTS));
                setHost.invoke(dispatcher, Integer.valueOf(BOOST_MAX_REQUESTS_PER_HOST));
                applied = true;
            } catch (NoSuchMethodException ignored) {
            }
            // Fallback for R8-obfuscated OkHttp: locate the int fields initialized to 64 and 5.
            if (!applied) {
                for (Field f : cls.getDeclaredFields()) {
                    if (f.getType() != int.class) {
                        continue;
                    }
                    f.setAccessible(true);
                    int cur = f.getInt(dispatcher);
                    if (cur == 5) {
                        f.setInt(dispatcher, BOOST_MAX_REQUESTS_PER_HOST);
                        applied = true;
                    } else if (cur == 64 && BOOST_MAX_REQUESTS > 64) {
                        f.setInt(dispatcher, BOOST_MAX_REQUESTS);
                        applied = true;
                    }
                }
            }
            if (applied) {
                LocketPatchesLogger.debug("PerfBoost", "Raised OkHttp Dispatcher concurrency (perHost=" + BOOST_MAX_REQUESTS_PER_HOST + ")");
            }
        } catch (Throwable t) {
            LocketPatchesLogger.debug("PerfBoost", "OkHttp Dispatcher tune skipped: " + t.getMessage());
        }
    }

    /** Hooked into Glide's {@code InternalCacheDiskCacheFactory} size argument. */
    public static long resolveGlideDiskCacheBytes(long stockBytes) {
        if (!isBoostActive()) {
            return stockBytes;
        }
        return Math.max(stockBytes, BOOST_GLIDE_DISK_CACHE_BYTES);
    }

    /** Hooked into {@code ReactNativeFirebaseAppCheckModule} refresh methods. */
    public static boolean shouldSuppressAppCheckRefresh() {
        return isBoostActive();
    }

    /**
     * Hooked into {@code ReactNativeFirebaseAppCheckModule.setTokenAutoRefreshEnabled(String, boolean)}
     * (which carries 0 local registers in release R8 builds). Forces {@code false} when active and
     * passes through {@code requestedEnabled} unchanged when paused or disabled.
     */
    public static boolean resolveAppCheckAutoRefreshEnabled(boolean requestedEnabled) {
        return shouldSuppressAppCheckRefresh() ? false : requestedEnabled;
    }
}
