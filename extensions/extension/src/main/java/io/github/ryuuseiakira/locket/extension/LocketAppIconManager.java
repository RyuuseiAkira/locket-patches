// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketAppIconManager.java
// Java / Android API 26+ / Dynamic 35-icon launcher alias manager & anti-reset guard

package io.github.ryuuseiakira.locket.extension;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Manages all 35 built-in {@code MainActivity*} launcher aliases declared in Locket's
 * {@code AndroidManifest.xml}.
 *
 * <p>100% non-root: uses standard Android {@link PackageManager#setComponentEnabledSetting}
 * with {@link PackageManager#DONT_KILL_APP}, defers component state mutations until the host
 * Activity pauses/stops so Android AMS never finishes {@code MainActivity} mid-session, disables
 * the stock {@code .MainActivity} launcher component alongside inactive aliases so duplicate icons
 * never appear, and mirrors the chosen icon into Locket's {@code ChangeIconModule}
 * SharedPreferences cache while preventing Locket's JS {@code ChangeAppIconSheet} from silently
 * resetting unlocked Gold/event icons back to {@code Default} on startup.
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
public final class LocketAppIconManager {

    public static final String DEFAULT_ICON = "Default";
    private static final String MAIN_ACTIVITY_PREFIX = "MainActivity";
    private static final String BASE_MAIN_ACTIVITY_SUFFIX = ".MainActivity";
    private static final String STOCK_ICON_PREFS = "ChangeIconModule";
    private static final String STOCK_ICON_KEY = "current_icon";
    static final String PREF_LOCKED_CUSTOM_ICON = "lp_custom_app_icon";

    private static final Object ICON_LOCK = new Object();
    private static volatile String pendingIconName;

    public static final class IconItem {
        public final String iconName;
        public final String componentClassName;
        public final String displayLabel;
        public final String category;
        public final boolean active;
        public final Drawable iconDrawable;

        public IconItem(
                String iconName,
                String componentClassName,
                String displayLabel,
                String category,
                boolean active,
                Drawable iconDrawable
        ) {
            this.iconName = iconName;
            this.componentClassName = componentClassName;
            this.displayLabel = displayLabel;
            this.category = category;
            this.active = active;
            this.iconDrawable = iconDrawable;
        }
    }

    private static final class AliasComponent {
        final String iconName;
        final String componentClassName;
        final boolean manifestEnabled;

        AliasComponent(String iconName, String componentClassName, boolean manifestEnabled) {
            this.iconName = iconName;
            this.componentClassName = componentClassName;
            this.manifestEnabled = manifestEnabled;
        }
    }

    private LocketAppIconManager() {
    }

    /**
     * Hooked at instruction 0 of {@code ChangeIconModule.changeIcon(String)}.
     * Returns {@code true} to block an automatic JS reset to {@code "Default"} when the user
     * has intentionally chosen a custom icon via App Icon Studio.
     */
    public static boolean shouldBlockStockReset(String requestedIconName) {
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.APP_ICON_STUDIO)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.APP_ICON_STUDIO)) {
            return false;
        }
        String locked = getLockedCustomIcon();
        if (locked.isEmpty() || DEFAULT_ICON.equalsIgnoreCase(locked)) {
            return false;
        }
        if (requestedIconName == null || DEFAULT_ICON.equalsIgnoreCase(requestedIconName.trim())) {
            LocketPatchesLogger.info(
                    "AppIcon",
                    "Blocked automatic JS reset to Default (keeping locked icon: " + locked + ")"
            );
            return true;
        }
        return false;
    }

    /** Returns the user's locked custom icon name (empty if using Default / stock). */
    public static String getLockedCustomIcon() {
        return LocketPatchesSettings.getExtraString(PREF_LOCKED_CUSTOM_ICON, "");
    }

    /**
     * Lightweight manifest alias enumeration that never decodes {@code Drawable} bitmaps via
     * {@link ActivityInfo#loadIcon(PackageManager)} on the UI thread.
     */
    @SuppressWarnings("deprecation")
    private static List<AliasComponent> resolveAliasComponentNames(Context context) {
        List<AliasComponent> aliases = new ArrayList<>();
        if (context == null) {
            return aliases;
        }
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        if (pm == null || pkg == null) {
            return aliases;
        }
        try {
            int flags = PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS;
            PackageInfo pi = pm.getPackageInfo(pkg, flags);
            ActivityInfo[] activities = pi != null ? pi.activities : null;
            if (activities == null) {
                return aliases;
            }
            for (ActivityInfo info : activities) {
                if (info == null || info.name == null) {
                    continue;
                }
                String iconName = extractIconName(info.name);
                if (iconName == null) {
                    continue;
                }
                aliases.add(new AliasComponent(iconName, info.name, info.enabled));
            }
        } catch (Throwable t) {
            LocketPatchesLogger.warn("AppIcon", "Failed to resolve icon aliases: " + t.getMessage());
        }
        return aliases;
    }

    /** Discovers all launcher icon aliases currently present in the installed APK manifest. */
    @SuppressWarnings("deprecation")
    public static List<IconItem> discoverAvailableIcons(Context context) {
        List<IconItem> result = new ArrayList<>();
        if (context == null) {
            return result;
        }
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        String activeIcon = getActiveIconName(context);

        try {
            int flags = PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS;
            PackageInfo pi = pm.getPackageInfo(pkg, flags);
            ActivityInfo[] activities = pi != null ? pi.activities : null;
            if (activities == null) {
                return result;
            }
            for (ActivityInfo info : activities) {
                if (info == null || info.name == null) {
                    continue;
                }
                String iconName = extractIconName(info.name);
                if (iconName == null) {
                    continue;
                }
                Drawable drawable = null;
                try {
                    drawable = info.loadIcon(pm);
                } catch (Throwable ignored) {
                }
                boolean isCurrent = iconName.equalsIgnoreCase(activeIcon);
                result.add(new IconItem(
                        iconName,
                        info.name,
                        formatDisplayLabel(iconName),
                        categorizeIcon(iconName),
                        isCurrent,
                        drawable
                ));
            }
        } catch (Throwable t) {
            LocketPatchesLogger.warn("AppIcon", "Failed to enumerate app icons: " + t.getMessage());
        }

        Collections.sort(result, new Comparator<IconItem>() {
            @Override
            public int compare(IconItem a, IconItem b) {
                int rankA = categoryOrder(a.category);
                int rankB = categoryOrder(b.category);
                if (rankA != rankB) {
                    return Integer.compare(rankA, rankB);
                }
                if (DEFAULT_ICON.equals(a.iconName) && !DEFAULT_ICON.equals(b.iconName)) {
                    return -1;
                }
                if (DEFAULT_ICON.equals(b.iconName) && !DEFAULT_ICON.equals(a.iconName)) {
                    return 1;
                }
                return a.displayLabel.compareToIgnoreCase(b.displayLabel);
            }
        });
        return result;
    }

    /** Queries any staged pending icon first, then PackageManager for the enabled {@code MainActivity*} alias. */
    public static String getActiveIconName(Context context) {
        String pending = pendingIconName;
        if (pending != null && !pending.isEmpty()) {
            return pending;
        }
        if (context == null) {
            return DEFAULT_ICON;
        }
        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        if (pm != null && pkg != null) {
            try {
                List<AliasComponent> aliases = resolveAliasComponentNames(context);
                for (AliasComponent alias : aliases) {
                    int state = pm.getComponentEnabledSetting(new ComponentName(pkg, alias.componentClassName));
                    if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                        return alias.iconName;
                    }
                    if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && alias.manifestEnabled) {
                        return alias.iconName;
                    }
                }
                int baseState = pm.getComponentEnabledSetting(
                        new ComponentName(pkg, pkg + BASE_MAIN_ACTIVITY_SUFFIX));
                if (baseState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        || baseState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                    return DEFAULT_ICON;
                }
            } catch (Throwable ignored) {
            }
        }
        String locked = getLockedCustomIcon();
        return locked.isEmpty() ? DEFAULT_ICON : locked;
    }

    /**
     * Stages the launcher icon switch to {@code targetIconName} (e.g. {@code "BlackOnGold"} or
     * {@code "Default"}) and applies {@link PackageManager#setComponentEnabledSetting} immediately
     * if backgrounded, or defers until {@code MainActivity} pauses/stops so AMS never finishes the
     * live foreground Activity.
     */
    public static boolean applyIcon(Context context, String targetIconName) {
        if (context == null || targetIconName == null || targetIconName.trim().isEmpty()) {
            return false;
        }
        String cleanTarget = targetIconName.trim();
        List<AliasComponent> aliases = resolveAliasComponentNames(context);
        AliasComponent chosen = null;
        for (AliasComponent alias : aliases) {
            if (alias.iconName.equalsIgnoreCase(cleanTarget)) {
                chosen = alias;
                break;
            }
        }
        if (chosen == null) {
            LocketPatchesLogger.warn("AppIcon", "Requested icon alias not found in manifest: " + cleanTarget);
            return false;
        }

        String chosenIconName = chosen.iconName;
        // Mirror into stock ChangeIconModule SharedPreferences so JS UI agrees with launcher state.
        try {
            SharedPreferences stockPrefs = context.getSharedPreferences(STOCK_ICON_PREFS, Context.MODE_PRIVATE);
            stockPrefs.edit().putString(STOCK_ICON_KEY, chosenIconName).apply();
        } catch (Throwable ignored) {
        }

        // Lock custom choice (or clear lock when returning to Default).
        if (DEFAULT_ICON.equalsIgnoreCase(chosenIconName)) {
            LocketPatchesSettings.setExtraString(context, PREF_LOCKED_CUSTOM_ICON, "");
        } else {
            LocketPatchesSettings.setExtraString(context, PREF_LOCKED_CUSTOM_ICON, chosenIconName);
        }

        synchronized (ICON_LOCK) {
            pendingIconName = chosenIconName;
        }

        if (LocketLifecycle.getResumedActivity() == null) {
            flushPendingIconChange(context);
        } else {
            LocketPatchesLogger.info("AppIcon", "Scheduled launcher icon switch on pause -> " + chosenIconName);
        }
        return true;
    }

    /**
     * Commits any staged launcher icon change via {@link PackageManager#setComponentEnabledSetting}
     * once {@code MainActivity} is no longer resumed, enabling the chosen {@code MainActivity<Suffix>}
     * alias first and disabling all other 34 aliases plus {@code .MainActivity} (never touching
     * {@code .AppEntry}).
     */
    public static void flushPendingIconChange(Context context) {
        final String target;
        synchronized (ICON_LOCK) {
            target = pendingIconName;
            if (target == null || target.isEmpty() || context == null) {
                return;
            }
            pendingIconName = null;
        }

        PackageManager pm = context.getPackageManager();
        String pkg = context.getPackageName();
        if (pm == null || pkg == null) {
            return;
        }

        List<AliasComponent> aliases = resolveAliasComponentNames(context);
        AliasComponent chosen = null;
        for (AliasComponent alias : aliases) {
            if (alias.iconName.equalsIgnoreCase(target)) {
                chosen = alias;
                break;
            }
        }
        if (chosen == null) {
            LocketPatchesLogger.warn("AppIcon", "Pending icon alias not found in manifest: " + target);
            return;
        }

        try {
            // Enable the target alias first so Android Launcher always sees >= 1 active launcher entry.
            pm.setComponentEnabledSetting(
                    new ComponentName(pkg, chosen.componentClassName),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
            );
            for (AliasComponent alias : aliases) {
                if (alias.componentClassName.equals(chosen.componentClassName)) {
                    continue;
                }
                ComponentName cn = new ComponentName(pkg, alias.componentClassName);
                if (pm.getComponentEnabledSetting(cn) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(
                            cn,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                    );
                }
            }
            // Disable stock .MainActivity (enabled="true" in manifest) to prevent duplicate launcher icons.
            ComponentName baseMain = new ComponentName(pkg, pkg + BASE_MAIN_ACTIVITY_SUFFIX);
            if (pm.getComponentEnabledSetting(baseMain) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                pm.setComponentEnabledSetting(
                        baseMain,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                );
            }
            LocketPatchesLogger.info("AppIcon", "Switched launcher icon -> " + chosen.iconName);
        } catch (Throwable t) {
            LocketPatchesLogger.warn("AppIcon", "Failed to apply icon " + chosen.iconName + ": " + t.getMessage());
        }
    }

    /** Clears any locked custom launcher icon preference and stages/applies {@link #DEFAULT_ICON}. */
    public static void resetToDefaultIcon(Context context) {
        if (context == null) {
            return;
        }
        LocketPatchesSettings.setExtraString(context, PREF_LOCKED_CUSTOM_ICON, "");
        applyIcon(context, DEFAULT_ICON);
    }

    /**
     * Extracts the icon suffix from {@code com.locket.Locket.MainActivity<Name>}; returns
     * {@code null} for plain {@code MainActivity} and {@code AppEntry}.
     */
    public static String extractIconName(String fullClassName) {
        if (fullClassName == null || fullClassName.isEmpty()) {
            return null;
        }
        int lastDot = fullClassName.lastIndexOf('.');
        String simple = lastDot >= 0 ? fullClassName.substring(lastDot + 1) : fullClassName;
        if (!simple.startsWith(MAIN_ACTIVITY_PREFIX) || simple.length() <= MAIN_ACTIVITY_PREFIX.length()) {
            return null;
        }
        return simple.substring(MAIN_ACTIVITY_PREFIX.length());
    }

    /** Formats a camel-case manifest alias like {@code GoldOnBlackOutline} into {@code Gold On Black Outline}. */
    public static String formatDisplayLabel(String iconName) {
        if (iconName == null || iconName.isEmpty()) {
            return DEFAULT_ICON;
        }
        if ("YearOfTheHorse".equals(iconName)) {
            return "Year of the Horse";
        }
        if ("NoteBook".equals(iconName)) {
            return "Notebook";
        }
        StringBuilder out = new StringBuilder(iconName.length() + 6);
        for (int i = 0; i < iconName.length(); i++) {
            char c = iconName.charAt(i);
            if (i > 0) {
                char prev = iconName.charAt(i - 1);
                boolean upperAfterLower = Character.isUpperCase(c) && Character.isLowerCase(prev);
                boolean digitBoundary = (Character.isDigit(c) && !Character.isDigit(prev))
                        || (!Character.isDigit(c) && Character.isDigit(prev) && c != 'd' && c != 'D');
                if (upperAfterLower || digitBoundary) {
                    out.append(' ');
                }
            }
            out.append(c);
        }
        return out.toString().replace("Gem Bg ", "Gem ").replace("3d ", "3D ").replace("3d", "3D");
    }

    /** Groups manifest icon aliases into clean user-friendly collections. */
    public static String categorizeIcon(String iconName) {
        if (iconName == null) {
            return "Special";
        }
        String low = iconName.toLowerCase(Locale.US);
        if (low.equals("default") || low.contains("gold") || low.equals("pendant")) {
            return "Gold & Classic";
        }
        if (low.startsWith("pastel3d")) {
            return "3D Pastel";
        }
        if (low.startsWith("neon") || low.startsWith("waves")) {
            return "Neon & Waves";
        }
        if (low.startsWith("flowers") || low.startsWith("gembg")) {
            return "Flowers & Gems";
        }
        if (low.startsWith("flat")) {
            return "Minimal Flat";
        }
        return "Special";
    }

    private static int categoryOrder(String category) {
        if ("Gold & Classic".equals(category)) {
            return 0;
        }
        if ("3D Pastel".equals(category)) {
            return 1;
        }
        if ("Neon & Waves".equals(category)) {
            return 2;
        }
        if ("Flowers & Gems".equals(category)) {
            return 3;
        }
        if ("Minimal Flat".equals(category)) {
            return 4;
        }
        return 5;
    }
}
