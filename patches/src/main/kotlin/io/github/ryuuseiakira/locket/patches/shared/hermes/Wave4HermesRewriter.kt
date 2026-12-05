// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave4HermesRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Wave-4 Phase 1 Hermes rewriters (Zoom tap stops, Exact timestamps)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL_HEADER_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID_SHORT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT_L
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_PUT_BY_ID
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_PUT_BY_ID_LONG

/**
 * Hermes HBC v96 rewriters for Wave-4 Phase 1 features:
 * - [applyZoomTapStops]: extends `getNextZoomValue(neutralZoom, currentZoom, minZoom)` to walk
 *   `minZoom (<1 only) -> 1 -> 2 -> 3 -> (4|5) -> wrap` up to `RNFBConfigModule["maxZoom"]`.
 * - [applyExactTimestamps]: replaces relative strings in `shortDateString`, `createdAtString`,
 *   and `getShortDateString` with a compact age ladder (`14:32` / `Mon 14:32` / `Dec 4` /
 *   `Dec 4, 2025`), and optionally forces `showsTimestamp = true` in `conversationsStateReducer`.
 */
internal object Wave4HermesRewriter {

    private const val CALL3_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 3 // 9 slots

    fun applyZoomTapStops(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ZoomTapStops,
    ): RelocationResult {
        val fnNameId = stringIds.getValue("getNextZoomValue")
        val candidates = doc.functionsNamed(fnNameId).filter { it.paramCount == 4 }
        require(candidates.size == 1) {
            "Expected 1 'getNextZoomValue' function with paramCount=4, found ${candidates.size}."
        }
        val orig = candidates.single()
        val maxZoomKeyId = stringIds.getValue(mutation.maxZoomValueKey)

        // Uses r0..r5 (6 regs) + Call2 (8 outgoing slots) = 14.
        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = mutation.label,
            minFrameSize = 6 + CALL2_OUTGOING_SLOTS,
        ) { asm, _ ->
            // r1 holds RNFBConfigModule constants from guardWithFallback.
            RNFBConfigGuardRewriter.emitReadConfigValue(
                asm = asm,
                rConst = 1,
                rDst = 3,
                rTmp = 2,
                valueKeyId = maxZoomKeyId,
            ) { dst ->
                asm.loadConstInt(dst, mutation.maxZoomStop)
            }

            // Parameter order verified from fn#53098/fn#53099:
            //   param1 = neutralZoom (r0), param2 = currentZoom (r2), param3 = minZoom (r1).
            asm.loadParam(0, 1)
            asm.loadParam(2, 2)
            asm.loadParam(1, 3)

            val lblRetNeutral = asm.createLabel("retNeutral")
            val lblRetStop = asm.createLabel("retStop")
            val lblCheck5 = asm.createLabel("check5")
            val lblWrap = asm.createLabel("wrap")

            // If currentZoom < neutralZoom (e.g. 0.5x on ultrawide), step to neutralZoom (1x).
            asm.jLess(2, 0, lblRetNeutral)

            // If currentZoom < 2, step to 2x.
            asm.loadConstInt(4, 2)
            asm.jLess(2, 4, lblRetStop)

            // If maxStop >= 3 and currentZoom < 3, step to 3x.
            asm.loadConstInt(4, 3)
            asm.jLess(3, 4, lblWrap)
            asm.jLess(2, 4, lblRetStop)

            // If maxStop < 4, wrap. If maxStop >= 5, step 3x -> 5x; if maxStop == 4, step 3x -> 4x.
            asm.loadConstInt(5, 4)
            asm.jLess(3, 5, lblWrap)
            asm.loadConstInt(4, 5)
            asm.jGreaterEqual(3, 4, lblCheck5)
            asm.mov(4, 5)
            asm.jLess(2, 4, lblRetStop)
            asm.jmp(lblWrap)

            asm.bind(lblCheck5)
            asm.jLess(2, 4, lblRetStop)
            asm.jmp(lblWrap)

            asm.bind(lblRetNeutral)
            asm.ret(0)

            asm.bind(lblRetStop)
            asm.ret(4)

            asm.bind(lblWrap)
            asm.ret(1)
        }
    }

    fun applyExactTimestamps(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ExactTimestamps,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(4)
        sites.addAll(patchShortDateString(doc, stringIds, mutation).sites)
        sites.addAll(patchCreatedAtString(doc, stringIds, mutation).sites)
        sites.addAll(patchGetShortDateString(doc, stringIds, mutation).sites)
        sites.addAll(patchChatShowsTimestamp(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchShortDateString(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ExactTimestamps,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "shortDateString",
            requiredStrings = listOf("isValid", "DateTime", "now", "diff", "a few seconds"),
        )
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val (envLevel, envSlot) = findDateTimeEnvSlot(origCode, stringIds.getValue("DateTime"))
        val hour12KeyId = stringIds.getValue(mutation.hour12ValueKey)

        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:shortDateString",
            minFrameSize = 8 + CALL3_OUTGOING_SLOTS,
        ) { asm, lblOrig ->
            emitReadHour12(asm, rConst = 1, rDst = 7, rTmp = 2, hour12KeyId = hour12KeyId, use24HourDefault = mutation.use24Hour)

            // r3 = param1 (dt); fall through to stock if falsy or invalid.
            asm.loadParam(3, 1)
            asm.jmpFalse(3, lblOrig)
            asm.getById(0, 3, stringIds.getValue("isValid"))
            asm.jmpFalse(0, lblOrig)

            // r4 = env[envLevel][envSlot].DateTime.now()
            asm.getEnvironment(0, envLevel)
            asm.loadFromEnv(0, 0, envSlot)
            asm.getById(2, 0, stringIds.getValue("DateTime"))
            asm.getById(0, 2, stringIds.getValue("now"))
            asm.call1(4, 0, 2)

            emitCompactAgeLadder(asm, stringIds, dtReg = 3, nowReg = 4, hour12Reg = 7)
        }
    }

    private fun patchCreatedAtString(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ExactTimestamps,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "createdAtString",
            requiredStrings = listOf("minus", "minutes", "weeks", "just_now"),
        )
        val hour12KeyId = stringIds.getValue(mutation.hour12ValueKey)

        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:createdAtString",
            minFrameSize = 8 + CALL3_OUTGOING_SLOTS,
        ) { asm, lblOrig ->
            emitReadHour12(asm, rConst = 1, rDst = 7, rTmp = 2, hour12KeyId = hour12KeyId, use24HourDefault = mutation.use24Hour)

            // param1 = dt (r3), param2 = now (r4).
            asm.loadParam(3, 1)
            asm.loadParam(4, 2)
            asm.jmpFalse(3, lblOrig)
            asm.jmpFalse(4, lblOrig)
            asm.getById(0, 3, stringIds.getValue("isValid"))
            asm.jmpFalse(0, lblOrig)
            asm.getById(0, 4, stringIds.getValue("isValid"))
            asm.jmpFalse(0, lblOrig)

            emitCompactAgeLadder(asm, stringIds, dtReg = 3, nowReg = 4, hour12Reg = 7)
        }
    }

    private fun patchGetShortDateString(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ExactTimestamps,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getShortDateString",
            requiredStrings = listOf("now", "then", "isValid", "diff", "just_now"),
        )
        val hour12KeyId = stringIds.getValue(mutation.hour12ValueKey)

        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:getShortDateString",
            minFrameSize = 8 + CALL3_OUTGOING_SLOTS,
        ) { asm, lblOrig ->
            emitReadHour12(asm, rConst = 1, rDst = 7, rTmp = 2, hour12KeyId = hour12KeyId, use24HourDefault = mutation.use24Hour)

            // param1 = { now, then }.
            asm.loadParam(0, 1)
            asm.jmpFalse(0, lblOrig)
            asm.getById(4, 0, stringIds.getValue("now"))
            asm.getById(3, 0, stringIds.getValue("then"))
            asm.jmpFalse(3, lblOrig)
            asm.jmpFalse(4, lblOrig)
            asm.getById(0, 3, stringIds.getValue("isValid"))
            asm.jmpFalse(0, lblOrig)
            asm.getById(0, 4, stringIds.getValue("isValid"))
            asm.jmpFalse(0, lblOrig)

            emitCompactAgeLadder(asm, stringIds, dtReg = 3, nowReg = 4, hour12Reg = 7)
        }
    }

    private fun patchChatShowsTimestamp(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ExactTimestamps,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "conversationsStateReducer",
            requiredStrings = listOf("showsTimestamp", "createdAt", "conversations", "deletedMessageUids"),
        )
        require(!orig.overflowed) {
            "conversationsStateReducer (fn#${orig.index}) unexpectedly uses overflowed header."
        }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "conversationsStateReducer (fn#${orig.index}) unexpectedly carries debug info."
        }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val showsTsId = stringIds.getValue("showsTimestamp")
        val putSites = findPutByIdSites(origCode, showsTsId)
        require(putSites.size == 1) {
            "Expected 1 PutById(...,'showsTimestamp') in conversationsStateReducer, found ${putSites.size}."
        }
        val putSite = putSites.single()
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)
        val dead = MomentSaveShareRewriter.findDeadLowRegisters(
            code = origCode,
            atPc = putSite.pc,
            frameSize = orig.frameSize,
            exclude = setOf(putSite.objReg, putSite.valReg),
            count = 3,
            exceptionHandlers = excHandlers,
        )
        val (s0, s1, s2) = Triple(dead[0], dead[1], dead[2])

        val placeholderJmp = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = putSite.pc,
            insertedBlock = placeholderJmp,
            label = "${mutation.label}:conversationsStateReducer",
        )
        val newBody = inserted.code
        val jmpSitePc = inserted.insertedAtPc
        val putMovedPc = inserted.origToNewPc.getValue(putSite.pc)

        // Retarget any original jumps aimed at PutById (e.g. single-message branch JmpFalse -> putPc)
        // so BOTH 1-message and multi-message branches enter our trampoline before PutById.
        retargetJumpsInPlace(newBody, fromTarget = putMovedPc, toTarget = jmpSitePc, skipPc = jmpSitePc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(newBody)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = newBody.size + 160)
        asm.emitRaw(newBody)

        val trampStartPc = asm.pc
        val lblReturn = asm.createLabel("retToPut")
        val lblCheckOpt = asm.createLabel("checkShowsTsOpt")
        val lblDone = asm.createLabel("doneShowsTs")

        // Check RNFBConfigModule[configKey] && (RNFBConfigModule[alwaysShowKey] ?? default)
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = stringIds.getValue(mutation.configKey),
            onTrue = lblCheckOpt,
            onFalse = lblReturn,
        )

        asm.bind(lblCheckOpt)
        RNFBConfigGuardRewriter.emitReadConfigValue(
            asm = asm,
            rConst = s1,
            rDst = s0,
            rTmp = s2,
            valueKeyId = stringIds.getValue(mutation.alwaysShowInChatValueKey),
        ) { dst ->
            asm.loadConstOp(
                if (mutation.alwaysShowInChat) OP_LOAD_CONST_TRUE else OP_LOAD_CONST_FALSE,
                dst,
            )
        }
        asm.jmpFalse(s0, lblDone)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, putSite.valReg)

        asm.bind(lblDone)
        asm.bind(lblReturn)
        val backJmpPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(putMovedPc - backJmpPc)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, jmpSitePc + 1, (trampStartPc - jmpSitePc).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:conversationsStateReducer",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    /**
     * Emits the compact age ladder using `dtReg.toLocaleString(...)`:
     * - Today (`dt.hasSame(now, 'day')`): `{ hour: '2-digit', minute: '2-digit', hour12 }`
     * - Last 7 days (`0 <= now.diff(dt).as('days') < 7`): `{ weekday: 'short', hour: '2-digit', minute: '2-digit', hour12 }`
     * - Same year (`dt.hasSame(now, 'year')`): `{ month: 'short', day: 'numeric' }`
     * - Older: `{ month: 'short', day: 'numeric', year: 'numeric' }`
     *
     * Clobbers `r0, r2, r5, r6` (distinct from `dtReg=r3`, `nowReg=r4`, `hour12Reg=r7`).
     */
    private fun emitCompactAgeLadder(
        asm: HbcAssembler,
        stringIds: Map<String, Int>,
        dtReg: Int,
        nowReg: Int,
        hour12Reg: Int,
    ) {
        val hasSameId = stringIds.getValue("hasSame")
        val dayId = stringIds.getValue("day")
        val yearId = stringIds.getValue("year")
        val diffId = stringIds.getValue("diff")
        val asId = stringIds.getValue("as")
        val daysId = stringIds.getValue("days")
        val toLocaleStringId = stringIds.getValue("toLocaleString")
        val hourId = stringIds.getValue("hour")
        val minuteId = stringIds.getValue("minute")
        val hour12Id = stringIds.getValue("hour12")
        val weekdayId = stringIds.getValue("weekday")
        val monthId = stringIds.getValue("month")
        val twoDigitId = stringIds.getValue("2-digit")
        val shortId = stringIds.getValue("short")
        val numericId = stringIds.getValue("numeric")

        val lblCheckWeek = asm.createLabel("checkWeek")
        val lblCheckYear = asm.createLabel("checkYear")
        val lblOlder = asm.createLabel("older")
        val lblFormat = asm.createLabel("formatDt")

        // 1. Today: dt.hasSame(now, "day")
        asm.getById(0, dtReg, hasSameId)
        asm.loadConstString(2, dayId)
        asm.call3(0, 0, dtReg, nowReg, 2)
        asm.jmpFalse(0, lblCheckWeek)
        asm.newObject(5)
        asm.loadConstString(6, twoDigitId)
        asm.putNewOwnById(5, 6, hourId)
        asm.putNewOwnById(5, 6, minuteId)
        asm.putNewOwnById(5, hour12Reg, hour12Id)
        asm.jmp(lblFormat)

        // 2. < 7 days (and non-negative): 0 <= now.diff(dt).as("days") < 7
        asm.bind(lblCheckWeek)
        asm.getById(0, nowReg, diffId)
        asm.call2(2, 0, nowReg, dtReg)
        asm.getById(0, 2, asId)
        asm.loadConstString(5, daysId)
        asm.call2(2, 0, 2, 5)
        asm.loadConstInt(5, 0)
        asm.jLess(2, 5, lblCheckYear)
        asm.loadConstInt(5, 7)
        asm.jGreaterEqual(2, 5, lblCheckYear)
        asm.newObject(5)
        asm.loadConstString(6, shortId)
        asm.putNewOwnById(5, 6, weekdayId)
        asm.loadConstString(6, twoDigitId)
        asm.putNewOwnById(5, 6, hourId)
        asm.putNewOwnById(5, 6, minuteId)
        asm.putNewOwnById(5, hour12Reg, hour12Id)
        asm.jmp(lblFormat)

        // 3. Same year: dt.hasSame(now, "year")
        asm.bind(lblCheckYear)
        asm.getById(0, dtReg, hasSameId)
        asm.loadConstString(2, yearId)
        asm.call3(0, 0, dtReg, nowReg, 2)
        asm.jmpFalse(0, lblOlder)
        asm.newObject(5)
        asm.loadConstString(6, shortId)
        asm.putNewOwnById(5, 6, monthId)
        asm.loadConstString(6, numericId)
        asm.putNewOwnById(5, 6, dayId)
        asm.jmp(lblFormat)

        // 4. Older (different year)
        asm.bind(lblOlder)
        asm.newObject(5)
        asm.loadConstString(6, shortId)
        asm.putNewOwnById(5, 6, monthId)
        asm.loadConstString(6, numericId)
        asm.putNewOwnById(5, 6, dayId)
        asm.putNewOwnById(5, 6, yearId)

        // Shared format tail: return dt.toLocaleString(r5)
        asm.bind(lblFormat)
        asm.getById(0, dtReg, toLocaleStringId)
        asm.call2(0, 0, dtReg, 5)
        asm.ret(0)
    }

    private fun emitReadHour12(
        asm: HbcAssembler,
        rConst: Int,
        rDst: Int,
        rTmp: Int,
        hour12KeyId: Int,
        use24HourDefault: Boolean,
    ) {
        RNFBConfigGuardRewriter.emitReadConfigValue(
            asm = asm,
            rConst = rConst,
            rDst = rDst,
            rTmp = rTmp,
            valueKeyId = hour12KeyId,
        ) { dst ->
            // wire key is `hour12 = !use24Hour`
            asm.loadConstOp(if (use24HourDefault) OP_LOAD_CONST_FALSE else OP_LOAD_CONST_TRUE, dst)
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

    private fun findDateTimeEnvSlot(code: ByteArray, dateTimeStrId: Int): Pair<Int, Int> {
        var pos = 0
        var lastEnvLevel = -1
        var lastEnvReg = -1
        var lastLoadedReg = -1
        var lastLoadedSlot = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_GET_ENVIRONMENT -> {
                    lastEnvReg = code[pos + 1].toInt() and 0xff
                    lastEnvLevel = code[pos + 2].toInt() and 0xff
                }
                OP_LOAD_FROM_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = code[pos + 3].toInt() and 0xff
                    if (env == lastEnvReg) {
                        lastLoadedReg = dst
                        lastLoadedSlot = slot
                    }
                }
                OP_LOAD_FROM_ENVIRONMENT_L -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = HbcOpcodes.readU16Le(code, pos + 3)
                    if (env == lastEnvReg) {
                        lastLoadedReg = dst
                        lastLoadedSlot = slot
                    }
                }
                OP_GET_BY_ID_SHORT, OP_GET_BY_ID, OP_GET_BY_ID_LONG -> {
                    val obj = code[pos + 2].toInt() and 0xff
                    val sid = when (op) {
                        OP_GET_BY_ID_SHORT -> code[pos + 4].toInt() and 0xff
                        OP_GET_BY_ID -> HbcOpcodes.readU16Le(code, pos + 4)
                        else -> HbcOpcodes.readI32Le(code, pos + 4)
                    }
                    if (sid == dateTimeStrId && obj == lastLoadedReg && lastEnvLevel >= 0 && lastLoadedSlot >= 0) {
                        return lastEnvLevel to lastLoadedSlot
                    }
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not resolve DateTime environment slot in shortDateString.")
    }

    private data class PutByIdSite(val pc: Int, val objReg: Int, val valReg: Int)

    private fun findPutByIdSites(code: ByteArray, propStrId: Int): List<PutByIdSite> {
        val result = ArrayList<PutByIdSite>(2)
        var pos = 0
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (op == OP_PUT_BY_ID || op == OP_PUT_BY_ID_LONG) {
                val sid = if (op == OP_PUT_BY_ID) {
                    HbcOpcodes.readU16Le(code, pos + 4)
                } else {
                    HbcOpcodes.readI32Le(code, pos + 4)
                }
                if (sid == propStrId) {
                    result.add(
                        PutByIdSite(
                            pc = pos,
                            objReg = code[pos + 1].toInt() and 0xff,
                            valReg = code[pos + 2].toInt() and 0xff,
                        ),
                    )
                }
            }
            pos += len
        }
        return result
    }

    private fun retargetJumpsInPlace(code: ByteArray, fromTarget: Int, toTarget: Int, skipPc: Int) {
        var pos = 0
        while (pos < code.size) {
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (pos != skipPc) {
                val jmp = HbcDecoder.decodeJump(code, pos, code.size)
                if (jmp != null && jmp.targetRelPc == fromTarget) {
                    val newRel = toTarget - pos
                    if (jmp.isLong) {
                        HbcOpcodes.writeU32Le(code, pos + 1, newRel.toLong() and 0xffffffffL)
                    } else {
                        require(newRel in Byte.MIN_VALUE..Byte.MAX_VALUE) {
                            "Short jump at +$pos cannot retarget from +$fromTarget to +$toTarget (rel=$newRel)."
                        }
                        code[pos + 1] = newRel.toByte()
                    }
                }
            }
            pos += len
        }
    }
}
