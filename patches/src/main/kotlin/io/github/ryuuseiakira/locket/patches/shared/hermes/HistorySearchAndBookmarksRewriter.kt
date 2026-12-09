// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/HistorySearchAndBookmarksRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / History Search & Filter (#7) + Bookmarks Vault (#8) Hermes HBC v96 rewriter

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL3_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL4_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL2
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL3
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_DEFINE_OWN_BY_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_ZERO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_PARAM
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_NEW_ARRAY
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_RET
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.collectClosures
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.collectInsnPcs
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.findEnvSlotBeforeGetById
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.insertMultipleAndAdjustJumps
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.readLoadConstStringId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.requireSmallMutableFn

/**
 * Hermes HBC v96 rewriter for:
 *
 * 1. [applyHistorySearchFilter] (`HermesMutation.HistorySearchFilter`):
 *    - `HistoryProvider` (`fn#38680`/`38685`): adds unconditional `[filterRev, setFilterRev] = useState(0)`,
 *      exposes `globalThis["filteredHistory"] = setFilterRev`, and expands the `filteredHistory`
 *      `useEffect` dependency array `8 -> 9` (appending `filterRev`) so live `historyFilter` and
 *      `bookmarks` commands immediately refresh BOTH vertical History AND the 3-column History Grid.
 *    - `HistoryProvider` filter callbacks (`fn#38702`/`38707`, `fn#38703`/`38708`, `fn#38704`/`38709`):
 *      evaluates `globalThis["filter"] = { q, media, from, bookmark }` against each moment's
 *      `caption`, `overlays[i]?.data?.text`, `video_url`, `date.seconds` / `date._seconds`, and
 *      `globalThis["bookmarks"][canonical_uid]` (fast zero-overhead pass-through when no filter is active).
 *    - Friends Filter Modal (`fn#52210`/`52212`) + backdrop `onPress` (`fn#52215`/`52217`):
 *      attaches a `"Search & Filter"` `ListHeaderComponent` button above the friend list that dismisses
 *      the RN modal and emits `"locket:open:history_filter"` over `VolumeKeyModule.addListener`.
 *
 * 2. [applyBookmarksVault] (`HermesMutation.BookmarksVault`):
 *    - `HistoryShareSheet.TileGrid` (`fn#51204`/`51206`): runs `useCurrentHistoryMoment()` and
 *      `useHistoryMomentActions()` unconditionally at top of `TileGrid`, then appends a sorted
 *      `Custom` category (divider + uppercase header + `[Bookmark/Saved, Bookmarks, Search]` row)
 *      onto a shallow copy of `rRowsArray` whenever at least one custom action is active.
 *    - `useHistoryMomentActions` `actions.save` (`fn#38431`/`38432`) & `download_photo` `onPress`
 *      (`fn#38435`/`38436`): share strict-mode `this === 1/2/3` dispatch (`1` -> serialize moment
 *      to `"locket:bookmark:" + json`, `2` -> `"locket:open:bookmarks"`, `3` -> `"locket:open:history_filter"`).
 *    - `openHistoryOverflow` (`fn#38433`/`38434`, `stackTop = true`, `frameSize == 24` preserved):
 *      lazily hydrates `globalThis["bookmarks"]` from `RNFBConfigModule["bookmarks"]` and pushes a
 *      separate trailing `customGroup` (`title = "Custom"`, `[Bookmark/Saved, Bookmarks, Search]`)
 *      onto `actionGroups` when non-empty.
 *    - `openHistoryOverflow` blur group mapper (`fn#38438`/`38439`): copies `group.title` onto
 *      the mapped array before returning so `FloatingActionSheet._temp3` (`fn#55749`/`55751`)
 *      renders the uppercase `LocketText` `"Custom"` header.
 */
internal object HistorySearchAndBookmarksRewriter {

    private const val FLAG_STRICT_MODE = 0x04

    // =========================================================================
    // 1. HISTORY SEARCH & FILTER (#7)
    // =========================================================================

    fun applyHistorySearchFilter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.HistorySearchFilter,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(6)

        // Site 1a: HistoryProvider useState(0) + 8->9 useEffect deps + locate filter effect closure.
        val (hpRes, filterEffectFn) = patchHistoryProviderFilterRev(doc, stringIds, mutation)
        sites.addAll(hpRes.sites)

        // Sites 1b, 1c, 1d: Filter moment pushes/returns inside filterEffectFn's child closures.
        val effectCode = doc.copySlice(filterEffectFn.codeOffset, filterEffectFn.codeSize)
        val childIds = HbcDecoder.collectChildClosures(effectCode, generatorsOnly = false).distinct()
        val pushReq = listOf(
            stringIds.getValue("push"),
            stringIds.getValue("group_id"),
            stringIds.getValue("areGroupMomentsVisible"),
        )
        val pendingReq = listOf(
            stringIds.getValue("upload_status"),
            stringIds.getValue("pending_deletion"),
        )
        val pushClosures = childIds
            .map(doc::readFunctionMeta)
            .filter { HbcDecoder.containsAllStringRefs(doc, it, pushReq) }
        val pendingClosures = childIds
            .map(doc::readFunctionMeta)
            .filter { HbcDecoder.containsAllStringRefs(doc, it, pendingReq) }

        require(pushClosures.size == 2) {
            "Expected 2 moment-push closures inside HistoryProvider filter effect fn#${filterEffectFn.index}, found ${pushClosures.size}."
        }
        require(pendingClosures.size == 1) {
            "Expected 1 pending-deletion filter closure inside HistoryProvider filter effect fn#${filterEffectFn.index}, found ${pendingClosures.size}."
        }

        for ((idx, pushFn) in pushClosures.withIndex()) {
            sites.addAll(patchHistoryPushFilterClosure(doc, stringIds, pushFn, mutation, "pushFilter$idx").sites)
        }
        sites.addAll(patchHistoryPendingFilterClosure(doc, stringIds, pendingClosures.single(), mutation).sites)

        // Sites 1e & 1f: Friends Filter Modal ListHeaderComponent + backdrop onPress bridge dispatch.
        sites.addAll(patchFriendsFilterModalSearchButton(doc, stringIds, mutation).sites)

        return RelocationResult(sites)
    }

    private fun patchHistoryProviderFilterRev(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.HistorySearchFilter,
    ): Pair<RelocationResult, FunctionMeta> {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "HistoryProvider",
            requiredStrings = listOf("useAuthState", "authUserId", "moments", "filteredAndSorted"),
        )
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "HistoryProvider", rejectStackTopCalls = true, code = origCode)

        val useEffectId = stringIds.getValue("useEffect")
        val useStateId = stringIds.getValue("useState")
        val filteredHistoryId = stringIds.getValue("filteredHistory")
        val effectReqIds = listOf(
            stringIds.getValue("forEach"),
            stringIds.getValue("sorted"),
            stringIds.getValue("moments"),
            stringIds.getValue("canonical_uid"),
            stringIds.getValue("slice"),
            stringIds.getValue("Object"),
            stringIds.getValue("values"),
            stringIds.getValue("filter"),
            stringIds.getValue("unshift"),
            stringIds.getValue("sortBy"),
            stringIds.getValue("reverse"),
        )

        val insnPcs = collectInsnPcs(origCode)
        var newArrayPc = -1
        var createClosurePc = -1
        var rDeps = -1
        var rReactMod = -1
        var filterEffectFn: FunctionMeta? = null

        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            val closure = HbcDecoder.decodeCreateClosure(origCode, pc, origCode.size) ?: continue
            val candMeta = doc.readFunctionMeta(closure.funcIdx)
            if (!HbcDecoder.containsAllStringRefs(doc, candMeta, effectReqIds)) continue

            // Walk backward over the 8 DefineOwnByIndex instructions to NewArray(rDeps, 8) and GetById("useEffect").
            var k = i - 1
            var defCount = 0
            while (k >= 0 && origCode[insnPcs[k]] == OP_DEFINE_OWN_BY_INDEX) {
                defCount++
                k--
            }
            require(defCount == 8 && k >= 1) {
                "Expected 8 DefineOwnByIndex deps before filter effect CreateClosure in HistoryProvider fn#${orig.index}, found $defCount."
            }
            val arrPc = insnPcs[k]
            require(origCode[arrPc] == OP_NEW_ARRAY && HbcOpcodes.readU16Le(origCode, arrPc + 2) == 8) {
                "Expected NewArray(_, 8) before filter effect deps in HistoryProvider fn#${orig.index}."
            }
            val getUseEffect = HbcDecoder.decodeGetById(origCode, insnPcs[k - 1], origCode.size)
            require(getUseEffect != null && getUseEffect.stringId == useEffectId) {
                "Expected GetById(_, 'useEffect') before NewArray(_, 8) in HistoryProvider fn#${orig.index}."
            }
            require(i + 1 < insnPcs.size && origCode[insnPcs[i + 1]] == OP_CALL3) {
                "Expected Call3 after filter effect CreateClosure in HistoryProvider fn#${orig.index}."
            }

            newArrayPc = arrPc
            createClosurePc = pc
            rDeps = origCode[arrPc + 1].toInt() and 0xff
            rReactMod = getUseEffect.objReg
            filterEffectFn = candMeta
            break
        }

        require(newArrayPc > 0 && createClosurePc > newArrayPc && filterEffectFn != null) {
            "Could not locate 8-dep filteredHistory useEffect in HistoryProvider fn#${orig.index}."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = origMaxReg + 1
        val s1 = origMaxReg + 2
        val s2 = origMaxReg + 3 // holds filterRev across the 8 DefineOwnByIndex instructions
        val s3 = origMaxReg + 4
        val newFrameSize = maxOf(
            orig.frameSize,
            s3 + 1 + maxOf(CALL3_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "HistoryProvider fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 96)

        val jumpTargets = HashMap<Int, HbcAssembler.Label>()
        for (pc in insnPcs) {
            val jmp = HbcDecoder.decodeJump(origCode, pc, origCode.size) ?: continue
            jumpTargets.getOrPut(jmp.targetRelPc) { asm.createLabel("hpOrig_${jmp.targetRelPc}") }
        }

        val origToNewPc = HashMap<Int, Int>(insnPcs.size)
        val origEndToNewPc = HashMap<Int, Int>(insnPcs.size)

        var cursor = 0
        while (cursor < origCode.size) {
            val len = HbcOpcodes.stepInstruction(origCode, cursor, origCode.size)
            jumpTargets[cursor]?.let(asm::bind)
            origToNewPc[cursor] = asm.pc

            if (cursor == newArrayPc) {
                // Unconditional React.useState(0): s2 = filterRev, globalThis["filteredHistory"] = setFilterRev.
                // Load undefined explicitly into s3 rather than assuming rUndef is already initialized before newArrayPc.
                asm.getById(s0, rReactMod, useStateId)
                asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s3)
                asm.loadConstOp(OP_LOAD_CONST_ZERO, s1)
                asm.call2(s0, s0, s3, s1) // s0 = [filterRev, setFilterRev]
                asm.getByVal(s2, s0, s1) // s2 = filterRev
                asm.loadConstInt(s1, 1)
                asm.getByVal(s0, s0, s1) // s0 = setFilterRev
                asm.getGlobalObject(s1)
                asm.loadConstString(s3, filteredHistoryId)
                asm.putByVal(s1, s3, s0)

                // Emit expanded NewArray(rDeps, 9) instead of NewArray(rDeps, 8).
                asm.newArray(rDeps, 9)
                origEndToNewPc[cursor + len] = asm.pc
                cursor += len
                continue
            }

            if (cursor == createClosurePc) {
                // Append filterRev (s2) as the 9th useEffect dependency before CreateClosure.
                asm.putOwnByIndex(rDeps, s2, 8)
            }

            val jmp = HbcDecoder.decodeJump(origCode, cursor, origCode.size)
            if (jmp != null) {
                asm.emitReboundJump(origCode, cursor, jmp, jumpTargets.getValue(jmp.targetRelPc))
            } else {
                asm.emitRaw(origCode, cursor, len)
            }
            origEndToNewPc[cursor + len] = asm.pc
            cursor += len
        }
        jumpTargets[origCode.size]?.let(asm::bind)
        origEndToNewPc[origCode.size] = asm.pc

        val res = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:HistoryProvider",
            exceptionHandlerMap = origToNewPc,
            exceptionHandlerEndMap = origEndToNewPc,
        )
        return res to filterEffectFn
    }

    private fun patchHistoryPushFilterClosure(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.HistorySearchFilter,
        siteTag: String,
    ): RelocationResult {
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "HistoryProvider.$siteTag", rejectStackTopCalls = true, code = origCode)

        val pushId = stringIds.getValue("push")
        var pushCallPc = -1
        var rMoment = -1
        var pos = 0
        while (pos < origCode.size) {
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val g = HbcDecoder.decodeGetById(origCode, pos, origCode.size)
            if (g != null && g.stringId == pushId) {
                val nextPc = pos + len
                require(nextPc < origCode.size && origCode[nextPc] == OP_CALL2) {
                    "Expected Call2 after GetById('push') in fn#${orig.index}."
                }
                val call = HbcDecoder.decodeCall(origCode, nextPc, origCode.size)!!
                pushCallPc = nextPc
                rMoment = call.argRegs[1]
                break
            }
            pos += len
        }
        require(pushCallPc > 0 && rMoment >= 0) {
            "Could not locate arr.push(moment) in fn#${orig.index}."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val scratch = IntArray(9) { origMaxReg + 1 + it }
        val newFrameSize = maxOf(
            orig.frameSize,
            scratch.last() + 1 + maxOf(CALL2_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "HistoryProvider.$siteTag fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val stub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = pushCallPc,
            insertedBlock = stub,
            label = "${mutation.label}:$siteTag",
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(pushCallPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 420)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblAccept = asm.createLabel("${siteTag}_accept")
        val lblReject = asm.createLabel("${siteTag}_reject")
        val extraHandlers = ArrayList<Triple<Int, Int, Int>>(1)

        emitMomentFilterCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMoment = rMoment,
            configKeyId = stringIds.getValue(mutation.configKey),
            bookmarksKeyId = stringIds.getValue(mutation.bookmarksKey),
            s = scratch,
            onAccept = lblAccept,
            onReject = lblReject,
            extraHandlers = extraHandlers,
        )

        asm.bind(lblReject)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, scratch[0])
        asm.ret(scratch[0])

        asm.bind(lblAccept)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

        val remapped = HbcRelocator.remapExceptionHandlers(
            doc,
            orig,
            origToNewPc = inserted.origToNewPc,
            origEndToNewPc = inserted.origEndToNewPc,
        )
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:$siteTag",
            explicitExceptionHandlers = remapped + extraHandlers,
        )
    }

    private fun patchHistoryPendingFilterClosure(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.HistorySearchFilter,
    ): RelocationResult {
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "HistoryProvider.pendingFilter", rejectStackTopCalls = true, code = origCode)

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val rMoment = origMaxReg + 1
        val scratch = IntArray(9) { origMaxReg + 2 + it }
        val newFrameSize = maxOf(
            orig.frameSize,
            scratch.last() + 1 + maxOf(CALL2_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "HistoryProvider.pendingFilter fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 420)
        val lblAccept = asm.createLabel("pendAccept")
        val lblReject = asm.createLabel("pendReject")
        val extraHandlers = ArrayList<Triple<Int, Int, Int>>(1)

        asm.loadParam(rMoment, 1)
        emitMomentFilterCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMoment = rMoment,
            configKeyId = stringIds.getValue(mutation.configKey),
            bookmarksKeyId = stringIds.getValue(mutation.bookmarksKey),
            s = scratch,
            onAccept = lblAccept,
            onReject = lblReject,
            extraHandlers = extraHandlers,
        )

        asm.bind(lblReject)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, scratch[0])
        asm.ret(scratch[0])

        asm.bind(lblAccept)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        val remapped = HbcRelocator.remapExceptionHandlers(doc, orig, delta = prefixLen)
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:pendingFilter",
            explicitExceptionHandlers = remapped + extraHandlers,
        )
    }

    /**
     * Emits the shared moment predicate checking `globalThis["filter"]`:
     * `{ q, media, from, bookmark }`.
     * Uses 9 scratch registers `s[0..8]` and strictly `Call1`/`Call2`. Preserves [rMoment].
     */
    private fun emitMomentFilterCheck(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        rMoment: Int,
        configKeyId: Int,
        bookmarksKeyId: Int,
        s: IntArray,
        onAccept: HbcAssembler.Label,
        onReject: HbcAssembler.Label,
        extraHandlers: MutableList<Triple<Int, Int, Int>>,
    ) {
        val filterId = stringIds.getValue("filter")
        val qId = stringIds.getValue("q")
        val mediaId = stringIds.getValue("media")
        val fromId = stringIds.getValue("from")
        val bookmarkId = stringIds.getValue("bookmark")
        val photoId = stringIds.getValue("photo")
        val videoId = stringIds.getValue("video")
        val captionId = stringIds.getValue("caption")
        val overlaysId = stringIds.getValue("overlays")
        val dataId = stringIds.getValue("data")
        val textId = stringIds.getValue("text")
        val toLowerCaseId = stringIds.getValue("toLowerCase")
        val includesId = stringIds.getValue("includes")
        val lengthId = stringIds.getValue("length")
        val stringWordId = stringIds.getValue("string")
        val videoUrlId = stringIds.getValue("video_url")
        val dateId = stringIds.getValue("date")
        val secondsId = stringIds.getValue("seconds")
        val underSecondsId = stringIds.getValue("_seconds")
        val canonicalUidId = stringIds.getValue("canonical_uid")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")

        val rG = s[0]
        val rConst = s[1]
        val rF = s[2]
        val rA = s[3]
        val rB = s[4]
        val rC = s[5]
        val rD = s[6]
        val rE = s[7]
        val rI = s[8]

        val lblEnabled = asm.createLabel("mfEnabled")
        val lblAfterQuery = asm.createLabel("mfAfterQuery")
        val lblCheckOverlays = asm.createLabel("mfCheckOverlays")
        val lblOverlayLoop = asm.createLabel("mfOverlayLoop")
        val lblOverlayBody = asm.createLabel("mfOverlayBody")
        val lblOverlayNext = asm.createLabel("mfOverlayNext")
        val lblCheckVideo = asm.createLabel("mfCheckVideo")
        val lblAfterMedia = asm.createLabel("mfAfterMedia")
        val lblCheckDate = asm.createLabel("mfCheckDate")
        val lblCheckUnderSec = asm.createLabel("mfCheckUnderSec")
        val lblCompareSec = asm.createLabel("mfCompareSec")
        val lblAfterDate = asm.createLabel("mfAfterDate")
        val lblHaveBmMap = asm.createLabel("mfHaveBmMap")
        val lblBmEmpty = asm.createLabel("mfBmEmpty")
        val lblBmStore = asm.createLabel("mfBmStore")

        // 0. Feature gate check; rConst (s[1]) holds cached RNFBConfigModule constants on lblEnabled.
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = rG,
            r1 = rConst,
            r2 = rF,
            configKeyId = configKeyId,
            onTrue = lblEnabled,
            onFalse = onAccept,
        )

        asm.bind(lblEnabled)
        asm.jmpFalse(rMoment, onAccept)
        // Reload globalThis explicitly (r0 is scratch on cold path of emitCachedConfigCheck).
        asm.getGlobalObject(rG)
        asm.loadConstString(rA, filterId)
        asm.getByVal(rF, rG, rA)
        asm.jmpFalse(rF, onAccept) // Fast pass-through when no filter has been applied.

        // 1. Keyword query `f.q` (case-insensitive substring in `m.caption` OR `m.overlays[i]?.data?.text`)
        asm.getById(rA, rF, qId)
        asm.jmpFalse(rA, lblAfterQuery)
        asm.typeOf(rB, rA)
        asm.loadConstString(rC, stringWordId)
        asm.jStrictNotEqual(rB, rC, lblAfterQuery)
        // rA = f.q.toLowerCase()
        asm.getById(rB, rA, toLowerCaseId)
        asm.jmpFalse(rB, lblAfterQuery)
        asm.call1(rA, rB, rA)
        asm.jmpFalse(rA, lblAfterQuery)

        // 1a. Check m.caption
        asm.getById(rB, rMoment, captionId)
        asm.jmpFalse(rB, lblCheckOverlays)
        asm.typeOf(rC, rB)
        asm.loadConstString(rD, stringWordId)
        asm.jStrictNotEqual(rC, rD, lblCheckOverlays)
        asm.getById(rC, rB, toLowerCaseId)
        asm.jmpFalse(rC, lblCheckOverlays)
        asm.call1(rB, rC, rB)
        asm.getById(rC, rB, includesId)
        asm.jmpFalse(rC, lblCheckOverlays)
        asm.call2(rD, rC, rB, rA)
        asm.jmpTrue(rD, lblAfterQuery)

        // 1b. Check m.overlays[i]?.data?.text
        asm.bind(lblCheckOverlays)
        asm.getById(rB, rMoment, overlaysId)
        asm.jmpFalse(rB, onReject)
        asm.getById(rC, rB, lengthId)
        asm.jmpFalse(rC, onReject)
        asm.loadConstInt(rI, 0)

        asm.bind(lblOverlayLoop)
        asm.jLess(rI, rC, lblOverlayBody)
        asm.jmp(onReject)

        asm.bind(lblOverlayBody)
        asm.getByVal(rD, rB, rI) // rD = overlays[i]
        asm.jmpFalse(rD, lblOverlayNext)
        asm.getById(rD, rD, dataId) // rD = ov.data
        asm.jmpFalse(rD, lblOverlayNext)
        asm.getById(rD, rD, textId) // rD = ov.data.text
        asm.jmpFalse(rD, lblOverlayNext)
        asm.typeOf(rE, rD)
        asm.loadConstString(rG, stringWordId)
        asm.jStrictNotEqual(rE, rG, lblOverlayNext)
        asm.getById(rE, rD, toLowerCaseId)
        asm.jmpFalse(rE, lblOverlayNext)
        asm.call1(rD, rE, rD)
        asm.getById(rE, rD, includesId)
        asm.jmpFalse(rE, lblOverlayNext)
        asm.call2(rE, rE, rD, rA)
        asm.jmpTrue(rE, lblAfterQuery)

        asm.bind(lblOverlayNext)
        asm.inc(rI, rI)
        asm.jmp(lblOverlayLoop)

        // 2. Media filter `f.media`: "photo" -> !m.video_url; "video" -> Boolean(m.video_url)
        asm.bind(lblAfterQuery)
        asm.getById(rA, rF, mediaId)
        asm.jmpFalse(rA, lblAfterMedia)
        asm.loadConstString(rB, photoId)
        asm.jStrictNotEqual(rA, rB, lblCheckVideo)
        asm.getById(rC, rMoment, videoUrlId)
        asm.jmpTrue(rC, onReject)
        asm.jmp(lblAfterMedia)

        asm.bind(lblCheckVideo)
        asm.loadConstString(rB, videoId)
        asm.jStrictNotEqual(rA, rB, lblAfterMedia)
        asm.getById(rC, rMoment, videoUrlId)
        asm.jmpFalse(rC, onReject)

        // 3. Date filter `f.from` (epoch seconds): positive check `f.from > 0` (safe on undefined/NaN),
        //    then fail-closed `sec >= f.from`.
        asm.bind(lblAfterMedia)
        asm.getById(rA, rF, fromId)
        asm.loadConstInt(rB, 0)
        asm.jGreater(rA, rB, lblCheckDate)
        asm.jmp(lblAfterDate)

        asm.bind(lblCheckDate)
        asm.getById(rC, rMoment, dateId)
        asm.jmpFalse(rC, onReject)
        asm.getById(rD, rC, secondsId)
        asm.jmpTrue(rD, lblCompareSec)
        asm.bind(lblCheckUnderSec)
        asm.getById(rD, rC, underSecondsId)
        asm.jmpFalse(rD, onReject)
        asm.bind(lblCompareSec)
        asm.jGreaterEqual(rD, rA, lblAfterDate)
        asm.jmp(onReject)

        // 4. Bookmarked-only filter `f.bookmark`: check globalThis["bookmarks"][m.canonical_uid]
        asm.bind(lblAfterDate)
        asm.getById(rA, rF, bookmarkId)
        asm.jmpFalse(rA, onAccept)

        asm.getGlobalObject(rG)
        asm.loadConstString(rB, bookmarksKeyId)
        asm.getByVal(rC, rG, rB)
        asm.jmpTrue(rC, lblHaveBmMap)

        // Lazy hydrate globalThis["bookmarks"] from RNFBConfigModule["bookmarks"] if not yet populated.
        asm.getByVal(rD, rConst, rB)
        asm.jmpFalse(rD, lblBmEmpty)
        asm.typeOf(rE, rD)
        asm.loadConstString(rI, stringWordId)
        asm.jStrictNotEqual(rE, rI, lblBmEmpty)
        extraHandlers.add(
            asm.emitSafeJsonParse(
                rDst = rC,
                rInput = rD,
                rTmp0 = rE,
                rTmp1 = rI,
                jsonStrId = jsonId,
                parseStrId = parseId,
                onError = lblBmEmpty,
            ),
        )
        asm.jmpTrue(rC, lblBmStore)

        asm.bind(lblBmEmpty)
        asm.newObject(rC)

        asm.bind(lblBmStore)
        asm.getGlobalObject(rG)
        asm.loadConstString(rB, bookmarksKeyId)
        asm.putByVal(rG, rB, rC)

        asm.bind(lblHaveBmMap)
        asm.getById(rD, rMoment, canonicalUidId)
        asm.jmpFalse(rD, onReject)
        asm.getByVal(rE, rC, rD)
        asm.jmpFalse(rE, onReject)
        asm.jmp(onAccept)
    }

    private fun patchFriendsFilterModalSearchButton(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.HistorySearchFilter,
    ): RelocationResult {
        val modalFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "",
            requiredStrings = listOf(
                "friendFilterModalVisible",
                "setFriendFilterModalVisible",
                "FlatList",
                "dismissableModalBackground",
                "Modal",
            ),
        )
        val modalCode = doc.copySlice(modalFn.codeOffset, modalFn.codeSize)
        requireSmallMutableFn(modalFn, "FriendsFilterModal", rejectStackTopCalls = true, code = modalCode)

        // Locate sibling UserOrPlaceholderAvatar to discover the module env slot for LocketVectorDrawable.
        val avatarFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "UserOrPlaceholderAvatar",
            requiredStrings = listOf("LocketVectorDrawable", "personIcon", "peopleIcon"),
        )
        val avatarCode = doc.copySlice(avatarFn.codeOffset, avatarFn.codeSize)
        val drawableId = stringIds.getValue("LocketVectorDrawable")
        val slotDrawable = findEnvSlotBeforeGetById(avatarCode, envLevel = 0, targetStringId = drawableId)
        require(slotDrawable >= 0) {
            "Could not resolve LocketVectorDrawable module env slot from UserOrPlaceholderAvatar fn#${avatarFn.index}."
        }

        val jsxId = stringIds.getValue("jsx")
        val jsxsId = stringIds.getValue("jsxs")
        val flatListId = stringIds.getValue("FlatList")
        val pressableId = stringIds.getValue("Pressable")
        val textId = stringIds.getValue("Text")
        val renderItemId = stringIds.getValue("renderItem")
        val dismissBgId = stringIds.getValue("dismissableModalBackground")
        val onPressId = stringIds.getValue("onPress")

        var rLocalEnv = -1
        var createEnvPc = -1
        var rModEnv = -1
        var getModEnvPc = -1
        var slotJsx = -1
        var slotRn = -1
        var backdropOnPressFnIdx = -1
        var rFlatListProps = -1
        var rUndef = -1
        var flatListCallPc = -1

        val insnPcs = collectInsnPcs(modalCode)
        val modSlotByReg = HashMap<Int, Int>()
        var sawFlatList = false
        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            val op = modalCode[pc]
            if (op == OP_CREATE_ENVIRONMENT && rLocalEnv < 0) {
                rLocalEnv = modalCode[pc + 1].toInt() and 0xff
                createEnvPc = pc
            }
            if (op == OP_GET_ENVIRONMENT && rModEnv < 0 && (modalCode[pc + 2].toInt() and 0xff) == 0) {
                rModEnv = modalCode[pc + 1].toInt() and 0xff
                getModEnvPc = pc
            }
            val le = HbcDecoder.decodeLoadFromEnvironment(modalCode, pc, modalCode.size)
            if (le != null) {
                if (le.envReg == rModEnv) {
                    modSlotByReg[le.dstReg] = le.slot
                } else {
                    modSlotByReg.remove(le.dstReg)
                }
                continue
            }
            val g = HbcDecoder.decodeGetById(modalCode, pc, modalCode.size)
            if (g != null) {
                val objSlot = modSlotByReg[g.objReg]
                if (objSlot != null) {
                    if ((g.stringId == jsxId || g.stringId == jsxsId) && slotJsx < 0) {
                        slotJsx = objSlot
                    }
                    if (g.stringId == flatListId && slotRn < 0) {
                        slotRn = objSlot
                    }
                }
                modSlotByReg.remove(g.dstReg)
                if (g.stringId == flatListId) {
                    sawFlatList = true
                }
                if (g.stringId == dismissBgId && backdropOnPressFnIdx < 0) {
                    // Find preceding CreateClosure before PutNewOwn("onPress").
                    for (k in (i - 1) downTo maxOf(0, i - 6)) {
                        val cl = HbcDecoder.decodeCreateClosure(modalCode, insnPcs[k], modalCode.size)
                        if (cl != null) {
                            backdropOnPressFnIdx = cl.funcIdx
                            break
                        }
                    }
                }
                continue
            }
            val access = HbcOpcodes.instructionRegAccess(modalCode, pc, modalCode.size)
            for (w in access.writes) modSlotByReg.remove(w)

            val p = HbcDecoder.decodePutNewOwnById(modalCode, pc, modalCode.size)
            if (sawFlatList && p != null && p.stringId == renderItemId && flatListCallPc < 0) {
                val nextPc = insnPcs[i + 1]
                require(modalCode[nextPc] == OP_CALL3) {
                    "Expected Call3(jsx, undef, FlatList, props) after renderItem in FriendsFilterModal fn#${modalFn.index}."
                }
                val call = HbcDecoder.decodeCall(modalCode, nextPc, modalCode.size)!!
                rFlatListProps = p.objReg
                rUndef = call.argRegs[0]
                flatListCallPc = nextPc
            }
        }

        require(
            rLocalEnv >= 0 && rModEnv >= 0 && slotJsx >= 0 && slotRn >= 0 &&
                backdropOnPressFnIdx >= 0 && rFlatListProps >= 0 && rUndef >= 0 && flatListCallPc > 0,
        ) {
            "Missing FriendsFilterModal anchors in fn#${modalFn.index} " +
                "(localEnv=$rLocalEnv, modEnv=$rModEnv, jsx=$slotJsx, rn=$slotRn, " +
                "onPressFn=$backdropOnPressFnIdx, props=$rFlatListProps, callPc=$flatListCallPc)."
        }

        // 1. Patch backdropOnPressFn (fn#52215/52217) to add strict-mode `this === 1` dispatch.
        val onPressRes = patchBackdropOnPressForHistoryFilter(
            doc = doc,
            stringIds = stringIds,
            orig = doc.readFunctionMeta(backdropOnPressFnIdx),
            mutation = mutation,
        )

        // 2. Patch FriendsFilterModal to save localEnv & modEnv into fresh high registers and attach
        //    ListHeaderComponent when RNFBConfigModule[configKey] is active.
        val origMaxReg = HbcDecoder.maxUsedLocalRegister(modalCode)
        val rSavedLocalEnv = origMaxReg + 1
        val rSavedModEnv = origMaxReg + 2
        val s0 = origMaxReg + 3
        val s1 = origMaxReg + 4
        val s2 = origMaxReg + 5
        val s3 = origMaxReg + 6
        val s4 = origMaxReg + 7
        val s5 = origMaxReg + 8
        val s6 = origMaxReg + 9
        val s7 = origMaxReg + 10
        val s8 = origMaxReg + 11
        val newFrameSize = maxOf(
            modalFn.frameSize,
            s8 + 1 + maxOf(CALL3_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(modalCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FriendsFilterModal fn#${modalFn.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(modalFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(modalCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = modalCode.size + 400)

        val jumpTargets = HashMap<Int, HbcAssembler.Label>()
        for (pc in insnPcs) {
            val jmp = HbcDecoder.decodeJump(modalCode, pc, modalCode.size) ?: continue
            jumpTargets.getOrPut(jmp.targetRelPc) { asm.createLabel("ffmOrig_${jmp.targetRelPc}") }
        }
        val origToNewPc = HashMap<Int, Int>(insnPcs.size)
        val origEndToNewPc = HashMap<Int, Int>(insnPcs.size)
        val lblInject = asm.createLabel("ffmInjectHeader")
        val lblResume = asm.createLabel("ffmResume")

        var cursor = 0
        while (cursor < modalCode.size) {
            val len = HbcOpcodes.stepInstruction(modalCode, cursor, modalCode.size)
            jumpTargets[cursor]?.let(asm::bind)
            origToNewPc[cursor] = asm.pc

            if (cursor == flatListCallPc) {
                RNFBConfigGuardRewriter.emitCachedConfigCheck(
                    asm = asm,
                    doc = doc,
                    stringIds = stringIds,
                    r0 = s0,
                    r1 = s1,
                    r2 = s2,
                    configKeyId = stringIds.getValue(mutation.configKey),
                    onTrue = lblInject,
                    onFalse = lblResume,
                )

                asm.bind(lblInject)
                // s0 = jsxFn, s1 = jsxsFn, s2 = rnMod
                asm.loadFromEnv(s2, rSavedModEnv, slotJsx)
                asm.getById(s0, s2, jsxId)
                asm.getById(s1, s2, jsxsId)
                asm.loadFromEnv(s2, rSavedModEnv, slotRn)

                // s3 = jsx(LocketVectorDrawable, { resourceName: "ic_search", style: { width: 16, height: 16, tintColor: "#FFD700" } })
                asm.loadFromEnv(s4, rSavedModEnv, slotDrawable)
                asm.getById(s4, s4, drawableId)
                asm.newObject(s5)
                asm.loadConstString(s6, stringIds.getValue("ic_search"))
                asm.putNewOwnById(s5, s6, stringIds.getValue("resourceName"))
                asm.newObject(s6)
                asm.loadConstInt(s7, 16)
                asm.putNewOwnById(s6, s7, stringIds.getValue("width"))
                asm.putNewOwnById(s6, s7, stringIds.getValue("height"))
                asm.loadConstString(s7, stringIds.getValue("#FFD700"))
                asm.putNewOwnById(s6, s7, stringIds.getValue("tintColor"))
                asm.putNewOwnById(s5, s6, stringIds.getValue("style"))
                asm.call3(s3, s0, rUndef, s4, s5)

                // s4 = jsx(Text, { style: { color: "#FFFFFF", fontSize: 15, fontWeight: "600" }, children: "Search & Filter" })
                asm.getById(s5, s2, textId)
                asm.newObject(s6)
                asm.newObject(s7)
                asm.loadConstString(s8, stringIds.getValue("#FFFFFF"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("color"))
                asm.loadConstInt(s8, 15)
                asm.putNewOwnById(s7, s8, stringIds.getValue("fontSize"))
                asm.loadConstString(s8, stringIds.getValue("600"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("fontWeight"))
                asm.putNewOwnById(s6, s7, stringIds.getValue("style"))
                // Build "Search & Filter" from existing HBC strings ("Search" + " " + "&" + " " + "Filter").
                asm.loadConstString(s7, stringIds.getValue("Search"))
                asm.loadConstString(s8, stringIds.getValue(" "))
                asm.add(s7, s7, s8)
                asm.loadConstString(s8, stringIds.getValue("&"))
                asm.add(s7, s7, s8)
                asm.loadConstString(s8, stringIds.getValue(" "))
                asm.add(s7, s7, s8)
                asm.loadConstString(s8, stringIds.getValue("Filter"))
                asm.add(s7, s7, s8)
                asm.putNewOwnById(s6, s7, stringIds.getValue("children"))
                asm.call3(s4, s0, rUndef, s5, s6)

                // s5 = [iconEl, textEl]
                asm.newArray(s5, 2)
                asm.putOwnByIndex(s5, s3, 0)
                asm.putOwnByIndex(s5, s4, 1)

                // s6 = backdropOnPress.bind(1) using preserved rSavedLocalEnv!
                asm.createClosure(s6, rSavedLocalEnv, backdropOnPressFnIdx)
                asm.getById(s7, s6, stringIds.getValue("bind"))
                asm.loadConstInt(s8, 1)
                asm.call2(s6, s7, s6, s8)

                // s7 = Pressable style object
                asm.newObject(s7)
                asm.loadConstString(s8, stringIds.getValue("row"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("flexDirection"))
                asm.loadConstString(s8, stringIds.getValue("center"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("alignItems"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("justifyContent"))
                asm.loadConstString(s8, stringIds.getValue("rgba(255, 255, 255, 0.12)"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("backgroundColor"))
                asm.loadConstInt(s8, 14)
                asm.putNewOwnById(s7, s8, stringIds.getValue("borderRadius"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("paddingHorizontal"))
                asm.loadConstInt(s8, 10)
                asm.putNewOwnById(s7, s8, stringIds.getValue("paddingVertical"))
                asm.loadConstInt(s8, 12)
                asm.putNewOwnById(s7, s8, stringIds.getValue("marginHorizontal"))
                asm.loadConstInt(s8, 8)
                asm.putNewOwnById(s7, s8, stringIds.getValue("marginBottom"))
                asm.putNewOwnById(s7, s8, stringIds.getValue("gap"))

                // s4 = Pressable props = { onPress: s6, style: s7, children: s5 }
                asm.newObject(s4)
                asm.putNewOwnById(s4, s6, onPressId)
                asm.putNewOwnById(s4, s7, stringIds.getValue("style"))
                asm.putNewOwnById(s4, s5, stringIds.getValue("children"))

                // s3 = jsxs(Pressable, s4)
                asm.getById(s5, s2, pressableId)
                asm.call3(s3, s1, rUndef, s5, s4)

                // Attach FlatListProps.ListHeaderComponent = s3
                asm.putNewOwnById(rFlatListProps, s3, stringIds.getValue("ListHeaderComponent"))
                asm.bind(lblResume)
            }

            val jmp = HbcDecoder.decodeJump(modalCode, cursor, modalCode.size)
            if (jmp != null) {
                asm.emitReboundJump(modalCode, cursor, jmp, jumpTargets.getValue(jmp.targetRelPc))
            } else {
                asm.emitRaw(modalCode, cursor, len)
            }
            if (cursor == createEnvPc) {
                asm.mov(rSavedLocalEnv, rLocalEnv)
            }
            if (cursor == getModEnvPc) {
                asm.mov(rSavedModEnv, rModEnv)
            }
            origEndToNewPc[cursor + len] = asm.pc
            cursor += len
        }
        jumpTargets[modalCode.size]?.let(asm::bind)
        origEndToNewPc[modalCode.size] = asm.pc

        val modalRes = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = modalFn,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(modalFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:FriendsFilterModal",
            exceptionHandlerMap = origToNewPc,
            exceptionHandlerEndMap = origEndToNewPc,
        )
        return RelocationResult(onPressRes.sites + modalRes.sites)
    }

    private fun patchBackdropOnPressForHistoryFilter(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.HistorySearchFilter,
    ): RelocationResult {
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "FriendsFilterModal.onPress", rejectStackTopCalls = true, code = origCode)
        require((orig.flags and FLAG_STRICT_MODE) != 0) {
            "FriendsFilterModal.onPress fn#${orig.index} must be strict mode for unboxed `this === 1` dispatch."
        }

        // Resolve env slot of setFriendFilterModalVisible dynamically from origCode's LoadFromEnvironment.
        var setVisibleSlot = -1
        var pos = 0
        while (pos < origCode.size) {
            val le = HbcDecoder.decodeLoadFromEnvironment(origCode, pos, origCode.size)
            if (le != null) {
                setVisibleSlot = le.slot
                break
            }
            pos += HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
        }
        require(setVisibleSlot >= 0) {
            "Could not resolve setFriendFilterModalVisible env slot in fn#${orig.index}."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = origMaxReg + 1
        val s1 = origMaxReg + 2
        val s2 = origMaxReg + 3
        val s3 = origMaxReg + 4
        val newFrameSize = maxOf(
            orig.frameSize,
            s3 + 1 + maxOf(CALL2_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FriendsFilterModal.onPress fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 180)
        val lblOrig = asm.createLabel("ffmOnPressOrig")

        // Strict mode: `this === 1` -> dismiss modal + emit "locket:open:history_filter".
        asm.loadParam(s0, 0)
        asm.loadConstInt(s1, 1)
        asm.jStrictNotEqual(s0, s1, lblOrig)

        asm.getEnvironment(s0, 0)
        asm.loadFromEnv(s1, s0, setVisibleSlot)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s2)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, s3)
        asm.call2(s0, s1, s2, s3)

        CommandChannelRewriter.emitVolumeBridgeSignal(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = s0,
            rTmp0 = s1,
            rTmp1 = s2,
            rTmp2 = s3,
            parts = listOf("locket", ":", "open", ":", "history", "_", "filter"),
        )
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s0)
        asm.ret(s0)

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:FriendsFilterModal.onPress",
            exceptionHandlerDelta = prefixLen,
        )
    }

    // =========================================================================
    // 2. BOOKMARKS / FAVORITES VAULT (#8)
    // =========================================================================

    fun applyBookmarksVault(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val overflowFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "",
            requiredStrings = listOf(
                "download_photo",
                "delete_photo",
                "report_photo",
                "androidBackgroundBlurEnabled",
                "isOwnMoment",
                "canShare",
            ),
        )
        require(!overflowFn.overflowed && (overflowFn.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "openHistoryOverflow fn#${overflowFn.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(overflowFn.codeOffset, overflowFn.codeSize)

        val momentId = stringIds.getValue("moment")
        val downloadPhotoId = stringIds.getValue("download_photo")
        val blurEnabledId = stringIds.getValue("androidBackgroundBlurEnabled")
        val flatId = stringIds.getValue("flat")

        // Dynamically resolve: rEnv & momentEnvSlot, saveOnPressFnIdx, insertOff (before blurEnabled), rActionGroups.
        var momentReg = -1
        var rEnv = -1
        var momentEnvSlot = -1
        var sawDownloadPhoto = false
        var saveOnPressFnIdx = -1
        var insertOff = -1
        var rActionGroups = -1

        val insnPcs = collectInsnPcs(origCode)
        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            val g = HbcDecoder.decodeGetById(origCode, pc, origCode.size)
            val se = HbcDecoder.decodeStoreEnv(origCode, pc)
            if (g != null && g.stringId == momentId && momentReg < 0) {
                momentReg = g.dstReg
            } else if (momentReg >= 0 && momentEnvSlot < 0 && se != null && se.valReg == momentReg) {
                rEnv = se.envReg
                momentEnvSlot = se.slot
            }

            if (readLoadConstStringId(origCode, pc, origCode.size) == downloadPhotoId) {
                sawDownloadPhoto = true
            } else if (sawDownloadPhoto && saveOnPressFnIdx < 0) {
                val cl = HbcDecoder.decodeCreateClosure(origCode, pc, origCode.size)
                if (cl != null) {
                    saveOnPressFnIdx = cl.funcIdx
                }
            }

            if (g != null && g.stringId == blurEnabledId && insertOff < 0) {
                require(i >= 1 && HbcDecoder.decodeLoadFromEnvironment(origCode, insnPcs[i - 1], origCode.size) != null) {
                    "Expected LoadFromEnvironment immediately before androidBackgroundBlurEnabled in fn#${overflowFn.index}."
                }
                insertOff = insnPcs[i - 1]
            } else if (insertOff > 0 && g != null && g.stringId == flatId && rActionGroups < 0) {
                rActionGroups = g.objReg
            }
        }

        require(rEnv >= 0 && momentEnvSlot >= 0 && saveOnPressFnIdx >= 0 && insertOff > 0 && rActionGroups >= 0) {
            "Could not resolve openHistoryOverflow anchors in fn#${overflowFn.index} " +
                "(rEnv=$rEnv, momentSlot=$momentEnvSlot, saveOnPress=$saveOnPressFnIdx, insertOff=$insertOff, actionGroups=$rActionGroups)."
        }

        // 1. Patch saveOnPress closure (fn#38435/38436) with strict-mode `this === 1` bookmark serializer.
        val saveOnPressRes = patchSaveOnPressForBookmark(
            doc = doc,
            stringIds = stringIds,
            orig = doc.readFunctionMeta(saveOnPressFnIdx),
            momentEnvSlot = momentEnvSlot,
            mutation = mutation,
        )

        // 2. Patch openHistoryOverflow preserving EXACT frameSize (24) using exception-aware dead low registers!
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, overflowFn)
        val dead = MomentSaveShareRewriter.findDeadLowRegisters(
            code = origCode,
            atPc = insertOff,
            frameSize = overflowFn.frameSize,
            exclude = setOf(rEnv, rActionGroups),
            count = 7,
            exceptionHandlers = excHandlers,
        )
        val maxSafeLocal = overflowFn.frameSize - CALL2_OUTGOING_SLOTS
        require(dead.all { it < maxSafeLocal }) {
            "openHistoryOverflow fn#${overflowFn.index} dead regs $dead violate Call2 headroom < $maxSafeLocal."
        }
        val (d0, d1, d2, d3, d4, d5, d6) = dead

        val stub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertOff,
            insertedBlock = stub,
            label = "${mutation.label}:openHistoryOverflow",
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertOff)

        val baseCache = maxOf(overflowFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 640)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblBmEnabled = asm.createLabel("bmOvEnabled")
        val lblHaveMap = asm.createLabel("bmOvHaveMap")
        val lblInitEmpty = asm.createLabel("bmOvInitEmpty")
        val lblStoreMap = asm.createLabel("bmOvStoreMap")
        val lblNotSaved = asm.createLabel("bmOvNotSaved")
        val lblAfterLabel = asm.createLabel("bmOvAfterLabel")
        val lblPushVault = asm.createLabel("bmOvPushVault")
        val lblCheckSearch = asm.createLabel("bmOvCheckSearch")
        val lblSearchEnabled = asm.createLabel("bmOvSearchEnabled")
        val lblCommitGroup = asm.createLabel("bmOvCommitGroup")
        val lblResume = asm.createLabel("bmOvResume")

        val configKeyId = stringIds.getValue(mutation.configKey)
        val uidMapKeyId = stringIds.getValue(mutation.uidMapKey)
        val searchConfigId = stringIds.getValue(mutation.searchConfigKey)
        val stringWordId = stringIds.getValue("string")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")

        // Keep d6 live across the entire trampoline as `customGroup = []` (frameSize MUST stay 24!).
        asm.newArray(d6, 0)

        // 1. BOOKMARKS_VAULT active check -> [Bookmark/Saved, Bookmarks]
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = d0,
            r1 = d1,
            r2 = d2,
            configKeyId = configKeyId,
            onTrue = lblBmEnabled,
            onFalse = lblCheckSearch,
        )

        asm.bind(lblBmEnabled)
        // Reload globalThis explicitly (d0 is scratch on cold path).
        asm.getGlobalObject(d0)
        asm.loadConstString(d2, uidMapKeyId)
        asm.getByVal(d3, d0, d2) // d3 = globalThis["bookmarks"]
        asm.jmpTrue(d3, lblHaveMap)

        // Lazy cold-start hydration from RNFBConfigModule["bookmarks"].
        asm.getByVal(d4, d1, d2)
        asm.jmpFalse(d4, lblInitEmpty)
        asm.typeOf(d5, d4)
        asm.loadConstString(d0, stringWordId)
        asm.jStrictNotEqual(d5, d0, lblInitEmpty)
        val parseHandler = asm.emitSafeJsonParse(
            rDst = d3,
            rInput = d4,
            rTmp0 = d0,
            rTmp1 = d5,
            jsonStrId = jsonId,
            parseStrId = parseId,
            onError = lblInitEmpty,
        )
        asm.jmpTrue(d3, lblStoreMap)

        asm.bind(lblInitEmpty)
        asm.newObject(d3)

        asm.bind(lblStoreMap)
        asm.getGlobalObject(d0)
        asm.loadConstString(d2, uidMapKeyId)
        asm.putByVal(d0, d2, d3)

        // 1a. Bookmark / Saved item (if curMoment?.canonical_uid exists).
        asm.bind(lblHaveMap)
        asm.loadFromEnv(d4, rEnv, momentEnvSlot)
        asm.jmpFalse(d4, lblPushVault)
        asm.getById(d4, d4, stringIds.getValue("canonical_uid"))
        asm.jmpFalse(d4, lblPushVault)
        asm.getByVal(d4, d3, d4) // d4 = truthy if bookmarked

        asm.newObject(d5)
        asm.loadConstString(d2, stringIds.getValue("bookmark"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("id"))

        asm.jmpFalse(d4, lblNotSaved)
        // Bookmarked: label = "Save" + "d" = "Saved", icon = "ic_gold_heart"
        asm.loadConstString(d0, stringIds.getValue("Save"))
        asm.loadConstString(d1, stringIds.getValue("d"))
        asm.add(d0, d0, d1)
        asm.loadConstString(d2, stringIds.getValue("ic_gold_heart"))
        asm.jmp(lblAfterLabel)

        asm.bind(lblNotSaved)
        // Not bookmarked: label = "B" + "bookmark".slice(1) = "Bookmark", icon = "ic_heart_outline"
        asm.loadConstString(d0, stringIds.getValue("bookmark"))
        asm.getById(d1, d0, stringIds.getValue("slice"))
        asm.loadConstInt(d3, 1)
        asm.call2(d0, d1, d0, d3) // "ookmark"
        asm.loadConstString(d1, stringIds.getValue("B"))
        asm.add(d0, d1, d0) // "Bookmark"
        asm.loadConstString(d2, stringIds.getValue("ic_heart_outline"))

        asm.bind(lblAfterLabel)
        asm.putNewOwnById(d5, d0, stringIds.getValue("label"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("icon"))

        // onPress = saveOnPress.bind(1)
        asm.createClosure(d2, rEnv, saveOnPressFnIdx)
        asm.getById(d0, d2, stringIds.getValue("bind"))
        asm.loadConstInt(d1, 1)
        asm.call2(d2, d0, d2, d1)
        asm.putNewOwnById(d5, d2, stringIds.getValue("onPress"))

        // customGroup.push(d5)
        asm.getById(d0, d6, stringIds.getValue("push"))
        asm.call2(d1, d0, d6, d5)

        // 1b. Bookmarks Vault item: { id: "bookmarks", label: "Bookmarks", icon: "ic_heart", onPress: saveOnPress.bind(2) }
        asm.bind(lblPushVault)
        asm.newObject(d5)
        asm.loadConstString(d2, stringIds.getValue("bookmarks"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("id"))
        asm.getById(d0, d2, stringIds.getValue("slice"))
        asm.loadConstInt(d1, 1)
        asm.call2(d0, d0, d2, d1) // "ookmarks"
        asm.loadConstString(d1, stringIds.getValue("B"))
        asm.add(d0, d1, d0) // "Bookmarks"
        asm.putNewOwnById(d5, d0, stringIds.getValue("label"))
        asm.loadConstString(d2, stringIds.getValue("ic_heart"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("icon"))
        asm.createClosure(d2, rEnv, saveOnPressFnIdx)
        asm.getById(d0, d2, stringIds.getValue("bind"))
        asm.loadConstInt(d1, 2)
        asm.call2(d2, d0, d2, d1)
        asm.putNewOwnById(d5, d2, stringIds.getValue("onPress"))
        asm.getById(d0, d6, stringIds.getValue("push"))
        asm.call2(d1, d0, d6, d5)

        // 2. HISTORY_SEARCH_FILTER active check -> [Search]
        asm.bind(lblCheckSearch)
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = d0,
            r1 = d1,
            r2 = d2,
            configKeyId = searchConfigId,
            onTrue = lblSearchEnabled,
            onFalse = lblCommitGroup,
        )

        asm.bind(lblSearchEnabled)
        asm.newObject(d5)
        asm.loadConstString(d2, stringIds.getValue("Search"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("id"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("label"))
        asm.loadConstString(d2, stringIds.getValue("ic_search"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("icon"))
        asm.createClosure(d2, rEnv, saveOnPressFnIdx)
        asm.getById(d0, d2, stringIds.getValue("bind"))
        asm.loadConstInt(d1, 3)
        asm.call2(d2, d0, d2, d1)
        asm.putNewOwnById(d5, d2, stringIds.getValue("onPress"))
        asm.getById(d0, d6, stringIds.getValue("push"))
        asm.call2(d1, d0, d6, d5)

        // 3. Only append separate trailing Custom group when customGroup.length > 0.
        asm.bind(lblCommitGroup)
        asm.getById(d0, d6, stringIds.getValue("length"))
        asm.jmpFalse(d0, lblResume)
        asm.loadConstString(d0, stringIds.getValue("Custom"))
        asm.putNewOwnById(d6, d0, stringIds.getValue("title"))
        asm.getById(d0, rActionGroups, stringIds.getValue("push"))
        asm.jmpFalse(d0, lblResume)
        asm.call2(d1, d0, rActionGroups, d6)

        asm.bind(lblResume)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

        val remapped = HbcRelocator.remapExceptionHandlers(
            doc,
            overflowFn,
            origToNewPc = inserted.origToNewPc,
            origEndToNewPc = inserted.origEndToNewPc,
        )
        val overflowRes = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = overflowFn,
            newCode = finalCode,
            newFrameSize = overflowFn.frameSize, // MUST stay 24 for CallBuiltin stackTop=true!
            newHighestReadCacheIndex = maxOf(overflowFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:openHistoryOverflow",
            explicitExceptionHandlers = remapped + listOf(parseHandler),
        )
        val blurMapperRes = patchOverflowBlurGroupMapper(doc, stringIds, origCode, insertOff, mutation)
        val actionsSaveRes = patchActionsSaveCustomDispatcher(doc, stringIds, mutation)
        val tileGridRes = patchHistoryShareSheetTileGrid(doc, stringIds, mutation)
        val fasHeaderRes = patchFloatingActionSheetGroupHeader(doc, stringIds, mutation)
        return RelocationResult(
            saveOnPressRes.sites + overflowRes.sites + blurMapperRes.sites +
                actionsSaveRes.sites + tileGridRes.sites + fasHeaderRes.sites,
        )
    }

    private fun emitCustomActionDispatcherPrefix(
        asm: HbcAssembler,
        stringIds: Map<String, Int>,
        momentFromParam1: Boolean,
        momentEnvSlot: Int,
        s0: Int,
        s1: Int,
        s2: Int,
        s3: Int,
        s4: Int,
        s5: Int,
        s6: Int,
        s7: Int,
        lblOrig: HbcAssembler.Label,
    ) {
        val lblCheck2 = asm.createLabel("customActCheck2")
        val lblCheck3 = asm.createLabel("customActCheck3")
        val lblRet = asm.createLabel("customActRet")

        // Strict mode: `this === 1` -> serialize moment & emit "locket:bookmark:" + json.
        asm.loadParam(s0, 0)
        asm.loadConstInt(s1, 1)
        asm.jStrictNotEqual(s0, s1, lblCheck2)

        if (momentFromParam1) {
            asm.loadParam(s0, 1)
        } else {
            asm.getEnvironment(s0, 0)
            asm.loadFromEnv(s0, s0, momentEnvSlot)
        }
        asm.jmpFalse(s0, lblRet)

        asm.newObject(s1)
        val fields = listOf(
            "canonical_uid",
            "user",
            "thumbnail_url",
            "video_url",
            "caption",
            "date",
            "group_id",
            "overlays",
        )
        for (field in fields) {
            val fid = stringIds.getValue(field)
            asm.getById(s2, s0, fid)
            asm.putNewOwnById(s1, s2, fid)
        }

        asm.getGlobalObject(s3)
        asm.getById(s4, s3, stringIds.getValue("JSON"))
        asm.jmpFalse(s4, lblRet)
        asm.getById(s5, s4, stringIds.getValue("stringify"))
        asm.jmpFalse(s5, lblRet)
        asm.call2(s2, s5, s4, s1)
        asm.jmpFalse(s2, lblRet)

        asm.loadConstString(s3, stringIds.getValue("bookmark"))
        CommandChannelRewriter.emitVolumeBridgeTaggedPayload(
            asm = asm,
            stringIds = stringIds,
            rTagStr = s3,
            rPayloadStr = s2,
            rMod = s4,
            rTmp0 = s5,
            rTmp1 = s6,
            rTmp2 = s7,
        )
        asm.jmp(lblRet)

        // Strict mode: `this === 2` -> emit "locket:open:bookmarks".
        asm.bind(lblCheck2)
        asm.loadConstInt(s1, 2)
        asm.jStrictNotEqual(s0, s1, lblCheck3)
        asm.loadConstString(s3, stringIds.getValue("open"))
        asm.loadConstString(s2, stringIds.getValue("bookmarks"))
        CommandChannelRewriter.emitVolumeBridgeTaggedPayload(
            asm = asm,
            stringIds = stringIds,
            rTagStr = s3,
            rPayloadStr = s2,
            rMod = s4,
            rTmp0 = s5,
            rTmp1 = s6,
            rTmp2 = s7,
        )
        asm.jmp(lblRet)

        // Strict mode: `this === 3` -> emit "locket:open:history_filter".
        asm.bind(lblCheck3)
        asm.loadConstInt(s1, 3)
        asm.jStrictNotEqual(s0, s1, lblOrig)
        asm.loadConstString(s3, stringIds.getValue("open"))
        asm.loadConstString(s2, stringIds.getValue("history"))
        asm.loadConstString(s1, stringIds.getValue("_"))
        asm.add(s2, s2, s1)
        asm.loadConstString(s1, stringIds.getValue("filter"))
        asm.add(s2, s2, s1)
        CommandChannelRewriter.emitVolumeBridgeTaggedPayload(
            asm = asm,
            stringIds = stringIds,
            rTagStr = s3,
            rPayloadStr = s2,
            rMod = s4,
            rTmp0 = s5,
            rTmp1 = s6,
            rTmp2 = s7,
        )

        asm.bind(lblRet)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s0)
        asm.ret(s0)
    }

    private fun patchSaveOnPressForBookmark(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        momentEnvSlot: Int,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "openHistoryOverflow.saveOnPress", rejectStackTopCalls = true, code = origCode)
        require((orig.flags and FLAG_STRICT_MODE) != 0) {
            "openHistoryOverflow.saveOnPress fn#${orig.index} must be strict mode for unboxed `this === 1/2/3` dispatch."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = origMaxReg + 1
        val s1 = origMaxReg + 2
        val s2 = origMaxReg + 3
        val s3 = origMaxReg + 4
        val s4 = origMaxReg + 5
        val s5 = origMaxReg + 6
        val s6 = origMaxReg + 7
        val s7 = origMaxReg + 8
        val newFrameSize = maxOf(
            orig.frameSize,
            s7 + 1 + maxOf(CALL2_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "openHistoryOverflow.saveOnPress fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 360)
        val lblOrig = asm.createLabel("bmSaveOrig")

        emitCustomActionDispatcherPrefix(
            asm = asm,
            stringIds = stringIds,
            momentFromParam1 = false,
            momentEnvSlot = momentEnvSlot,
            s0 = s0,
            s1 = s1,
            s2 = s2,
            s3 = s3,
            s4 = s4,
            s5 = s5,
            s6 = s6,
            s7 = s7,
            lblOrig = lblOrig,
        )

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:bookmarkOnPress",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchActionsSaveCustomDispatcher(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val saveId = stringIds.getValue("save")
        val shareToAppId = stringIds.getValue("shareToApp")
        val confirmDeleteId = stringIds.getValue("confirmDelete")
        val confirmReportId = stringIds.getValue("confirmReport")

        val matches = mutableListOf<Int>()
        for (i in 0 until doc.functionCount) {
            val f = doc.readFunctionMeta(i)
            if (f.overflowed || f.codeSize > 1000) continue
            val cc = doc.copySlice(f.codeOffset, f.codeSize)
            val pcs = collectInsnPcs(cc)
            var hasShareToApp = false
            var hasSave = false
            var hasDelete = false
            var hasReport = false
            var lastCl = -1
            var saveFnIdx = -1
            for (pc in pcs) {
                val cl = HbcDecoder.decodeCreateClosure(cc, pc, cc.size)
                if (cl != null) lastCl = cl.funcIdx
                val pno = HbcDecoder.decodePutNewOwnById(cc, pc, cc.size) ?: continue
                when (pno.stringId) {
                    shareToAppId -> hasShareToApp = true
                    saveId -> {
                        hasSave = true
                        if (lastCl >= 0) saveFnIdx = lastCl
                    }
                    confirmDeleteId -> hasDelete = true
                    confirmReportId -> hasReport = true
                }
            }
            if (hasShareToApp && hasSave && hasDelete && hasReport && saveFnIdx >= 0) {
                matches.add(saveFnIdx)
            }
        }
        require(matches.size == 1) {
            "Expected 1 unique actions.save target via {shareToApp,save,confirmDelete,confirmReport}, found ${matches.size}."
        }
        val orig = doc.readFunctionMeta(matches.single())
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        requireSmallMutableFn(orig, "actions.save", rejectStackTopCalls = true, code = origCode)
        require((orig.flags and FLAG_STRICT_MODE) != 0 && orig.paramCount >= 2) {
            "actions.save fn#${orig.index} must be strict mode with >= 2 params (flags=0x${orig.flags.toString(16)}, p=${orig.paramCount})."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = origMaxReg + 1
        val s1 = origMaxReg + 2
        val s2 = origMaxReg + 3
        val s3 = origMaxReg + 4
        val s4 = origMaxReg + 5
        val s5 = origMaxReg + 6
        val s6 = origMaxReg + 7
        val s7 = origMaxReg + 8
        val newFrameSize = maxOf(
            orig.frameSize,
            s7 + 1 + maxOf(CALL2_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "actions.save fn#${orig.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 360)
        val lblOrig = asm.createLabel("actSaveOrig")

        emitCustomActionDispatcherPrefix(
            asm = asm,
            stringIds = stringIds,
            momentFromParam1 = true,
            momentEnvSlot = -1,
            s0 = s0,
            s1 = s1,
            s2 = s2,
            s3 = s3,
            s4 = s4,
            s5 = s5,
            s6 = s6,
            s7 = s7,
            lblOrig = lblOrig,
        )

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:actionsSave",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchHistoryShareSheetTileGrid(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val tileGridFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "TileGrid",
            requiredStrings = listOf("tiles", "onTilePress", "paddingBottom"),
        )
        val hssFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "HistoryShareSheet",
            requiredStrings = listOf("useCurrentHistoryMoment", "useHistoryMomentActions"),
        )
        val getTilesFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getTiles",
            requiredStrings = listOf("save"),
        )
        val origCode = doc.copySlice(tileGridFn.codeOffset, tileGridFn.codeSize)
        requireSmallMutableFn(tileGridFn, "HistoryShareSheet.TileGrid", rejectStackTopCalls = true, code = origCode)

        val hssCode = doc.copySlice(hssFn.codeOffset, hssFn.codeSize)
        val getTilesCode = doc.copySlice(getTilesFn.codeOffset, getTilesFn.codeSize)

        // Locate TileGrid.tileMapper to resolve ShareSheetTile env0 slot.
        val shareSheetTileId = stringIds.getValue("ShareSheetTile")
        var tileMapperCode: ByteArray? = null
        for (rowMapperIdx in collectClosures(origCode)) {
            val rmMeta = doc.readFunctionMeta(rowMapperIdx)
            val rmCode = doc.copySlice(rmMeta.codeOffset, rmMeta.codeSize)
            for (tmIdx in collectClosures(rmCode)) {
                val tmMeta = doc.readFunctionMeta(tmIdx)
                val tmCode = doc.copySlice(tmMeta.codeOffset, tmMeta.codeSize)
                if (collectInsnPcs(tmCode).any { HbcDecoder.decodeGetById(tmCode, it, tmCode.size)?.stringId == shareSheetTileId }) {
                    tileMapperCode = tmCode
                    break
                }
            }
            if (tileMapperCode != null) break
        }
        val resolvedTileMapperCode = requireNotNull(tileMapperCode) {
            "Could not locate TileGrid tileMapper closure referencing ShareSheetTile."
        }

        // Resolve env0 module slots dynamically across 1.247.1 / 1.247.2 / 1.247.3.
        val viewModSlot = findEnvSlotBeforeGetById(origCode, 0, stringIds.getValue("View"))
        val jsxModSlot = findEnvSlotBeforeGetById(origCode, 0, stringIds.getValue("jsx"))
        val stylesSlot = findEnvSlotBeforeGetById(origCode, 0, stringIds.getValue("grid"))
        val useCurrentMomentSlot = findEnvSlotBeforeGetById(hssCode, 0, stringIds.getValue("useCurrentHistoryMoment"))
        val useActionsSlot = findEnvSlotBeforeGetById(hssCode, 0, stringIds.getValue("useHistoryMomentActions"))
        val blurEnabledSlot = findEnvSlotBeforeGetById(hssCode, 0, stringIds.getValue("androidBackgroundBlurEnabled"))
        val frostedSlot = findEnvSlotBeforeGetById(hssCode, 0, stringIds.getValue("FrostedSurface"))
        val actionIconSlot = findEnvSlotBeforeGetById(getTilesCode, 0, stringIds.getValue("ShareSheetActionIcon"))
        val shareSheetTileSlot = findEnvSlotBeforeGetById(resolvedTileMapperCode, 2, shareSheetTileId)
            .let { if (it >= 0) it else findEnvSlotBeforeGetById(resolvedTileMapperCode, 1, shareSheetTileId) }
        require(
            viewModSlot >= 0 && jsxModSlot >= 0 && stylesSlot >= 0 &&
                useCurrentMomentSlot >= 0 && useActionsSlot >= 0 &&
                blurEnabledSlot >= 0 && frostedSlot >= 0 &&
                actionIconSlot >= 0 && shareSheetTileSlot >= 0,
        ) {
            "Could not resolve TileGrid env0 slots " +
                "(view=$viewModSlot, jsx=$jsxModSlot, styles=$stylesSlot, curMom=$useCurrentMomentSlot, " +
                "actions=$useActionsSlot, blur=$blurEnabledSlot, frosted=$frostedSlot, " +
                "actionIcon=$actionIconSlot, tile=$shareSheetTileSlot)."
        }

        // Resolve TileGrid internal registers & insertion anchors:
        //   entryInsertOff: immediately after `GetEnvironment rModEnv, 0` (for unconditional React hooks)
        //   rowsInsertOff: immediately after `rows.map(...)` Call2 storing `rRowsArray` (before React Compiler cache check)
        val pcs = collectInsnPcs(origCode)
        var rProps = -1
        var rModEnv = -1
        var entryInsertOff = -1
        var rRowsArray = -1
        var childrenPutPc = -1
        val childrenId = stringIds.getValue("children")
        for (i in pcs.indices) {
            val pc = pcs[i]
            val op = origCode[pc]
            if (op == OP_LOAD_PARAM && (origCode[pc + 2].toInt() and 0xFF) == 1 && rProps < 0) {
                rProps = origCode[pc + 1].toInt() and 0xFF
            }
            if (op == OP_GET_ENVIRONMENT && (origCode[pc + 2].toInt() and 0xFF) == 0 && rModEnv < 0) {
                rModEnv = origCode[pc + 1].toInt() and 0xFF
                if (i + 1 < pcs.size) entryInsertOff = pcs[i + 1]
            }
            val pno = HbcDecoder.decodePutNewOwnById(origCode, pc, origCode.size)
            if (pno != null && pno.stringId == childrenId) {
                rRowsArray = pno.valReg
                childrenPutPc = pc
            }
        }
        require(rProps >= 0 && rModEnv >= 0 && entryInsertOff > 0 && rRowsArray >= 0 && childrenPutPc > entryInsertOff) {
            "Could not resolve TileGrid registers (rProps=$rProps, rModEnv=$rModEnv, entryOff=$entryInsertOff, rRows=$rRowsArray, childrenPc=$childrenPutPc)."
        }
        var rowsInsertOff = -1
        for (i in pcs.indices) {
            val pc = pcs[i]
            if (pc >= childrenPutPc) break
            if (origCode[pc] == OP_CALL2 && (origCode[pc + 1].toInt() and 0xFF) == rRowsArray && i + 1 < pcs.size) {
                rowsInsertOff = pcs[i + 1]
            }
        }
        require(rowsInsertOff > entryInsertOff) {
            "Could not locate rows.map() Call2 writing r$rRowsArray in TileGrid fn#${tileGridFn.index}."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val hMoment = origMaxReg + 1
        val hActions = origMaxReg + 2
        val hOnTilePress = origMaxReg + 3
        val hCustomEls = origMaxReg + 4
        val hBlurBg = origMaxReg + 5
        val hJsx = origMaxReg + 6
        val hActionIcon = origMaxReg + 7
        val hTileComp = origMaxReg + 8
        val t0 = origMaxReg + 9
        val t1 = origMaxReg + 10
        val t2 = origMaxReg + 11
        val t3 = origMaxReg + 12
        val t4 = origMaxReg + 13
        val t5 = origMaxReg + 14
        val t6 = origMaxReg + 15
        val t7 = origMaxReg + 16
        val newFrameSize = maxOf(
            tileGridFn.frameSize,
            t7 + 1 + maxOf(CALL4_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "TileGrid fn#${tileGridFn.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val stub1 = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val stub2 = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = insertMultipleAndAdjustJumps(
            origCode = origCode,
            insertions = listOf(
                InsertionSite(entryInsertOff, stub1),
                InsertionSite(rowsInsertOff, stub2),
            ),
            label = "${mutation.label}:TileGrid",
        )
        val body = inserted.code
        val stub1Off = inserted.insertedAtPc.getValue(entryInsertOff)
        val stub2Off = inserted.insertedAtPc.getValue(rowsInsertOff)
        val resume1Pc = inserted.origToNewPc.getValue(entryInsertOff)
        val resume2Pc = inserted.origToNewPc.getValue(rowsInsertOff)

        val baseCache = maxOf(tileGridFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 1400)
        asm.emitRaw(body)

        // ---- Trampoline 1: Unconditional React Hooks (strictly obeys Rules of Hooks) ----
        val tramp1Pc = asm.pc
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t0)
        asm.loadFromEnv(t1, rModEnv, useCurrentMomentSlot)
        asm.getById(t1, t1, stringIds.getValue("useCurrentHistoryMoment"))
        asm.call1(hMoment, t1, t0)

        asm.loadFromEnv(t1, rModEnv, useActionsSlot)
        asm.getById(t1, t1, stringIds.getValue("useHistoryMomentActions"))
        asm.call1(hActions, t1, t0)

        asm.getById(hOnTilePress, rProps, stringIds.getValue("onTilePress"))

        val back1Off = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resume1Pc - back1Off)

        // ---- Trampoline 2: Sorted CUSTOM category appended onto rRowsArray ----
        val tramp2Pc = asm.pc
        val lblAfterBlur = asm.createLabel("tgAfterBlur")
        val lblBmEnabled = asm.createLabel("tgBmEnabled")
        val lblBmHaveMap = asm.createLabel("tgBmHaveMap")
        val lblBmInitEmpty = asm.createLabel("tgBmInitEmpty")
        val lblBmStoreMap = asm.createLabel("tgBmStoreMap")
        val lblBmNotSaved = asm.createLabel("tgBmNotSaved")
        val lblBmBuildTile = asm.createLabel("tgBmBuildTile")
        val lblBmVaultTile = asm.createLabel("tgBmVaultTile")
        val lblCheckSearch = asm.createLabel("tgCheckSearch")
        val lblSearchEnabled = asm.createLabel("tgSearchEnabled")
        val lblEmitCategory = asm.createLabel("tgEmitCategory")
        val lblResume2 = asm.createLabel("tgResume2")

        // Guard: require hActions?.save and hOnTilePress
        asm.jmpFalse(hActions, lblResume2)
        asm.getById(t0, hActions, stringIds.getValue("save"))
        asm.jmpFalse(t0, lblResume2)
        asm.jmpFalse(hOnTilePress, lblResume2)

        // Load jsx, ShareSheetActionIcon, ShareSheetTile, and optional strong FrostedSurface blur backdrop.
        asm.loadFromEnv(t0, rModEnv, jsxModSlot)
        asm.getById(hJsx, t0, stringIds.getValue("jsx"))
        asm.loadFromEnv(t0, rModEnv, actionIconSlot)
        asm.getById(hActionIcon, t0, stringIds.getValue("ShareSheetActionIcon"))
        asm.loadFromEnv(t0, rModEnv, shareSheetTileSlot)
        asm.getById(hTileComp, t0, stringIds.getValue("ShareSheetTile"))

        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, hBlurBg)
        asm.loadFromEnv(t0, rModEnv, blurEnabledSlot)
        asm.getById(t0, t0, stringIds.getValue("androidBackgroundBlurEnabled"))
        asm.call1(t1, t0, hBlurBg)
        asm.jmpFalse(t1, lblAfterBlur)
        asm.loadFromEnv(t0, rModEnv, frostedSlot)
        asm.getById(t0, t0, stringIds.getValue("FrostedSurface"))
        asm.newObject(t1)
        asm.loadConstString(t2, stringIds.getValue("strong"))
        asm.putNewOwnById(t1, t2, stringIds.getValue("variant"))
        asm.call3(hBlurBg, hJsx, hBlurBg, t0, t1)

        asm.bind(lblAfterBlur)
        asm.newArray(hCustomEls, 0)

        // Helper emitter: pushes a <ShareSheetTile> built from (rKey, rLabel, rIconName, rTintHex, actionCode, pos) onto hCustomEls.
        fun emitPushCustomTile(
            rKey: Int,
            rLabel: Int,
            rIconName: Int,
            rTintHex: Int,
            actionCode: Int,
            pos: Int,
            rScr0: Int,
            rScr1: Int,
            rScr2: Int,
            rScr3: Int,
        ) {
            // rScr0 = tileObj = { key, label, onPress: hActions.save.bind(actionCode) }
            asm.newObject(rScr0)
            asm.putNewOwnById(rScr0, rKey, stringIds.getValue("key"))
            asm.putNewOwnById(rScr0, rLabel, stringIds.getValue("label"))
            asm.getById(rScr1, hActions, stringIds.getValue("save"))
            asm.getById(rScr2, rScr1, stringIds.getValue("bind"))
            asm.loadConstInt(rScr3, actionCode)
            asm.call2(rScr1, rScr2, rScr1, rScr3)
            asm.putNewOwnById(rScr0, rScr1, stringIds.getValue("onPress"))

            // rScr1 = iconEl = jsx(hActionIcon, { icon, tintColor, background: hBlurBg })
            asm.newObject(rScr1)
            asm.putNewOwnById(rScr1, rIconName, stringIds.getValue("icon"))
            asm.putNewOwnById(rScr1, rTintHex, stringIds.getValue("tintColor"))
            asm.putNewOwnById(rScr1, hBlurBg, stringIds.getValue("background"))
            asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, rScr2)
            asm.call3(rScr1, hJsx, rScr2, hActionIcon, rScr1)

            // rScr0 = boundOnPress = hOnTilePress.bind(undefined, tileObj, pos)
            asm.getById(rScr2, hOnTilePress, stringIds.getValue("bind"))
            asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, rScr3)
            // Use rIconName (dead after iconEl) to hold pos
            asm.loadConstInt(rIconName, pos)
            asm.call4(rScr0, rScr2, hOnTilePress, rScr3, rScr0, rIconName)

            // rScr2 = tileProps = { label, onPress: boundOnPress, children: iconEl }
            asm.newObject(rScr2)
            asm.putNewOwnById(rScr2, rLabel, stringIds.getValue("label"))
            asm.putNewOwnById(rScr2, rScr0, stringIds.getValue("onPress"))
            asm.putNewOwnById(rScr2, rScr1, stringIds.getValue("children"))

            // rScr0 = jsx(hTileComp, tileProps, rKey)
            asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, rScr3)
            asm.call4(rScr0, hJsx, rScr3, hTileComp, rScr2, rKey)

            // hCustomEls.push(rScr0)
            asm.getById(rScr1, hCustomEls, stringIds.getValue("push"))
            asm.call2(rScr2, rScr1, hCustomEls, rScr0)
        }

        // 1. BOOKMARKS_VAULT active check -> Tile 1 (Bookmark / Saved) + Tile 2 (Bookmarks Vault)
        val bmConfigId = stringIds.getValue(mutation.configKey)
        val uidMapKeyId = stringIds.getValue(mutation.uidMapKey)
        val searchConfigId = stringIds.getValue(mutation.searchConfigKey)
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = t0,
            r1 = t1,
            r2 = t2,
            configKeyId = bmConfigId,
            onTrue = lblBmEnabled,
            onFalse = lblCheckSearch,
        )

        asm.bind(lblBmEnabled)
        // Reload globalThis explicitly (t0 is scratch on cold path; t1 holds RNFBConfigModule constants).
        asm.getGlobalObject(t0)
        asm.loadConstString(t2, uidMapKeyId)
        asm.getByVal(t3, t0, t2) // t3 = globalThis["bookmarks"]
        asm.jmpTrue(t3, lblBmHaveMap)

        asm.getByVal(t4, t1, t2)
        asm.jmpFalse(t4, lblBmInitEmpty)
        asm.typeOf(t5, t4)
        asm.loadConstString(t6, stringIds.getValue("string"))
        asm.jStrictNotEqual(t5, t6, lblBmInitEmpty)
        val tgParseHandler = asm.emitSafeJsonParse(
            rDst = t3,
            rInput = t4,
            rTmp0 = t5,
            rTmp1 = t6,
            jsonStrId = stringIds.getValue("JSON"),
            parseStrId = stringIds.getValue("parse"),
            onError = lblBmInitEmpty,
        )
        asm.jmpTrue(t3, lblBmStoreMap)

        asm.bind(lblBmInitEmpty)
        asm.newObject(t3)

        asm.bind(lblBmStoreMap)
        asm.getGlobalObject(t0)
        asm.loadConstString(t2, uidMapKeyId)
        asm.putByVal(t0, t2, t3)

        // Tile 1: Bookmark / Saved (only if currentMoment?.moment?.canonical_uid exists)
        asm.bind(lblBmHaveMap)
        asm.jmpFalse(hMoment, lblBmVaultTile)
        asm.getById(t4, hMoment, stringIds.getValue("moment"))
        asm.jmpFalse(t4, lblBmVaultTile)
        asm.getById(t4, t4, stringIds.getValue("canonical_uid"))
        asm.jmpFalse(t4, lblBmVaultTile)
        asm.getByVal(t4, t3, t4) // truthy if bookmarked

        asm.loadConstString(t0, stringIds.getValue("bookmark")) // key = "bookmark"
        asm.jmpFalse(t4, lblBmNotSaved)
        // Bookmarked -> label = "Saved", icon = "ic_gold_heart", tint = "#FFD700"
        asm.loadConstString(t1, stringIds.getValue("Save"))
        asm.loadConstString(t2, stringIds.getValue("d"))
        asm.add(t1, t1, t2)
        asm.loadConstString(t2, stringIds.getValue("ic_gold_heart"))
        asm.loadConstString(t3, stringIds.getValue("#FFD700"))
        asm.jmp(lblBmBuildTile)

        asm.bind(lblBmNotSaved)
        // Not bookmarked -> label = "Bookmark", icon = "ic_heart_outline", tint = "#FFFFFF"
        asm.loadConstString(t1, stringIds.getValue("bookmark"))
        asm.getById(t2, t1, stringIds.getValue("slice"))
        asm.loadConstInt(t3, 1)
        asm.call2(t1, t2, t1, t3)
        asm.loadConstString(t2, stringIds.getValue("B"))
        asm.add(t1, t2, t1)
        asm.loadConstString(t2, stringIds.getValue("ic_heart_outline"))
        asm.loadConstString(t3, stringIds.getValue("#FFFFFF"))

        asm.bind(lblBmBuildTile)
        emitPushCustomTile(
            rKey = t0,
            rLabel = t1,
            rIconName = t2,
            rTintHex = t3,
            actionCode = 1,
            pos = 99,
            rScr0 = t4,
            rScr1 = t5,
            rScr2 = t6,
            rScr3 = t7,
        )

        // Tile 2: Bookmarks Vault shortcut -> label = "B" + "bookmarks".slice(1) = "Bookmarks", icon = "ic_heart"
        asm.bind(lblBmVaultTile)
        asm.loadConstString(t0, stringIds.getValue("bookmarks")) // key = "bookmarks"
        asm.getById(t2, t0, stringIds.getValue("slice"))
        asm.loadConstInt(t3, 1)
        asm.call2(t1, t2, t0, t3)
        asm.loadConstString(t2, stringIds.getValue("B"))
        asm.add(t1, t2, t1) // "Bookmarks"
        asm.loadConstString(t2, stringIds.getValue("ic_heart"))
        asm.loadConstString(t3, stringIds.getValue("#FFFFFF"))
        emitPushCustomTile(
            rKey = t0,
            rLabel = t1,
            rIconName = t2,
            rTintHex = t3,
            actionCode = 2,
            pos = 100,
            rScr0 = t4,
            rScr1 = t5,
            rScr2 = t6,
            rScr3 = t7,
        )

        // 2. HISTORY_SEARCH_FILTER active check -> Tile 3 (Search)
        asm.bind(lblCheckSearch)
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = t0,
            r1 = t1,
            r2 = t2,
            configKeyId = searchConfigId,
            onTrue = lblSearchEnabled,
            onFalse = lblEmitCategory,
        )

        asm.bind(lblSearchEnabled)
        asm.loadConstString(t0, stringIds.getValue("Search"))
        asm.mov(t1, t0)
        asm.loadConstString(t2, stringIds.getValue("ic_search"))
        asm.loadConstString(t3, stringIds.getValue("#FFFFFF"))
        emitPushCustomTile(
            rKey = t0,
            rLabel = t1,
            rIconName = t2,
            rTintHex = t3,
            actionCode = 3,
            pos = 101,
            rScr0 = t4,
            rScr1 = t5,
            rScr2 = t6,
            rScr3 = t7,
        )

        // 3. Emit CUSTOM category as a single <View key="Custom"> wrapper containing [divider, header, row]
        // ONLY when hCustomEls.length > 0, so styles.grid (gap: 16) does not insert 16px gaps above and below
        // the "Custom" header text. Clone rRowsArray via slice() first so React Compiler memo slots are never mutated in place.
        asm.bind(lblEmitCategory)
        asm.getById(t0, hCustomEls, stringIds.getValue("length"))
        asm.jmpFalse(t0, lblResume2)

        asm.loadFromEnv(t0, rModEnv, viewModSlot)
        asm.getById(t1, t0, stringIds.getValue("View"))
        asm.getById(t2, t0, stringIds.getValue("Text"))
        asm.loadFromEnv(t3, rModEnv, stylesSlot)
        asm.getById(t3, t3, stringIds.getValue("row"))
        asm.newArray(t7, 3)

        // 3a. wrapperKids[0] = Divider <View style={{ height: 1, backgroundColor: "rgba(255, 255, 255, 0.12)", marginHorizontal: 16, marginTop: 4 }} key="separator" />
        asm.newObject(t4)
        asm.loadConstInt(t5, 1)
        asm.putNewOwnById(t4, t5, stringIds.getValue("height"))
        asm.loadConstString(t5, stringIds.getValue("rgba(255, 255, 255, 0.12)"))
        asm.putNewOwnById(t4, t5, stringIds.getValue("backgroundColor"))
        asm.loadConstInt(t5, 16)
        asm.putNewOwnById(t4, t5, stringIds.getValue("marginHorizontal"))
        asm.loadConstInt(t5, 4)
        asm.putNewOwnById(t4, t5, stringIds.getValue("marginTop"))
        asm.newObject(t5)
        asm.putNewOwnById(t5, t4, stringIds.getValue("style"))
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t4)
        asm.loadConstString(t6, stringIds.getValue("separator"))
        asm.call4(t4, hJsx, t4, t1, t5, t6)
        asm.loadConstInt(t5, 0)
        asm.putByVal(t7, t5, t4)

        // 3b. wrapperKids[1] = Header <Text style={{ color: "rgba(255, 255, 255, 0.5)", fontSize: 11, fontWeight: "600", textTransform: "uppercase", letterSpacing: 1, textAlign: "center", paddingTop: 10, paddingBottom: 8 }} key="Custom">Custom</Text>
        asm.newObject(t4)
        asm.loadConstString(t5, stringIds.getValue("rgba(255, 255, 255, 0.5)"))
        asm.putNewOwnById(t4, t5, stringIds.getValue("color"))
        asm.loadConstInt(t5, 11)
        asm.putNewOwnById(t4, t5, stringIds.getValue("fontSize"))
        asm.loadConstString(t5, stringIds.getValue("600"))
        asm.putNewOwnById(t4, t5, stringIds.getValue("fontWeight"))
        asm.loadConstString(t5, stringIds.getValue("uppercase"))
        asm.putNewOwnById(t4, t5, stringIds.getValue("textTransform"))
        asm.loadConstInt(t5, 1)
        asm.putNewOwnById(t4, t5, stringIds.getValue("letterSpacing"))
        asm.loadConstString(t5, stringIds.getValue("center"))
        asm.putNewOwnById(t4, t5, stringIds.getValue("textAlign"))
        asm.loadConstInt(t5, 10)
        asm.putNewOwnById(t4, t5, stringIds.getValue("paddingTop"))
        asm.loadConstInt(t5, 8)
        asm.putNewOwnById(t4, t5, stringIds.getValue("paddingBottom"))
        asm.newObject(t5)
        asm.putNewOwnById(t5, t4, stringIds.getValue("style"))
        asm.loadConstString(t6, stringIds.getValue("Custom"))
        asm.putNewOwnById(t5, t6, stringIds.getValue("children"))
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t4)
        asm.call4(t4, hJsx, t4, t2, t5, t6)
        asm.loadConstInt(t5, 1)
        asm.putByVal(t7, t5, t4)

        // 3c. wrapperKids[2] = Custom tiles row <View style={styles.row} key="row">{hCustomEls}</View>
        asm.newObject(t5)
        asm.putNewOwnById(t5, t3, stringIds.getValue("style"))
        asm.putNewOwnById(t5, hCustomEls, stringIds.getValue("children"))
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t4)
        asm.loadConstString(t6, stringIds.getValue("row"))
        asm.call4(t4, hJsx, t4, t1, t5, t6)
        asm.loadConstInt(t5, 2)
        asm.putByVal(t7, t5, t4)

        // 3d. Wrap [divider, header, customRow] in single <View key="Custom">{wrapperKids}</View>,
        // clone rRowsArray via slice(), and push the single wrapper onto rRowsArray.
        asm.newObject(t5)
        asm.putNewOwnById(t5, t7, stringIds.getValue("children"))
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t4)
        asm.loadConstString(t6, stringIds.getValue("Custom"))
        asm.call4(t4, hJsx, t4, t1, t5, t6)
        asm.getById(t0, rRowsArray, stringIds.getValue("slice"))
        asm.call1(rRowsArray, t0, rRowsArray)
        asm.getById(t5, rRowsArray, stringIds.getValue("push"))
        asm.call2(t6, t5, rRowsArray, t4)

        asm.bind(lblResume2)
        val back2Off = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resume2Pc - back2Off)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stub1Off + 1, (tramp1Pc - stub1Off).toLong() and 0xffffffffL)
        HbcOpcodes.writeU32Le(finalCode, stub2Off + 1, (tramp2Pc - stub2Off).toLong() and 0xffffffffL)

        val remapped = HbcRelocator.remapExceptionHandlers(
            doc,
            tileGridFn,
            origToNewPc = inserted.origToNewPc,
            origEndToNewPc = inserted.origEndToNewPc,
        )
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = tileGridFn,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(tileGridFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:HistoryShareSheet.TileGrid",
            explicitExceptionHandlers = remapped + listOf(tgParseHandler),
        )
    }

    /**
     * Preserves `group.title` across `openHistoryOverflow`'s background-blur `actionGroups.map(...)`
     * callback (`group => group.map(innerFn)`), which otherwise allocates a fresh Array without `.title`
     * and causes `FloatingActionSheet._temp3` to skip rendering the `"Custom"` category header.
     */
    private fun patchOverflowBlurGroupMapper(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        overflowOrigCode: ByteArray,
        insertOff: Int,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val mapId = stringIds.getValue("map")
        val titleId = stringIds.getValue("title")
        val candidates = ArrayList<Pair<FunctionMeta, ByteArray>>(2)
        val seen = HashSet<Int>()
        for (pc in collectInsnPcs(overflowOrigCode)) {
            if (pc <= insertOff) continue
            val cc = HbcDecoder.decodeCreateClosure(overflowOrigCode, pc, overflowOrigCode.size) ?: continue
            if (!seen.add(cc.funcIdx)) continue
            val cm = doc.readFunctionMeta(cc.funcIdx)
            if (cm.paramCount != 2) continue
            val cbc = doc.copySlice(cm.codeOffset, cm.codeSize)
            val cPcs = collectInsnPcs(cbc)
            val hasMapGet = cPcs.any { HbcDecoder.decodeGetById(cbc, it, cbc.size)?.stringId == mapId }
            val hasInnerClosure = cPcs.any { HbcDecoder.decodeCreateClosure(cbc, it, cbc.size) != null }
            val hasCall2 = cPcs.any { cbc[it] == OP_CALL2 }
            if (hasMapGet && hasInnerClosure && hasCall2) {
                candidates.add(cm to cbc)
            }
        }
        require(candidates.size == 1) {
            "Expected 1 openHistoryOverflow blur group mapper closure after +$insertOff, found ${candidates.size}."
        }
        val (mapperFn, origCode) = candidates.single()
        requireSmallMutableFn(mapperFn, "openHistoryOverflow.groupMapper", rejectStackTopCalls = true, code = origCode)

        val pcs = collectInsnPcs(origCode)
        var rGroup = -1
        var retPc = -1
        var rRet = -1
        for (pc in pcs) {
            if (origCode[pc] == OP_LOAD_PARAM && (origCode[pc + 2].toInt() and 0xFF) == 1 && rGroup < 0) {
                rGroup = origCode[pc + 1].toInt() and 0xFF
            }
            if (origCode[pc] == OP_RET) {
                require(retPc < 0) {
                    "Expected single Ret in openHistoryOverflow blur group mapper fn#${mapperFn.index}."
                }
                retPc = pc
                rRet = origCode[pc + 1].toInt() and 0xFF
            }
        }
        require(rGroup >= 0 && retPc > 0 && rRet >= 0 && retPc == pcs.last()) {
            "Could not resolve blur group mapper anchors in fn#${mapperFn.index} (rGroup=$rGroup, retPc=$retPc, rRet=$rRet)."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val rTitle = origMaxReg + 1
        val newFrameSize = maxOf(
            mapperFn.frameSize,
            rTitle + 1 + HbcOpcodes.maxFixedCallOutgoingSlots(origCode),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "openHistoryOverflow blur group mapper fn#${mapperFn.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val baseCache = maxOf(mapperFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 48)
        asm.emitRaw(origCode.copyOfRange(0, retPc))
        val lblRet = asm.createLabel("bmMapperRet")
        asm.getById(rTitle, rGroup, titleId)
        asm.jmpFalse(rTitle, lblRet)
        asm.putNewOwnById(rRet, rTitle, titleId)
        asm.bind(lblRet)
        asm.ret(rRet)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = mapperFn,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(mapperFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:overflowGroupMapper",
        )
    }

    private fun patchFloatingActionSheetGroupHeader(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.BookmarksVault,
    ): RelocationResult {
        val fasFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FloatingActionSheet",
            requiredStrings = emptyList(),
        )
        val actionBtnFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "ActionButton",
            requiredStrings = listOf("LocketText"),
        )
        require(actionBtnFn.index > fasFn.index) {
            "Expected ActionButton fn#${actionBtnFn.index} after FloatingActionSheet fn#${fasFn.index}."
        }

        val sepId = stringIds.getValue("separator")
        val childrenId = stringIds.getValue("children")
        val groupRenderers = (fasFn.index..actionBtnFn.index).mapNotNull { idx ->
            val meta = doc.readFunctionMeta(idx)
            if (meta.paramCount != 3) return@mapNotNull null
            val code = doc.copySlice(meta.codeOffset, meta.codeSize)
            val pcs = collectInsnPcs(code)
            val hasSep = pcs.any { HbcDecoder.decodeGetById(code, it, code.size)?.stringId == sepId }
            val hasChildren = pcs.any { HbcDecoder.decodePutNewOwnById(code, it, code.size)?.stringId == childrenId }
            if (hasSep && hasChildren) meta to code else null
        }
        require(groupRenderers.size == 1) {
            "Expected 1 FloatingActionSheet group renderer between fn#${fasFn.index}..fn#${actionBtnFn.index}, found ${groupRenderers.size}."
        }
        val (groupFn, origCode) = groupRenderers.single()
        requireSmallMutableFn(groupFn, "FloatingActionSheet.groupHeader", rejectStackTopCalls = true, code = origCode)

        val abCode = doc.copySlice(actionBtnFn.codeOffset, actionBtnFn.codeSize)
        val locketTextSlot = findEnvSlotBeforeGetById(abCode, 0, stringIds.getValue("LocketText"))
        val jsxModSlot = findEnvSlotBeforeGetById(origCode, 0, stringIds.getValue("jsx"))
        require(locketTextSlot >= 0 && jsxModSlot >= 0) {
            "Could not resolve FloatingActionSheet env0 slots (LocketText=$locketTextSlot, jsx=$jsxModSlot)."
        }

        val pcs = collectInsnPcs(origCode)
        var rGroup = -1
        var insertOff = -1
        var rChildren = -1
        for (pc in pcs) {
            if (origCode[pc] == OP_LOAD_PARAM && (origCode[pc + 2].toInt() and 0xFF) == 1 && rGroup < 0) {
                rGroup = origCode[pc + 1].toInt() and 0xFF
            }
            val pno = HbcDecoder.decodePutNewOwnById(origCode, pc, origCode.size)
            if (pno != null && pno.stringId == childrenId) {
                insertOff = pc
                rChildren = pno.valReg
            }
        }
        require(rGroup >= 0 && insertOff > 0 && rChildren >= 0) {
            "Could not resolve FloatingActionSheet group renderer anchors (rGroup=$rGroup, insertOff=$insertOff, rChildren=$rChildren)."
        }

        val origMaxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val hTitle = origMaxReg + 1
        val hEnv = origMaxReg + 2
        val hJsx = origMaxReg + 3
        val hLocketText = origMaxReg + 4
        val t0 = origMaxReg + 5
        val t1 = origMaxReg + 6
        val t2 = origMaxReg + 7
        val t3 = origMaxReg + 8
        val newFrameSize = maxOf(
            groupFn.frameSize,
            t3 + 1 + maxOf(CALL4_OUTGOING_SLOTS, HbcOpcodes.maxFixedCallOutgoingSlots(origCode)),
        )
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FloatingActionSheet.groupHeader fn#${groupFn.index} frameSize=$newFrameSize exceeds MAX_SMALL_FRAME_SIZE."
        }

        val stub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertOff,
            insertedBlock = stub,
            label = "${mutation.label}:FloatingActionSheet.groupHeader",
            redirectTargetsAtInsertOff = true,
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertOff)

        val baseCache = maxOf(groupFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 360)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblResume = asm.createLabel("fasHeaderResume")

        // If group.title is falsy, leave stock [separatorOrFalse, mappedButtons] untouched.
        asm.getById(hTitle, rGroup, stringIds.getValue("title"))
        asm.jmpFalse(hTitle, lblResume)

        asm.getEnvironment(hEnv, 0)
        asm.loadFromEnv(t0, hEnv, jsxModSlot)
        asm.getById(hJsx, t0, stringIds.getValue("jsx"))
        asm.loadFromEnv(t0, hEnv, locketTextSlot)
        asm.getById(hLocketText, t0, stringIds.getValue("LocketText"))

        // style = { color: "rgba(255, 255, 255, 0.5)", fontSize: 11, fontWeight: "600",
        //           textTransform: "uppercase", letterSpacing: 1, paddingHorizontal: 16, paddingTop: 4, paddingBottom: 2 }
        asm.newObject(t0)
        asm.loadConstString(t1, stringIds.getValue("rgba(255, 255, 255, 0.5)"))
        asm.putNewOwnById(t0, t1, stringIds.getValue("color"))
        asm.loadConstInt(t1, 11)
        asm.putNewOwnById(t0, t1, stringIds.getValue("fontSize"))
        asm.loadConstString(t1, stringIds.getValue("600"))
        asm.putNewOwnById(t0, t1, stringIds.getValue("fontWeight"))
        asm.loadConstString(t1, stringIds.getValue("uppercase"))
        asm.putNewOwnById(t0, t1, stringIds.getValue("textTransform"))
        asm.loadConstInt(t1, 1)
        asm.putNewOwnById(t0, t1, stringIds.getValue("letterSpacing"))
        asm.loadConstInt(t1, 16)
        asm.putNewOwnById(t0, t1, stringIds.getValue("paddingHorizontal"))
        asm.loadConstInt(t1, 4)
        asm.putNewOwnById(t0, t1, stringIds.getValue("paddingTop"))
        asm.loadConstInt(t1, 2)
        asm.putNewOwnById(t0, t1, stringIds.getValue("paddingBottom"))

        // props = { style, children: hTitle }
        asm.newObject(t1)
        asm.putNewOwnById(t1, t0, stringIds.getValue("style"))
        asm.putNewOwnById(t1, hTitle, stringIds.getValue("children"))

        // t0 = jsx(hLocketText, props, hTitle)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, t2)
        asm.call4(t0, hJsx, t2, hLocketText, t1, hTitle)

        // Replace rChildren with [rChildren[0], headerEl, rChildren[1]]
        asm.loadConstInt(t1, 0)
        asm.getByVal(t2, rChildren, t1) // old[0] = separator or false
        asm.loadConstInt(t1, 1)
        asm.getByVal(t3, rChildren, t1) // old[1] = mapped ActionButton array
        asm.newArray(t1, 3)
        asm.loadConstInt(hEnv, 0)
        asm.putByVal(t1, hEnv, t2)
        asm.loadConstInt(hEnv, 1)
        asm.putByVal(t1, hEnv, t0)
        asm.loadConstInt(hEnv, 2)
        asm.putByVal(t1, hEnv, t3)
        asm.mov(rChildren, t1)

        asm.bind(lblResume)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

        val remapped = HbcRelocator.remapExceptionHandlers(
            doc,
            groupFn,
            origToNewPc = inserted.origToNewPc,
            origEndToNewPc = inserted.origEndToNewPc,
        )
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = groupFn,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(groupFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:FloatingActionSheet.groupHeader",
            explicitExceptionHandlers = remapped,
        )
    }

    private operator fun <T> List<T>.component6(): T = this[5]
    private operator fun <T> List<T>.component7(): T = this[6]
}
