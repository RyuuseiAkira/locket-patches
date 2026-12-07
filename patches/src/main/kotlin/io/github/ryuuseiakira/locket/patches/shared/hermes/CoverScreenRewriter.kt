// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/CoverScreenRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Reactive cover screen & Galaxy Z Flip Flex Window HBC v96 rewriter (0 bytes in Home)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL_HEADER_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_NULL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_MOV
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_MOV_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_RET
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT_L

/**
 * Implements the **Cover screen & Z Flip layout** Hermes HBC v96 rewriter with **zero bytes
 * modified in `Home` (`fn#52236`)** and 100% dynamic structural discovery across Locket bundles:
 *
 * 1. **`useDimensions` module init (`fn#30265`/`30266`)**: persists the already-required
 *    `react-native` module object into a new environment slot (`envSize + 1`) so `useDimensions`
 *    can subscribe to `rn.useWindowDimensions()` live.
 * 2. **`useDimensions` hook (`fn#30270`/`30271`)**: calls `rn.useWindowDimensions()` alongside
 *    `useSafeAreaInsets()`, reads `RNFBConfigModule` (`screenLayout`, `displayMode`,
 *    `containerLayout`, `barStyle`), computes Split Studio / Compact Vertical or 100% stock tall
 *    dimensions, caches by `(dimKey, stateKey)` in `c(3)`, and publishes the live snapshot onto
 *    `globalThis.layoutState` using only pre-existing HBC identifiers (zero new strings).
 * 3. **`Home` module init `styles` (`fn#52216`) + `Home` export getter (`fn#52221`)**: installs
 *    sentinel-bound `Object.defineProperty` getters on `styles.dotsContainer` and `styles.bottom`
 *    so Split Studio lifts `dotsContainer` into `position: 'absolute'` inside the viewfinder bottom
 *    edge and trims `styles.bottom`'s hardcoded `paddingBottom: 40` down to `4`.
 * 4. **`Home`'s 5 compact style `useMemo` closures (`container`, `header`, `image`, `mainButtons`,
 *    `mainButton`)**: dynamically apply Split Studio / Compact Vertical overrides when
 *    `globalThis.layoutState.active` is truthy and pass through 100% stock arrays when unfolded.
 * 5. **`CAPTURE_BUTTON_WIDTH_RATIO` getter (`fn#53569`)**: returns `layoutState.scale` (`shutterPx
 *    / usableH`) on cover screens so the shutter meets Android's touch-target ergonomics (`54–64 dp`).
 * 6. **`NAV_BAR_RESERVED_HEIGHT` getter (`fn#50075`) & `FloatingNavBar` (`fn#50085`)**: returns
 *    `layoutState.height` (`6` / `46` / `78`), hides `FloatingNavBar` AFTER all React hooks run
 *    (at the final `Ret`, preserving hook order across live fold/unfold), and compacts/scales the
 *    pill in `compact` mode without overriding Reanimated's animated opacity/transform style.
 */
internal object CoverScreenRewriter {

    private const val OP_LESS: Byte = 0x12
    private const val OP_DIV: Byte = 0x1a
    private const val CALL3_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 3 // 9 slots
    private const val CALL4_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 4 // 10 slots

    fun applyCoverScreenLayout(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CoverScreenLayout,
        label: String = mutation.label,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(28)

        // Site 1 & 2: useDimensions module init + useDimensions hook
        val dimCtx = extractDimensionsContext(doc, stringIds)
        sites.addAll(patchDimensionsModuleInit(doc, dimCtx, label).sites)
        sites.addAll(patchUseDimensionsHook(doc, stringIds, dimCtx, mutation, label).sites)

        // Site 3: Home module init styles + Home export getter (live dotsContainer & bottom getters)
        val homeModCtx = extractHomeModuleContext(doc, stringIds)
        sites.addAll(patchHomeModuleInit(doc, stringIds, homeModCtx, label).sites)
        sites.addAll(patchHomeStylesGetter(doc, stringIds, homeModCtx, label).sites)

        // Site 4: Home's 5 tiny style useMemo closures (0 bytes modified in Home itself!)
        val memos = extractHomeStyleMemos(doc, stringIds)
        sites.addAll(patchContainerMemo(doc, stringIds, memos.containerFn, label).sites)
        sites.addAll(patchHeaderMemo(doc, stringIds, memos.headerFn, label).sites)
        sites.addAll(patchImageMemo(doc, stringIds, memos.imageFn, label).sites)
        sites.addAll(patchMainButtonsMemo(doc, stringIds, memos.mainButtonsFn, label).sites)
        sites.addAll(patchMainButtonMemo(doc, stringIds, memos.mainButtonFn, label).sites)

        // Site 5a & 5b: CAPTURE_BUTTON_WIDTH_RATIO & CAPTURE_BUTTON_BORDER_RATIO getters
        val captureConstsRequired = listOf(
            "CAPTURE_BUTTON_WIDTH_RATIO",
            "CAPTURE_BUTTON_BORDER_RATIO",
            "CAPTURE_BUTTON_SHOULD_RESET",
        )
        val shutterRatioGetterFn = findExportedGetter(
            doc = doc,
            stringIds = stringIds,
            moduleRequiredStrings = captureConstsRequired,
            exportName = "CAPTURE_BUTTON_WIDTH_RATIO",
        )
        sites.addAll(
            patchLayoutStateNumberGetter(
                doc = doc,
                stringIds = stringIds,
                orig = shutterRatioGetterFn,
                statePropName = "scale",
                siteLabel = "$label:captureButtonRatio",
            ).sites,
        )
        val shutterBorderRatioGetterFn = findExportedGetter(
            doc = doc,
            stringIds = stringIds,
            moduleRequiredStrings = captureConstsRequired,
            exportName = "CAPTURE_BUTTON_BORDER_RATIO",
        )
        sites.addAll(
            patchLayoutStateNumberGetter(
                doc = doc,
                stringIds = stringIds,
                orig = shutterBorderRatioGetterFn,
                statePropName = "borderWidth",
                siteLabel = "$label:captureButtonBorderRatio",
            ).sites,
        )

        // Site 6a: NAV_BAR_RESERVED_HEIGHT getter
        val navReservedGetterFn = findExportedGetter(
            doc = doc,
            stringIds = stringIds,
            moduleRequiredStrings = listOf(
                "NAV_BAR_RESERVED_HEIGHT",
                "NAV_BAR_HEIGHT",
                "NAV_BAR_VERTICAL_MARGIN",
                "FloatingNavBar",
            ),
            exportName = "NAV_BAR_RESERVED_HEIGHT",
        )
        sites.addAll(
            patchLayoutStateNumberGetter(
                doc = doc,
                stringIds = stringIds,
                orig = navReservedGetterFn,
                statePropName = "height",
                siteLabel = "$label:navBarReservedHeight",
            ).sites,
        )

        // Site 6b: FloatingNavBar component (post-hook hidden return null + compact bottom/scale)
        sites.addAll(patchFloatingNavBar(doc, stringIds, label).sites)

        // Site 7: HistoryCell's 3 compact style useMemo closures (0 bytes modified in HistoryCell!)
        val historyMemos = extractHistoryCellStyleMemos(doc, stringIds)
        sites.addAll(patchHistoryImageContainerMemo(doc, stringIds, historyMemos.imageContainerFn, label).sites)
        sites.addAll(patchHistoryImageMemo(doc, stringIds, historyMemos.imageFn, label).sites)
        sites.addAll(patchHistoryMetadataContainerMemo(doc, stringIds, historyMemos.metadataContainerFn, label).sites)

        // Site 8: FloatingNavBarAccessories (post-hook hidden return null so Grid/Share never collide with MomentReplyBar)
        sites.addAll(patchFloatingNavBarAccessories(doc, stringIds, label).sites)

        // Site 9: HomeBottomSection (post-hook active -> null to remove 'History v' pill on cover screens; swipe stays native)
        sites.addAll(patchHomeBottomSection(doc, stringIds, label).sites)

        // Site 10: QrCodeDiscoveryTooltip (post-hook active -> null to prevent QR tooltip clipping off cover screen)
        sites.addAll(patchQrCodeDiscoveryTooltip(doc, stringIds, label).sites)

        // Site 11 & 12 & 13 & 14: Header proportions (0.85x avatarLayer, 36dp HomeTabHeader + 14dp padding, untruncated Friends pill)
        sites.addAll(patchFloatingHeader(doc, stringIds, label).sites)
        sites.addAll(patchHomeTabHeader(doc, stringIds, label).sites)
        sites.addAll(patchFriendsSheetButton(doc, stringIds, label).sites)
        sites.addAll(
            patchSingleModuleStyleGetter(
                doc = doc,
                stringIds = stringIds,
                moduleRequiredStrings = listOf(
                    "StyleSheet",
                    "HeaderCenterButton",
                    "headerCenterButton",
                    "friendSheetButtonContainer",
                    "friendSheetButtonText",
                ),
                exportName = "HeaderCenterButton",
                stylePropName = "headerCenterButton",
                siteLabelPrefix = "$label:HeaderCenterButton",
            ) { asm, rObj, rTmp ->
                asm.loadConstInt(rTmp, 12)
                asm.putNewOwnById(rObj, rTmp, stringIds.getValue("paddingHorizontal"))
                asm.loadConstInt(rTmp, 260)
                asm.putNewOwnById(rObj, rTmp, stringIds.getValue("maxWidth"))
            }.sites,
        )

        // Site 15 & 16: History reaction bar tightening (SendReaction fontSize: 14 + reactionBarInner paddingHorizontal: 10)
        sites.addAll(
            patchSingleModuleStyleGetter(
                doc = doc,
                stringIds = stringIds,
                moduleRequiredStrings = listOf(
                    "StyleSheet",
                    "ACTIVITY_PILL_MIN_HEIGHT",
                    "sendMessageText",
                ),
                exportName = "ACTIVITY_PILL_MIN_HEIGHT",
                stylePropName = "sendMessageText",
                siteLabelPrefix = "$label:SendReaction",
            ) { asm, rObj, rTmp ->
                asm.loadConstInt(rTmp, 14)
                asm.putNewOwnById(rObj, rTmp, stringIds.getValue("fontSize"))
            }.sites,
        )
        sites.addAll(
            patchSingleModuleStyleGetter(
                doc = doc,
                stringIds = stringIds,
                moduleRequiredStrings = listOf(
                    "StyleSheet",
                    "History",
                    "reactionBarInner",
                    "reactionBarWrapper",
                ),
                exportName = "History",
                stylePropName = "reactionBarInner",
                siteLabelPrefix = "$label:HistoryScreen",
            ) { asm, rObj, rTmp ->
                asm.loadConstInt(rTmp, 10)
                asm.putNewOwnById(rObj, rTmp, stringIds.getValue("paddingHorizontal"))
            }.sites,
        )

        return RelocationResult(sites)
    }

    // =========================================================================
    // SITE 1 & 2: useDimensions MODULE INIT + HOOK
    // =========================================================================

    private data class DimensionsContext(
        val moduleInitFn: FunctionMeta,
        val useDimensionsFn: FunctionMeta,
        val moduleEnvReg: Int,
        val rnModReg: Int,
        val getDimensionsPc: Int,
        val rnModSlot: Int,
        val compilerModSlot: Int,
        val safeAreaModSlot: Int,
        val appHeightSlot: Int,
        val appWidthSlot: Int,
    )

    private fun extractDimensionsContext(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
    ): DimensionsContext {
        val emptyId = stringIds.getValue("")
        val headerHeightConstId = stringIds.getValue("HEADER_HEIGHT")
        val borderDivisorId = stringIds.getValue("IMAGE_BORDER_RADIUS_DIVISOR")
        val useDimId = stringIds.getValue("useDimensions")
        val dimensionsId = stringIds.getValue("Dimensions")

        val modCandidates = doc.functionsNamed(emptyId).filter { fn ->
            fn.paramCount == 8 && HbcDecoder.containsAllStringRefs(
                doc,
                fn,
                listOf(headerHeightConstId, borderDivisorId, useDimId, dimensionsId),
            )
        }
        require(modCandidates.size == 1) {
            "Expected 1 useDimensions module init function, found ${modCandidates.size}."
        }
        val modFn = modCandidates.single()
        require(!modFn.overflowed && (modFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "useDimensions module init fn#${modFn.index} uses unsupported header/debug flags."
        }
        val modCode = doc.copySlice(modFn.codeOffset, modFn.codeSize)
        val modPcs = collectInsnPcs(modCode)

        var moduleEnvReg = -1
        var rnModReg = -1
        var getDimensionsPc = -1
        var useDimFn: FunctionMeta? = null

        for (pc in modPcs) {
            if (modCode[pc] == OP_CREATE_ENVIRONMENT && moduleEnvReg < 0) {
                moduleEnvReg = modCode[pc + 1].toInt() and 0xff
            }
            val g = HbcDecoder.decodeGetById(modCode, pc)
            if (g != null && g.stringId == dimensionsId && getDimensionsPc < 0) {
                getDimensionsPc = pc
                rnModReg = g.objReg
            }
            val cl = HbcDecoder.decodeCreateClosure(modCode, pc, generatorsOnly = false)
            if (cl != null) {
                val target = doc.readFunctionMeta(cl.funcIdx)
                if (target.nameId == useDimId) {
                    require(useDimFn == null || useDimFn.index == target.index) {
                        "Ambiguous useDimensions closures in fn#${modFn.index}."
                    }
                    useDimFn = target
                }
            }
        }
        require(moduleEnvReg >= 0 && rnModReg >= 0 && getDimensionsPc > 0) {
            "Could not resolve module env ($moduleEnvReg) / react-native reg ($rnModReg) / Dimensions PC ($getDimensionsPc) in fn#${modFn.index}."
        }
        require(useDimFn != null) {
            "Could not locate useDimensions closure inside module init fn#${modFn.index}."
        }
        require(!useDimFn.overflowed && (useDimFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "useDimensions fn#${useDimFn.index} uses unsupported header/debug flags."
        }
        val rnModSlot = modFn.envSize
        require(rnModSlot < 0xff) {
            "useDimensions module init fn#${modFn.index} envSize=${modFn.envSize} has no free slot."
        }

        // Inspect stock useDimensions hook to dynamically resolve its env slots.
        val hookCode = doc.copySlice(useDimFn.codeOffset, useDimFn.codeSize)
        val hookPcs = collectInsnPcs(hookCode)
        val cId = stringIds.getValue("c")
        val useSafeAreaId = stringIds.getValue("useSafeAreaInsets")
        val appHeightId = stringIds.getValue("appHeight")
        val appWidthId = stringIds.getValue("appWidth")

        var hookEnv0Reg = -1
        var compilerModSlot = -1
        var safeAreaModSlot = -1
        var appHeightSlot = -1
        var appWidthSlot = -1

        for (i in hookPcs.indices) {
            val pc = hookPcs[i]
            if (hookCode[pc] == OP_GET_ENVIRONMENT && (hookCode[pc + 2].toInt() and 0xff) == 0) {
                hookEnv0Reg = hookCode[pc + 1].toInt() and 0xff
            }
            val load = HbcDecoder.decodeLoadFromEnvironment(hookCode, pc)
            if (load != null && load.envReg == hookEnv0Reg && i + 1 < hookPcs.size) {
                val nextPc = hookPcs[i + 1]
                val nextGet = HbcDecoder.decodeGetById(hookCode, nextPc)
                if (nextGet != null && nextGet.objReg == load.dstReg) {
                    if (nextGet.stringId == cId && compilerModSlot < 0) compilerModSlot = load.slot
                    if (nextGet.stringId == useSafeAreaId && safeAreaModSlot < 0) safeAreaModSlot = load.slot
                }
                val nextPut = HbcDecoder.decodePutNewOwnById(hookCode, nextPc)
                if (nextPut != null && nextPut.valReg == load.dstReg) {
                    if (nextPut.stringId == appHeightId && appHeightSlot < 0) appHeightSlot = load.slot
                    if (nextPut.stringId == appWidthId && appWidthSlot < 0) appWidthSlot = load.slot
                }
            }
        }
        require(compilerModSlot >= 0 && safeAreaModSlot >= 0 && appHeightSlot >= 0 && appWidthSlot >= 0) {
            "Could not resolve env slots in useDimensions fn#${useDimFn.index} " +
                "(c=$compilerModSlot, safeArea=$safeAreaModSlot, appHeight=$appHeightSlot, appWidth=$appWidthSlot)."
        }

        return DimensionsContext(
            moduleInitFn = modFn,
            useDimensionsFn = useDimFn,
            moduleEnvReg = moduleEnvReg,
            rnModReg = rnModReg,
            getDimensionsPc = getDimensionsPc,
            rnModSlot = rnModSlot,
            compilerModSlot = compilerModSlot,
            safeAreaModSlot = safeAreaModSlot,
            appHeightSlot = appHeightSlot,
            appWidthSlot = appWidthSlot,
        )
    }

    private fun patchDimensionsModuleInit(
        doc: HbcDocument,
        ctx: DimensionsContext,
        label: String,
    ): RelocationResult {
        val orig = doc.readFunctionMeta(ctx.moduleInitFn.index)
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = 1, initialCapacity = 8)
        insAsm.storeToEnv(ctx.moduleEnvReg, ctx.rnModSlot, ctx.rnModReg)
        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = ctx.getDimensionsPc,
            insertedBlock = insAsm.finish(),
            label = "$label:useDimensionsModuleInit",
            redirectTargetsAtInsertOff = true,
        )
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = outcome.code,
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = orig.highestReadCacheIndex,
            siteLabel = "$label:useDimensionsModuleInit",
            exceptionHandlerMap = outcome.origToNewPc,
            newEnvSize = ctx.rnModSlot + 1,
        )
    }

    private fun patchUseDimensionsHook(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        ctx: DimensionsContext,
        mutation: HermesMutation.CoverScreenLayout,
        label: String,
    ): RelocationResult {
        val orig = doc.readFunctionMeta(ctx.useDimensionsFn.index)

        // String IDs
        val cId = stringIds.getValue("c")
        val useSafeAreaId = stringIds.getValue("useSafeAreaInsets")
        val useWindowDimId = stringIds.getValue("useWindowDimensions")
        val topId = stringIds.getValue("top")
        val bottomId = stringIds.getValue("bottom")
        val widthId = stringIds.getValue("width")
        val heightId = stringIds.getValue("height")
        val emptyStrId = stringIds.getValue("")
        val colonStrId = stringIds.getValue(":")
        val configKeyId = stringIds.getValue(mutation.configKey)
        val modeValueKeyId = stringIds.getValue(mutation.modeValueKey)
        val layoutValueKeyId = stringIds.getValue(mutation.layoutValueKey)
        val navBarValueKeyId = stringIds.getValue(mutation.navBarValueKey)
        val autoId = stringIds.getValue("auto")
        val alwaysId = stringIds.getValue("always")
        val offId = stringIds.getValue("off")
        val splitId = stringIds.getValue("split")
        val verticalId = stringIds.getValue("vertical")
        val hiddenId = stringIds.getValue("hidden")
        val compactId = stringIds.getValue("compact")
        val mathId = stringIds.getValue("Math")
        val roundId = stringIds.getValue("round")
        val floorId = stringIds.getValue("floor")
        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val barStyleId = stringIds.getValue("barStyle")
        val cameraWidthId = stringIds.getValue("cameraWidth")
        val headerHeightId = stringIds.getValue("headerHeight")
        val borderRadiusId = stringIds.getValue("borderRadius")
        val borderWidthId = stringIds.getValue("borderWidth")
        val scaleId = stringIds.getValue("scale")
        val sizeId = stringIds.getValue("size")
        val appWidthId = stringIds.getValue("appWidth")
        val appHeightId = stringIds.getValue("appHeight")
        val flexId = stringIds.getValue("flex")
        val marginBottomId = stringIds.getValue("marginBottom")
        val aspectRatioId = stringIds.getValue("aspectRatio")
        val isVerticallyShortId = stringIds.getValue("isVerticallyShort")
        val insetsId = stringIds.getValue("insets")

        // Register map (r0..r22 = 23 locals + Call2 8 outgoing slots = 31 <= 127)
        val rEnv = 0
        val rUndef = 1
        val rCache = 2
        val rTop = 3
        val rBottom = 4
        val rAppW = 5
        val rAppH = 6
        val rAspect = 7
        val rMode = 8
        val rLayout = 9
        val rNavMode = 10
        val rDimKey = 11
        val rStateKey = 12
        val rMath = 13
        val rUsableH = 14
        val rHeaderH = 15
        val rCamW = 16
        val rNavRes = 17
        val rShutterPx = 18
        val rT0 = 19
        val rT1 = 20
        val rT2 = 21
        val rT3 = 22
        val newFrameSize = maxOf(orig.frameSize, 23 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "useDimensions fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val asm = HbcAssembler(doc, initialReadCacheIndex = 1, initialCapacity = 960)

        val lblHaveAppW = asm.createLabel("dimHaveAppW")
        val lblHaveAppH = asm.createLabel("dimHaveAppH")
        val lblCfgLoaded = asm.createLabel("dimCfgLoaded")
        val lblCfgDisabled = asm.createLabel("dimCfgDisabled")
        val lblIsCover = asm.createLabel("dimIsCover")
        val lblCheckCache = asm.createLabel("dimCheckCache")
        val lblCacheMiss = asm.createLabel("dimCacheMiss")
        val lblStockCompute = asm.createLabel("dimStockCompute")
        val lblNavNotHidden = asm.createLabel("dimNavNotHidden")
        val lblNavNotCompact = asm.createLabel("dimNavNotCompact")
        val lblNavDone = asm.createLabel("dimNavDone")
        val lblSplitNavDone = asm.createLabel("dimSplitNavDone")
        val lblVertNavDone = asm.createLabel("dimVertNavDone")
        val lblVerticalPreset = asm.createLabel("dimVerticalPreset")
        val lblBuildCoverState = asm.createLabel("dimBuildCoverState")
        val lblSplitFlagFalse = asm.createLabel("dimSplitFlagFalse")
        val lblSplitFlagDone = asm.createLabel("dimSplitFlagDone")
        val lblStockNotShort = asm.createLabel("dimStockNotShort")
        val lblBuildResult = asm.createLabel("dimBuildResult")

        // 1. Unconditional React hooks (invariant order across every render and fold/unfold!)
        asm.getEnvironment(rEnv, 0)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, rUndef)

        // Hook #1: rCache = c(3)
        asm.loadFromEnv(rT0, rEnv, ctx.compilerModSlot)
        asm.getProp(rT1, rT0, rT2, cId)
        asm.loadConstInt(rT2, 3)
        asm.call2(rCache, rT1, rUndef, rT2)

        // Hook #2: insets = useSafeAreaInsets()
        asm.loadFromEnv(rT0, rEnv, ctx.safeAreaModSlot)
        asm.getProp(rT1, rT0, rT2, useSafeAreaId)
        asm.call1(rT0, rT1, rUndef)
        asm.getProp(rTop, rT0, rT2, topId)
        asm.getProp(rBottom, rT0, rT2, bottomId)

        // Hook #3: win = rn.useWindowDimensions() (live fold/unfold reactivity!)
        asm.loadFromEnv(rT0, rEnv, ctx.rnModSlot)
        asm.getProp(rT1, rT0, rT2, useWindowDimId)
        asm.call1(rT0, rT1, rT0)
        asm.getProp(rAppW, rT0, rT2, widthId)
        asm.getProp(rAppH, rT0, rT2, heightId)

        // Defensive fallback if width/height is <= 0
        asm.loadConstInt(rT0, 0)
        asm.jGreater(rAppW, rT0, lblHaveAppW)
        asm.loadFromEnv(rAppW, rEnv, ctx.appWidthSlot)
        asm.bind(lblHaveAppW)
        asm.jGreater(rAppH, rT0, lblHaveAppH)
        asm.loadFromEnv(rAppH, rEnv, ctx.appHeightSlot)
        asm.bind(lblHaveAppH)

        // aspectRatio = appHeight / appWidth
        asm.div(rAspect, rAppH, rAppW)

        // 2. Read RNFBConfigModule synchronously (screenLayout, displayMode, containerLayout, barStyle)
        RNFBConfigGuardRewriter.emitLoadConfigObject(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = rT0,
            r1 = rT1,
            r2 = rT2,
            onLoaded = lblCfgLoaded,
            onMissing = lblCfgDisabled,
        )

        asm.bind(lblCfgLoaded)
        // rT1 = constants object
        asm.loadConstString(rT2, configKeyId)
        asm.getByVal(rT0, rT1, rT2)
        asm.jmpFalse(rT0, lblCfgDisabled)

        RNFBConfigGuardRewriter.emitReadConfigValue(asm, rConst = rT1, rDst = rMode, rTmp = rT2, valueKeyId = modeValueKeyId) { dst ->
            asm.loadConstString(dst, autoId)
        }
        RNFBConfigGuardRewriter.emitReadConfigValue(asm, rConst = rT1, rDst = rLayout, rTmp = rT2, valueKeyId = layoutValueKeyId) { dst ->
            asm.loadConstString(dst, splitId)
        }
        RNFBConfigGuardRewriter.emitReadConfigValue(asm, rConst = rT1, rDst = rNavMode, rTmp = rT2, valueKeyId = navBarValueKeyId) { dst ->
            asm.loadConstString(dst, hiddenId)
        }

        // isCover = mode === 'always' || (mode === 'auto' && (aspectRatio < 1.35 || appHeight < 560))
        asm.loadConstString(rT0, alwaysId)
        asm.jStrictEqual(rMode, rT0, lblIsCover)
        asm.loadConstString(rT0, autoId)
        asm.jStrictNotEqual(rMode, rT0, lblCfgDisabled)
        asm.loadConstDouble(rT0, 1.35)
        asm.jLess(rAspect, rT0, lblIsCover)
        asm.loadConstInt(rT0, 560)
        asm.jLess(rAppH, rT0, lblIsCover)
        // fall through to lblCfgDisabled

        asm.bind(lblCfgDisabled)
        asm.loadConstString(rStateKey, offId)
        asm.jmp(lblCheckCache)

        asm.bind(lblIsCover)
        asm.add(rStateKey, rLayout, rNavMode)

        // 3. Build dimKey = "" + appWidth + ":" + appHeight + ":" + top + ":" + bottom & check c(3)
        asm.bind(lblCheckCache)
        asm.loadConstString(rT0, emptyStrId)
        asm.loadConstString(rT1, colonStrId)
        asm.add(rDimKey, rT0, rAppW)
        asm.add(rDimKey, rDimKey, rT1)
        asm.add(rDimKey, rDimKey, rAppH)
        asm.add(rDimKey, rDimKey, rT1)
        asm.add(rDimKey, rDimKey, rTop)
        asm.add(rDimKey, rDimKey, rT1)
        asm.add(rDimKey, rDimKey, rBottom)

        asm.loadConstInt(rT0, 0)
        asm.getByVal(rT1, rCache, rT0)
        asm.jStrictNotEqual(rT1, rDimKey, lblCacheMiss)
        asm.loadConstInt(rT0, 1)
        asm.getByVal(rT1, rCache, rT0)
        asm.jStrictNotEqual(rT1, rStateKey, lblCacheMiss)
        asm.loadConstInt(rT0, 2)
        asm.getByVal(rT0, rCache, rT0)
        asm.ret(rT0)

        // 4. Cache miss: branch between cover layout and 100% stock tall layout
        asm.bind(lblCacheMiss)
        asm.loadConstString(rT0, offId)
        asm.jStrictEqual(rStateKey, rT0, lblStockCompute)

        // --- Cover Screen Math ---
        asm.getGlobalObject(rT0)
        asm.getProp(rMath, rT0, rT1, mathId)

        // Reclaim excessive Android 15 edge-to-edge bottom gesture inset on cover screens while keeping 14dp
        // clearance for the system gesture bar:
        // effBottom (rT1) = Math.min(bottom, 14); usableH = Math.max(240, appHeight - top - effBottom)
        asm.loadConstInt(rT0, 14)
        emitMin(asm, rT1, rBottom, rT0)
        asm.sub(rUsableH, rAppH, rTop)
        asm.sub(rUsableH, rUsableH, rT1)
        emitMaxConst(asm, rUsableH, 240, rT0)

        // headerHeight = 38 (balances scaled 0.85x header chrome with generous viewfinder height)
        asm.loadConstInt(rHeaderH, 38)

        // navReserved = hidden ? 6 : (compact ? 50 : 78)
        asm.loadConstString(rT0, hiddenId)
        asm.jStrictNotEqual(rNavMode, rT0, lblNavNotHidden)
        asm.loadConstInt(rNavRes, 6)
        asm.jmp(lblNavDone)
        asm.bind(lblNavNotHidden)
        asm.loadConstString(rT0, compactId)
        asm.jStrictNotEqual(rNavMode, rT0, lblNavNotCompact)
        asm.loadConstInt(rNavRes, 50)
        asm.jmp(lblNavDone)
        asm.bind(lblNavNotCompact)
        asm.loadConstInt(rNavRes, 78)
        asm.bind(lblNavDone)

        // Branch on layout === 'vertical'
        asm.loadConstString(rT0, verticalId)
        asm.jStrictEqual(rLayout, rT0, lblVerticalPreset)

        // --- Split Studio Preset (no History v pill -> larger viewfinder & tighter right thumb rail) ---
        // railW (rT2) = clamp(Math.round(appWidth * 0.225), 80, 98)
        asm.loadConstDouble(rT0, 0.225)
        asm.mul(rT0, rAppW, rT0)
        emitMathCall1(asm, rT2, rMath, roundId, rT0, rT1)
        emitClamp(asm, rT2, 80, 98, rT0)

        // candA (rT0) = appWidth - railW - 12
        asm.sub(rT0, rAppW, rT2)
        asm.loadConstInt(rT1, 12)
        asm.sub(rT0, rT0, rT1)

        // navOff (rT3) = (navMode === 'hidden') ? 4 : (navReserved + 4)
        asm.loadConstInt(rT3, 4)
        asm.loadConstString(rT1, hiddenId)
        asm.jStrictEqual(rNavMode, rT1, lblSplitNavDone)
        asm.loadConstInt(rT1, 4)
        asm.add(rT3, rNavRes, rT1)
        asm.bind(lblSplitNavDone)

        // candB (rT1) = usableH - headerHeight - 48 - navOff
        asm.sub(rT1, rUsableH, rHeaderH)
        asm.loadConstInt(rT2, 48)
        asm.sub(rT1, rT1, rT2)
        asm.sub(rT1, rT1, rT3)

        // cameraWidth = clamp(Math.floor(Math.min(candA, candB)), 160, 340)
        emitMin(asm, rT0, rT0, rT1)
        emitMathCall1(asm, rCamW, rMath, floorId, rT0, rT1)
        emitClamp(asm, rCamW, 160, 340, rT0)

        // shutterPx = clamp(Math.round(cameraWidth * 0.23), 56, 62)
        asm.loadConstDouble(rT0, 0.23)
        asm.mul(rT0, rCamW, rT0)
        emitMathCall1(asm, rShutterPx, rMath, roundId, rT0, rT1)
        emitClamp(asm, rShutterPx, 56, 62, rT0)
        asm.jmp(lblBuildCoverState)

        // --- Compact Vertical Preset (no History v pill -> larger centered viewfinder) ---
        asm.bind(lblVerticalPreset)
        // shutterPx = clamp(Math.round(usableH * 0.155), 52, 60)
        asm.loadConstDouble(rT0, 0.155)
        asm.mul(rT0, rUsableH, rT0)
        emitMathCall1(asm, rShutterPx, rMath, roundId, rT0, rT1)
        emitClamp(asm, rShutterPx, 52, 60, rT0)

        // shutterRowH (rT2) = shutterPx + 6
        asm.loadConstInt(rT0, 6)
        asm.add(rT2, rShutterPx, rT0)

        // navOff (rT3) = (navMode === 'hidden') ? 8 : (navReserved + 6)
        asm.loadConstInt(rT3, 8)
        asm.loadConstString(rT1, hiddenId)
        asm.jStrictEqual(rNavMode, rT1, lblVertNavDone)
        asm.loadConstInt(rT1, 6)
        asm.add(rT3, rNavRes, rT1)
        asm.bind(lblVertNavDone)

        // candA (rT0) = appWidth - 24
        asm.loadConstInt(rT1, 24)
        asm.sub(rT0, rAppW, rT1)

        // candB (rT1) = usableH - headerHeight - shutterRowH - 46 - navOff
        asm.sub(rT1, rUsableH, rHeaderH)
        asm.sub(rT1, rT1, rT2)
        asm.loadConstInt(rT2, 46)
        asm.sub(rT1, rT1, rT2)
        asm.sub(rT1, rT1, rT3)

        // cameraWidth = clamp(Math.floor(Math.min(candA, candB)), 150, 320)
        emitMin(asm, rT0, rT0, rT1)
        emitMathCall1(asm, rCamW, rMath, floorId, rT0, rT1)
        emitClamp(asm, rCamW, 150, 320, rT0)

        // --- Publish globalThis.layoutState ---
        asm.bind(lblBuildCoverState)
        asm.newObject(rT2)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rT0)
        asm.putNewOwnById(rT2, rT0, activeId)

        // split = (layout !== 'vertical')
        asm.loadConstString(rT1, verticalId)
        asm.jStrictEqual(rLayout, rT1, lblSplitFlagFalse)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rT0)
        asm.jmp(lblSplitFlagDone)
        asm.bind(lblSplitFlagFalse)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rT0)
        asm.bind(lblSplitFlagDone)
        asm.putNewOwnById(rT2, rT0, splitId)

        asm.putNewOwnById(rT2, rNavMode, barStyleId)
        asm.putNewOwnById(rT2, rCamW, cameraWidthId)

        // width (railWidth) = Math.floor(appWidth - cameraWidth - 8) (floor avoids fractional-DPI Yoga wrap!)
        asm.sub(rT0, rAppW, rCamW)
        asm.loadConstInt(rT1, 8)
        asm.sub(rT0, rT0, rT1)
        emitMathCall1(asm, rT0, rMath, floorId, rT0, rT1)
        asm.putNewOwnById(rT2, rT0, widthId)

        asm.putNewOwnById(rT2, rHeaderH, headerHeightId)
        asm.putNewOwnById(rT2, rNavRes, heightId)

        // borderRadius = Math.round(cameraWidth / 6.9)
        asm.loadConstDouble(rT1, 6.9)
        asm.div(rT0, rCamW, rT1)
        emitMathCall1(asm, rT0, rMath, roundId, rT0, rT1)
        asm.putNewOwnById(rT2, rT0, borderRadiusId)

        // scale (shutterRatio) = shutterPx / usableH
        asm.div(rT0, rShutterPx, rUsableH)
        asm.putNewOwnById(rT2, rT0, scaleId)

        // borderWidth (CAPTURE_BUTTON_BORDER_RATIO override) = Math.max(0.0055, 3.6 / usableH)
        // Restores crisp ~3.6dp gold shutter ring stroke on cover screens (vs 1.5dp unscaled stock ratio).
        val lblBorderRatioDone = asm.createLabel("dimBorderRatioDone")
        asm.loadConstDouble(rT0, 3.6)
        asm.div(rT0, rT0, rUsableH)
        asm.loadConstDouble(rT1, 0.0055)
        asm.jGreaterEqual(rT0, rT1, lblBorderRatioDone)
        asm.mov(rT0, rT1)
        asm.bind(lblBorderRatioDone)
        asm.putNewOwnById(rT2, rT0, borderWidthId)

        asm.putNewOwnById(rT2, rShutterPx, sizeId)
        asm.putNewOwnById(rT2, rAppW, appWidthId)
        asm.putNewOwnById(rT2, rAppH, appHeightId)

        // flex = usableH (appHeight - top - effBottom), marginBottom = effBottom (Math.min(bottom, 14))
        asm.putNewOwnById(rT2, rUsableH, flexId)
        asm.loadConstInt(rT0, 14)
        emitMin(asm, rT0, rBottom, rT0)
        asm.putNewOwnById(rT2, rT0, marginBottomId)

        // bottom (bottomStripH for Split Studio Row 3) =
        //   Math.max(46, Math.floor(usableH - headerHeight - cameraWidth - 4 - (navMode === 'hidden' ? 0 : navReserved)))
        val lblBottomKeepNav = asm.createLabel("dimBottomKeepNav")
        asm.sub(rT0, rUsableH, rHeaderH)
        asm.sub(rT0, rT0, rCamW)
        asm.loadConstInt(rT1, 4)
        asm.sub(rT0, rT0, rT1)
        asm.loadConstString(rT1, hiddenId)
        asm.jStrictEqual(rNavMode, rT1, lblBottomKeepNav)
        asm.sub(rT0, rT0, rNavRes)
        asm.bind(lblBottomKeepNav)
        emitMathCall1(asm, rT0, rMath, floorId, rT0, rT1)
        emitMaxConst(asm, rT0, 46, rT1)
        asm.putNewOwnById(rT2, rT0, bottomId)

        // top (historyImgSize for HistoryCell) = clamp(Math.floor(Math.min(cameraWidth, usableH - headerHeight - navReserved - 120)), 140, 280)
        asm.sub(rT0, rUsableH, rHeaderH)
        asm.sub(rT0, rT0, rNavRes)
        asm.loadConstInt(rT1, 120)
        asm.sub(rT0, rT0, rT1)
        emitMin(asm, rT0, rT0, rCamW)
        emitMathCall1(asm, rT0, rMath, floorId, rT0, rT1)
        emitClamp(asm, rT0, 140, 280, rT1)
        asm.putNewOwnById(rT2, rT0, topId)

        asm.getGlobalObject(rT0)
        asm.loadConstString(rT1, layoutStateId)
        asm.putByVal(rT0, rT1, rT2)

        asm.loadConstOp(OP_LOAD_CONST_TRUE, rT3) // isVerticallyShort = true on cover
        asm.jmp(lblBuildResult)

        // --- 100% Stock Unfolded / Disabled Math ---
        asm.bind(lblStockCompute)
        asm.newObject(rT2)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rT0)
        asm.putNewOwnById(rT2, rT0, activeId)
        asm.getGlobalObject(rT0)
        asm.loadConstString(rT1, layoutStateId)
        asm.putByVal(rT0, rT1, rT2)

        asm.loadConstDouble(rT0, 1.8)
        asm.less(rT3, rAspect, rT0) // isVerticallyShort = aspectRatio < 1.8
        asm.mov(rCamW, rAppW)
        asm.loadConstInt(rHeaderH, 72)
        asm.jmpFalse(rT3, lblStockNotShort)
        asm.loadConstInt(rT0, 40)
        asm.sub(rCamW, rAppW, rT0)
        asm.loadConstInt(rHeaderH, 45)
        asm.bind(lblStockNotShort)

        // --- Build & Cache Result Object ---
        asm.bind(lblBuildResult)
        asm.newObject(rT0)
        asm.putNewOwnById(rT0, rAppH, appHeightId)
        asm.putNewOwnById(rT0, rAppW, appWidthId)
        asm.putNewOwnById(rT0, rAspect, aspectRatioId)
        asm.putNewOwnById(rT0, rT3, isVerticallyShortId)
        asm.putNewOwnById(rT0, rCamW, cameraWidthId)
        asm.putNewOwnById(rT0, rHeaderH, headerHeightId)
        asm.newObject(rT1)
        asm.putNewOwnById(rT1, rBottom, bottomId)
        asm.putNewOwnById(rT1, rTop, topId)
        asm.putNewOwnById(rT0, rT1, insetsId)

        asm.loadConstInt(rT1, 0)
        asm.putByVal(rCache, rT1, rDimKey)
        asm.loadConstInt(rT1, 1)
        asm.putByVal(rCache, rT1, rStateKey)
        asm.loadConstInt(rT1, 2)
        asm.putByVal(rCache, rT1, rT0)
        asm.ret(rT0)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "$label:useDimensions",
        )
    }

    // =========================================================================
    // SITE 3: Home MODULE INIT styles + LIVE GETTERS VIA Home EXPORT GETTER
    // =========================================================================

    private data class HomeModuleContext(
        val moduleInitFn: FunctionMeta,
        val exportGetterFn: FunctionMeta,
        val envReg: Int,
        val stylesReg: Int,
        val retPc: Int,
        val retReg: Int,
        val dotsSentinelSlot: Int,
        val bottomSentinelSlot: Int,
    )

    private fun extractHomeModuleContext(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
    ): HomeModuleContext {
        val emptyId = stringIds.getValue("")
        val styleSheetId = stringIds.getValue("StyleSheet")
        val dotsId = stringIds.getValue("dotsContainer")
        val mainButtonsId = stringIds.getValue("mainButtons")
        val cameraOverlayId = stringIds.getValue("cameraOverlay")
        val homeId = stringIds.getValue("Home")
        val getId = stringIds.getValue("get")

        val candidates = doc.functionsNamed(emptyId).filter { fn ->
            fn.paramCount == 8 && HbcDecoder.containsAllStringRefs(
                doc,
                fn,
                listOf(styleSheetId, dotsId, mainButtonsId, cameraOverlayId, homeId),
            )
        }
        require(candidates.size == 1) {
            "Expected 1 Home module init function, found ${candidates.size}."
        }
        val modFn = candidates.single()
        require(!modFn.overflowed && (modFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "Home module init fn#${modFn.index} uses unsupported header/debug flags."
        }
        val code = doc.copySlice(modFn.codeOffset, modFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(code)) {
            "Home module init fn#${modFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(code)

        var envReg = -1
        var exportGetterFn: FunctionMeta? = null
        var sawDotsPut = false
        var stylesReg = -1
        var retPc = -1
        var retReg = -1

        for (i in pcs.indices) {
            val pc = pcs[i]
            if (code[pc] == OP_CREATE_ENVIRONMENT && envReg < 0) {
                envReg = code[pc + 1].toInt() and 0xff
            }

            // Locate export getter: CreateClosure -> PutNewOwnById(..., 'get') -> LoadConstString(..., 'Home')
            val cl = HbcDecoder.decodeCreateClosure(code, pc, generatorsOnly = false)
            if (cl != null && exportGetterFn == null && i + 2 < pcs.size) {
                val put = HbcDecoder.decodePutNewOwnById(code, pcs[i + 1])
                val strMatch = HbcDecoder.matchLoadConstString(code, pcs[i + 2], homeId)
                if (put != null && put.stringId == getId && put.valReg == cl.dstReg && strMatch > 0) {
                    exportGetterFn = doc.readFunctionMeta(cl.funcIdx)
                }
            }

            val put = HbcDecoder.decodePutNewOwnById(code, pc)
            if (put != null && put.stringId == dotsId) {
                sawDotsPut = true
            }
            if (sawDotsPut) {
                val st = decodeStoreEnv(code, pc)
                if (st != null && st.envReg == envReg) {
                    stylesReg = st.valReg
                }
            }
            if (code[pc] == OP_RET) {
                retPc = pc
                retReg = code[pc + 1].toInt() and 0xff
            }
        }

        require(envReg >= 0 && stylesReg >= 0 && retPc > 0 && retReg >= 0) {
            "Could not resolve Home module init registers in fn#${modFn.index} " +
                "(env=$envReg, styles=$stylesReg, retPc=$retPc, retReg=$retReg)."
        }
        require(exportGetterFn != null) {
            "Could not resolve Home export getter closure in fn#${modFn.index}."
        }
        require(!exportGetterFn.overflowed && (exportGetterFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "Home export getter fn#${exportGetterFn.index} uses unsupported header/debug flags."
        }
        require(modFn.envSize + 2 <= 0xff) {
            "Home module init fn#${modFn.index} envSize=${modFn.envSize} lacks 2 spare slots."
        }

        return HomeModuleContext(
            moduleInitFn = modFn,
            exportGetterFn = exportGetterFn,
            envReg = envReg,
            stylesReg = stylesReg,
            retPc = retPc,
            retReg = retReg,
            dotsSentinelSlot = modFn.envSize,
            bottomSentinelSlot = modFn.envSize + 1,
        )
    }

    private fun patchHomeModuleInit(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        ctx: HomeModuleContext,
        label: String,
    ): RelocationResult {
        val orig = doc.readFunctionMeta(ctx.moduleInitFn.index)
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val dotsId = stringIds.getValue("dotsContainer")
        val bottomId = stringIds.getValue("bottom")
        val styleId = stringIds.getValue("style")
        val objectId = stringIds.getValue("Object")
        val definePropertyId = stringIds.getValue("defineProperty")
        val enumerableId = stringIds.getValue("enumerable")
        val configurableId = stringIds.getValue("configurable")
        val getId = stringIds.getValue("get")
        val bindId = stringIds.getValue("bind")

        // Pick 8 dead scratch registers disjoint from {envReg, stylesReg, retReg} (inserted right before Ret).
        val reserved = setOf(ctx.envReg, ctx.stylesReg, ctx.retReg)
        val scratch = (0..31).filter { it !in reserved }.take(8)
        val (s0, s1, s2, s3) = scratch.subList(0, 4)
        val (s4, s5, s6, s7) = scratch.subList(4, 8)
        val maxUsed = maxOf(reserved.max(), scratch.max())
        val newFrameSize = maxOf(orig.frameSize, maxUsed + 1 + CALL4_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Home module init fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 220)

        // s0 = Object, s1 = Object.defineProperty, s2 = exportGetter closure, s3 = exportGetter.bind
        insAsm.getGlobalObject(s4)
        insAsm.getProp(s0, s4, s5, objectId)
        insAsm.getProp(s1, s0, s5, definePropertyId)
        insAsm.createClosure(s2, ctx.envReg, ctx.exportGetterFn.index)
        insAsm.getProp(s3, s2, s5, bindId)

        // 1. dotsContainer sentinel & getter
        insAsm.getProp(s4, ctx.stylesReg, s5, dotsId)
        insAsm.newObject(s5)
        insAsm.putNewOwnById(s5, s4, styleId)
        insAsm.storeToEnv(ctx.envReg, ctx.dotsSentinelSlot, s5)
        insAsm.call2(s6, s3, s2, s5) // boundDots = getter.bind(dotsSentinel)
        insAsm.newObject(s7)
        insAsm.loadConstOp(OP_LOAD_CONST_TRUE, s4)
        insAsm.putNewOwnById(s7, s4, enumerableId)
        insAsm.putNewOwnById(s7, s4, configurableId)
        insAsm.putNewOwnById(s7, s6, getId)
        insAsm.loadConstString(s5, dotsId)
        insAsm.call4(s4, s1, s0, ctx.stylesReg, s5, s7)

        // 2. bottom sentinel & getter
        insAsm.getProp(s4, ctx.stylesReg, s5, bottomId)
        insAsm.newObject(s5)
        insAsm.putNewOwnById(s5, s4, styleId)
        insAsm.storeToEnv(ctx.envReg, ctx.bottomSentinelSlot, s5)
        insAsm.call2(s6, s3, s2, s5) // boundBottom = getter.bind(bottomSentinel)
        insAsm.newObject(s7)
        insAsm.loadConstOp(OP_LOAD_CONST_TRUE, s4)
        insAsm.putNewOwnById(s7, s4, enumerableId)
        insAsm.putNewOwnById(s7, s4, configurableId)
        insAsm.putNewOwnById(s7, s6, getId)
        insAsm.loadConstString(s5, bottomId)
        insAsm.call4(s4, s1, s0, ctx.stylesReg, s5, s7)

        val insertedBlock = insAsm.finish()
        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = ctx.retPc,
            insertedBlock = insertedBlock,
            label = "$label:HomeModuleInit",
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "$label:HomeModuleInit",
            exceptionHandlerMap = outcome.origToNewPc,
            newEnvSize = ctx.bottomSentinelSlot + 1,
        )
    }

    private fun patchHomeStylesGetter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        ctx: HomeModuleContext,
        label: String,
    ): RelocationResult {
        val orig = doc.readFunctionMeta(ctx.exportGetterFn.index)
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "Home export getter fn#${orig.index} unexpectedly contains stack-top call opcode."
        }

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val splitId = stringIds.getValue("split")
        val styleId = stringIds.getValue("style")
        val cameraWidthId = stringIds.getValue("cameraWidth")
        val headerHeightId = stringIds.getValue("headerHeight")
        val positionId = stringIds.getValue("position")
        val absoluteId = stringIds.getValue("absolute")
        val leftId = stringIds.getValue("left")
        val widthId = stringIds.getValue("width")
        val topId = stringIds.getValue("top")
        val bottomId = stringIds.getValue("bottom")
        val heightId = stringIds.getValue("height")
        val marginTopId = stringIds.getValue("marginTop")
        val alignItemsId = stringIds.getValue("alignItems")
        val justifyContentId = stringIds.getValue("justifyContent")
        val centerId = stringIds.getValue("center")
        val flexId = stringIds.getValue("flex")
        val fullPctId = stringIds.getValue("100%")
        val paddingTopId = stringIds.getValue("paddingTop")
        val paddingBottomId = stringIds.getValue("paddingBottom")
        val transformId = stringIds.getValue("transform")
        val scaleId = stringIds.getValue("scale")
        val appHeightId = stringIds.getValue("appHeight")

        val newFrameSize = maxOf(orig.frameSize, 9)
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 480)

        val lblCheckBottom = asm.createLabel("stylesCheckBottom")
        val lblReturnSavedStyle = asm.createLabel("stylesRetSaved")
        val lblDotsVertical = asm.createLabel("stylesDotsVert")
        val lblBottomVertical = asm.createLabel("stylesBottomVert")
        val lblSplitBottomNoScale = asm.createLabel("stylesSplitBotNoScale")
        val lblVertBottomNoScale = asm.createLabel("stylesVertBotNoScale")
        val lblOrig = asm.createLabel("stylesOrig")

        // r0 = this, r1 = env[0]
        asm.loadParam(0, 0)
        asm.getEnvironment(1, 0)

        // Check dotsContainer sentinel
        asm.loadFromEnv(2, 1, ctx.dotsSentinelSlot)
        asm.jStrictNotEqual(0, 2, lblCheckBottom)

        // r3 = globalThis.layoutState
        asm.getGlobalObject(4)
        asm.getProp(3, 4, 5, layoutStateId)
        asm.jmpFalse(3, lblReturnSavedStyle)
        asm.getProp(4, 3, 5, activeId)
        asm.jmpFalse(4, lblReturnSavedStyle)

        asm.getProp(4, 3, 5, splitId)
        asm.jmpFalse(4, lblDotsVertical)

        // Split dotsContainer:
        // { position: 'absolute', left: 8, width: s.cameraWidth, top: s.headerHeight + s.cameraWidth - 10,
        //   height: 16, marginTop: 0, alignItems: 'center', justifyContent: 'center' }
        asm.newObject(4)
        asm.loadConstString(5, absoluteId)
        asm.putNewOwnById(4, 5, positionId)
        asm.loadConstInt(5, 8)
        asm.putNewOwnById(4, 5, leftId)
        asm.getProp(5, 3, 6, cameraWidthId)
        asm.putNewOwnById(4, 5, widthId)
        asm.getProp(6, 3, 7, headerHeightId)
        asm.add(6, 6, 5)
        asm.loadConstInt(7, 10)
        asm.sub(6, 6, 7)
        asm.putNewOwnById(4, 6, topId)
        asm.loadConstInt(5, 16)
        asm.putNewOwnById(4, 5, heightId)
        asm.loadConstInt(5, 0)
        asm.putNewOwnById(4, 5, marginTopId)
        asm.loadConstString(5, centerId)
        asm.putNewOwnById(4, 5, alignItemsId)
        asm.putNewOwnById(4, 5, justifyContentId)
        asm.ret(4)

        // Vertical dotsContainer: { height: 6, marginTop: 0, alignItems: 'center', justifyContent: 'center' }
        asm.bind(lblDotsVertical)
        asm.newObject(4)
        asm.loadConstInt(5, 6)
        asm.putNewOwnById(4, 5, heightId)
        asm.loadConstInt(5, 0)
        asm.putNewOwnById(4, 5, marginTopId)
        asm.loadConstString(5, centerId)
        asm.putNewOwnById(4, 5, alignItemsId)
        asm.putNewOwnById(4, 5, justifyContentId)
        asm.ret(4)

        // Check bottom sentinel
        asm.bind(lblCheckBottom)
        asm.loadFromEnv(2, 1, ctx.bottomSentinelSlot)
        asm.jStrictNotEqual(0, 2, lblOrig)

        asm.getGlobalObject(4)
        asm.getProp(3, 4, 5, layoutStateId)
        asm.jmpFalse(3, lblReturnSavedStyle)
        asm.getProp(4, 3, 5, activeId)
        asm.jmpFalse(4, lblReturnSavedStyle)

        // Cover bottom:
        // Home appends { paddingBottom: NAV_BAR_RESERVED_HEIGHT } (= s.height) AFTER styles.bottom, so
        // compensate outer height by +s.height so the FlatList inner content height stays a full 76dp
        // across hidden (6dp), compact (50dp), and stock (78dp) nav modes without clipping avatars/labels!
        // Center-origin scale(0.72) shifts the top edge down by outerH * (1 - 0.72) / 2 = outerH * 0.14,
        // so marginTop = -(outerH * 0.14 + 2) tucks the scaled strip cleanly right beneath the camera.
        asm.getProp(4, 3, 5, splitId)
        asm.jmpFalse(4, lblBottomVertical)

        asm.newObject(4)
        asm.loadConstInt(5, 0)
        asm.putNewOwnById(4, 5, flexId)
        asm.loadConstString(5, fullPctId)
        asm.putNewOwnById(4, 5, widthId)
        asm.loadConstInt(6, 0)
        asm.putNewOwnById(4, 6, paddingTopId)
        asm.putNewOwnById(4, 6, paddingBottomId)
        asm.loadConstString(6, centerId)
        asm.putNewOwnById(4, 6, justifyContentId)
        asm.putNewOwnById(4, 6, alignItemsId)
        asm.getProp(8, 3, 6, heightId) // r8 = s.height (NAV_BAR_RESERVED_HEIGHT)
        asm.getProp(5, 3, 6, bottomId) // r5 = s.bottom
        asm.loadConstInt(6, 72)
        asm.jGreaterEqual(5, 6, lblSplitBottomNoScale)
        asm.loadConstInt(6, 76)
        asm.add(6, 6, 8) // outerH = 76 + navReserved
        asm.putNewOwnById(4, 6, heightId)
        asm.loadConstDouble(7, 0.14)
        asm.mul(7, 6, 7)
        asm.loadConstInt(6, 2)
        asm.add(7, 7, 6)
        asm.loadConstInt(6, 0)
        asm.sub(6, 6, 7) // marginTop = -(outerH * 0.14 + 2)
        asm.putNewOwnById(4, 6, marginTopId)
        asm.newObject(6)
        asm.loadConstDouble(7, 0.72)
        asm.putNewOwnById(6, 7, scaleId)
        asm.newArray(7, 1)
        asm.putOwnByIndex(7, 6, 0)
        asm.putNewOwnById(4, 7, transformId)
        asm.ret(4)

        asm.bind(lblSplitBottomNoScale)
        asm.add(5, 5, 8) // outerH = s.bottom + navReserved
        asm.putNewOwnById(4, 5, heightId)
        asm.ret(4)

        asm.bind(lblBottomVertical)
        asm.newObject(4)
        asm.loadConstString(5, fullPctId)
        asm.putNewOwnById(4, 5, widthId)
        asm.loadConstInt(5, 0)
        asm.putNewOwnById(4, 5, paddingBottomId)
        asm.loadConstString(5, centerId)
        asm.putNewOwnById(4, 5, justifyContentId)
        asm.putNewOwnById(4, 5, alignItemsId)
        asm.getProp(8, 3, 6, heightId) // r8 = s.height (NAV_BAR_RESERVED_HEIGHT)
        asm.getProp(5, 3, 6, appHeightId)
        asm.loadConstInt(6, 424)
        asm.jGreaterEqual(5, 6, lblVertBottomNoScale)
        asm.loadConstInt(6, 0)
        asm.putNewOwnById(4, 6, flexId)
        asm.loadConstInt(6, 76)
        asm.add(6, 6, 8) // outerH = 76 + navReserved
        asm.putNewOwnById(4, 6, heightId)
        asm.loadConstDouble(7, 0.14)
        asm.mul(7, 6, 7)
        asm.loadConstInt(6, 2)
        asm.add(7, 7, 6)
        asm.loadConstInt(6, 0)
        asm.sub(6, 6, 7) // marginTop = -(outerH * 0.14 + 2)
        asm.putNewOwnById(4, 6, marginTopId)
        asm.newObject(6)
        asm.loadConstDouble(7, 0.72)
        asm.putNewOwnById(6, 7, scaleId)
        asm.newArray(7, 1)
        asm.putOwnByIndex(7, 6, 0)
        asm.putNewOwnById(4, 7, transformId)
        asm.ret(4)

        asm.bind(lblVertBottomNoScale)
        asm.loadConstInt(6, 1)
        asm.putNewOwnById(4, 6, flexId)
        asm.ret(4)

        // Inactive fallback: return this.style
        asm.bind(lblReturnSavedStyle)
        asm.getProp(4, 0, 5, styleId)
        asm.ret(4)

        // Stock export getter (returns Home component)
        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "$label:HomeStylesGetter",
            exceptionHandlerDelta = prefixLen,
        )
    }

    // =========================================================================
    // SITE 4: Home's 5 STYLE useMemo CLOSURES (0 BYTES TOUCHED IN Home)
    // =========================================================================

    private data class HomeStyleMemos(
        val containerFn: FunctionMeta,
        val headerFn: FunctionMeta,
        val imageFn: FunctionMeta,
        val mainButtonsFn: FunctionMeta,
        val mainButtonFn: FunctionMeta,
    )

    private fun extractHomeStyleMemos(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
    ): HomeStyleMemos {
        val homeFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "Home",
            requiredStrings = listOf("HomeCaptureStage", "mediaToUpload", "setMediaToUpload", "goToCaptureStage"),
        )
        val homeCode = doc.copySlice(homeFn.codeOffset, homeFn.codeSize)
        val closures = collectClosures(homeCode, generatorsOnly = false)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .filter { it.paramCount == 1 && it.codeSize <= 220 }

        val containerId = stringIds.getValue("container")
        val headerId = stringIds.getValue("header")
        val imageId = stringIds.getValue("image")
        val mainButtonsId = stringIds.getValue("mainButtons")
        val mainButtonId = stringIds.getValue("mainButton")
        val heightId = stringIds.getValue("height")
        val widthId = stringIds.getValue("width")
        val marginTopId = stringIds.getValue("marginTop")
        val marginBottomId = stringIds.getValue("marginBottom")
        val aspectRatioId = stringIds.getValue("aspectRatio")
        val paddingVerticalId = stringIds.getValue("paddingVertical")

        fun hasModuleEnvRead(fn: FunctionMeta): Boolean {
            val code = doc.copySlice(fn.codeOffset, fn.codeSize)
            var pos = 0
            while (pos < code.size) {
                if (code[pos] == OP_GET_ENVIRONMENT && (code[pos + 2].toInt() and 0xff) == 1) return true
                pos += HbcOpcodes.stepInstruction(code, pos, code.size)
            }
            return false
        }

        fun findUniqueMemo(name: String, predicate: (FunctionMeta) -> Boolean): FunctionMeta {
            val hits = closures.filter { hasModuleEnvRead(it) && predicate(it) }
            require(hits.size == 1) {
                "Expected 1 Home '$name' style useMemo closure, found ${hits.size}."
            }
            return hits.single()
        }

        return HomeStyleMemos(
            containerFn = findUniqueMemo("container") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(containerId, heightId, marginTopId, marginBottomId))
            },
            headerFn = findUniqueMemo("header") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(headerId, heightId)) &&
                    !HbcDecoder.containsAllStringRefs(doc, fn, listOf(marginTopId))
            },
            imageFn = findUniqueMemo("image") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(imageId, widthId, marginTopId, aspectRatioId))
            },
            mainButtonsFn = findUniqueMemo("mainButtons") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(mainButtonsId, paddingVerticalId))
            },
            mainButtonFn = findUniqueMemo("mainButton") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(mainButtonId, widthId)) &&
                    !HbcDecoder.containsAllStringRefs(doc, fn, listOf(marginTopId))
            },
        )
    }

    private fun patchStyleMemoClosure(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        targetFn: FunctionMeta,
        siteLabel: String,
        emitCoverOverride: (asm: HbcAssembler, rRet: Int, rState: Int, s1: Int, s2: Int, s3: Int, lblDone: HbcAssembler.Label) -> Unit,
    ): RelocationResult {
        val orig = doc.readFunctionMeta(targetFn.index)
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "$siteLabel fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "$siteLabel fn#${orig.index} unexpectedly contains stack-top call opcode."
        }
        val (retPc, retReg) = findUniqueRet(origCode, siteLabel)

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")

        val baseReg = maxReferencedReg(origCode, orig.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val newFrameSize = maxOf(orig.frameSize, baseReg + 4)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "$siteLabel fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 192)
        val lblDone = insAsm.createLabel("memoDone")

        // s0 = globalThis.layoutState; if (!s0 || !s0.active) goto lblDone
        insAsm.getGlobalObject(s1)
        insAsm.getProp(s0, s1, s2, layoutStateId)
        insAsm.jmpFalse(s0, lblDone)
        insAsm.getProp(s1, s0, s2, activeId)
        insAsm.jmpFalse(s1, lblDone)

        emitCoverOverride(insAsm, retReg, s0, s1, s2, s3, lblDone)
        insAsm.bind(lblDone)

        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = retPc,
            insertedBlock = insAsm.finish(),
            label = siteLabel,
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = siteLabel,
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    private fun patchContainerMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val splitId = stringIds.getValue("split")
        val heightId = stringIds.getValue("height")
        val flexId = stringIds.getValue("flex")
        val marginBottomId = stringIds.getValue("marginBottom")
        val flexDirectionId = stringIds.getValue("flexDirection")
        val rowId = stringIds.getValue("row")
        val flexWrapId = stringIds.getValue("flexWrap")
        val wrapId = stringIds.getValue("wrap")
        val alignContentId = stringIds.getValue("alignContent")
        val flexStartId = stringIds.getValue("flex-start")
        val alignItemsId = stringIds.getValue("alignItems")
        val centerId = stringIds.getValue("center")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:containerMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            val lblNotSplit = asm.createLabel("contNotSplit")

            // Reclaim excessive Android 15 bottom gesture inset on cover screens (both Split & Vertical).
            asm.newObject(s1)
            asm.getProp(s2, rState, s3, flexId) // usableH = appHeight - top - min(bottom, 6)
            asm.putNewOwnById(s1, s2, heightId)
            asm.getProp(s2, rState, s3, marginBottomId) // effBottom = min(bottom, 6)
            asm.putNewOwnById(s1, s2, marginBottomId)

            asm.getProp(s2, rState, s3, splitId)
            asm.jmpFalse(s2, lblNotSplit)
            asm.loadConstString(s2, rowId)
            asm.putNewOwnById(s1, s2, flexDirectionId)
            asm.loadConstString(s2, wrapId)
            asm.putNewOwnById(s1, s2, flexWrapId)
            asm.loadConstString(s2, flexStartId)
            asm.putNewOwnById(s1, s2, alignContentId)
            asm.loadConstString(s2, centerId)
            asm.putNewOwnById(s1, s2, alignItemsId)
            asm.bind(lblNotSplit)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchHeaderMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val paddingHorizontalId = stringIds.getValue("paddingHorizontal")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:headerMemo") { asm, rRet, _, s1, s2, s3, _ ->
            asm.newObject(s1)
            asm.loadConstInt(s2, 14)
            asm.putNewOwnById(s1, s2, paddingHorizontalId)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchImageMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val splitId = stringIds.getValue("split")
        val marginTopId = stringIds.getValue("marginTop")
        val marginLeftId = stringIds.getValue("marginLeft")
        val borderRadiusId = stringIds.getValue("borderRadius")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:imageMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            val lblNoMarginLeft = asm.createLabel("imgNoMarginLeft")
            asm.newObject(s1)
            asm.loadConstInt(s2, 4)
            asm.putNewOwnById(s1, s2, marginTopId)
            asm.getProp(s2, rState, s3, borderRadiusId)
            asm.putNewOwnById(s1, s2, borderRadiusId)

            asm.getProp(s2, rState, s3, splitId)
            asm.jmpFalse(s2, lblNoMarginLeft)
            asm.loadConstInt(s2, 8)
            asm.putNewOwnById(s1, s2, marginLeftId)
            asm.bind(lblNoMarginLeft)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchMainButtonsMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val splitId = stringIds.getValue("split")
        val flexDirectionId = stringIds.getValue("flexDirection")
        val columnId = stringIds.getValue("column")
        val flexId = stringIds.getValue("flex")
        val widthId = stringIds.getValue("width")
        val autoId = stringIds.getValue("auto")
        val alignSelfId = stringIds.getValue("alignSelf")
        val stretchId = stringIds.getValue("stretch")
        val heightId = stringIds.getValue("height")
        val sizeId = stringIds.getValue("size")
        val marginTopId = stringIds.getValue("marginTop")
        val paddingHorizontalId = stringIds.getValue("paddingHorizontal")
        val paddingVerticalId = stringIds.getValue("paddingVertical")
        val justifyContentId = stringIds.getValue("justifyContent")
        val spaceBetweenId = stringIds.getValue("space-between")
        val alignItemsId = stringIds.getValue("alignItems")
        val centerId = stringIds.getValue("center")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:mainButtonsMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            val lblVertical = asm.createLabel("mainBtnsVert")
            val lblWrap = asm.createLabel("mainBtnsWrap")

            asm.getProp(s1, rState, s2, splitId)
            asm.jmpFalse(s1, lblVertical)

            // Split: flexible right vertical thumb rail beside 1:1 viewfinder.
            // Uses flex: 1 + width: 'auto' + alignSelf: 'stretch' (no baked width/height px) so
            // multi-step fold/density transitions never cache a stale width that wraps onto Row 3!
            asm.newObject(s1)
            asm.loadConstString(s2, columnId)
            asm.putNewOwnById(s1, s2, flexDirectionId)
            asm.loadConstInt(s2, 1)
            asm.putNewOwnById(s1, s2, flexId)
            asm.loadConstString(s2, autoId)
            asm.putNewOwnById(s1, s2, widthId)
            asm.loadConstString(s2, stretchId)
            asm.putNewOwnById(s1, s2, alignSelfId)
            asm.loadConstInt(s2, 4)
            asm.putNewOwnById(s1, s2, marginTopId)
            asm.loadConstInt(s2, 0)
            asm.putNewOwnById(s1, s2, paddingHorizontalId)
            asm.loadConstInt(s2, 10)
            asm.putNewOwnById(s1, s2, paddingVerticalId)
            asm.loadConstString(s2, spaceBetweenId)
            asm.putNewOwnById(s1, s2, justifyContentId)
            asm.loadConstString(s2, centerId)
            asm.putNewOwnById(s1, s2, alignItemsId)
            asm.jmp(lblWrap)

            // Vertical: compact centered horizontal capture row
            asm.bind(lblVertical)
            asm.newObject(s1)
            asm.loadConstInt(s2, 28)
            asm.putNewOwnById(s1, s2, paddingHorizontalId)
            asm.loadConstInt(s2, 2)
            asm.putNewOwnById(s1, s2, paddingVerticalId)
            asm.loadConstInt(s2, 0)
            asm.putNewOwnById(s1, s2, flexId)
            asm.getProp(s2, rState, s3, sizeId)
            asm.loadConstInt(s3, 6)
            asm.add(s2, s2, s3)
            asm.putNewOwnById(s1, s2, heightId)

            asm.bind(lblWrap)
            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchMainButtonMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val widthId = stringIds.getValue("width")
        val sizeId = stringIds.getValue("size")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:mainButtonMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            asm.newObject(s1)
            asm.getProp(s2, rState, s3, sizeId)
            asm.putNewOwnById(s1, s2, widthId)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    // =========================================================================
    // SITE 5 & 6a: CAPTURE_BUTTON_WIDTH_RATIO & NAV_BAR_RESERVED_HEIGHT GETTERS
    // =========================================================================

    private fun findExportedGetter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        moduleRequiredStrings: List<String>,
        exportName: String,
    ): FunctionMeta {
        val emptyId = stringIds.getValue("")
        val getId = stringIds.getValue("get")
        val exportId = stringIds.getValue(exportName)
        val reqIds = moduleRequiredStrings.map(stringIds::getValue)

        val modCandidates = doc.functionsNamed(emptyId).filter { fn ->
            fn.paramCount == 8 && HbcDecoder.containsAllStringRefs(doc, fn, reqIds)
        }
        require(modCandidates.size == 1) {
            "Expected 1 module init defining '$exportName', found ${modCandidates.size}."
        }
        val modFn = modCandidates.single()
        val code = doc.copySlice(modFn.codeOffset, modFn.codeSize)
        val pcs = collectInsnPcs(code)

        var getterFn: FunctionMeta? = null
        for (i in 0 until pcs.size - 2) {
            val cl = HbcDecoder.decodeCreateClosure(code, pcs[i], generatorsOnly = false) ?: continue
            val put = HbcDecoder.decodePutNewOwnById(code, pcs[i + 1]) ?: continue
            if (put.stringId == getId &&
                put.valReg == cl.dstReg &&
                HbcDecoder.matchLoadConstString(code, pcs[i + 2], exportId) > 0
            ) {
                require(getterFn == null) { "Multiple '$exportName' getters in fn#${modFn.index}." }
                getterFn = doc.readFunctionMeta(cl.funcIdx)
            }
        }
        require(getterFn != null) {
            "Could not locate exported getter for '$exportName' in fn#${modFn.index}."
        }
        return getterFn
    }

    private fun patchLayoutStateNumberGetter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        statePropName: String,
        siteLabel: String,
    ): RelocationResult {
        val meta = doc.readFunctionMeta(orig.index)
        require(!meta.overflowed && (meta.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "$siteLabel fn#${meta.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(meta.codeOffset, meta.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "$siteLabel fn#${meta.index} unexpectedly contains stack-top call opcode."
        }

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val propId = stringIds.getValue(statePropName)

        val newFrameSize = maxOf(meta.frameSize, 4)
        val baseCache = maxOf(meta.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 64)
        val lblOrig = asm.createLabel("getterOrig")

        asm.getGlobalObject(1)
        asm.getProp(0, 1, 2, layoutStateId)
        asm.jmpFalse(0, lblOrig)
        asm.getProp(1, 0, 2, activeId)
        asm.jmpFalse(1, lblOrig)
        asm.getProp(0, 0, 2, propId)
        asm.ret(0)

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = meta,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(meta.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = siteLabel,
            exceptionHandlerDelta = prefixLen,
        )
    }

    // =========================================================================
    // SITE 6b: FloatingNavBar (POST-HOOK hidden -> null + compact SCALE/BOTTOM)
    // =========================================================================

    private fun patchFloatingNavBar(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val navFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FloatingNavBar",
            requiredStrings = listOf("useNavBarOpacity", "useDimensions", "box-none"),
        )
        require(!navFn.overflowed && (navFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "FloatingNavBar fn#${navFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(navFn.codeOffset, navFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "FloatingNavBar fn#${navFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(origCode)

        val jsxId = stringIds.getValue("jsx")
        val jsxsId = stringIds.getValue("jsxs")
        val viewId = stringIds.getValue("View")
        val pillId = stringIds.getValue("pill")
        val styleId = stringIds.getValue("style")
        val pointerEventsId = stringIds.getValue("pointerEvents")
        val childrenId = stringIds.getValue("children")
        val boxNoneId = stringIds.getValue("box-none")
        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val barStyleId = stringIds.getValue("barStyle")
        val hiddenId = stringIds.getValue("hidden")
        val compactId = stringIds.getValue("compact")
        val bottomId = stringIds.getValue("bottom")
        val transformId = stringIds.getValue("transform")
        val scaleId = stringIds.getValue("scale")

        // 1. Resolve module env register, jsx-runtime env slot, react-native env slot.
        var modEnvReg = -1
        var jsxModSlot = -1
        var rnModSlot = -1
        for (i in pcs.indices) {
            val pc = pcs[i]
            if (origCode[pc] == OP_GET_ENVIRONMENT && modEnvReg < 0 && (origCode[pc + 2].toInt() and 0xff) == 0) {
                modEnvReg = origCode[pc + 1].toInt() and 0xff
            }
            val load = HbcDecoder.decodeLoadFromEnvironment(origCode, pc)
            if (load != null && load.envReg == modEnvReg && i + 1 < pcs.size) {
                val nextGet = HbcDecoder.decodeGetById(origCode, pcs[i + 1])
                if (nextGet != null && nextGet.objReg == load.dstReg) {
                    if (nextGet.stringId == jsxId && jsxModSlot < 0) jsxModSlot = load.slot
                    if (nextGet.stringId == viewId && rnModSlot < 0) rnModSlot = load.slot
                }
            }
        }
        require(modEnvReg >= 0 && jsxModSlot >= 0 && rnModSlot >= 0) {
            "Could not resolve env slots in FloatingNavBar fn#${navFn.index} (modEnv=$modEnvReg, jsx=$jsxModSlot, rn=$rnModSlot)."
        }

        // 2. Locate compactInsertPc (convergence point after pill <View> memo block, right before Animated.View memo check):
        //    Find the 'jsxs' + 'pill' rebuild block and take the target of the Jmp immediately before it.
        var pillRebuildIdx = -1
        for (i in 1 until pcs.size - 2) {
            val gJsxs = HbcDecoder.decodeGetById(origCode, pcs[i])
            if (gJsxs != null && gJsxs.stringId == jsxsId) {
                for (j in i + 1 until minOf(pcs.size, i + 6)) {
                    val gPill = HbcDecoder.decodeGetById(origCode, pcs[j])
                    if (gPill != null && gPill.stringId == pillId) {
                        pillRebuildIdx = i
                        break
                    }
                }
                if (pillRebuildIdx >= 0) break
            }
        }
        require(pillRebuildIdx > 0) {
            "Could not locate pill jsxs rebuild block in FloatingNavBar fn#${navFn.index}."
        }
        var compactInsertPc = -1
        for (k in pillRebuildIdx - 1 downTo maxOf(0, pillRebuildIdx - 5)) {
            val pc = pcs[k]
            if (origCode[pc] == OP_JMP || origCode[pc] == OP_JMP_LONG) {
                compactInsertPc = HbcDecoder.decodeJump(origCode, pc)?.targetRelPc ?: -1
                break
            }
        }
        require(compactInsertPc > pcs[pillRebuildIdx]) {
            "Could not locate Animated.View convergence PC after pill rebuild in FloatingNavBar fn#${navFn.index}."
        }

        // 3. Extract styleReg (r10), pillReg (r7), and undefReg (r9) from the Animated.View jsx Call3 right after compactInsertPc.
        var styleReg = -1
        var pillReg = -1
        var undefReg = -1
        var foundAnimatedView = false
        for (i in pcs.indices) {
            val pc = pcs[i]
            if (pc < compactInsertPc) continue
            val put = HbcDecoder.decodePutNewOwnById(origCode, pc)
            if (put != null) {
                when (put.stringId) {
                    styleId -> styleReg = put.valReg
                    childrenId -> pillReg = put.valReg
                }
            }
            val call = HbcDecoder.decodeCall(origCode, pc)
            if (call != null && styleReg >= 0 && pillReg >= 0 && call.argRegs.size >= 2) {
                undefReg = call.argRegs[0]
                foundAnimatedView = true
                break
            }
        }
        require(foundAnimatedView && styleReg >= 0 && pillReg >= 0 && undefReg >= 0) {
            "Could not resolve Animated.View registers in FloatingNavBar fn#${navFn.index} " +
                "(style=$styleReg, pill=$pillReg, undef=$undefReg)."
        }

        // 4. Locate the single final Ret (AFTER all React hooks!).
        val (retPc, retReg) = findUniqueRet(origCode, "$label:FloatingNavBar")
        require(retPc > compactInsertPc) {
            "Expected FloatingNavBar Ret (+$retPc) after compactInsertPc (+$compactInsertPc)."
        }

        // 5. Allocate 7 fresh scratch registers above maxReferencedReg (leaves every stock register intact!).
        val baseReg = maxReferencedReg(origCode, navFn.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val (s4, s5, s6) = listOf(baseReg + 4, baseReg + 5, baseReg + 6)
        val newFrameSize = maxOf(navFn.frameSize, baseReg + 7 + CALL3_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FloatingNavBar fn#${navFn.index} frameSize=$newFrameSize exceeds small header."
        }

        // 6. Insert two 5-byte JmpLong trampoline stubs at compactInsertPc and retPc.
        val compactStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val retStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val outcome = insertMultipleAndAdjustJumps(
            origCode = origCode,
            insertions = listOf(
                InsertionSite(compactInsertPc, compactStub, redirectTargetsAtInsertOff = true),
                InsertionSite(retPc, retStub, redirectTargetsAtInsertOff = true),
            ),
            label = "$label:FloatingNavBar",
        )
        val body = outcome.code
        val compactStubPc = outcome.insertedAtPc.getValue(compactInsertPc)
        val retStubPc = outcome.insertedAtPc.getValue(retPc)
        val resumeCompactPc = outcome.origToNewPc.getValue(compactInsertPc)
        val resumeRetPc = outcome.origToNewPc.getValue(retPc)

        val baseCache = maxOf(navFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 280)
        asm.emitRaw(body)

        // Trampoline A: if (layoutState?.active && layoutState.barStyle === 'compact') {
        //   styleReg = [styleReg, { bottom: 6 }];
        //   pillReg = jsx(rn.View, { style: { transform: [{ scale: 0.78 }] }, pointerEvents: 'box-none', children: pillReg });
        // }
        val trampCompactPc = asm.pc
        val lblCompactResume = asm.createLabel("navCompactResume")

        asm.getGlobalObject(s0)
        asm.getProp(s1, s0, s2, layoutStateId)
        asm.jmpFalse(s1, lblCompactResume)
        asm.getProp(s2, s1, s3, activeId)
        asm.jmpFalse(s2, lblCompactResume)
        asm.getProp(s2, s1, s3, barStyleId)
        asm.loadConstString(s3, compactId)
        asm.jStrictNotEqual(s2, s3, lblCompactResume)

        // styleReg = [styleReg, { bottom: 6 }]
        asm.newObject(s2)
        asm.loadConstInt(s3, 6)
        asm.putNewOwnById(s2, s3, bottomId)
        asm.newArray(s3, 2)
        asm.putOwnByIndex(s3, styleReg, 0)
        asm.putOwnByIndex(s3, s2, 1)
        asm.mov(styleReg, s3)

        // pillReg = jsx(rn.View, { style: { transform: [{ scale: 0.86 }] }, pointerEvents: 'box-none', children: pillReg })
        asm.loadFromEnv(s0, modEnvReg, jsxModSlot)
        asm.getProp(s1, s0, s2, jsxId)
        asm.loadFromEnv(s0, modEnvReg, rnModSlot)
        asm.getProp(s2, s0, s3, viewId)

        asm.newObject(s3)
        asm.loadConstDouble(s4, 0.86)
        asm.putNewOwnById(s3, s4, scaleId)
        asm.newArray(s4, 1)
        asm.putOwnByIndex(s4, s3, 0)
        asm.newObject(s5)
        asm.putNewOwnById(s5, s4, transformId)

        asm.newObject(s6)
        asm.putNewOwnById(s6, s5, styleId)
        asm.loadConstString(s4, boxNoneId)
        asm.putNewOwnById(s6, s4, pointerEventsId)
        asm.putNewOwnById(s6, pillReg, childrenId)
        asm.call3(pillReg, s1, undefReg, s2, s6)

        asm.bind(lblCompactResume)
        run {
            val jmpPc = asm.pc
            asm.emitByte(OP_JMP_LONG)
            asm.emitI32Le(resumeCompactPc - jmpPc)
        }

        // Trampoline B (at final Ret AFTER all hooks!):
        // if (layoutState?.active && layoutState.barStyle === 'hidden') return null;
        val trampRetPc = asm.pc
        val lblRetStock = asm.createLabel("navRetStock")

        asm.getGlobalObject(s0)
        asm.getProp(s1, s0, s2, layoutStateId)
        asm.jmpFalse(s1, lblRetStock)
        asm.getProp(s2, s1, s3, activeId)
        asm.jmpFalse(s2, lblRetStock)
        asm.getProp(s2, s1, s3, barStyleId)
        asm.loadConstString(s3, hiddenId)
        asm.jStrictNotEqual(s2, s3, lblRetStock)
        asm.loadConstOp(OP_LOAD_CONST_NULL, retReg)
        asm.ret(retReg)

        asm.bind(lblRetStock)
        run {
            val jmpPc = asm.pc
            asm.emitByte(OP_JMP_LONG)
            asm.emitI32Le(resumeRetPc - jmpPc)
        }

        val finalCode = asm.finish()
        writeI32Le(finalCode, compactStubPc + 1, trampCompactPc - compactStubPc)
        writeI32Le(finalCode, retStubPc + 1, trampRetPc - retStubPc)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = navFn,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(navFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "$label:FloatingNavBar",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 7: HistoryCell's 3 COMPACT STYLE useMemo CLOSURES (0 BYTES IN HistoryCell)
    // =========================================================================

    private data class HistoryCellStyleMemos(
        val imageContainerFn: FunctionMeta,
        val imageFn: FunctionMeta,
        val metadataContainerFn: FunctionMeta,
    )

    private fun extractHistoryCellStyleMemos(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
    ): HistoryCellStyleMemos {
        val emptyId = stringIds.getValue("")
        val reqCellIds = listOf(
            stringIds.getValue("HistoryCellBottomData"),
            stringIds.getValue("historyCell"),
            stringIds.getValue("ZoomRotateSnapView"),
            stringIds.getValue("bottomReserve"),
        )
        val cellCandidates = doc.functionsNamed(emptyId).filter { fn ->
            fn.paramCount == 2 && HbcDecoder.containsAllStringRefs(doc, fn, reqCellIds)
        }
        require(cellCandidates.size == 1) {
            "Expected 1 HistoryCell function, found ${cellCandidates.size}."
        }
        val cellFn = cellCandidates.single()
        val cellCode = doc.copySlice(cellFn.codeOffset, cellFn.codeSize)
        val closures = collectClosures(cellCode, generatorsOnly = false)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .filter { it.paramCount == 1 && it.codeSize <= 140 }

        val imageContainerId = stringIds.getValue("imageContainer")
        val imageId = stringIds.getValue("image")
        val metadataContainerId = stringIds.getValue("metadataContainer")
        val widthId = stringIds.getValue("width")
        val borderRadiusId = stringIds.getValue("borderRadius")

        fun hasModuleEnvRead(fn: FunctionMeta): Boolean {
            val code = doc.copySlice(fn.codeOffset, fn.codeSize)
            var pos = 0
            while (pos < code.size) {
                if (code[pos] == OP_GET_ENVIRONMENT && (code[pos + 2].toInt() and 0xff) == 1) return true
                pos += HbcOpcodes.stepInstruction(code, pos, code.size)
            }
            return false
        }

        fun findUniqueMemo(name: String, predicate: (FunctionMeta) -> Boolean): FunctionMeta {
            val hits = closures.filter { hasModuleEnvRead(it) && predicate(it) }
            require(hits.size == 1) {
                "Expected 1 HistoryCell '$name' style useMemo closure, found ${hits.size}."
            }
            return hits.single()
        }

        return HistoryCellStyleMemos(
            imageContainerFn = findUniqueMemo("imageContainer") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(imageContainerId, borderRadiusId, widthId))
            },
            imageFn = findUniqueMemo("image") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(imageId, widthId)) &&
                    !HbcDecoder.containsAllStringRefs(doc, fn, listOf(borderRadiusId))
            },
            metadataContainerFn = findUniqueMemo("metadataContainer") { fn ->
                HbcDecoder.containsAllStringRefs(doc, fn, listOf(metadataContainerId, widthId))
            },
        )
    }

    private fun patchHistoryImageContainerMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val topId = stringIds.getValue("top")
        val widthId = stringIds.getValue("width")
        val borderRadiusId = stringIds.getValue("borderRadius")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:historyImageContainerMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            asm.newObject(s1)
            asm.getProp(s2, rState, s3, topId) // historyImgSize
            asm.putNewOwnById(s1, s2, widthId)
            asm.loadConstDouble(s3, 6.9)
            asm.div(s2, s2, s3)
            asm.putNewOwnById(s1, s2, borderRadiusId)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchHistoryImageMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val topId = stringIds.getValue("top")
        val widthId = stringIds.getValue("width")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:historyImageMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            asm.newObject(s1)
            asm.getProp(s2, rState, s3, topId) // historyImgSize
            asm.putNewOwnById(s1, s2, widthId)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    private fun patchHistoryMetadataContainerMemo(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        fn: FunctionMeta,
        label: String,
    ): RelocationResult {
        val appWidthId = stringIds.getValue("appWidth")
        val widthId = stringIds.getValue("width")
        val paddingTopId = stringIds.getValue("paddingTop")
        val paddingHorizontalId = stringIds.getValue("paddingHorizontal")

        return patchStyleMemoClosure(doc, stringIds, fn, "$label:historyMetadataContainerMemo") { asm, rRet, rState, s1, s2, s3, _ ->
            asm.newObject(s1)
            asm.getProp(s2, rState, s3, appWidthId)
            asm.putNewOwnById(s1, s2, widthId)
            asm.loadConstInt(s2, 4)
            asm.putNewOwnById(s1, s2, paddingTopId)
            asm.loadConstInt(s2, 14)
            asm.putNewOwnById(s1, s2, paddingHorizontalId)

            asm.newArray(s3, 2)
            asm.putOwnByIndex(s3, rRet, 0)
            asm.putOwnByIndex(s3, s1, 1)
            asm.mov(rRet, s3)
        }
    }

    // =========================================================================
    // SITE 8: FloatingNavBarAccessories (POST-HOOK hidden -> null)
    // =========================================================================

    private fun patchFloatingNavBarAccessories(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val accFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FloatingNavBarAccessories",
            requiredStrings = listOf("NAV_BAR_VERTICAL_MARGIN", "SideButton", "HistoryOverflowMenu"),
        )
        require(!accFn.overflowed && (accFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "FloatingNavBarAccessories fn#${accFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(accFn.codeOffset, accFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "FloatingNavBarAccessories fn#${accFn.index} unexpectedly contains stack-top call opcode."
        }
        val (retPc, retReg) = findUniqueRet(origCode, "$label:FloatingNavBarAccessories")

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val barStyleId = stringIds.getValue("barStyle")
        val hiddenId = stringIds.getValue("hidden")

        val baseReg = maxReferencedReg(origCode, accFn.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val newFrameSize = maxOf(accFn.frameSize, baseReg + 4)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FloatingNavBarAccessories fn#${accFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(accFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 96)
        val lblKeep = insAsm.createLabel("navAccKeep")

        insAsm.getGlobalObject(s0)
        insAsm.getProp(s1, s0, s2, layoutStateId)
        insAsm.jmpFalse(s1, lblKeep)
        insAsm.getProp(s2, s1, s3, activeId)
        insAsm.jmpFalse(s2, lblKeep)
        insAsm.getProp(s2, s1, s3, barStyleId)
        insAsm.loadConstString(s3, hiddenId)
        insAsm.jStrictNotEqual(s2, s3, lblKeep)
        insAsm.loadConstOp(OP_LOAD_CONST_NULL, retReg)
        insAsm.bind(lblKeep)

        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = retPc,
            insertedBlock = insAsm.finish(),
            label = "$label:FloatingNavBarAccessories",
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = accFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(accFn.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "$label:FloatingNavBarAccessories",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 9: HomeBottomSection (POST-HOOK active -> null; hides 'History v' pill on cover)
    // =========================================================================

    private fun patchHomeBottomSection(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val bottomFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "HomeBottomSection",
            requiredStrings = listOf("HistoryButton", "historyButtonWrapper"),
        )
        require(!bottomFn.overflowed && (bottomFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "HomeBottomSection fn#${bottomFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(bottomFn.codeOffset, bottomFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "HomeBottomSection fn#${bottomFn.index} unexpectedly contains stack-top call opcode."
        }
        val (retPc, retReg) = findUniqueRet(origCode, "$label:HomeBottomSection")

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")

        val baseReg = maxReferencedReg(origCode, bottomFn.frameSize) + 1
        val (s0, s1, s2) = listOf(baseReg, baseReg + 1, baseReg + 2)
        val newFrameSize = maxOf(bottomFn.frameSize, baseReg + 3)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "HomeBottomSection fn#${bottomFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(bottomFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 64)
        val lblKeep = insAsm.createLabel("homeBotKeep")

        insAsm.getGlobalObject(s0)
        insAsm.getProp(s1, s0, s2, layoutStateId)
        insAsm.jmpFalse(s1, lblKeep)
        insAsm.getProp(s2, s1, s0, activeId)
        insAsm.jmpFalse(s2, lblKeep)
        insAsm.loadConstOp(OP_LOAD_CONST_NULL, retReg)
        insAsm.bind(lblKeep)

        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = retPc,
            insertedBlock = insAsm.finish(),
            label = "$label:HomeBottomSection",
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = bottomFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(bottomFn.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "$label:HomeBottomSection",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 10: QrCodeDiscoveryTooltip (POST-HOOK active -> null; prevents clipped QR tooltip)
    // =========================================================================

    private fun patchQrCodeDiscoveryTooltip(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val tooltipFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "QrCodeDiscoveryTooltip",
            requiredStrings = listOf("qr_code_discovery_tooltip_home", "ic_qr_code"),
        )
        require(!tooltipFn.overflowed && (tooltipFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "QrCodeDiscoveryTooltip fn#${tooltipFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(tooltipFn.codeOffset, tooltipFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "QrCodeDiscoveryTooltip fn#${tooltipFn.index} unexpectedly contains stack-top call opcode."
        }
        val (retPc, retReg) = findUniqueRet(origCode, "$label:QrCodeDiscoveryTooltip")

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")

        val baseReg = maxReferencedReg(origCode, tooltipFn.frameSize) + 1
        val (s0, s1, s2) = listOf(baseReg, baseReg + 1, baseReg + 2)
        val newFrameSize = maxOf(tooltipFn.frameSize, baseReg + 3)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "QrCodeDiscoveryTooltip fn#${tooltipFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(tooltipFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 64)
        val lblKeep = insAsm.createLabel("qrTooltipKeep")

        insAsm.getGlobalObject(s0)
        insAsm.getProp(s1, s0, s2, layoutStateId)
        insAsm.jmpFalse(s1, lblKeep)
        insAsm.getProp(s2, s1, s0, activeId)
        insAsm.jmpFalse(s2, lblKeep)
        insAsm.loadConstOp(OP_LOAD_CONST_NULL, retReg)
        insAsm.bind(lblKeep)

        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = retPc,
            insertedBlock = insAsm.finish(),
            label = "$label:QrCodeDiscoveryTooltip",
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = tooltipFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(tooltipFn.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "$label:QrCodeDiscoveryTooltip",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 11: FloatingHeader (0.85x scaled avatarLayer + right: 14 on cover screens)
    // =========================================================================

    private fun patchFloatingHeader(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val headerFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FloatingHeader",
            requiredStrings = listOf("avatarLayer", "tabHeaderLayer", "HomeTabHeader", "innerCircleExactSize"),
        )
        require(!headerFn.overflowed && (headerFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "FloatingHeader fn#${headerFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(headerFn.codeOffset, headerFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "FloatingHeader fn#${headerFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(origCode)

        val avatarLayerId = stringIds.getValue("avatarLayer")
        val (convPc, avatarStyleReg) = findMemoStyleConvergence(
            code = origCode,
            pcs = pcs,
            styleKeyId = avatarLayerId,
            label = "$label:FloatingHeader",
        )

        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val rightId = stringIds.getValue("right")
        val transformId = stringIds.getValue("transform")
        val scaleId = stringIds.getValue("scale")

        val baseReg = maxReferencedReg(origCode, headerFn.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val newFrameSize = maxOf(headerFn.frameSize, baseReg + 4)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FloatingHeader fn#${headerFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(headerFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 128)
        val lblDone = insAsm.createLabel("fhAvatarDone")

        insAsm.getGlobalObject(s0)
        insAsm.getProp(s1, s0, s2, layoutStateId)
        insAsm.jmpFalse(s1, lblDone)
        insAsm.getProp(s2, s1, s3, activeId)
        insAsm.jmpFalse(s2, lblDone)

        // avatarStyleReg = [avatarStyleReg, { right: 14, transform: [{ scale: 0.85 }] }]
        insAsm.newObject(s0)
        insAsm.loadConstDouble(s1, 0.85)
        insAsm.putNewOwnById(s0, s1, scaleId)
        insAsm.newArray(s1, 1)
        insAsm.putOwnByIndex(s1, s0, 0)
        insAsm.newObject(s2)
        insAsm.loadConstInt(s3, 14)
        insAsm.putNewOwnById(s2, s3, rightId)
        insAsm.putNewOwnById(s2, s1, transformId)
        insAsm.newArray(s3, 2)
        insAsm.putOwnByIndex(s3, avatarStyleReg, 0)
        insAsm.putOwnByIndex(s3, s2, 1)
        insAsm.mov(avatarStyleReg, s3)
        insAsm.bind(lblDone)

        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = convPc,
            insertedBlock = insAsm.finish(),
            label = "$label:FloatingHeader",
            redirectTargetsAtInsertOff = true,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = headerFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(headerFn.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "$label:FloatingHeader",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 12: HomeTabHeader (size 44 -> 36 + headerRow paddingHorizontal: 14 on cover)
    // =========================================================================

    private fun patchHomeTabHeader(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val tabHeaderFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "HomeTabHeader",
            requiredStrings = listOf("headerRow", "HeaderCenterButton", "RollcallEntrypoint", "CenterScaleWrapper"),
        )
        require(!tabHeaderFn.overflowed && (tabHeaderFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "HomeTabHeader fn#${tabHeaderFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(tabHeaderFn.codeOffset, tabHeaderFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "HomeTabHeader fn#${tabHeaderFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(origCode)

        val sizeId = stringIds.getValue("size")
        val headerRowId = stringIds.getValue("headerRow")
        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val paddingHorizontalId = stringIds.getValue("paddingHorizontal")

        var sizeReg = -1
        var sizeInsertPc = -1
        for (i in 0 until pcs.size - 1) {
            val g = HbcDecoder.decodeGetById(origCode, pcs[i])
            if (g != null && g.stringId == sizeId) {
                sizeReg = g.dstReg
                sizeInsertPc = pcs[i + 1]
                break
            }
        }
        require(sizeReg >= 0 && sizeInsertPc > 0) {
            "Could not locate 'size' prop read in HomeTabHeader fn#${tabHeaderFn.index}."
        }

        val (headerRowConvPc, headerRowStyleReg) = findMemoStyleConvergence(
            code = origCode,
            pcs = pcs,
            styleKeyId = headerRowId,
            label = "$label:HomeTabHeader",
        )
        require(headerRowConvPc > sizeInsertPc) {
            "Expected headerRow convergence (+$headerRowConvPc) after size read (+$sizeInsertPc) in HomeTabHeader."
        }

        val baseReg = maxReferencedReg(origCode, tabHeaderFn.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val newFrameSize = maxOf(tabHeaderFn.frameSize, baseReg + 4)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "HomeTabHeader fn#${tabHeaderFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(tabHeaderFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1

        // Block A: if (globalThis.layoutState?.active) sizeReg = 36
        val asmA = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 64)
        val lblSizeKeep = asmA.createLabel("hthSizeKeep")
        asmA.getGlobalObject(s0)
        asmA.getProp(s1, s0, s2, layoutStateId)
        asmA.jmpFalse(s1, lblSizeKeep)
        asmA.getProp(s2, s1, s3, activeId)
        asmA.jmpFalse(s2, lblSizeKeep)
        asmA.loadConstInt(sizeReg, 36)
        asmA.bind(lblSizeKeep)

        // Block B: if (globalThis.layoutState?.active) headerRowStyleReg = [headerRowStyleReg, { paddingHorizontal: 14 }]
        val asmB = HbcAssembler(doc, initialReadCacheIndex = asmA.highestReadCacheIndex + 1, initialCapacity = 96)
        val lblRowKeep = asmB.createLabel("hthRowKeep")
        asmB.getGlobalObject(s0)
        asmB.getProp(s1, s0, s2, layoutStateId)
        asmB.jmpFalse(s1, lblRowKeep)
        asmB.getProp(s2, s1, s3, activeId)
        asmB.jmpFalse(s2, lblRowKeep)
        asmB.newObject(s0)
        asmB.loadConstInt(s1, 14)
        asmB.putNewOwnById(s0, s1, paddingHorizontalId)
        asmB.newArray(s2, 2)
        asmB.putOwnByIndex(s2, headerRowStyleReg, 0)
        asmB.putOwnByIndex(s2, s0, 1)
        asmB.mov(headerRowStyleReg, s2)
        asmB.bind(lblRowKeep)

        val outcome = insertMultipleAndAdjustJumps(
            origCode = origCode,
            insertions = listOf(
                InsertionSite(sizeInsertPc, asmA.finish(), redirectTargetsAtInsertOff = false),
                InsertionSite(headerRowConvPc, asmB.finish(), redirectTargetsAtInsertOff = true),
            ),
            label = "$label:HomeTabHeader",
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = tabHeaderFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(tabHeaderFn.highestReadCacheIndex, asmB.highestReadCacheIndex),
            siteLabel = "$label:HomeTabHeader",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // SITE 13: FriendsSheetButton (live friendSheetButtonText fontSize: 14, letterSpacing: 0 on cover)
    // =========================================================================

    private fun patchFriendsSheetButton(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        label: String,
    ): RelocationResult {
        val btnFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FriendsSheetButton",
            requiredStrings = listOf(
                "friendSheetButtonContainer",
                "friendSheetButtonText",
                "peopleIconContainer",
                "LocketTextWithEllipsis",
            ),
        )
        require(!btnFn.overflowed && (btnFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "FriendsSheetButton fn#${btnFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(btnFn.codeOffset, btnFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "FriendsSheetButton fn#${btnFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(origCode)

        val containerStyleId = stringIds.getValue("friendSheetButtonContainer")
        val textStyleId = stringIds.getValue("friendSheetButtonText")
        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")
        val fontSizeId = stringIds.getValue("fontSize")
        val letterSpacingId = stringIds.getValue("letterSpacing")

        // 1. Locate the cache-hit Jmp/JmpLong that skips the rebuild block containing 'friendSheetButtonContainer'.
        var containerIdx = -1
        for (i in pcs.indices) {
            val g = HbcDecoder.decodeGetById(origCode, pcs[i])
            if (g != null && g.stringId == containerStyleId) {
                containerIdx = i
                break
            }
        }
        require(containerIdx > 0) {
            "Could not locate 'friendSheetButtonContainer' in FriendsSheetButton fn#${btnFn.index}."
        }
        var cacheHitJmpIdx = -1
        for (k in containerIdx - 1 downTo maxOf(0, containerIdx - 12)) {
            val op = origCode[pcs[k]]
            if (op == OP_JMP || op == OP_JMP_LONG) {
                cacheHitJmpIdx = k
                break
            }
        }
        require(cacheHitJmpIdx >= 0 && cacheHitJmpIdx + 1 < pcs.size) {
            "Could not locate cache-hit Jmp before rebuild block in FriendsSheetButton fn#${btnFn.index}."
        }
        val cacheHitJmpPc = pcs[cacheHitJmpIdx]
        val cacheHitJmpLen = HbcOpcodes.stepInstruction(origCode, cacheHitJmpPc, origCode.size)
        // Skip the cache-hit Jmp so the 2-node View/Text element always rebuilds live on fold/unfold.
        val skipCacheBlock = byteArrayOf(OP_JMP, (2 + cacheHitJmpLen).toByte())

        // 2. Locate GetById 'friendSheetButtonText' -> textStyleReg and insert cover override right after it.
        var textStyleReg = -1
        var textStyleInsertPc = -1
        for (i in containerIdx until pcs.size - 1) {
            val g = HbcDecoder.decodeGetById(origCode, pcs[i])
            if (g != null && g.stringId == textStyleId) {
                textStyleReg = g.dstReg
                textStyleInsertPc = pcs[i + 1]
                break
            }
        }
        require(textStyleReg >= 0 && textStyleInsertPc > cacheHitJmpPc) {
            "Could not locate 'friendSheetButtonText' in FriendsSheetButton fn#${btnFn.index}."
        }

        val baseReg = maxReferencedReg(origCode, btnFn.frameSize) + 1
        val (s0, s1, s2, s3) = listOf(baseReg, baseReg + 1, baseReg + 2, baseReg + 3)
        val newFrameSize = maxOf(btnFn.frameSize, baseReg + 4)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FriendsSheetButton fn#${btnFn.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(btnFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val styleAsm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = 112)
        val lblKeep = styleAsm.createLabel("fsbTextKeep")

        styleAsm.getGlobalObject(s0)
        styleAsm.getProp(s1, s0, s2, layoutStateId)
        styleAsm.jmpFalse(s1, lblKeep)
        styleAsm.getProp(s2, s1, s3, activeId)
        styleAsm.jmpFalse(s2, lblKeep)
        styleAsm.newObject(s0)
        styleAsm.loadConstInt(s1, 14)
        styleAsm.putNewOwnById(s0, s1, fontSizeId)
        styleAsm.loadConstInt(s1, 0)
        styleAsm.putNewOwnById(s0, s1, letterSpacingId)
        styleAsm.newArray(s2, 2)
        styleAsm.putOwnByIndex(s2, textStyleReg, 0)
        styleAsm.putOwnByIndex(s2, s0, 1)
        styleAsm.mov(textStyleReg, s2)
        styleAsm.bind(lblKeep)

        val outcome = insertMultipleAndAdjustJumps(
            origCode = origCode,
            insertions = listOf(
                InsertionSite(cacheHitJmpPc, skipCacheBlock, redirectTargetsAtInsertOff = false),
                InsertionSite(textStyleInsertPc, styleAsm.finish(), redirectTargetsAtInsertOff = false),
            ),
            label = "$label:FriendsSheetButton",
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = btnFn,
            newCode = outcome.code,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(btnFn.highestReadCacheIndex, styleAsm.highestReadCacheIndex),
            siteLabel = "$label:FriendsSheetButton",
            exceptionHandlerMap = outcome.origToNewPc,
        )
    }

    // =========================================================================
    // REUSABLE SINGLE-STYLE MODULE-INIT GETTER HELPER (HeaderCenterButton / SendReaction / HistoryScreen)
    // =========================================================================

    private fun patchSingleModuleStyleGetter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        moduleRequiredStrings: List<String>,
        exportName: String,
        stylePropName: String,
        siteLabelPrefix: String,
        emitCoverProps: (asm: HbcAssembler, rObj: Int, rTmp: Int) -> Unit,
    ): RelocationResult {
        val emptyId = stringIds.getValue("")
        val getId = stringIds.getValue("get")
        val exportId = stringIds.getValue(exportName)
        val stylePropId = stringIds.getValue(stylePropName)
        val reqIds = moduleRequiredStrings.map(stringIds::getValue)

        val modCandidates = doc.functionsNamed(emptyId).filter { fn ->
            fn.paramCount == 8 && HbcDecoder.containsAllStringRefs(doc, fn, reqIds)
        }
        require(modCandidates.size == 1) {
            "Expected 1 module init for $siteLabelPrefix, found ${modCandidates.size}."
        }
        val modFn = doc.readFunctionMeta(modCandidates.single().index)
        require(!modFn.overflowed && (modFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "$siteLabelPrefix module init fn#${modFn.index} uses unsupported header/debug flags."
        }
        val modCode = doc.copySlice(modFn.codeOffset, modFn.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(modCode)) {
            "$siteLabelPrefix module init fn#${modFn.index} unexpectedly contains stack-top call opcode."
        }
        val pcs = collectInsnPcs(modCode)

        var envReg = -1
        var exportGetterFn: FunctionMeta? = null
        var sawPropPut = false
        var stylesEnvSlot = -1
        var retPc = -1
        var retReg = -1

        for (i in pcs.indices) {
            val pc = pcs[i]
            if (modCode[pc] == OP_CREATE_ENVIRONMENT && envReg < 0) {
                envReg = modCode[pc + 1].toInt() and 0xff
            }
            val cl = HbcDecoder.decodeCreateClosure(modCode, pc, generatorsOnly = false)
            if (cl != null && exportGetterFn == null && i + 2 < pcs.size) {
                val put = HbcDecoder.decodePutNewOwnById(modCode, pcs[i + 1])
                val strMatch = HbcDecoder.matchLoadConstString(modCode, pcs[i + 2], exportId)
                if (put != null && put.stringId == getId && put.valReg == cl.dstReg && strMatch > 0) {
                    exportGetterFn = doc.readFunctionMeta(cl.funcIdx)
                }
            }
            val put = HbcDecoder.decodePutNewOwnById(modCode, pc)
            if (put != null && put.stringId == stylePropId) {
                sawPropPut = true
            }
            if (sawPropPut && stylesEnvSlot < 0) {
                val st = decodeStoreEnv(modCode, pc)
                if (st != null && st.envReg == envReg) {
                    stylesEnvSlot = st.slot
                }
            }
            if (modCode[pc] == OP_RET) {
                retPc = pc
                retReg = modCode[pc + 1].toInt() and 0xff
            }
        }

        require(envReg >= 0 && stylesEnvSlot >= 0 && retPc > 0 && retReg >= 0 && exportGetterFn != null) {
            "Could not resolve $siteLabelPrefix module init structure in fn#${modFn.index} " +
                "(env=$envReg, stylesSlot=$stylesEnvSlot, retPc=$retPc, getter=${exportGetterFn?.index})."
        }
        val getterMeta = doc.readFunctionMeta(exportGetterFn.index)
        require(!getterMeta.overflowed && (getterMeta.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "$siteLabelPrefix export getter fn#${getterMeta.index} uses unsupported header/debug flags."
        }
        val sentinelSlot = modFn.envSize
        require(sentinelSlot + 1 <= 0xff) {
            "$siteLabelPrefix module init fn#${modFn.index} envSize=${modFn.envSize} has no spare slot."
        }

        val styleId = stringIds.getValue("style")
        val objectId = stringIds.getValue("Object")
        val definePropertyId = stringIds.getValue("defineProperty")
        val enumerableId = stringIds.getValue("enumerable")
        val configurableId = stringIds.getValue("configurable")
        val bindId = stringIds.getValue("bind")

        // 1. Patch module init right before Ret: reload styles from env[stylesEnvSlot] and install live getter.
        val reserved = setOf(envReg, retReg)
        val scratch = (0..31).filter { it !in reserved }.take(9)
        val (s0, s1, s2, s3) = scratch.subList(0, 4)
        val (s4, s5, s6, s7) = scratch.subList(4, 8)
        val sStyles = scratch[8]
        val modFrameSize = maxOf(modFn.frameSize, maxOf(reserved.max(), scratch.max()) + 1 + CALL4_OUTGOING_SLOTS)
        require(modFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "$siteLabelPrefix module init fn#${modFn.index} frameSize=$modFrameSize exceeds small header."
        }

        val modBaseCache = maxOf(modFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(modCode)) + 1
        val insAsm = HbcAssembler(doc, initialReadCacheIndex = modBaseCache, initialCapacity = 160)
        insAsm.loadFromEnv(sStyles, envReg, stylesEnvSlot)
        insAsm.getGlobalObject(s4)
        insAsm.getProp(s0, s4, s5, objectId)
        insAsm.getProp(s1, s0, s5, definePropertyId)
        insAsm.createClosure(s2, envReg, getterMeta.index)
        insAsm.getProp(s3, s2, s5, bindId)

        insAsm.getProp(s4, sStyles, s5, stylePropId)
        insAsm.newObject(s5)
        insAsm.putNewOwnById(s5, s4, styleId)
        insAsm.storeToEnv(envReg, sentinelSlot, s5)
        insAsm.call2(s6, s3, s2, s5)
        insAsm.newObject(s7)
        insAsm.loadConstOp(OP_LOAD_CONST_TRUE, s4)
        insAsm.putNewOwnById(s7, s4, enumerableId)
        insAsm.putNewOwnById(s7, s4, configurableId)
        insAsm.putNewOwnById(s7, s6, getId)
        insAsm.loadConstString(s5, stylePropId)
        insAsm.call4(s4, s1, s0, sStyles, s5, s7)

        val modOutcome = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = modCode,
            insertOff = retPc,
            insertedBlock = insAsm.finish(),
            label = "${siteLabelPrefix}ModuleInit",
            redirectTargetsAtInsertOff = true,
        )
        val modSite = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = modFn,
            newCode = modOutcome.code,
            newFrameSize = modFrameSize,
            newHighestReadCacheIndex = maxOf(modFn.highestReadCacheIndex, insAsm.highestReadCacheIndex),
            siteLabel = "${siteLabelPrefix}ModuleInit",
            exceptionHandlerMap = modOutcome.origToNewPc,
            newEnvSize = sentinelSlot + 1,
        )

        // 2. Patch export getter: if (this === env[sentinelSlot]) return layoutState?.active ? [this.style, coverObj] : this.style
        val getterOrigCode = doc.copySlice(getterMeta.codeOffset, getterMeta.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(getterOrigCode)) {
            "$siteLabelPrefix export getter fn#${getterMeta.index} unexpectedly contains stack-top call opcode."
        }
        val layoutStateId = stringIds.getValue("layoutState")
        val activeId = stringIds.getValue("active")

        val getterFrameSize = maxOf(getterMeta.frameSize, 7)
        val getterBaseCache = maxOf(getterMeta.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(getterOrigCode)) + 1
        val gAsm = HbcAssembler(doc, initialReadCacheIndex = getterBaseCache, initialCapacity = getterOrigCode.size + 128)
        val lblOrig = gAsm.createLabel("ssgOrig")
        val lblRetStock = gAsm.createLabel("ssgRetStock")

        gAsm.loadParam(0, 0)
        gAsm.getEnvironment(1, 0)
        gAsm.loadFromEnv(2, 1, sentinelSlot)
        gAsm.jStrictNotEqual(0, 2, lblOrig)

        gAsm.getGlobalObject(4)
        gAsm.getProp(3, 4, 5, layoutStateId)
        gAsm.jmpFalse(3, lblRetStock)
        gAsm.getProp(4, 3, 5, activeId)
        gAsm.jmpFalse(4, lblRetStock)

        gAsm.getProp(3, 0, 5, styleId) // this.style
        gAsm.newObject(4)
        emitCoverProps(gAsm, 4, 5)
        gAsm.newArray(6, 2)
        gAsm.putOwnByIndex(6, 3, 0)
        gAsm.putOwnByIndex(6, 4, 1)
        gAsm.ret(6)

        gAsm.bind(lblRetStock)
        gAsm.getProp(3, 0, 5, styleId)
        gAsm.ret(3)

        gAsm.bind(lblOrig)
        val prefixLen = gAsm.pc
        gAsm.emitRaw(getterOrigCode)

        val getterSite = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = getterMeta,
            newCode = gAsm.finish(),
            newFrameSize = getterFrameSize,
            newHighestReadCacheIndex = maxOf(getterMeta.highestReadCacheIndex, gAsm.highestReadCacheIndex),
            siteLabel = "${siteLabelPrefix}StylesGetter",
            exceptionHandlerDelta = prefixLen,
        )

        return RelocationResult(modSite.sites + getterSite.sites)
    }

    /**
     * Locates the React Compiler cache-convergence PC and target style register right after a
     * `styles.<styleKey>` rebuild block (`Jmp -> convPc` with `Mov rDst, rSrc` immediately before `convPc`).
     */
    private fun findMemoStyleConvergence(
        code: ByteArray,
        pcs: IntArray,
        styleKeyId: Int,
        label: String,
    ): Pair<Int, Int> {
        var getIdx = -1
        for (i in pcs.indices) {
            val g = HbcDecoder.decodeGetById(code, pcs[i])
            if (g != null && g.stringId == styleKeyId) {
                getIdx = i
                break
            }
        }
        require(getIdx > 0) {
            "Could not locate style key GetById ($styleKeyId) in $label."
        }
        var convPc = -1
        for (k in getIdx - 1 downTo maxOf(0, getIdx - 6)) {
            val op = code[pcs[k]]
            if (op == OP_JMP || op == OP_JMP_LONG) {
                convPc = HbcDecoder.decodeJump(code, pcs[k])?.targetRelPc ?: -1
                break
            }
        }
        require(convPc > pcs[getIdx]) {
            "Could not resolve memo convergence PC after style key ($styleKeyId) in $label."
        }
        val convIdx = pcs.indexOf(convPc)
        require(convIdx > 0) {
            "Convergence PC +$convPc is not on an instruction boundary in $label."
        }
        val movPc = pcs[convIdx - 1]
        val movDst: Int = when (code[movPc]) {
            OP_MOV -> code[movPc + 1].toInt() and 0xff
            OP_MOV_LONG -> HbcOpcodes.readU32Le(code, movPc + 1).toInt()
            else -> throw IllegalArgumentException(
                "Expected Mov immediately before convergence PC +$convPc in $label, got 0x${(code[movPc].toInt() and 0xff).toString(16)}.",
            )
        }
        return convPc to movDst
    }

    // =========================================================================
    // SMALL BYTECODE & ARITHMETIC HELPERS
    // =========================================================================

    private fun HbcAssembler.div(dst: Int, lhs: Int, rhs: Int) {
        emitByte(OP_DIV)
        emitByte(dst)
        emitByte(lhs)
        emitByte(rhs)
    }

    private fun HbcAssembler.less(dst: Int, lhs: Int, rhs: Int) {
        emitByte(OP_LESS)
        emitByte(dst)
        emitByte(lhs)
        emitByte(rhs)
    }

    private fun emitMathCall1(
        asm: HbcAssembler,
        rDst: Int,
        rMath: Int,
        methodId: Int,
        rArg: Int,
        rFnTmp: Int,
    ) {
        asm.getProp(rFnTmp, rMath, rFnTmp, methodId)
        asm.call2(rDst, rFnTmp, rMath, rArg)
    }

    private fun emitClamp(
        asm: HbcAssembler,
        rVal: Int,
        minInt: Int,
        maxInt: Int,
        rTmp: Int,
    ) {
        val lblNotLow = asm.createLabel("clampNotLow")
        val lblNotHigh = asm.createLabel("clampNotHigh")
        asm.loadConstInt(rTmp, minInt)
        asm.jGreaterEqual(rVal, rTmp, lblNotLow)
        asm.mov(rVal, rTmp)
        asm.bind(lblNotLow)
        asm.loadConstInt(rTmp, maxInt)
        asm.jLessEqual(rVal, rTmp, lblNotHigh)
        asm.mov(rVal, rTmp)
        asm.bind(lblNotHigh)
    }

    private fun emitMaxConst(
        asm: HbcAssembler,
        rVal: Int,
        minInt: Int,
        rTmp: Int,
    ) {
        val lblDone = asm.createLabel("maxConstDone")
        asm.loadConstInt(rTmp, minInt)
        asm.jGreaterEqual(rVal, rTmp, lblDone)
        asm.mov(rVal, rTmp)
        asm.bind(lblDone)
    }

    private fun emitMin(
        asm: HbcAssembler,
        rDst: Int,
        rA: Int,
        rB: Int,
    ) {
        val lblDone = asm.createLabel("minDone")
        if (rDst != rA) asm.mov(rDst, rA)
        asm.jLessEqual(rA, rB, lblDone)
        asm.mov(rDst, rB)
        asm.bind(lblDone)
    }

    private fun findUniqueRet(code: ByteArray, label: String): Pair<Int, Int> {
        var retPc = -1
        var retReg = -1
        var pos = 0
        while (pos < code.size) {
            if (code[pos] == OP_RET) {
                require(retPc < 0) { "Expected single Ret in $label, found multiple." }
                retPc = pos
                retReg = code[pos + 1].toInt() and 0xff
            }
            pos += HbcOpcodes.stepInstruction(code, pos, code.size)
        }
        require(retPc >= 0) { "Could not locate Ret instruction in $label." }
        return retPc to retReg
    }

    private data class InsertionSite(
        val origPc: Int,
        val block: ByteArray,
        val redirectTargetsAtInsertOff: Boolean = false,
    )

    private class MultiInsertionOutcome(
        val code: ByteArray,
        val insertedAtPc: Map<Int, Int>,
        val origToNewPc: Map<Int, Int>,
    )

    private fun insertMultipleAndAdjustJumps(
        origCode: ByteArray,
        insertions: List<InsertionSite>,
        label: String,
    ): MultiInsertionOutcome {
        val sorted = insertions.sortedBy { it.origPc }
        for (i in 1 until sorted.size) {
            require(sorted[i].origPc > sorted[i - 1].origPc) {
                "Duplicate insertion PC +${sorted[i].origPc} in $label."
            }
        }
        val siteByPc = sorted.associateBy { it.origPc }

        data class Insn(val origPc: Int, val raw: ByteArray, val jump: JumpMatch?)

        val insns = ArrayList<Insn>()
        var pos = 0
        while (pos < origCode.size) {
            val opId = origCode[pos].toInt() and 0xff
            require(opId != (HbcOpcodes.OP_SWITCH_IMM.toInt() and 0xff)) {
                "Refusing to relocate function $label containing SwitchImm (0x85) at +$pos."
            }
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val jmp = HbcDecoder.decodeJump(origCode, pos, origCode.size)
            insns.add(Insn(pos, origCode.copyOfRange(pos, pos + len), jmp))
            pos += len
        }

        val widened = BooleanArray(insns.size)
        val newOffsets = IntArray(insns.size)
        val insertedAtPc = HashMap<Int, Int>(sorted.size)

        fun recomputeOffsets(): Map<Int, Int> {
            val origToNew = HashMap<Int, Int>(insns.size + 1)
            insertedAtPc.clear()
            var cursor = 0
            var nextInsIdx = 0
            for (i in insns.indices) {
                val ins = insns[i]
                while (nextInsIdx < sorted.size && sorted[nextInsIdx].origPc <= ins.origPc) {
                    val site = sorted[nextInsIdx++]
                    require(site.origPc == ins.origPc) {
                        "Insertion PC +${site.origPc} is not on an instruction boundary in $label."
                    }
                    insertedAtPc[site.origPc] = cursor
                    cursor += site.block.size
                }
                newOffsets[i] = cursor
                origToNew[ins.origPc] = cursor
                cursor += ins.raw.size + if (widened[i]) 3 else 0
            }
            while (nextInsIdx < sorted.size) {
                val site = sorted[nextInsIdx++]
                require(site.origPc == origCode.size) {
                    "Insertion PC +${site.origPc} exceeds code size ${origCode.size} in $label."
                }
                insertedAtPc[site.origPc] = cursor
                cursor += site.block.size
            }
            origToNew[origCode.size] = cursor
            return origToNew
        }

        fun resolvedJumpTarget(origToNew: Map<Int, Int>, targetRelPc: Int): Int {
            val site = siteByPc[targetRelPc]
            if (site != null && site.redirectTargetsAtInsertOff) {
                return insertedAtPc.getValue(targetRelPc)
            }
            return origToNew[targetRelPc]
                ?: throw IllegalArgumentException("Unaligned jump target +$targetRelPc in $label.")
        }

        var origToNew = recomputeOffsets()
        var changed = true
        var guard = 0
        while (changed) {
            require(++guard <= insns.size + 4) { "Jump widening failed to converge in $label." }
            changed = false
            for (i in insns.indices) {
                val jmp = insns[i].jump ?: continue
                if (jmp.isLong || widened[i]) continue
                val newTgt = resolvedJumpTarget(origToNew, jmp.targetRelPc)
                val newRel = newTgt - newOffsets[i]
                if (newRel !in Byte.MIN_VALUE..Byte.MAX_VALUE) {
                    widened[i] = true
                    changed = true
                }
            }
            if (changed) origToNew = recomputeOffsets()
        }

        val totalExtra = sorted.sumOf { it.block.size }
        val out = ByteArrayList(origCode.size + totalExtra + 32)
        var nextInsIdx = 0
        for (i in insns.indices) {
            val ins = insns[i]
            while (nextInsIdx < sorted.size && sorted[nextInsIdx].origPc == ins.origPc) {
                out.addBytes(sorted[nextInsIdx++].block)
            }
            val jmp = ins.jump
            if (jmp == null) {
                out.addBytes(ins.raw)
            } else {
                val newTgt = resolvedJumpTarget(origToNew, jmp.targetRelPc)
                val newRel = newTgt - newOffsets[i]
                if (jmp.isLong) {
                    out.addByte(ins.raw[0])
                    out.addI32Le(newRel)
                    if (ins.raw.size > 5) out.addBytes(ins.raw, 5, ins.raw.size - 5)
                } else if (widened[i]) {
                    out.addByte(HbcOpcodes.widenJumpOpcode(ins.raw[0]))
                    out.addI32Le(newRel)
                    if (ins.raw.size > 2) out.addBytes(ins.raw, 2, ins.raw.size - 2)
                } else {
                    out.addByte(ins.raw[0])
                    out.addByte(newRel)
                    if (ins.raw.size > 2) out.addBytes(ins.raw, 2, ins.raw.size - 2)
                }
            }
        }
        while (nextInsIdx < sorted.size) {
            out.addBytes(sorted[nextInsIdx++].block)
        }
        return MultiInsertionOutcome(
            code = out.toByteArray(),
            insertedAtPc = HashMap(insertedAtPc),
            origToNewPc = origToNew,
        )
    }

    private fun maxReferencedReg(origCode: ByteArray, frameSize: Int): Int {
        var maxReg = -1
        var pos = 0
        while (pos < origCode.size) {
            val access = HbcOpcodes.instructionRegAccess(origCode, pos, origCode.size)
            for (r in access.writes) if (r > maxReg) maxReg = r
            for (r in access.reads) if (r > maxReg) maxReg = r
            pos += HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
        }
        return if (maxReg >= 0) minOf(maxReg, (frameSize - 1).coerceAtLeast(0)) else (frameSize - 1).coerceAtLeast(0)
    }

    private fun collectInsnPcs(code: ByteArray): IntArray {
        val list = ArrayList<Int>(code.size / 3)
        var pos = 0
        while (pos < code.size) {
            list.add(pos)
            pos += HbcOpcodes.stepInstruction(code, pos, code.size)
        }
        return list.toIntArray()
    }

    private data class StoreEnvMatch(val envReg: Int, val slot: Int, val valReg: Int)

    private fun decodeStoreEnv(code: ByteArray, pos: Int): StoreEnvMatch? = when (code[pos]) {
        OP_STORE_TO_ENVIRONMENT -> if (pos + 4 <= code.size) {
            StoreEnvMatch(
                envReg = code[pos + 1].toInt() and 0xff,
                slot = code[pos + 2].toInt() and 0xff,
                valReg = code[pos + 3].toInt() and 0xff,
            )
        } else null
        OP_STORE_TO_ENVIRONMENT_L -> if (pos + 5 <= code.size) {
            StoreEnvMatch(
                envReg = code[pos + 1].toInt() and 0xff,
                slot = HbcOpcodes.readU16Le(code, pos + 2),
                valReg = code[pos + 4].toInt() and 0xff,
            )
        } else null
        else -> null
    }

    private fun collectClosures(code: ByteArray, generatorsOnly: Boolean?): List<Int> {
        val out = ArrayList<Int>()
        var pos = 0
        while (pos < code.size) {
            HbcDecoder.decodeCreateClosure(code, pos, code.size, generatorsOnly = generatorsOnly)?.let {
                out.add(it.funcIdx)
            }
            pos += HbcOpcodes.stepInstruction(code, pos, code.size)
        }
        return out
    }

    private fun writeI32Le(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xff).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xff).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xff).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xff).toByte()
    }
}
