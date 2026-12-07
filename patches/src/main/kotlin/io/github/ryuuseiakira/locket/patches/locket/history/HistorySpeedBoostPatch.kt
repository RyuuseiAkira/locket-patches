// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/history/HistorySpeedBoostPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / History archive depth, parallel OkHttp CDN loading, 768 MiB Glide cache & App Check stall suppression
//
// Upstream concept & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (History cache/pagination, OkHttp concurrency & App Check refresh suppression)

package io.github.ryuuseiakira.locket.patches.locket.history

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_PERFORMANCE_BOOST_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.containsCallToMethod
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.localRegisterCount
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations
import io.github.ryuuseiakira.locket.patches.shared.smaliRegisterName

private val okHttpDispatcherInitFingerprint = Fingerprint(
    definingClass = "Lokhttp3/Dispatcher;",
    name = "<init>",
    parameters = emptyList(),
    returnType = "V",
)

/**
 * Dynamically matches Glide's `InternalCacheDiskCacheFactory.<init>(Context)` by its unique
 * `"image_manager_disk_cache"` string constant (zero hardcoded R8 class names).
 */
private val glideDiskCacheFactoryInitFingerprint = Fingerprint(
    name = "<init>",
    parameters = listOf("Landroid/content/Context;"),
    returnType = "V",
    strings = listOf("image_manager_disk_cache"),
)

private val appCheckRefreshEnabledFingerprint = Fingerprint(
    definingClass = "Lio/invertase/firebase/appcheck/ReactNativeFirebaseAppCheckModule;",
    name = "isAppCheckTokenRefreshEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

private val appCheckSetAutoRefreshFingerprint = Fingerprint(
    definingClass = "Lio/invertase/firebase/appcheck/ReactNativeFirebaseAppCheckModule;",
    name = "setTokenAutoRefreshEnabled",
    parameters = listOf("Ljava/lang/String;", "Z"),
    returnType = "V",
)

/**
 * Attachment:
 * - DEX: `okhttp3.Dispatcher.<init>()V`, dynamically matched Glide `InternalCacheDiskCacheFactory`
 *   (`"image_manager_disk_cache"`), and `ReactNativeFirebaseAppCheckModule` auto-refresh methods.
 * - HBC v96: `androidHistoryManagerV4PageSize`, `androidHistoryCacheMaxWindowAgeMs`,
 *   `androidHistoryCacheIgnoreReachedEnd`, `androidFriendsCacheThresholdMs`, and
 *   `androidJournalingCachedMonths`.
 * Mechanism: Raises OkHttp parallel CDN downloads, expands Glide's disk cache to 768 MiB,
 * suppresses App Check refresh stalls on non-root builds, and widens History/Friend/Journal caches.
 * Constraint: Restart required after toggling in Akira Patches Settings.
 */
@Suppress("unused")
val historySpeedBoostPatch = patch(
    name = "History speed & cache boost",
    description = "Speeds up History scrolling with 24x parallel CDN downloads (OkHttp), 768 MiB Glide photo disk cache, 90-day History cache, faster pagination, 7-day friend cache, deeper offline journal archive, and App Check refresh stall suppression. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val journalCachedMonths by intOption(
        key = "journalCachedMonths",
        default = 36,
        title = "History journal cache depth (months)",
        description = "Months of History journal calendar kept cached locally (12-60 months).",
        required = false,
    ) { value -> value == null || value in 12..60 }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.HISTORY_SPEED_BOOST)

        val resolvedMonths = (journalCachedMonths ?: 36).coerceIn(12, 60)
        applyPatchDefaultInMainApplication(PatchOptionId.JOURNAL_CACHED_MONTHS, resolvedMonths.toString())

        // 1. Hook okhttp3.Dispatcher.<init>()V before return-void to raise maxRequestsPerHost.
        val dispatcherInit = okHttpDispatcherInitFingerprint.method
        if (!dispatcherInit.containsCallToMethod(LOCKET_PERFORMANCE_BOOST_CLASS, "configureOkHttpDispatcher")) {
            val retIndices = dispatcherInit.instructions.withIndex()
                .filter { it.value.opcode == Opcode.RETURN_VOID }
                .map { it.index }
                .sortedDescending()
            if (retIndices.isEmpty()) {
                throw PatchException("Expected return-void in Lokhttp3/Dispatcher;.<init>()V.")
            }
            for (retIdx in retIndices) {
                dispatcherInit.addInstructions(
                    retIdx,
                    "invoke-static/range {p0 .. p0}, $LOCKET_PERFORMANCE_BOOST_CLASS->configureOkHttpDispatcher(Ljava/lang/Object;)V",
                )
            }
        }

        // 2. Dynamically hook Glide InternalCacheDiskCacheFactory.<init>(Context) 250 MiB constant (262144000L).
        val glideInit = glideDiskCacheFactoryInitFingerprint.method
        if (!glideInit.containsCallToMethod(LOCKET_PERFORMANCE_BOOST_CLASS, "resolveGlideDiskCacheBytes")) {
            val insns = glideInit.instructions
            var sizeConstIdx = -1
            var sizeReg = -1
            for (i in insns.indices) {
                val insn = insns[i]
                val lit: Long? = when (insn) {
                    is WideLiteralInstruction -> insn.wideLiteral
                    is NarrowLiteralInstruction -> insn.narrowLiteral.toLong()
                    else -> null
                }
                if (lit == 262_144_000L && insn is OneRegisterInstruction) {
                    sizeConstIdx = i
                    sizeReg = insn.registerA
                    break
                }
            }
            if (sizeConstIdx < 0 || sizeReg < 0) {
                throw PatchException(
                    "Could not locate 250 MiB (262144000L) Glide disk cache constant in ${glideInit.definingClass}.<init>.",
                )
            }
            val loReg = glideInit.smaliRegisterName(sizeReg)
            val hiReg = glideInit.smaliRegisterName(sizeReg + 1)
            glideInit.addInstructions(
                sizeConstIdx + 1,
                """
                    invoke-static/range {$loReg .. $hiReg}, $LOCKET_PERFORMANCE_BOOST_CLASS->resolveGlideDiskCacheBytes(J)J
                    move-result-wide $loReg
                """.trimIndent(),
            )
        }

        // 3. Suppress Firebase App Check background token auto-refresh stalls on re-signed APKs.
        val refreshEnabled = appCheckRefreshEnabledFingerprint.method
        if (!refreshEnabled.containsCallToMethod(LOCKET_PERFORMANCE_BOOST_CLASS, "shouldSuppressAppCheckRefresh")) {
            if (refreshEnabled.localRegisterCount() < 1) {
                throw PatchException("isAppCheckTokenRefreshEnabled requires >= 1 local register.")
            }
            refreshEnabled.addInstructions(
                0,
                """
                    invoke-static {}, $LOCKET_PERFORMANCE_BOOST_CLASS->shouldSuppressAppCheckRefresh()Z
                    move-result v0
                    if-eqz v0, :lp_appcheck_refresh_stock
                    const/4 v0, 0x0
                    return v0
                    :lp_appcheck_refresh_stock
                    nop
                """.trimIndent(),
            )
        }

        val setAutoRefresh = appCheckSetAutoRefreshFingerprint.method
        if (!setAutoRefresh.containsCallToMethod(LOCKET_PERFORMANCE_BOOST_CLASS, "resolveAppCheckAutoRefreshEnabled")) {
            // `setTokenAutoRefreshEnabled(String, boolean)` has 0 local registers in R8 builds
            // (`regs=3, ins=3, locals=0`: p0=this, p1=appName, p2=isTokenAutoRefreshEnabled).
            // Rewriting `p2` in place requires zero locals and actively passes `false` through
            // to `FirebaseAppCheck.setTokenAutoRefreshEnabled(false)` when boost is active.
            setAutoRefresh.addInstructions(
                0,
                """
                    invoke-static/range {p2 .. p2}, $LOCKET_PERFORMANCE_BOOST_CLASS->resolveAppCheckAutoRefreshEnabled(Z)Z
                    move-result p2
                """.trimIndent(),
            )
        }

        // 4. HBC v96 Remote Config guards for History pagination, cache age, friend cache & journal depth.
        queueBundleMutations(
            "History speed & cache boost",
            HermesMutation.GuardIntWithRNFBConfig(
                functionName = "androidHistoryManagerV4PageSize",
                configKey = "android_history_manager_v4_page_size",
                intValue = 60,
                requiredStrings = listOf("android_history_manager_v4_page_size"),
            ),
            HermesMutation.GuardDoubleWithRNFBConfig(
                functionName = "androidHistoryCacheMaxWindowAgeMs",
                configKey = "android_history_manager_v4_page_size",
                doubleValue = 7_776_000_000.0, // 90 days
                requiredStrings = listOf("android_history_cache_max_window_age_ms"),
            ),
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidHistoryCacheIgnoreReachedEnd",
                configKey = "android_history_manager_v4_page_size",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_TRUE,
                requiredStrings = listOf("android_history_cache_ignore_reached_end"),
            ),
            HermesMutation.GuardDoubleWithRNFBConfig(
                functionName = "androidFriendsCacheThresholdMs",
                configKey = "android_history_manager_v4_page_size",
                doubleValue = 604_800_000.0, // 7 days
                requiredStrings = listOf("android_friends_cache_threshold_ms"),
            ),
            HermesMutation.GuardIntWithRNFBConfig(
                functionName = "androidJournalingCachedMonths",
                configKey = "android_history_manager_v4_page_size",
                intValue = resolvedMonths,
                requiredStrings = listOf("android_journaling_cached_months"),
                valueKey = "android_journaling_cached_months",
            ),
        )
    }
}
