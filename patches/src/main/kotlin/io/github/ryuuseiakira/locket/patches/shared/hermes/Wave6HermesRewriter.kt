// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave6HermesRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Dynamic HBC v96 rewriters for Wave-6 features (Email Login, Always Zoom Button, Music Spoofer, 12-Zodiac Season Spoofer)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT_L

/**
 * Dynamic, zero-hardcoded-offset Hermes HBC v96 rewriters for Wave-6 features:
 *
 * 1. [applyShowEmailLogin]: guards `androidAuthConfig()` behind `RNFBConfigModule[configKey]` to
 *    return Locket's own bundled email-first `auth_config` JSON string so Remote Config cannot hide
 *    email sign-in / sign-up on re-signed builds.
 * 2. [applyAlwaysShowZoomButton]: locates `Home`'s `OP_LESS rDst, rMinZoom, rNeutralZoom` zoom-pill
 *    visibility gate and guards it via an end-of-function trampoline using dead local registers
 *    (strictly preserving `Home`'s `frameSize <= 127` for coexistence with all other `Home` patches).
 * 3. [applySpoofMusicCaption]: intercepts `MusicCaptionOverlayWritePath`'s `NowPlayingButton.onPress`
 *    closure so tapping "Now Playing" injects configured custom track JSON directly into
 *    `setMusicCaptionData(parsed)` without requiring Spotify/Apple Music auth.
 * 4. [applySpoofZodiacSeason]: intercepts `getStarSignSeason()` right before storing `mmdd` into
 *    `env[0]` so any of the 12 native Zodiac signs can be displayed year-round with Locket's own
 *    localized names, gradients, and CDN icons.
 */
internal object Wave6HermesRewriter {

    private const val OP_LESS: Byte = 0x12

    fun applyShowEmailLogin(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ShowEmailLogin,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "androidAuthConfig",
            requiredStrings = listOf("android_auth_config"),
        )
        val (bundledEmailAuthJsonId, _) = doc.findUniqueStringContaining(
            needle = "\"sign_in_auth_type_config\": \"email_primary_phone_secondary\"",
            label = "bundled email-first android_auth_config JSON",
        )
        return RNFBConfigGuardRewriter.guardFunctionBody(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:androidAuthConfig",
        ) { asm ->
            asm.loadConstString(0, bundledEmailAuthJsonId)
            asm.ret(0)
        }
    }

    /**
     * Locates `Home`'s `Less rDst, rMinZoom, rNeutralZoom` comparison and appends a trampoline that
     * forces `rDst = true` when `RNFBConfigModule[configKey]` is enabled, while strictly keeping
     * `Home`'s `frameSize` unchanged (`<= 127`).
     */
    fun applyAlwaysShowZoomButton(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.AlwaysShowZoomButton,
    ): RelocationResult {
        val targetRef = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "Home",
            requiredStrings = listOf("CameraZoomOverlay", "minZoom", "neutralZoom"),
        )
        val orig = doc.readFunctionMeta(targetRef.index)
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "Home fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)
        val minZoomId = stringIds.getValue("minZoom")
        val neutralZoomId = stringIds.getValue("neutralZoom")
        val configKeyId = stringIds.getValue(mutation.configKey)

        // 1. Dynamically locate `rMinZoom` and `rNeutralZoom` defined via `GetById*` in `Home`.
        val minZoomRegs = LinkedHashSet<Int>()
        val neutralZoomRegs = LinkedHashSet<Int>()
        var pos = 0
        while (pos < origCode.size) {
            val g = HbcDecoder.decodeGetById(origCode, pos)
            if (g != null) {
                if (g.stringId == minZoomId) minZoomRegs.add(g.dstReg)
                if (g.stringId == neutralZoomId) neutralZoomRegs.add(g.dstReg)
            }
            pos += HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
        }
        require(minZoomRegs.isNotEmpty() && neutralZoomRegs.isNotEmpty()) {
            "Could not locate minZoom ($minZoomRegs) / neutralZoom ($neutralZoomRegs) registers in Home fn#${orig.index}."
        }

        // 2. Find the unique `OP_LESS rDst, rMinZoom, rNeutralZoom` (4 bytes).
        var lessPc = -1
        var rDst = -1
        var matchCount = 0
        pos = 0
        while (pos < origCode.size) {
            val step = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            if (origCode[pos] == OP_LESS && step == 4) {
                val dst = origCode[pos + 1].toInt() and 0xff
                val lhs = origCode[pos + 2].toInt() and 0xff
                val rhs = origCode[pos + 3].toInt() and 0xff
                if (lhs in minZoomRegs && rhs in neutralZoomRegs) {
                    matchCount++
                    lessPc = pos
                    rDst = dst
                }
            }
            pos += step
        }
        require(matchCount == 1 && lessPc >= 0 && rDst >= 0) {
            "Expected 1 Less(minZoom, neutralZoom) in Home fn#${orig.index}, found $matchCount."
        }

        val afterLessPc = lessPc + 4
        // 3. Allocate 3 dead local scratch registers WITHOUT expanding Home's frameSize (already 125/127!).
        val maxOutgoing = maxCallOutgoingSlots(origCode).coerceAtLeast(CALL2_OUTGOING_SLOTS)
        val maxLocalRegs = orig.frameSize - maxOutgoing
        require(maxLocalRegs >= 4) {
            "Home fn#${orig.index} has insufficient local registers ($maxLocalRegs) for AlwaysShowZoomButton."
        }
        val scratch = HbcDecoder.findUnusedRegistersInRange(
            code = origCode,
            hasExceptionHandlers = excHandlers.isNotEmpty(),
            fromRelPc = afterLessPc,
            maxLocalRegs = maxLocalRegs,
            count = 3,
            excluded = setOf(rDst),
        )
        val (s0, s1, s2) = scratch

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val insertion = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = afterLessPc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:Home",
            redirectTargetsAtInsertOff = false,
        )
        val body = insertion.code
        val stubOff = insertion.insertedAtPc
        val trampOff = body.size
        HbcOpcodes.writeU32Le(body, stubOff + 1, (trampOff - stubOff).toLong() and 0xffffffffL)
        val resumePc = insertion.origToNewPc.getValue(afterLessPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 180)
        asm.emitRaw(body)

        val lblForceTrue = asm.createLabel("zoomBtnForceTrue")
        val lblResume = asm.createLabel("zoomBtnResume")

        // Fast skip if device already has ultrawide (`minZoom < neutralZoom` is true).
        asm.jmpTrue(rDst, lblResume)

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = configKeyId,
            onTrue = lblForceTrue,
            onFalse = lblResume,
        )

        asm.bind(lblForceTrue)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rDst)

        asm.bind(lblResume)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:Home",
            exceptionHandlerMap = insertion.origToNewPc,
        )
    }

    /**
     * Intercepts `MusicCaptionOverlayWritePath`'s `NowPlayingButton.onPress` closure (`fn#53348`):
     * when `RNFBConfigModule[configKey]` is active and `RNFBConfigModule[payloadValueKey]` holds a
     * non-empty JSON track string, parses it via `JSON.parse(raw)` and calls
     * `setMusicCaptionData(parsed)` directly (skipping Spotify/Apple Music provider auth & fetch).
     */
    fun applySpoofMusicCaption(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.SpoofMusicCaption,
    ): RelocationResult {
        val writePath = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "MusicCaptionOverlayWritePath",
            requiredStrings = listOf("NowPlayingButton", "setMusicCaptionData", "musicCaptionData"),
        )
        val wpCode = doc.copySlice(writePath.codeOffset, writePath.codeSize)
        val setMusicId = stringIds.getValue("setMusicCaptionData")
        val nowPlayingBtnId = stringIds.getValue("NowPlayingButton")
        val onPressId = stringIds.getValue("onPress")

        // 1. Dynamically discover the env slot where `setMusicCaptionData` is stored in MusicCaptionOverlayWritePath.
        var setMusicReg = -1
        var setMusicEnvSlot = -1
        var pos = 0
        while (pos < wpCode.size) {
            val step = HbcOpcodes.stepInstruction(wpCode, pos, wpCode.size)
            val g = HbcDecoder.decodeGetById(wpCode, pos)
            if (g != null && g.stringId == setMusicId) {
                setMusicReg = g.dstReg
            } else if (setMusicReg >= 0 && setMusicEnvSlot < 0 &&
                (wpCode[pos] == OP_STORE_TO_ENVIRONMENT || wpCode[pos] == OP_STORE_TO_ENVIRONMENT_L)
            ) {
                val isLong = wpCode[pos] == OP_STORE_TO_ENVIRONMENT_L
                val slot = if (isLong) HbcOpcodes.readU16Le(wpCode, pos + 2) else (wpCode[pos + 2].toInt() and 0xff)
                val valReg = wpCode[pos + (if (isLong) 4 else 3)].toInt() and 0xff
                if (valReg == setMusicReg) {
                    setMusicEnvSlot = slot
                }
            }
            pos += step
        }
        require(setMusicEnvSlot >= 0) {
            "Could not locate setMusicCaptionData environment slot in MusicCaptionOverlayWritePath fn#${writePath.index}."
        }

        // 2. Dynamically locate the child closure passed as `onPress` to `NowPlayingButton`.
        //    Walk MusicCaptionOverlayWritePath tracking the most recent CreateClosure before NowPlayingButton.
        val closuresBeforeBtn = ArrayList<Int>()
        var sawNowPlayingBtn = false
        var sawOnPressAfterBtn = false
        pos = 0
        while (pos < wpCode.size) {
            val step = HbcOpcodes.stepInstruction(wpCode, pos, wpCode.size)
            val cl = HbcDecoder.decodeCreateClosure(wpCode, pos, generatorsOnly = false)
            if (cl != null && !sawNowPlayingBtn) {
                closuresBeforeBtn.add(cl.funcIdx)
            }
            val g = HbcDecoder.decodeGetById(wpCode, pos)
            if (g != null && g.stringId == nowPlayingBtnId) {
                sawNowPlayingBtn = true
            }
            val put = HbcDecoder.decodePutNewOwnById(wpCode, pos)
            if (sawNowPlayingBtn && put != null && put.stringId == onPressId) {
                sawOnPressAfterBtn = true
                break
            }
            pos += step
        }
        require(sawNowPlayingBtn && sawOnPressAfterBtn && closuresBeforeBtn.isNotEmpty()) {
            "Could not locate NowPlayingButton.onPress closure in MusicCaptionOverlayWritePath fn#${writePath.index}."
        }
        // The last closure created before rendering NowPlayingButton is its onPress handler (`fn#53348`).
        val onPressFnIdx = closuresBeforeBtn.last()
        val orig = doc.readFunctionMeta(onPressFnIdx)
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "NowPlayingButton.onPress fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        require(!HbcDecoder.containsStackTopCallOp(origCode)) {
            "NowPlayingButton.onPress fn#${orig.index} unexpectedly contains stack-top call opcode."
        }

        val configKeyId = stringIds.getValue(mutation.configKey)
        val payloadKeyId = stringIds.getValue(mutation.payloadValueKey)
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")

        val maxOutgoing = maxCallOutgoingSlots(origCode).coerceAtLeast(CALL2_OUTGOING_SLOTS)
        val newFrameSize = maxOf(orig.frameSize, 5 + maxOutgoing)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "NowPlayingButton.onPress fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 220)
        val lblSpoof = asm.createLabel("musicSpoof")
        val lblOrig = asm.createLabel("musicOrig")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 0,
            r1 = 1,
            r2 = 2,
            configKeyId = configKeyId,
            onTrue = lblSpoof,
            onFalse = lblOrig,
        )

        asm.bind(lblSpoof)
        // r1 holds cached RNFBConfigModule constants snapshot; read spoofed JSON string.
        asm.loadConstString(2, payloadKeyId)
        asm.getByVal(2, 1, 2) // r2 = raw JSON string
        asm.jmpFalse(2, lblOrig)
        // r3 = JSON.parse(r2)
        asm.getGlobalObject(0)
        asm.getProp(dst = 3, obj = 0, keyScratchReg = 4, stringId = jsonId)
        asm.jmpFalse(3, lblOrig)
        asm.getProp(dst = 4, obj = 3, keyScratchReg = 0, stringId = parseId)
        asm.jmpFalse(4, lblOrig)
        asm.call2(dst = 2, callee = 4, thisArg = 3, arg0 = 2) // r2 = parsed musicCaptionData object
        asm.jmpFalse(2, lblOrig)
        // Call env[setMusicEnvSlot](parsed)
        asm.getEnvironment(0, 0)
        asm.loadFromEnv(1, 0, setMusicEnvSlot)
        asm.jmpFalse(1, lblOrig)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 3)
        asm.call2(dst = 0, callee = 1, thisArg = 3, arg0 = 2)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:NowPlayingOnPress",
            exceptionHandlerDelta = prefixLen,
        )
    }

    /**
     * Overrides `getStarSignSeason()`'s computed `mmdd = (month + 1) * 100 + day` right before it
     * is stored into `env[0]`: when `RNFBConfigModule[configKey]` is active and
     * `RNFBConfigModule[mmddValueKey]` is a truthy number (e.g. `401` for Aries .. `301` for Pisces),
     * substitutes that `mmdd` so Locket renders the chosen Zodiac sign with its real native assets.
     */
    fun applySpoofZodiacSeason(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.SpoofZodiacSeason,
    ): RelocationResult {
        val targetRef = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getStarSignSeason",
            requiredStrings = listOf("getMonth", "getDate", "starSignCaptionImageUrl", "iconUrl"),
        )
        val orig = doc.readFunctionMeta(targetRef.index)
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "getStarSignSeason fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)

        // Dynamically locate the first StoreToEnvironment into slot 0 (stores computed mmdd).
        var storePc = -1
        var mmddReg = -1
        var envReg = -1
        var pos = 0
        while (pos < origCode.size) {
            val step = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val op = origCode[pos]
            if (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L) {
                val isLong = op == OP_STORE_TO_ENVIRONMENT_L
                val slot = if (isLong) HbcOpcodes.readU16Le(origCode, pos + 2) else (origCode[pos + 2].toInt() and 0xff)
                if (slot == 0) {
                    storePc = pos
                    envReg = origCode[pos + 1].toInt() and 0xff
                    mmddReg = origCode[pos + (if (isLong) 4 else 3)].toInt() and 0xff
                    break
                }
            }
            pos += step
        }
        require(storePc > 0 && mmddReg >= 0 && envReg >= 0) {
            "Could not locate StoreToEnvironment(slot=0) for mmdd in getStarSignSeason fn#${orig.index}."
        }

        val maxOutgoing = maxCallOutgoingSlots(origCode).coerceAtLeast(CALL2_OUTGOING_SLOTS)
        val maxLocalRegs = orig.frameSize - maxOutgoing
        val scratch = HbcDecoder.findUnusedRegistersInRange(
            code = origCode,
            hasExceptionHandlers = excHandlers.isNotEmpty(),
            fromRelPc = storePc,
            maxLocalRegs = maxLocalRegs,
            count = 3,
            excluded = setOf(envReg, mmddReg),
        )
        val (s0, s1, s2) = scratch

        val configKeyId = stringIds.getValue(mutation.configKey)
        val mmddKeyId = stringIds.getValue(mutation.mmddValueKey)

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val insertion = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = storePc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:getStarSignSeason",
            redirectTargetsAtInsertOff = true,
        )
        val body = insertion.code
        val stubOff = insertion.insertedAtPc
        val trampOff = body.size
        HbcOpcodes.writeU32Le(body, stubOff + 1, (trampOff - stubOff).toLong() and 0xffffffffL)
        val resumePc = insertion.origToNewPc.getValue(storePc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 180)
        asm.emitRaw(body)

        val lblOverride = asm.createLabel("zodiacOverride")
        val lblResume = asm.createLabel("zodiacResume")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = configKeyId,
            onTrue = lblOverride,
            onFalse = lblResume,
        )

        asm.bind(lblOverride)
        // r1 (s1) holds cached RNFBConfigModule constants; read integer mmdd override (0 = Auto/current).
        asm.loadConstString(s2, mmddKeyId)
        asm.getByVal(s0, s1, s2)
        asm.jmpFalse(s0, lblResume)
        asm.mov(mmddReg, s0)

        asm.bind(lblResume)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:getStarSignSeason",
            exceptionHandlerMap = insertion.origToNewPc,
        )
    }

    private fun maxCallOutgoingSlots(code: ByteArray): Int {
        var maxOut = 0
        var pos = 0
        while (pos < code.size) {
            val out = HbcOpcodes.fixedCallOutgoingSlots(code[pos])
            if (out > maxOut) maxOut = out
            pos += HbcOpcodes.stepInstruction(code, pos, code.size)
        }
        return maxOut
    }
}
