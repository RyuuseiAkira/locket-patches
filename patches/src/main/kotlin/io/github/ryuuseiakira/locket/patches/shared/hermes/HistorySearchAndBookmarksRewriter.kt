// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/HistorySearchAndBookmarksRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / History Search & Filter (#7) + Bookmarks Vault (#8) Hermes HBC v96 rewriter

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL3_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL2
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL3
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_DEFINE_OWN_BY_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_ZERO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_NEW_ARRAY
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.collectInsnPcs
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils.findEnvSlotBeforeGetById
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
 *    - `openHistoryOverflow` (`fn#38433`/`38434`, `stackTop = true`, `frameSize == 24` preserved):
 *      lazily hydrates `globalThis["bookmarks"]` from `RNFBConfigModule["bookmarks"]` and unshifts
 *      `{ id: "bookmark", label: isBookmarked ? "Saved" : "Bookmark", icon: isBookmarked ? "ic_gold_heart" : "ic_heart_outline", onPress }`
 *      into `actionGroups[0]`.
 *    - `download_photo` `onPress` (`fn#38435`/`38436`): strict-mode `this === 1` dispatch serializes
 *      the active moment `{ canonical_uid, user, thumbnail_url, video_url, caption, date, group_id, overlays }`
 *      and emits `"locket:bookmark:" + json` over `VolumeKeyModule.addListener`.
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
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 360)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblEnabled = asm.createLabel("bmOvEnabled")
        val lblHaveMap = asm.createLabel("bmOvHaveMap")
        val lblInitEmpty = asm.createLabel("bmOvInitEmpty")
        val lblStoreMap = asm.createLabel("bmOvStoreMap")
        val lblNotSaved = asm.createLabel("bmOvNotSaved")
        val lblAfterLabel = asm.createLabel("bmOvAfterLabel")
        val lblResume = asm.createLabel("bmOvResume")

        val configKeyId = stringIds.getValue(mutation.configKey)
        val uidMapKeyId = stringIds.getValue(mutation.uidMapKey)
        val stringWordId = stringIds.getValue("string")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")

        // Check RNFBConfigModule[configKey]; d1 holds cached constants on lblEnabled.
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = d0,
            r1 = d1,
            r2 = d2,
            configKeyId = configKeyId,
            onTrue = lblEnabled,
            onFalse = lblResume,
        )

        asm.bind(lblEnabled)
        // Reload globalThis explicitly (d0 is scratch on cold path).
        asm.getGlobalObject(d0)
        asm.loadConstString(d2, uidMapKeyId)
        asm.getByVal(d3, d0, d2) // d3 = globalThis["bookmarks"]
        asm.jmpTrue(d3, lblHaveMap)

        // Lazy cold-start hydration from RNFBConfigModule["bookmarks"].
        asm.getByVal(d4, d1, d2)
        asm.jmpFalse(d4, lblInitEmpty)
        asm.typeOf(d5, d4)
        asm.loadConstString(d6, stringWordId)
        asm.jStrictNotEqual(d5, d6, lblInitEmpty)
        val parseHandler = asm.emitSafeJsonParse(
            rDst = d3,
            rInput = d4,
            rTmp0 = d5,
            rTmp1 = d6,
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

        // Check isBookmarked = Boolean(globalThis.bookmarks[curMoment.canonical_uid]).
        asm.bind(lblHaveMap)
        asm.loadFromEnv(d4, rEnv, momentEnvSlot)
        asm.jmpFalse(d4, lblResume)
        asm.getById(d4, d4, stringIds.getValue("canonical_uid"))
        asm.jmpFalse(d4, lblResume)
        asm.getByVal(d4, d3, d4) // d4 = truthy if bookmarked

        // Build bookmark action object d5 = { id: "bookmark", label, icon, onPress }.
        asm.newObject(d5)
        asm.loadConstString(d2, stringIds.getValue("bookmark"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("id"))

        asm.jmpFalse(d4, lblNotSaved)
        // Bookmarked: label = "Save" + "d" = "Saved", icon = "ic_gold_heart"
        asm.loadConstString(d6, stringIds.getValue("Save"))
        asm.loadConstString(d0, stringIds.getValue("d"))
        asm.add(d6, d6, d0)
        asm.loadConstString(d2, stringIds.getValue("ic_gold_heart"))
        asm.jmp(lblAfterLabel)

        asm.bind(lblNotSaved)
        // Not bookmarked: label = "B" + "bookmark".slice(1) = "Bookmark", icon = "ic_heart_outline"
        asm.loadConstString(d0, stringIds.getValue("bookmark"))
        asm.getById(d6, d0, stringIds.getValue("slice"))
        asm.loadConstInt(d3, 1)
        asm.call2(d0, d6, d0, d3) // "ookmark"
        asm.loadConstString(d6, stringIds.getValue("B"))
        asm.add(d6, d6, d0) // "Bookmark"
        asm.loadConstString(d2, stringIds.getValue("ic_heart_outline"))

        asm.bind(lblAfterLabel)
        asm.putNewOwnById(d5, d6, stringIds.getValue("label"))
        asm.putNewOwnById(d5, d2, stringIds.getValue("icon"))

        // onPress = saveOnPress.bind(1)
        asm.createClosure(d2, rEnv, saveOnPressFnIdx)
        asm.getById(d6, d2, stringIds.getValue("bind"))
        asm.loadConstInt(d0, 1)
        asm.call2(d2, d6, d2, d0)
        asm.putNewOwnById(d5, d2, stringIds.getValue("onPress"))

        // actionGroups[0].unshift(d5)
        asm.loadConstOp(OP_LOAD_CONST_ZERO, d0)
        asm.getByVal(d2, rActionGroups, d0)
        asm.jmpFalse(d2, lblResume)
        asm.getById(d6, d2, stringIds.getValue("unshift"))
        asm.jmpFalse(d6, lblResume)
        asm.call2(d0, d6, d2, d5)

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
        return RelocationResult(saveOnPressRes.sites + overflowRes.sites)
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
            "openHistoryOverflow.saveOnPress fn#${orig.index} must be strict mode for unboxed `this === 1` dispatch."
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
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 260)
        val lblOrig = asm.createLabel("bmSaveOrig")
        val lblRet = asm.createLabel("bmSaveRet")

        // Strict mode: `this === 1` -> serialize moment & emit "locket:bookmark:" + json.
        asm.loadParam(s0, 0)
        asm.loadConstInt(s1, 1)
        asm.jStrictNotEqual(s0, s1, lblOrig)

        asm.getEnvironment(s0, 0)
        asm.loadFromEnv(s0, s0, momentEnvSlot) // s0 = curMoment
        asm.jmpFalse(s0, lblRet)

        // Build lean payload object s1.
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

        // s2 = JSON.stringify(s1)
        asm.getGlobalObject(s3)
        asm.getById(s4, s3, stringIds.getValue("JSON"))
        asm.jmpFalse(s4, lblRet)
        asm.getById(s5, s4, stringIds.getValue("stringify"))
        asm.jmpFalse(s5, lblRet)
        asm.call2(s2, s5, s4, s1)
        asm.jmpFalse(s2, lblRet)

        // Emit "locket:bookmark:" + s2 via VolumeKeyModule.addListener.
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

        asm.bind(lblRet)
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
            siteLabel = "${mutation.label}:bookmarkOnPress",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private operator fun <T> List<T>.component6(): T = this[5]
    private operator fun <T> List<T>.component7(): T = this[6]
}
