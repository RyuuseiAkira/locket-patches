// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave4Phase3Rewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Wave-4 Phase 3 Hermes rewriters (AMOLED Pure Black, Streak & Nudge Silencer)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_STRING
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_STRING_LONG_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_RET
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT_L

/**
 * Hermes HBC v96 rewriters for Wave-4 Phase 3 features:
 * - [applyAmoledBlack]: injects a runtime-guarded epilogue into Locket's `Colors` module factory
 *   (`fn#30271`) before its trailing `Ret`, rewriting `r2[3]` (`'6, 5, 5'` -> `'0,0,0'` for
 *   `getChromeGradientStops` / `toGradientColors`) and core dark surface tokens (`BACKGROUND`,
 *   `BACKGROUND_50`, `MODAL_BACKGROUND`, `BOTTOM_SHEET_BACKGROUND`, `BOTTOM_SHEET_SURFACE`,
 *   `NAV_BAR_BACKGROUND`) to pure black, plus elevated card surfaces when `AMOLED_PITCH_BLACK_CARDS`
 *   (`RNFBConfigModule["DARK_GRAY"]`) is enabled.
 * - [applyStreakNudgeSilencer]: unlocks Locket's built-in `NotificationPreferencesSheet` via
 *   `getAvailableNotificationSettings` (`fn#46749`) when `STREAK_NUDGE_SILENCER` is active, and
 *   suppresses streak counters via `getStreakConfig` (`fn#16960`) when `HIDE_STREAK_COUNTERS_UI`
 *   (`RNFBConfigModule["enableStreakRecord"]`) is enabled.
 */
internal object Wave4Phase3Rewriter {

    private const val HIDDEN_STREAK_THRESHOLD = 999_999

    // =========================================================================
    // 1. AMOLED PURE BLACK
    // =========================================================================

    fun applyAmoledBlack(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.AmoledBlack,
    ): RelocationResult {
        val emptyNameId = stringIds.getValue("")
        val anchorIds = listOf(
            stringIds.getValue("rgbaToHex"),
            stringIds.getValue("TINTED_CHROME_RAMP_LENGTH_SCALE"),
            stringIds.getValue("getChromeGradientStops"),
            stringIds.getValue("getChromeGradientAlphas"),
            stringIds.getValue("6, 5, 5"),
        )
        val candidates = doc.functionsNamed(emptyNameId).filter { fn ->
            fn.paramCount == 8 && HbcDecoder.containsAllStringRefs(doc, fn, anchorIds)
        }
        require(candidates.size == 1) {
            "Expected 1 Colors module initializer matching rgbaToHex/TINTED_CHROME_RAMP_LENGTH_SCALE/'6, 5, 5', found ${candidates.size}."
        }
        val orig = candidates.single()
        require(!orig.overflowed) {
            "Colors module fn#${orig.index} unexpectedly uses overflowed header."
        }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "Colors module fn#${orig.index} unexpectedly carries debug info."
        }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val layout = inspectColorsModuleLayout(origCode, stringIds.getValue("6, 5, 5"))

        val sBase = maxOf(layout.retReg, layout.colorsReg, layout.envReg) + 1
        val s0 = sBase
        val s1 = sBase + 1
        val s2 = sBase + 2
        val s3 = sBase + 3
        val newFrameSize = maxOf(orig.frameSize, s3 + 1 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "AMOLED Colors module fn#${orig.index} frameSize ($newFrameSize) exceeds SmallFuncHeader max."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 320)
        val lblActive = asm.createLabel("amoledActive")
        val lblDone = asm.createLabel("amoledDone")

        val configKeyId = stringIds.getValue(mutation.configKey)
        val pitchBlackKeyId = stringIds.getValue(mutation.pitchBlackCardsValueKey)
        val rgbZeroId = stringIds.getValue("0,0,0")
        val rgbaBlack1Id = stringIds.getValue("rgba(0, 0, 0, 1)")
        val rgbaBlack05Id = stringIds.getValue("rgba(0, 0, 0, 0.5)")
        val rgbaBlack09Id = stringIds.getValue("rgba(0, 0, 0, 0.9)")
        val rgbBlackId = stringIds.getValue("rgb(0, 0, 0)")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = configKeyId,
            onTrue = lblActive,
            onFalse = lblDone,
        )

        asm.bind(lblActive)
        // 1. Update chrome ramp RGB triplet environment slot ('6, 5, 5' -> '0,0,0') for toGradientColors.
        asm.loadConstString(s3, rgbZeroId)
        asm.storeToEnv(layout.envReg, layout.rgbEnvSlot, s3)

        // 2. Rewrite core opaque dark background tokens to 'rgba(0, 0, 0, 1)'.
        asm.loadConstString(s3, rgbaBlack1Id)
        for (prop in listOf("BACKGROUND", "MODAL_BACKGROUND", "BOTTOM_SHEET_SURFACE")) {
            asm.loadConstString(s2, stringIds.getValue(prop))
            asm.putByVal(layout.colorsReg, s2, s3)
        }

        // 3. Rewrite translucent/rgb dark background tokens preserving alpha semantics.
        asm.loadConstString(s3, rgbaBlack05Id)
        asm.loadConstString(s2, stringIds.getValue("BACKGROUND_50"))
        asm.putByVal(layout.colorsReg, s2, s3)

        asm.loadConstString(s3, rgbBlackId)
        asm.loadConstString(s2, stringIds.getValue("BOTTOM_SHEET_BACKGROUND"))
        asm.putByVal(layout.colorsReg, s2, s3)

        asm.loadConstString(s3, rgbaBlack09Id)
        asm.loadConstString(s2, stringIds.getValue("NAV_BAR_BACKGROUND"))
        asm.putByVal(layout.colorsReg, s2, s3)

        // 4. Optional pitch-black card/pill surfaces (DARK_GRAY, DISABLED, JOURNALING_DAY_BG_COLOR, WHITE10_ON_TOP_OF_BLACK).
        RNFBConfigGuardRewriter.emitReadConfigValue(
            asm = asm,
            rConst = s1,
            rDst = s0,
            rTmp = s2,
            valueKeyId = pitchBlackKeyId,
        ) { dst ->
            asm.loadConstOp(if (mutation.pitchBlackCardsDefault) OP_LOAD_CONST_TRUE else OP_LOAD_CONST_FALSE, dst)
        }
        asm.jmpFalse(s0, lblDone)

        asm.loadConstString(s3, rgbaBlack1Id)
        for (prop in listOf("DARK_GRAY", "DISABLED", "JOURNALING_DAY_BG_COLOR", "WHITE10_ON_TOP_OF_BLACK")) {
            asm.loadConstString(s2, stringIds.getValue(prop))
            asm.putByVal(layout.colorsReg, s2, s3)
        }

        asm.bind(lblDone)
        val epilogue = asm.finish()
        val patched = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = layout.retOff,
            insertedBlock = epilogue,
            label = mutation.label,
            redirectTargetsAtInsertOff = true,
        ).code

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = patched,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = mutation.label,
            exceptionHandlerDelta = 0,
        )
    }

    private data class ColorsModuleLayout(
        val envReg: Int,
        val rgbEnvSlot: Int,
        val colorsReg: Int,
        val retOff: Int,
        val retReg: Int,
    )

    private fun inspectColorsModuleLayout(code: ByteArray, darkRgbStrId: Int): ColorsModuleLayout {
        var pos = 0
        var lastRgbReg = -1
        var envReg = -1
        var rgbEnvSlot = -1
        var colorsReg = -1
        var retOff = -1
        var retReg = -1

        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_LOAD_CONST_STRING -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val sid = HbcOpcodes.readU16Le(code, pos + 2)
                    lastRgbReg = if (sid == darkRgbStrId) dst else -1
                }
                OP_LOAD_CONST_STRING_LONG_INDEX -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val sid = HbcOpcodes.readI32Le(code, pos + 2)
                    lastRgbReg = if (sid == darkRgbStrId) dst else -1
                }
                OP_STORE_TO_ENVIRONMENT, OP_STORE_TO_ENVIRONMENT_L -> {
                    val eReg = code[pos + 1].toInt() and 0xff
                    val slot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        code[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(code, pos + 2)
                    }
                    val vReg = if (op == OP_STORE_TO_ENVIRONMENT) {
                        code[pos + 3].toInt() and 0xff
                    } else {
                        code[pos + 4].toInt() and 0xff
                    }
                    if (lastRgbReg == vReg && rgbEnvSlot < 0) {
                        envReg = eReg
                        rgbEnvSlot = slot
                    }
                    if (envReg >= 0 && eReg == envReg) {
                        colorsReg = vReg
                    }
                    lastRgbReg = -1
                }
                OP_RET -> {
                    retOff = pos
                    retReg = code[pos + 1].toInt() and 0xff
                    lastRgbReg = -1
                }
                else -> lastRgbReg = -1
            }
            pos += len
        }

        require(envReg >= 0 && rgbEnvSlot >= 0) {
            "Could not locate '6, 5, 5' chrome ramp StoreToEnvironment slot in Colors module."
        }
        require(colorsReg >= 0 && retOff >= 0 && retReg >= 0) {
            "Could not locate Colors object StoreToEnvironment and trailing Ret in Colors module."
        }
        return ColorsModuleLayout(
            envReg = envReg,
            rgbEnvSlot = rgbEnvSlot,
            colorsReg = colorsReg,
            retOff = retOff,
            retReg = retReg,
        )
    }

    // =========================================================================
    // 2. STREAK & NUDGE SILENCER (UNLOCK NOTIFICATION PREFS SHEET + HIDE STREAK UI)
    // =========================================================================

    fun applyStreakNudgeSilencer(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.StreakNudgeSilencer,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(2)
        sites.addAll(patchAvailableNotificationSettings(doc, stringIds, mutation).sites)
        sites.addAll(patchGetStreakConfig(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    /**
     * Unlocks Locket's built-in server-synced `NotificationPreferencesSheet` in Settings when
     * `STREAK_NUDGE_SILENCER` is active by returning all 5 Android notification toggles enabled
     * from `getAvailableNotificationSettings(uid)`.
     */
    private fun patchAvailableNotificationSettings(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.StreakNudgeSilencer,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getAvailableNotificationSettings",
            requiredStrings = listOf(
                "androidNotificationPreferences",
                "new_rollcall_posts",
                "live_activities",
                "rollcall_prompt",
            ),
        )
        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:notifPrefsSheet",
            minFrameSize = 6 + CALL2_OUTGOING_SLOTS,
        ) { asm, _ ->
            asm.newObject(3)
            asm.loadConstOp(OP_LOAD_CONST_TRUE, 4)
            asm.loadConstOp(OP_LOAD_CONST_FALSE, 5)
            for (key in listOf("new_moments", "memory_moments", "rollcall_prompt", "new_rollcall_posts", "daily_reminder")) {
                asm.loadConstString(2, stringIds.getValue(key))
                asm.putByVal(3, 2, 4)
            }
            asm.loadConstString(2, stringIds.getValue("live_activities"))
            asm.putByVal(3, 2, 5)
            asm.ret(3)
        }
    }

    /**
     * Suppresses streak UI counters (`StatsFooter`, calendar streak flame, streak record fetch)
     * in `getStreakConfig()` when both `STREAK_NUDGE_SILENCER` and `HIDE_STREAK_COUNTERS_UI`
     * (`RNFBConfigModule["enableStreakRecord"]`) are enabled.
     */
    private fun patchGetStreakConfig(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.StreakNudgeSilencer,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getStreakConfig",
            requiredStrings = listOf(
                "streak_config",
                "enabled",
                "enableStreakRecord",
                "minimumDisplayCount",
                "widgetStreakVisibilitySettingEnabled",
                "calendarMinimumStreakVisualizationCount",
            ),
        )
        val hideKeyId = stringIds.getValue(mutation.hideStreakCountersValueKey)
        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:streakConfig",
            minFrameSize = 6 + CALL2_OUTGOING_SLOTS,
        ) { asm, lblOrig ->
            RNFBConfigGuardRewriter.emitReadConfigValue(
                asm = asm,
                rConst = 1,
                rDst = 0,
                rTmp = 2,
                valueKeyId = hideKeyId,
            ) { dst ->
                asm.loadConstOp(if (mutation.hideStreakCountersDefault) OP_LOAD_CONST_TRUE else OP_LOAD_CONST_FALSE, dst)
            }
            asm.jmpFalse(0, lblOrig)

            asm.newObject(3)
            asm.loadConstOp(OP_LOAD_CONST_FALSE, 4)
            asm.loadConstOp(OP_LOAD_CONST_TRUE, 5)

            asm.loadConstString(2, stringIds.getValue("enabled"))
            asm.putByVal(3, 2, 4)
            asm.loadConstString(2, stringIds.getValue("enableStreakRecord"))
            asm.putByVal(3, 2, 4)
            asm.loadConstString(2, stringIds.getValue("widgetStreakVisibilitySettingEnabled"))
            asm.putByVal(3, 2, 5)

            asm.loadConstInt(4, HIDDEN_STREAK_THRESHOLD)
            asm.loadConstString(2, stringIds.getValue("minimumDisplayCount"))
            asm.putByVal(3, 2, 4)
            asm.loadConstString(2, stringIds.getValue("calendarMinimumStreakVisualizationCount"))
            asm.putByVal(3, 2, 4)
            asm.ret(3)
        }
    }

    private fun guardWithFallback(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        configKey: String,
        siteLabel: String,
        minFrameSize: Int,
        emitStub: (asm: HbcAssembler, lblOrig: HbcAssembler.Label) -> Unit,
    ): RelocationResult {
        require(!orig.overflowed) {
            "fn#${orig.index} ($siteLabel) unexpectedly uses overflowed header."
        }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "fn#${orig.index} ($siteLabel) unexpectedly carries debug info."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val keyStrId = stringIds.getValue(configKey)
        val newFrameSize = maxOf(orig.frameSize, minFrameSize)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Guarded fn#${orig.index} ($siteLabel) frameSize ($newFrameSize) exceeds SmallFuncHeader max."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 320)
        val lblStub = asm.createLabel("stub")
        val lblOrig = asm.createLabel("orig")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 0,
            r1 = 1,
            r2 = 2,
            configKeyId = keyStrId,
            onTrue = lblStub,
            onFalse = lblOrig,
        )

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        asm.bind(lblStub)
        emitStub(asm, lblOrig)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = siteLabel,
            exceptionHandlerDelta = prefixLen,
        )
    }
}
