// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave4Phase2Rewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Wave-4 Phase 2 Hermes rewriters (Anti-unsend, Copy text, Avatar save, Volume zoom & self-timer)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL_HEADER_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL2
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL3
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_CLOSURE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_CLOSURE_LONG_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_GENERATOR
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_GENERATOR_CLOSURE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_GENERATOR_CLOSURE_LONG_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_GENERATOR_LONG_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_BY_ID_SHORT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_NULL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT_L
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_PUT_NEW_OWN_BY_ID
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_RET
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT_L

/**
 * Hermes HBC v96 rewriters for Wave-4 Phase 2 features:
 * - [applyAntiUnsend]: preserves remote-unsent DM messages in `conversationsStateReducer`'s two
 *   `deletedMessageUids` closures and soft-deleted Group Chat rows in SQLite `pageMessages` + its
 *   row mapper, optionally prefixing `[unsent] ` via `RNFBConfigModule["deletedAt"]`.
 * - [applyCopyText]: attaches live long-press copy (`VolumeKeyModule.addListener("locket:copy:...")`)
 *   to `DynamicAnimatedText` (used exclusively by `Caption`) and extends `getBodyText` for group
 *   moment captions.
 * - [applyAvatarSave]: wraps `AvatarV2InnerCircle`'s `profile_picture_url` `FastImage` element in
 *   a passive `<View onTouchStart=...>` -> `VolumeKeyModule.addListener("locket:avatar:<url>")`
 *   paired with `MainActivity.dispatchTouchEvent` hold-and-cancel tracking so short taps on parent
 *   buttons (Settings avatar, friend cells, chat headers) are never stolen.
 * - [applyVolumeZoomAndTimer]: extends `useVolumeKeys` listener + `Home`'s volume `onPress` for
 *   live Volume Zoom (custom stops / smooth ±0.5x) and live timer config sync, and relocates
 *   `Home`'s capture wrapper (`fn#52298`) for 3/5/10 s self-timer countdown with re-tap cancel.
 */
internal object Wave4Phase2Rewriter {

    private const val CALL3_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 3 // 9 slots
    private const val CALL4_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 4 // 10 slots

    // =========================================================================
    // 1. ANTI-UNSEND
    // =========================================================================

    fun applyAntiUnsend(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.AntiUnsend,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(4)
        sites.addAll(patchDmDeletedMessageClosures(doc, stringIds, mutation).sites)
        sites.addAll(patchGroupPageMessages(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchDmDeletedMessageClosures(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.AntiUnsend,
    ): RelocationResult {
        val reducer = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "conversationsStateReducer",
            requiredStrings = listOf("deletedMessageUids", "showsTimestamp", "pendingDeletions"),
        )
        val reducerCode = doc.copySlice(reducer.codeOffset, reducer.codeSize)
        val findIndexId = stringIds.getValue("findIndex")
        val spliceId = stringIds.getValue("splice")

        val targets = collectCreateClosureTargets(reducerCode)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .filter { fn ->
                fn.paramCount == 2 &&
                    HbcDecoder.containsAllStringRefs(doc, fn, listOf(findIndexId, spliceId))
            }
        require(targets.size == 2) {
            "Expected 2 deletedMessageUids splice closures inside conversationsStateReducer, found ${targets.size}."
        }

        val sites = ArrayList<AppliedSite>(2)
        for ((idx, orig) in targets.withIndex()) {
            val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
            val predFuncIdx = collectCreateClosureTargets(origCode).singleOrNull()
                ?: throw IllegalArgumentException("Expected 1 findIndex predicate closure in DM unsend fn#${orig.index}.")
            val messagesEnvSlot = findFirstEnv0LoadSlot(origCode)

            val res = guardWithFallback(
                doc = doc,
                stringIds = stringIds,
                orig = orig,
                configKey = mutation.configKey,
                siteLabel = "${mutation.label}:dmClosure#$idx",
                minFrameSize = 10 + CALL2_OUTGOING_SLOTS,
            ) { asm, _ ->
                // r1 = RNFBConfigModule constants from guardWithFallback.
                val lblDone = asm.createLabel("dmKeepDone")
                val badgeKeyId = stringIds.getValue(mutation.badgeValueKey)
                val bodyId = stringIds.getValue("body")
                val stringWordId = stringIds.getValue("string")
                val startsWithId = stringIds.getValue("startsWith")

                // Create child env with param1 (uid) in slot 0 for findIndex predicate.
                asm.createEnvironment(4)
                asm.loadParam(5, 1)
                asm.storeToEnv(4, 0, 5)

                // r5 = env[0][messagesEnvSlot] (messages array)
                asm.getEnvironment(3, 0)
                asm.loadFromEnv(5, 3, messagesEnvSlot)

                // r6 = messages.findIndex(predicate)
                asm.getById(6, 5, findIndexId)
                asm.createClosure(7, 4, predFuncIdx)
                asm.call2(6, 6, 5, 7)

                // if (r6 === -1) return undefined
                asm.loadConstInt(7, -1)
                asm.jStrictEqual(6, 7, lblDone)

                // r7 = messages[r6] (keep it in array — do NOT splice!)
                asm.getByVal(7, 5, 6)
                asm.jmpFalse(7, lblDone)

                // Read badge string r8 = cfg[badgeValueKey] (e.g. "[unsent] " or "")
                emitReadBadgeString(asm, stringIds, rConst = 1, rDst = 8, rTmp = 2, badgeKeyId = badgeKeyId, defaultShowBadge = mutation.showBadge)
                asm.jmpFalse(8, lblDone)

                // r9 = msg.body; if (typeof r9 !== "string") return
                asm.getById(9, 7, bodyId)
                asm.typeOf(2, 9)
                asm.loadConstString(3, stringWordId)
                asm.jStrictNotEqual(2, 3, lblDone)

                // if (r9.startsWith(badge)) return
                asm.getById(2, 9, startsWithId)
                asm.call2(2, 2, 9, 8)
                asm.jmpTrue(2, lblDone)

                // msg["body"] = badge + r9
                asm.add(9, 8, 9)
                asm.loadConstString(2, bodyId)
                asm.putByVal(7, 2, 9)

                asm.bind(lblDone)
                asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
                asm.ret(0)
            }
            sites.addAll(res.sites)
        }
        return RelocationResult(sites)
    }

    private fun patchGroupPageMessages(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.AntiUnsend,
    ): RelocationResult {
        val pageFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "?anon_0_",
            requiredStrings = listOf(
                "select", "from", "messages", "where", "and", "eq",
                "groupId", "isNull", "deletedAt", "orderBy", "desc", "sentAt", "limit", "reachedBeginning",
            ),
        )
        require(!pageFn.overflowed) { "pageMessages fn#${pageFn.index} uses overflowed header." }
        require((pageFn.flags and FLAG_HAS_DEBUG_INFO) == 0) { "pageMessages fn#${pageFn.index} carries debug info." }

        val origCode = doc.copySlice(pageFn.codeOffset, pageFn.codeSize)
        val isNullId = stringIds.getValue("isNull")
        val deletedAtId = stringIds.getValue("deletedAt")
        val andId = stringIds.getValue("and")
        val eqId = stringIds.getValue("eq")

        // Locate the `.where(and(eq(messages.groupId, p1), isNull(messages.deletedAt)))` sequence.
        val whereSite = findGroupWhereClauseSite(origCode, eqId, andId, isNullId, deletedAtId)
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, pageFn)
        val dead = MomentSaveShareRewriter.findDeadLowRegisters(
            code = origCode,
            atPc = whereSite.whereCallPc,
            frameSize = pageFn.frameSize,
            exclude = setOf(whereSite.whereFnReg, whereSite.queryReg, whereSite.condReg, whereSite.eqReg),
            count = 3,
            exceptionHandlers = excHandlers,
        )
        val (s0, s1, s2) = Triple(dead[0], dead[1], dead[2])

        val placeholderJmp = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = whereSite.whereCallPc,
            insertedBlock = placeholderJmp,
            label = "${mutation.label}:groupPageMessages",
        )
        val newBody = inserted.code
        val jmpSitePc = inserted.insertedAtPc
        val whereCallMovedPc = inserted.origToNewPc.getValue(whereSite.whereCallPc)

        val baseCache = maxOf(pageFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(newBody)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = newBody.size + 160)
        asm.emitRaw(newBody)

        val trampStartPc = asm.pc
        val lblBypassIsNull = asm.createLabel("bypassIsNull")
        val lblReturn = asm.createLabel("retToWhere")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = stringIds.getValue(mutation.configKey),
            onTrue = lblBypassIsNull,
            onFalse = lblReturn,
        )

        asm.bind(lblBypassIsNull)
        asm.mov(whereSite.condReg, whereSite.eqReg)

        asm.bind(lblReturn)
        val backJmpPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(whereCallMovedPc - backJmpPc)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, jmpSitePc + 1, (trampStartPc - jmpSitePc).toLong() and 0xffffffffL)

        val pageResult = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = pageFn,
            newCode = finalCode,
            newFrameSize = pageFn.frameSize,
            newHighestReadCacheIndex = maxOf(pageFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:groupPageMessages",
            exceptionHandlerMap = inserted.origToNewPc,
        )

        // Also locate the row-mapper closure inside pageMessages (fn#33781) to badge deletedAt != null rows.
        val bodyJsonId = stringIds.getValue("bodyJson")
        val mapperCandidates = collectCreateClosureTargets(origCode)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .filter { fn ->
                fn.paramCount == 2 &&
                    HbcDecoder.containsAllStringRefs(doc, fn, listOf(bodyJsonId))
            }
        require(mapperCandidates.size == 1) {
            "Expected 1 group message row mapper closure in pageMessages, found ${mapperCandidates.size}."
        }
        val mapperResult = patchGroupRowMapper(doc, stringIds, mapperCandidates.single(), mutation)
        return RelocationResult(pageResult.sites + mapperResult.sites)
    }

    private fun patchGroupRowMapper(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.AntiUnsend,
    ): RelocationResult {
        require(!orig.overflowed) { "Group row mapper fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "Group row mapper fn#${orig.index} carries debug info." }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val retPc = findSingleRetPc(origCode, "groupRowMapper fn#${orig.index}")
        val retReg = origCode[retPc + 1].toInt() and 0xff
        require(retReg == 0) { "Expected group row mapper Ret r0, got r$retReg." }

        val prefix = origCode.copyOfRange(0, retPc)
        val deletedAtId = stringIds.getValue("deletedAt")
        val badgeKeyId = stringIds.getValue(mutation.badgeValueKey)
        val bodyJsonId = stringIds.getValue("bodyJson")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")
        val stringifyId = stringIds.getValue("stringify")
        val typeId = stringIds.getValue("type")
        val textId = stringIds.getValue("text")
        val contentId = stringIds.getValue("content")
        val stringWordId = stringIds.getValue("string")
        val startsWithId = stringIds.getValue("startsWith")

        // Use r1..r7 as scratch after original mapping completes (r0 = mapped object).
        // Call2 uses 8 outgoing slots -> frameSize >= 8 + 8 = 16.
        val newFrameSize = maxOf(orig.frameSize, 8 + CALL2_OUTGOING_SLOTS)
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 260)
        asm.emitRaw(prefix)

        val lblRet = asm.createLabel("mapperRet")
        val lblApplyBadge = asm.createLabel("mapperApplyBadge")

        // Fast check: r1 = param1 (SQLite row); if (r1.deletedAt == null) return r0
        asm.loadParam(1, 1)
        asm.jmpFalse(1, lblRet)
        asm.getById(2, 1, deletedAtId)
        asm.loadConstOp(OP_LOAD_CONST_NULL, 3)
        asm.jEqual(2, 3, lblRet)

        // Check Anti-Unsend config guard (r1=cfg, r2/r3 scratch — preserves r0!).
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 2,
            r1 = 1,
            r2 = 3,
            configKeyId = stringIds.getValue(mutation.configKey),
            onTrue = lblApplyBadge,
            onFalse = lblRet,
        )

        asm.bind(lblApplyBadge)
        // Read badge string into r4
        emitReadBadgeString(asm, stringIds, rConst = 1, rDst = 4, rTmp = 2, badgeKeyId = badgeKeyId, defaultShowBadge = mutation.showBadge)
        asm.jmpFalse(4, lblRet)

        // r5 = mapped.bodyJson; require typeof r5 === "string" && r5.length > 0
        asm.getById(5, 0, bodyJsonId)
        asm.typeOf(2, 5)
        asm.loadConstString(3, stringWordId)
        asm.jStrictNotEqual(2, 3, lblRet)
        asm.jmpFalse(5, lblRet)

        // r6 = JSON.parse(r5)
        asm.getGlobalObject(2)
        asm.getById(6, 2, jsonId)
        asm.getById(3, 6, parseId)
        asm.call2(6, 3, 6, 5)
        asm.jmpFalse(6, lblRet)

        // Require parsed.type === "text"
        asm.getById(2, 6, typeId)
        asm.loadConstString(3, textId)
        asm.jStrictNotEqual(2, 3, lblRet)

        // r7 = parsed.content; require typeof === "string" and !startsWith(badge)
        asm.getById(7, 6, contentId)
        asm.typeOf(2, 7)
        asm.loadConstString(3, stringWordId)
        asm.jStrictNotEqual(2, 3, lblRet)
        asm.getById(2, 7, startsWithId)
        asm.call2(2, 2, 7, 4)
        asm.jmpTrue(2, lblRet)

        // parsed["content"] = badge + r7; mapped["bodyJson"] = JSON.stringify(parsed)
        asm.add(7, 4, 7)
        asm.loadConstString(2, contentId)
        asm.putByVal(6, 2, 7)

        asm.getGlobalObject(2)
        asm.getById(5, 2, jsonId)
        asm.getById(3, 5, stringifyId)
        asm.call2(5, 3, 5, 6)
        asm.loadConstString(2, bodyJsonId)
        asm.putByVal(0, 2, 5)

        asm.bind(lblRet)
        asm.ret(0)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:groupRowMapper",
        )
    }

    // =========================================================================
    // 2. COPY TEXT
    // =========================================================================

    fun applyCopyText(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CopyText,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(2)
        sites.addAll(patchDynamicAnimatedText(doc, stringIds, mutation).sites)
        sites.addAll(patchGetBodyText(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchDynamicAnimatedText(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CopyText,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "DynamicAnimatedText",
            requiredStrings = listOf("isAnimated", "children", "Text", "FadeIn", "FadeOut"),
        )
        require(!orig.overflowed) { "DynamicAnimatedText fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "DynamicAnimatedText fn#${orig.index} carries debug info." }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val childrenId = stringIds.getValue("children")

        // Find both `PutOwnByVal rProps, rChildren, rKey('children')` -> `Call3 rOut, rJsx, rUndef, rTextComp, rProps`.
        val sites = findDynamicTextJsxCallSites(origCode, childrenId)
        require(sites.size == 2) {
            "Expected 2 jsx(Text, props) call sites in DynamicAnimatedText, found ${sites.size}."
        }

        // Insert two 5-byte JmpLong placeholders (from highest PC to lowest so earlier PCs stay valid).
        // NOTE: DynamicAnimatedText contains CallBuiltin -> frameSize MUST remain orig.frameSize (21)!
        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)
        val deadPerSite = sites.map { site ->
            MomentSaveShareRewriter.findDeadLowRegisters(
                code = origCode,
                atPc = site.callPc,
                frameSize = orig.frameSize,
                exclude = setOf(site.propsReg, site.childrenReg, site.jsxReg, site.undefReg, site.compReg),
                count = 4,
                exceptionHandlers = excHandlers,
            ).also { regs ->
                // Call3 uses 9 outgoing slots; with frameSize=21, locals must stay in r0..r11 (<= 11).
                require(regs.all { it <= orig.frameSize - CALL3_OUTGOING_SLOTS - 1 }) {
                    "DynamicAnimatedText dead regs $regs exceed Call3 local budget (frameSize=${orig.frameSize})."
                }
            }
        }

        val placeholder = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        // Insert higher site first, then lower site.
        val ins1 = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = sites[1].callPc,
            insertedBlock = placeholder,
            label = "${mutation.label}:DynamicAnimatedText#1",
        )
        val ins0 = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = ins1.code,
            insertOff = sites[0].callPc, // sites[0].callPc < sites[1].callPc
            insertedBlock = placeholder,
            label = "${mutation.label}:DynamicAnimatedText#0",
        )

        val newBody = ins0.code
        val jmpPc0 = ins0.insertedAtPc
        val callMovedPc0 = ins0.origToNewPc.getValue(sites[0].callPc)
        val jmpPc1 = ins0.origToNewPc.getValue(ins1.insertedAtPc)
        val callMovedPc1 = ins0.origToNewPc.getValue(ins1.origToNewPc.getValue(sites[1].callPc))

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(newBody)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = newBody.size + 360)
        asm.emitRaw(newBody)

        val trampPcs = IntArray(2)
        val movedCallPcs = intArrayOf(callMovedPc0, callMovedPc1)
        for (i in 0..1) {
            val site = sites[i]
            val (s0, s1, s2, s3) = Quad(deadPerSite[i][0], deadPerSite[i][1], deadPerSite[i][2], deadPerSite[i][3])
            trampPcs[i] = asm.pc
            emitAttachBridgeLongPressTrampoline(
                asm = asm,
                doc = doc,
                stringIds = stringIds,
                propsReg = site.propsReg,
                payloadReg = site.childrenReg,
                tagStrId = stringIds.getValue("copy"),
                requireNoExistingHandler = true,
                s0 = s0,
                s1 = s1,
                s2 = s2,
                s3 = s3,
                returnPc = movedCallPcs[i],
            )
        }

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, jmpPc0 + 1, (trampPcs[0] - jmpPc0).toLong() and 0xffffffffL)
        HbcOpcodes.writeU32Le(finalCode, jmpPc1 + 1, (trampPcs[1] - jmpPc1).toLong() and 0xffffffffL)

        // Compose exception handler map if any (DynamicAnimatedText has none, but stay general).
        val composedMap = HashMap<Int, Int>(ins1.origToNewPc.size)
        for ((k, v) in ins1.origToNewPc) {
            ins0.origToNewPc[v]?.let { composedMap[k] = it }
        }

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:DynamicAnimatedText",
            exceptionHandlerMap = composedMap,
        )
    }

    private fun patchGetBodyText(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CopyText,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "getBodyText",
            requiredStrings = listOf("type", "text", "content"),
        )
        val typeId = stringIds.getValue("type")
        val textId = stringIds.getValue("text")
        val momentId = stringIds.getValue("moment")
        val captionId = stringIds.getValue("caption")
        val contentId = stringIds.getValue("content")
        val emptyId = stringIds.getValue("")
        val stringWordId = stringIds.getValue("string")

        return guardWithFallback(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            configKey = mutation.configKey,
            siteLabel = "${mutation.label}:getBodyText",
            minFrameSize = 6 + CALL2_OUTGOING_SLOTS,
        ) { asm, lblOrig ->
            val lblCheckMoment = asm.createLabel("checkMoment")
            val lblCheckDirectCap = asm.createLabel("checkDirectCap")
            val lblRetEmpty = asm.createLabel("retEmpty")

            // r3 = param1 (body)
            asm.loadParam(3, 1)
            asm.jmpFalse(3, lblRetEmpty)

            // If body.type === "text" -> fall through to stock origCode
            asm.getById(4, 3, typeId)
            asm.loadConstString(5, textId)
            asm.jStrictEqual(4, 5, lblOrig)

            // If body.type !== "moment" -> return ""
            asm.loadConstString(5, momentId)
            asm.jStrictNotEqual(4, 5, lblRetEmpty)

            // Check body.moment?.caption
            asm.getById(4, 3, momentId)
            asm.jmpFalse(4, lblCheckDirectCap)
            asm.getById(5, 4, captionId)
            asm.typeOf(0, 5)
            asm.loadConstString(2, stringWordId)
            asm.jStrictNotEqual(0, 2, lblCheckDirectCap)
            asm.ret(5)

            // Fallback: check body.caption or body.content
            asm.bind(lblCheckDirectCap)
            asm.getById(5, 3, captionId)
            asm.typeOf(0, 5)
            asm.loadConstString(2, stringWordId)
            asm.jStrictNotEqual(0, 2, lblCheckMoment)
            asm.ret(5)

            asm.bind(lblCheckMoment)
            asm.getById(5, 3, contentId)
            asm.typeOf(0, 5)
            asm.loadConstString(2, stringWordId)
            asm.jStrictNotEqual(0, 2, lblRetEmpty)
            asm.ret(5)

            asm.bind(lblRetEmpty)
            asm.loadConstString(0, emptyId)
            asm.ret(0)
        }
    }

    // =========================================================================
    // 3. FULL-RES AVATAR SAVE
    // =========================================================================

    fun applyAvatarSave(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.FullResAvatarSave,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "AvatarV2InnerCircle",
            requiredStrings = listOf("contactOrUser", "profile_picture_url", "LocketVectorDrawable", "Image"),
        )
        require(!orig.overflowed) { "AvatarV2InnerCircle fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "AvatarV2InnerCircle fn#${orig.index} carries debug info." }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val profileUrlId = stringIds.getValue("profile_picture_url")
        val uriId = stringIds.getValue("uri")
        val sourceId = stringIds.getValue("source")
        val imageId = stringIds.getValue("Image")
        val jsxId = stringIds.getValue("jsx")
        val viewId = stringIds.getValue("View")
        val onTouchStartId = stringIds.getValue("onTouchStart")
        val childrenId = stringIds.getValue("children")
        val stringWordId = stringIds.getValue("string")
        val locketId = stringIds.getValue("locket")
        val colonId = stringIds.getValue(":")
        val avatarTagId = stringIds.getValue("avatar")
        val addListenerId = stringIds.getValue("addListener")
        val applyId = stringIds.getValue("apply")
        val bindId = stringIds.getValue("bind")

        // Discover the `profile_picture_url` FastImage render site and RN / jsx-runtime env slots structurally.
        val site = findAvatarFastImageSite(origCode, profileUrlId, uriId, sourceId, imageId, jsxId)

        // AvatarV2InnerCircle has NO stack-top calls, so we can safely bump frameSize to hold 6 dedicated
        // scratch registers (s0..s5) above orig max local register + Call3's 9 outgoing slots.
        val maxOrigLocal = orig.frameSize - CALL3_OUTGOING_SLOTS // 26 - 9 = 17 (r0..r16)
        val s0 = maxOrigLocal
        val s1 = maxOrigLocal + 1
        val s2 = maxOrigLocal + 2
        val s3 = maxOrigLocal + 3
        val s4 = maxOrigLocal + 4
        val s5 = maxOrigLocal + 5
        val newFrameSize = (s5 + 1) + CALL3_OUTGOING_SLOTS
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "AvatarV2InnerCircle newFrameSize=$newFrameSize exceeds SmallFuncHeader max."
        }

        val placeholder = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = site.afterCallPc,
            insertedBlock = placeholder,
            label = mutation.label,
        )
        val newBody = inserted.code
        val jmpSitePc = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(site.afterCallPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(newBody)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = newBody.size + 320)
        asm.emitRaw(newBody)

        val trampStartPc = asm.pc
        val lblBack = asm.createLabel("avatarBack")
        val lblHaveMod = asm.createLabel("avatarHaveMod")

        // s0 = sourceObj.uri; require typeof s0 === "string" && truthy
        asm.jmpFalse(site.sourceObjReg, lblBack)
        asm.getById(s0, site.sourceObjReg, uriId)
        asm.typeOf(s1, s0)
        asm.loadConstString(s2, stringWordId)
        asm.jStrictNotEqual(s1, s2, lblBack)
        asm.jmpFalse(s0, lblBack)

        // Resolve VolumeKeyModule into s1 (uses s2, s3 as scratch)
        emitLoadVolumeKeyModule(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = s1,
            rTmp0 = s2,
            rTmp1 = s3,
            onLoaded = lblHaveMod,
            onMissing = lblBack,
        )

        asm.bind(lblHaveMod)
        // s2 = "locket:avatar:" + url
        asm.loadConstString(s2, locketId)
        asm.loadConstString(s3, colonId)
        asm.add(s2, s2, s3)
        asm.loadConstString(s4, avatarTagId)
        asm.add(s2, s2, s4)
        asm.add(s2, s2, s3)
        asm.add(s2, s2, s0)

        // s0 = [payload] (1-element args array so Function.prototype.apply drops RN's trailing SyntheticEvent!)
        asm.newArray(s0, 1)
        asm.putOwnByIndex(s0, s2, 0)

        // s3 = mod.addListener.apply.bind(mod.addListener, mod).bind(undefined, [payload])
        // TurboModule addListener(String) rejects >1 arg; apply(thisArg, argsArray) ignores extra event args.
        asm.getById(s2, s1, addListenerId)
        asm.jmpFalse(s2, lblBack)
        asm.getById(s4, s2, applyId)
        asm.jmpFalse(s4, lblBack)
        asm.getById(s5, s4, bindId)
        asm.jmpFalse(s5, lblBack)
        asm.call3(s1, s5, s4, s2, s1)
        asm.getById(s5, s1, bindId)
        asm.jmpFalse(s5, lblBack)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s4)
        asm.call3(s3, s5, s1, s4, s0)

        // s4 = env[rnSlot].View (passive container — never steals responder from parent Pressable/Touchable!)
        asm.loadFromEnv(s4, site.envReg, site.rnEnvSlot)
        asm.getById(s4, s4, viewId)
        asm.jmpFalse(s4, lblBack)

        // s5 = env[jsxSlot].jsx
        asm.loadFromEnv(s5, site.envReg, site.jsxEnvSlot)
        asm.getById(s5, s5, jsxId)
        asm.jmpFalse(s5, lblBack)

        // props = { onTouchStart: bound, children: imageElement } (passive touch arm; native tracks 520ms hold!)
        asm.newObject(s2)
        asm.putNewOwnById(s2, s3, onTouchStartId)
        asm.putNewOwnById(s2, site.resultElemReg, childrenId)

        // resultElemReg = jsx(View, props)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s0)
        asm.call3(site.resultElemReg, s5, s0, s4, s2)

        asm.bind(lblBack)
        val backPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backPc)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, jmpSitePc + 1, (trampStartPc - jmpSitePc).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = mutation.label,
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    // =========================================================================
    // 4. VOLUME ZOOM & CAMERA SELF-TIMER
    // =========================================================================

    fun applyVolumeZoomAndTimer(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(6)
        sites.addAll(patchUseVolumeKeysListener(doc, stringIds, mutation).sites)
        sites.addAll(patchHomeVolumeOnPressAndModeChange(doc, stringIds, mutation).sites)
        sites.addAll(patchCaptureSendButtonSelfTimer(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchUseVolumeKeysListener(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val useVolFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "useVolumeKeys",
            requiredStrings = listOf("onPress", "onLongPressStart", "onLongPressEnd", "useEffect"),
        )
        val useVolCode = doc.copySlice(useVolFn.codeOffset, useVolFn.codeSize)
        val volEventId = stringIds.getValue("VolumeKeyEvent")
        val effectFn = collectCreateClosureTargets(useVolCode)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .singleOrNull { HbcDecoder.containsAllStringRefs(doc, it, listOf(volEventId)) }
            ?: throw IllegalArgumentException("Could not locate VolumeKeyEvent effect closure in useVolumeKeys.")

        val pressId = stringIds.getValue("press")
        val lpStartId = stringIds.getValue("longPressStart")
        val lpEndId = stringIds.getValue("longPressEnd")
        val effectCode = doc.copySlice(effectFn.codeOffset, effectFn.codeSize)
        val listenerFn = collectCreateClosureTargets(effectCode)
            .distinct()
            .map { doc.readFunctionMeta(it) }
            .singleOrNull {
                HbcDecoder.containsAllStringRefs(doc, it, listOf(pressId, lpStartId, lpEndId))
            }
            ?: throw IllegalArgumentException("Could not locate VolumeKeyEvent listener closure.")

        require(!listenerFn.overflowed) { "VolumeKeyEvent listener fn#${listenerFn.index} uses overflowed header." }
        require((listenerFn.flags and FLAG_HAS_DEBUG_INFO) == 0) { "VolumeKeyEvent listener fn#${listenerFn.index} carries debug info." }

        val origCode = doc.copySlice(listenerFn.codeOffset, listenerFn.codeSize)
        val typeId = stringIds.getValue("type")
        val keyId = stringIds.getValue("key")
        val valueId = stringIds.getValue("value")
        val timerId = stringIds.getValue("timer")
        val fireId = stringIds.getValue("fire")
        val zoomId = stringIds.getValue("zoom")
        val countdownId = stringIds.getValue("countdown")

        // Uses r0..r5 + Call3 (9 outgoing slots) = 15.
        val newFrameSize = maxOf(listenerFn.frameSize, 6 + CALL3_OUTGOING_SLOTS)
        val baseCache = maxOf(listenerFn.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 220)

        val lblStock = asm.createLabel("volStock")
        val lblTimerSync = asm.createLabel("volTimerSync")
        val lblCheckZoom = asm.createLabel("volCheckZoom")
        val lblDone = asm.createLabel("volDone")

        // r0 = param1 (event)
        asm.loadParam(0, 1)
        asm.jmpFalse(0, lblDone)
        asm.getById(1, 0, typeId)

        // Case 1: event.type === "timer"
        //   - event.key === "fire" -> onPress("fire", 0) (triggers latest Photo capture or Video start)
        //   - otherwise            -> global["countdown"] = event.value
        asm.loadConstString(2, timerId)
        asm.jStrictNotEqual(1, 2, lblCheckZoom)
        asm.getById(4, 0, keyId)
        asm.loadConstString(2, fireId)
        asm.jStrictNotEqual(4, 2, lblTimerSync)

        asm.getEnvironment(2, 1)
        asm.loadFromEnv(3, 2, 0) // slot 0 = latest Home onPress
        asm.loadConstOp(OP_LOAD_CONST_NULL, 2)
        asm.jEqual(3, 2, lblDone)
        asm.loadConstInt(5, 0)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 2)
        asm.call3(0, 3, 2, 4, 5)
        asm.jmp(lblDone)

        asm.bind(lblTimerSync)
        asm.getGlobalObject(3)
        asm.loadConstString(4, countdownId)
        asm.getById(5, 0, valueId)
        asm.putByVal(3, 4, 5)
        asm.jmp(lblDone)

        // Case 2: event.type === "zoom" -> onPress(event.key, event.value)
        asm.bind(lblCheckZoom)
        asm.loadConstString(2, zoomId)
        asm.jStrictNotEqual(1, 2, lblStock)
        asm.getEnvironment(2, 1)
        asm.loadFromEnv(3, 2, 0) // slot 0 = onPress
        asm.loadConstOp(OP_LOAD_CONST_NULL, 2)
        asm.jEqual(3, 2, lblDone)
        asm.getById(4, 0, keyId)
        asm.getById(5, 0, valueId)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 2)
        asm.call3(0, 3, 2, 4, 5)

        asm.bind(lblDone)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        // Stock path ("press" / "longPressStart" / "longPressEnd")
        asm.bind(lblStock)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = listenerFn,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(listenerFn.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:useVolumeKeysListener",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchHomeVolumeOnPressAndModeChange(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val homeFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "Home",
            requiredStrings = listOf("useVolumeKeys", "useZoom", "useCameraDevice", "CameraZoomOverlay"),
        )
        val homeCode = doc.copySlice(homeFn.codeOffset, homeFn.codeSize)
        val homeSlots = extractHomeVolumeAndZoomSlots(doc, homeCode, stringIds)

        val zoomOnPressRes = patchHomeVolumeOnPress(doc, stringIds, homeSlots, mutation)
        val modeChangeRes = patchHomeCameraTypeChange(doc, stringIds, homeSlots.onCameraTypeChangeFn, mutation)
        return RelocationResult(zoomOnPressRes.sites + modeChangeRes.sites)
    }

    private fun patchHomeVolumeOnPress(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        slots: HomeVolumeZoomSlots,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val orig = slots.onPressFn
        require(!orig.overflowed) { "Home volume onPress fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "Home volume onPress fn#${orig.index} carries debug info." }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val tapId = stringIds.getValue("tap")
        val currentId = stringIds.getValue("current")
        val tapSite = findCaptureTapBlockSite(origCode, currentId, tapId)
        val tapBlockPc = tapSite.tapBlockPc

        // Insert a 5-byte JmpLong right before the stock `captureButtonRef.current.tap()` block,
        // AFTER all stock visibility/focus/PRECAPTURE/VIDEO_RECORDING guards have already passed!
        // CRITICAL: `redirectTargetsAtInsertOff = true` so `PRECAPTURE`'s `JStrictEqual -> tapBlockPc`
        // lands on our trampoline entry instead of jumping past it onto stock shutter tap!
        val placeholder = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = tapBlockPc,
            insertedBlock = placeholder,
            label = "${mutation.label}:HomeVolumeOnPress",
            redirectTargetsAtInsertOff = true,
        )
        val newBody = inserted.code
        val jmpSitePc = inserted.insertedAtPc
        val stockTapPc = inserted.origToNewPc.getValue(tapBlockPc)

        // Dedicated registers r4..r15 (12 regs) + Call3 (9 outgoing slots) = 25 (r0 = Home env is preserved!).
        val newFrameSize = maxOf(orig.frameSize, 16 + CALL3_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Home volume onPress newFrameSize=$newFrameSize exceeds SmallFuncHeader max."
        }
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(newBody)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = newBody.size + 600)
        asm.emitRaw(newBody)

        val trampStartPc = asm.pc
        val lblStockTap = asm.createLabel("volStockTap")
        val lblTimerFire = asm.createLabel("volTimerFire")
        val lblClearFire = asm.createLabel("volClearFire")
        val lblIsZoom = asm.createLabel("volIsZoom")
        val lblZoomStops = asm.createLabel("volZoomStops")
        val lblSmoothDown = asm.createLabel("volSmoothDown")
        val lblApplyTarget = asm.createLabel("volApplyTarget")
        val lblRetUndef = asm.createLabel("volZoomRet")

        val upId = stringIds.getValue("up")
        val downId = stringIds.getValue("down")
        val fireId = stringIds.getValue("fire")
        val endKeyId = stringIds.getValue("end")
        val valueId = stringIds.getValue("value")
        val minZoomId = stringIds.getValue("minZoom")
        val maxZoomId = stringIds.getValue("maxZoom")
        val setId = stringIds.getValue("set")
        val withTimingId = stringIds.getValue("withTiming")
        val durationId = stringIds.getValue("duration")
        val stringWordId = stringIds.getValue("string")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")
        val arrayId = stringIds.getValue("Array")
        val isArrayId = stringIds.getValue("isArray")
        val lengthId = stringIds.getValue("length")

        // Dispatch param1:
        //   - "up" / "down" -> live Volume Zoom
        //   - "fire"        -> one-shot self-timer shutter fire (`global["end"] = 1; captureButtonRef.current?.tap(); global["end"] = 0`)
        //   - undefined     -> stock hardware shutter tap
        asm.loadParam(4, 1) // r4 = key ("up" / "down" / "fire" / undefined)
        asm.loadConstString(5, upId)
        asm.jStrictEqual(4, 5, lblIsZoom)
        asm.loadConstString(5, downId)
        asm.jStrictEqual(4, 5, lblIsZoom)
        asm.loadConstString(5, fireId)
        asm.jStrictNotEqual(4, 5, lblStockTap)

        asm.bind(lblTimerFire)
        asm.getGlobalObject(5)
        asm.loadConstString(6, endKeyId)
        asm.loadConstInt(7, 1)
        asm.putByVal(5, 6, 7)

        asm.loadFromEnv(8, 0, tapSite.captureButtonRefEnvSlot)
        asm.getById(8, 8, currentId)
        asm.loadConstOp(OP_LOAD_CONST_NULL, 9)
        asm.jEqual(8, 9, lblClearFire)
        asm.getById(9, 8, tapId)
        asm.jmpFalse(9, lblClearFire)
        asm.call1(9, 9, 8)

        asm.bind(lblClearFire)
        asm.loadConstInt(7, 0)
        asm.putByVal(5, 6, 7)
        asm.jmp(lblRetUndef)

        asm.bind(lblIsZoom)
        // r0 is ALREADY Home's env (GetEnvironment r0, 0 from stock prologue).
        // r5 = zoom SharedValue, r6 = currentZoom (r5.value)
        asm.loadFromEnv(5, 0, slots.zoomEnvSlot)
        asm.jmpFalse(5, lblRetUndef)
        asm.getById(6, 5, valueId)

        // Read minZoom (r7) and maxZoom (r8) from cameraDevice (env[deviceEnvSlot]), fallback 1.0..5.0
        asm.loadConstDouble(7, 1.0)
        asm.loadConstDouble(8, 5.0)
        asm.loadFromEnv(9, 0, slots.deviceEnvSlot)
        val lblHaveBounds = asm.createLabel("volHaveBounds")
        asm.jmpFalse(9, lblHaveBounds)
        asm.getById(10, 9, minZoomId)
        val lblCheckMax = asm.createLabel("volCheckMax")
        asm.jmpFalse(10, lblCheckMax)
        asm.mov(7, 10)
        asm.bind(lblCheckMax)
        asm.getById(10, 9, maxZoomId)
        asm.jmpFalse(10, lblHaveBounds)
        asm.mov(8, 10)
        asm.bind(lblHaveBounds)

        // r9 = param2 (step: >0 for smooth zoom, <=0 for custom zoom stops)
        asm.loadParam(9, 2)
        asm.loadConstInt(10, 0)
        asm.jLessEqual(9, 10, lblZoomStops)

        // --- Smooth zoom (±step clamped to [minZoom, maxZoom]) ---
        asm.loadConstString(10, upId)
        asm.jStrictNotEqual(4, 10, lblSmoothDown)
        asm.add(11, 6, 9) // target = current + step
        asm.jLessEqual(11, 8, lblApplyTarget)
        asm.mov(11, 8)
        asm.jmp(lblApplyTarget)

        asm.bind(lblSmoothDown)
        asm.sub(11, 6, 9) // target = current - step
        asm.jGreaterEqual(11, 7, lblApplyTarget)
        asm.mov(11, 7)
        asm.jmp(lblApplyTarget)

        // --- Zoom stops mode: step UP or DOWN through RNFBConfigModule["maxZoom"] JSON stops ---
        asm.bind(lblZoomStops)
        val lblUseDefaultStops = asm.createLabel("volUseDefStops")
        val lblHaveStops = asm.createLabel("volHaveStops")
        val lblCheckCfgStops = asm.createLabel("volCheckCfgStops")

        RNFBConfigGuardRewriter.emitLoadConfigObject(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 10,
            r1 = 11,
            r2 = 12,
            onLoaded = lblCheckCfgStops,
            onMissing = lblUseDefaultStops,
        )

        asm.bind(lblCheckCfgStops)
        asm.loadConstString(12, maxZoomId)
        asm.getByVal(10, 11, 12)
        asm.typeOf(12, 10)
        asm.loadConstString(13, stringWordId)
        asm.jStrictNotEqual(12, 13, lblUseDefaultStops)
        asm.getGlobalObject(12)
        asm.getById(13, 12, jsonId)
        asm.getById(14, 13, parseId)
        asm.call2(10, 14, 13, 10) // r10 = JSON.parse(raw)
        asm.getGlobalObject(12)
        asm.getById(13, 12, arrayId)
        asm.getById(14, 13, isArrayId)
        asm.call2(12, 14, 13, 10)
        asm.jmpFalse(12, lblUseDefaultStops)
        asm.getById(12, 10, lengthId)
        asm.loadConstInt(13, 1)
        asm.jLess(12, 13, lblUseDefaultStops)
        asm.jmp(lblHaveStops)

        asm.bind(lblUseDefaultStops)
        asm.newArray(10, mutation.defaultStops.size)
        for ((idx, v) in mutation.defaultStops.withIndex()) {
            asm.loadConstDouble(12, v)
            asm.putOwnByIndex(10, 12, idx)
        }

        asm.bind(lblHaveStops)
        // r10 = stops array, r12 = stops.length, r13 = 0.05 epsilon
        asm.getById(12, 10, lengthId)
        asm.loadConstDouble(13, 0.05)

        val lblStopsDown = asm.createLabel("volStopsDown")
        asm.loadConstString(14, upId)
        asm.jStrictNotEqual(4, 14, lblStopsDown)

        // Walk UP: i = 0 .. len-1, find first clamped stop > currentZoom + 0.05
        val lblUpLoop = asm.createLabel("volUpLoop")
        val lblUpClampHi = asm.createLabel("volUpClampHi")
        val lblUpClamped = asm.createLabel("volUpClamped")
        val lblUpEnd = asm.createLabel("volUpEnd")

        asm.loadConstInt(14, 0) // i = 0
        asm.mov(11, 6) // fallback = currentZoom (if already at max)
        asm.bind(lblUpLoop)
        asm.jGreaterEqual(14, 12, lblUpEnd)
        asm.getByVal(11, 10, 14) // s = stops[i]
        asm.jGreaterEqual(11, 7, lblUpClampHi)
        asm.mov(11, 7)
        asm.bind(lblUpClampHi)
        asm.jLessEqual(11, 8, lblUpClamped)
        asm.mov(11, 8)
        asm.bind(lblUpClamped)
        asm.sub(15, 11, 6) // s - currentZoom
        asm.jGreater(15, 13, lblApplyTarget)
        asm.inc(14, 14)
        asm.jmp(lblUpLoop)
        asm.bind(lblUpEnd)
        // Already at or above highest configured stop -> no-op (never snap backward if user pinched higher).
        asm.jmp(lblRetUndef)

        // Walk DOWN: i = len-1 .. 0, find first clamped stop < currentZoom - 0.05
        asm.bind(lblStopsDown)
        val lblDownLoop = asm.createLabel("volDownLoop")
        val lblDownClampHi = asm.createLabel("volDownClampHi")
        val lblDownClamped = asm.createLabel("volDownClamped")
        val lblDownEnd = asm.createLabel("volDownEnd")

        asm.dec(14, 12) // i = len - 1
        asm.loadConstInt(15, 0)
        asm.mov(11, 6)
        asm.bind(lblDownLoop)
        asm.loadConstInt(15, 0)
        asm.jLess(14, 15, lblDownEnd)
        asm.getByVal(11, 10, 14) // s = stops[i]
        asm.jGreaterEqual(11, 7, lblDownClampHi)
        asm.mov(11, 7)
        asm.bind(lblDownClampHi)
        asm.jLessEqual(11, 8, lblDownClamped)
        asm.mov(11, 8)
        asm.bind(lblDownClamped)
        asm.sub(15, 6, 11) // currentZoom - s
        asm.jGreater(15, 13, lblApplyTarget)
        asm.dec(14, 14)
        asm.jmp(lblDownLoop)
        asm.bind(lblDownEnd)
        // Already at or below lowest configured stop -> no-op.
        asm.jmp(lblRetUndef)

        // Apply r11 via zoom.set(withTiming(r11, { duration: 150 }))
        asm.bind(lblApplyTarget)
        asm.getEnvironment(12, 1) // Home's module env (r9)
        asm.loadFromEnv(12, 12, slots.reanimatedModEnvSlot)
        asm.getById(13, 12, withTimingId)
        asm.newObject(14)
        asm.loadConstInt(15, 150)
        asm.putNewOwnById(14, 15, durationId)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 12)
        asm.call3(11, 13, 12, 11, 14) // r11 = withTiming(target, { duration: 150 })
        asm.getById(12, 5, setId)
        asm.call2(11, 12, 5, 11) // zoom.set(anim)

        asm.bind(lblRetUndef)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        asm.bind(lblStockTap)
        val backPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(stockTapPc - backPc)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, jmpSitePc + 1, (trampStartPc - jmpSitePc).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:HomeVolumeOnPress",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    private fun patchHomeCameraTypeChange(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        require(!orig.overflowed) { "Home onCameraTypeChange fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "Home onCameraTypeChange fn#${orig.index} carries debug info." }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val newFrameSize = maxOf(orig.frameSize, 4 + CALL2_OUTGOING_SLOTS)
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 180)

        // Switching Photo <-> Video mid-countdown cancels any active native timer cleanly.
        emitSendTimerBridgeCommand(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = 0,
            rTmp0 = 1,
            rTmp1 = 2,
            rTmp2 = 3,
            secReg = null,
        )

        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:HomeCameraTypeChange",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchCaptureSendButtonSelfTimer(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val slots = extractCaptureSendButtonSlots(doc, stringIds)
        val sites = ArrayList<AppliedSite>(3)
        sites.addAll(patchCapturePhotoSelfTimer(doc, stringIds, slots, mutation).sites)
        sites.addAll(patchCaptureVideoSelfTimer(doc, stringIds, slots, mutation).sites)
        sites.addAll(patchCaptureButtonTap(doc, stringIds, slots, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchCapturePhotoSelfTimer(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        slots: CaptureSendButtonSlots,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val orig = slots.photoWrapperFn
        require(!orig.overflowed) { "CaptureSendButton handlePhotoCapture wrapper fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "CaptureSendButton handlePhotoCapture wrapper fn#${orig.index} carries debug info." }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val countdownId = stringIds.getValue("countdown")
        val endKeyId = stringIds.getValue("end")

        // Uses r0..r4 + Call2 (8 outgoing slots) = 13 (orig.frameSize = 13).
        val newFrameSize = maxOf(orig.frameSize, 5 + CALL2_OUTGOING_SLOTS)
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 260)

        val lblStock = asm.createLabel("photoTimerStock")
        val lblCheckCountdown = asm.createLabel("photoTimerCheck")
        val lblRet = asm.createLabel("photoTimerRet")

        // 1. One-shot timer-fire bypass: if (global["end"] === 1) { global["end"] = 0; goto stock; }
        asm.getGlobalObject(0)
        asm.loadConstString(1, endKeyId)
        asm.getByVal(2, 0, 1)
        asm.loadConstInt(3, 1)
        asm.jStrictNotEqual(2, 3, lblCheckCountdown)
        asm.loadConstInt(3, 0)
        asm.putByVal(0, 1, 3)
        asm.jmp(lblStock)

        // 2. If !(global["countdown"] > 0) -> stock immediate capture.
        asm.bind(lblCheckCountdown)
        asm.loadConstString(1, countdownId)
        asm.getByVal(4, 0, 1)
        asm.loadConstInt(1, 0)
        asm.jLessEqual(4, 1, lblStock)

        // 3. Toggle countdown in native LocketBridgeDispatcher (start if idle, cancel if re-tapped)
        //    and reset the depressed shutter circle without entering MEDIA_PROCESSING!
        emitSendTimerBridgeCommand(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = 0,
            rTmp0 = 1,
            rTmp1 = 2,
            rTmp2 = 3,
            secReg = 4,
        )
        asm.getEnvironment(1, 1) // CaptureSendButton env (r3)
        asm.loadFromEnv(2, 1, slots.resetEnvSlot)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.jmpFalse(2, lblRet)
        asm.call1(2, 2, 0)

        asm.bind(lblRet)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        // Stock immediate capture (sec <= 0 or timer-fire bypass)
        asm.bind(lblStock)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        // Relocates ONLY orig.index header to fresh tail — original shared 0x40f770 bytes stay untouched!
        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:CapturePhotoSelfTimer",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchCaptureVideoSelfTimer(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        slots: CaptureSendButtonSlots,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val orig = slots.startVideoFn
        require(!orig.overflowed) { "CaptureSendButton handleStartVideoRecording fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "CaptureSendButton handleStartVideoRecording fn#${orig.index} carries debug info." }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val countdownId = stringIds.getValue("countdown")
        val endKeyId = stringIds.getValue("end")
        val swLongPressId = stringIds.getValue("software-long-press")
        val hwLongPressId = stringIds.getValue("hardware-long-press")

        // Uses r0..r6 + Call2 (8 outgoing slots) = 15.
        val newFrameSize = maxOf(orig.frameSize, 7 + CALL2_OUTGOING_SLOTS)
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 360)

        val lblStock = asm.createLabel("vidTimerStock")
        val lblCheckLongPress = asm.createLabel("vidTimerCheckLp")
        val lblLongPress = asm.createLabel("vidTimerLp")
        val lblRet = asm.createLabel("vidTimerRet")

        // 1. One-shot timer-fire bypass: if (global["end"] === 1) { global["end"] = 0; goto stock; }
        asm.getGlobalObject(0)
        asm.loadConstString(1, endKeyId)
        asm.getByVal(2, 0, 1)
        asm.loadConstInt(3, 1)
        asm.jStrictNotEqual(2, 3, lblCheckLongPress)
        asm.loadConstInt(3, 0)
        asm.putByVal(0, 1, 3)
        asm.jmp(lblStock)

        // 2. Press-and-hold ('software-long-press' / 'hardware-long-press') records immediately while held
        //    and cancels any pending tap countdown so the two never collide.
        asm.bind(lblCheckLongPress)
        asm.loadParam(5, 1)
        asm.loadConstString(6, swLongPressId)
        asm.jStrictEqual(5, 6, lblLongPress)
        asm.loadConstString(6, hwLongPressId)
        asm.jStrictEqual(5, 6, lblLongPress)

        // 3. If !(global["countdown"] > 0) -> stock immediate video recording.
        asm.loadConstString(1, countdownId)
        asm.getByVal(4, 0, 1)
        asm.loadConstInt(1, 0)
        asm.jLessEqual(4, 1, lblStock)

        // 4. Tap-to-record with timer ON: toggle countdown in native coordinator and restore idle circle
        //    (without morphing to red square, starting progressBar, or entering VIDEO_RECORDING yet!).
        emitSendTimerBridgeCommand(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = 0,
            rTmp0 = 1,
            rTmp1 = 2,
            rTmp2 = 3,
            secReg = 4,
        )
        asm.getEnvironment(1, 0) // CaptureSendButton env (r3)
        asm.loadFromEnv(2, 1, slots.resetEnvSlot)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.jmpFalse(2, lblRet)
        asm.call1(2, 2, 0)

        asm.bind(lblRet)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        asm.bind(lblLongPress)
        emitSendTimerBridgeCommand(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = 0,
            rTmp0 = 1,
            rTmp1 = 2,
            rTmp2 = 3,
            secReg = null,
        )

        // Stock immediate video recording (putCenterCircleInRecordingMode + startProgressBar + onStartRecording)
        asm.bind(lblStock)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:CaptureVideoSelfTimer",
            exceptionHandlerDelta = prefixLen,
        )
    }

    private fun patchCaptureButtonTap(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        slots: CaptureSendButtonSlots,
        mutation: HermesMutation.VolumeZoomAndTimer,
    ): RelocationResult {
        val orig = slots.tapFn
        require(!orig.overflowed) { "CaptureSendButton tap fn#${orig.index} uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "CaptureSendButton tap fn#${orig.index} carries debug info." }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val hwTapId = stringIds.getValue("hardware-tap")
        val endKeyId = stringIds.getValue("end")
        val countdownId = stringIds.getValue("countdown")
        val photoAfterCallPc = findPhotoTapAfterCaptureCallPc(origCode, hwTapId)
        val photoHapticsTailPc = findPhotoTapHapticsTailPc(origCode, photoAfterCallPc)

        // Insert a 5-byte JmpLong right after `handlePhotoCapture('hardware-tap')` and before
        // `runOnUI(depressCenterCircle)()` so hardware Volume key countdowns don't leave the circle depressed.
        val placeholder = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = photoAfterCallPc,
            insertedBlock = placeholder,
            label = "${mutation.label}:CaptureButtonTap",
        )
        val bodyWithJump = inserted.code
        val jmpSiteRelPc = inserted.insertedAtPc
        val resumeRelPc = inserted.origToNewPc.getValue(photoAfterCallPc)
        val hapticsTailRelPc = inserted.origToNewPc.getValue(photoHapticsTailPc)

        // orig uses r0..r4; we dedicate r5 = isTimerFire flag (0/1) and r6..r7 as scratch + Call2 (8 slots) = 16.
        val newFrameSize = maxOf(orig.frameSize, 8 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "CaptureButtonTap newFrameSize=$newFrameSize exceeds SmallFuncHeader max."
        }
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(bodyWithJump)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = bodyWithJump.size + 180)

        val lblPrologueDone = asm.createLabel("tapPrologueDone")

        // Prologue: record `r5 = (global["end"] === 1) ? 1 : 0`; if firing while already recording,
        // consume the flag and return early so a timer fire can NEVER stop an active manual recording!
        asm.loadConstInt(5, 0)
        asm.getGlobalObject(6)
        asm.loadConstString(7, endKeyId)
        asm.getByVal(0, 6, 7)
        asm.loadConstInt(1, 1)
        asm.jStrictNotEqual(0, 1, lblPrologueDone)
        asm.loadConstInt(5, 1)
        asm.getEnvironment(0, 0)
        asm.loadFromEnv(1, 0, slots.isRecordingEnvSlot)
        asm.jmpFalse(1, lblPrologueDone)
        asm.loadConstInt(0, 0)
        asm.putByVal(6, 7, 0)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        asm.bind(lblPrologueDone)
        val prefixLen = asm.pc
        asm.emitRaw(bodyWithJump)

        // Trampoline after `handlePhotoCapture('hardware-tap')`:
        // If timer-fired (r5 !== 0) or countdown <= 0 -> jump to resumePc (full depress + pulse + haptics).
        // If user pressed hardware Volume shutter with countdown > 0 -> skip depress/pulse, jump to haptics tail.
        val trampStartPc = asm.pc
        val lblRunDepress = asm.createLabel("tapRunDepress")
        asm.jmpTrue(5, lblRunDepress)
        asm.getGlobalObject(6)
        asm.loadConstString(7, countdownId)
        asm.getByVal(6, 6, 7)
        asm.loadConstInt(7, 0)
        asm.jLessEqual(6, 7, lblRunDepress)
        val toHapticsPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le((prefixLen + hapticsTailRelPc) - toHapticsPc)

        asm.bind(lblRunDepress)
        val toResumePc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le((prefixLen + resumeRelPc) - toResumePc)

        val finalCode = asm.finish()
        val absJmpSitePc = prefixLen + jmpSiteRelPc
        HbcOpcodes.writeU32Le(finalCode, absJmpSitePc + 1, (trampStartPc - absJmpSitePc).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:CaptureButtonTap",
            exceptionHandlerDelta = prefixLen,
        )
    }

    /**
     * Emits `VolumeKeyModule.addListener("locket:timer:" + (secReg ?: 0))` safely, skipping if the
     * native module is unavailable. Clobbers [rMod], [rTmp0], [rTmp1], [rTmp2].
     */
    private fun emitSendTimerBridgeCommand(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        rMod: Int,
        rTmp0: Int,
        rTmp1: Int,
        rTmp2: Int,
        secReg: Int?,
    ) {
        val locketId = stringIds.getValue("locket")
        val colonId = stringIds.getValue(":")
        val timerId = stringIds.getValue("timer")
        val addListenerId = stringIds.getValue("addListener")

        val lblHaveMod = asm.createLabel("timerBridgeMod")
        val lblSkip = asm.createLabel("timerBridgeSkip")

        emitLoadVolumeKeyModule(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = rMod,
            rTmp0 = rTmp0,
            rTmp1 = rTmp1,
            onLoaded = lblHaveMod,
            onMissing = lblSkip,
        )
        asm.bind(lblHaveMod)
        asm.loadConstString(rTmp0, locketId)
        asm.loadConstString(rTmp1, colonId)
        asm.add(rTmp0, rTmp0, rTmp1)
        asm.loadConstString(rTmp2, timerId)
        asm.add(rTmp0, rTmp0, rTmp2)
        asm.add(rTmp0, rTmp0, rTmp1)
        if (secReg != null) {
            asm.add(rTmp0, rTmp0, secReg)
        } else {
            asm.loadConstInt(rTmp2, 0)
            asm.add(rTmp0, rTmp0, rTmp2)
        }
        asm.getById(rTmp1, rMod, addListenerId)
        asm.jmpFalse(rTmp1, lblSkip)
        asm.call2(rTmp0, rTmp1, rMod, rTmp0)
        asm.bind(lblSkip)
    }

    // =========================================================================
    // SHARED EMITTERS & STRUCTURAL DISCOVERY HELPERS
    // =========================================================================

    private fun emitReadBadgeString(
        asm: HbcAssembler,
        stringIds: Map<String, Int>,
        rConst: Int,
        rDst: Int,
        rTmp: Int,
        badgeKeyId: Int,
        defaultShowBadge: Boolean,
    ) {
        val stringWordId = stringIds.getValue("string")
        val lblFallback = asm.createLabel("badgeFallback")
        val lblDone = asm.createLabel("badgeDone")

        asm.loadConstString(rTmp, badgeKeyId)
        asm.getByVal(rDst, rConst, rTmp)
        asm.typeOf(rTmp, rDst)
        asm.loadConstString(rConst, stringWordId)
        // Note: preserve rConst? Callers don't reuse rConst after emitReadBadgeString; use rTmp safely.
        // Wait: restore-free pattern using rDst + rTmp only:
        // Rewrite cleanly without clobbering rConst!
        asm.jStrictEqual(rTmp, rConst, lblDone)

        asm.bind(lblFallback)
        if (defaultShowBadge) {
            // Fallback string "[removed] " built strictly from stock HBC strings.
            asm.loadConstString(rDst, stringIds.getValue("["))
            asm.loadConstString(rTmp, stringIds.getValue("removed"))
            asm.add(rDst, rDst, rTmp)
            asm.loadConstString(rTmp, stringIds.getValue("]"))
            asm.add(rDst, rDst, rTmp)
            asm.loadConstString(rTmp, stringIds.getValue(" "))
            asm.add(rDst, rDst, rTmp)
        } else {
            asm.loadConstString(rDst, stringIds.getValue(""))
        }
        asm.bind(lblDone)
    }

    /**
     * Resolves and caches `VolumeKeyModule` onto `global["VolumeKeyModule"]` (trying Bridgeless
     * `__turboModuleProxy("VolumeKeyModule")` then Old Arch `nativeModuleProxy["VolumeKeyModule"]`).
     */
    private fun emitLoadVolumeKeyModule(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        rMod: Int,
        rTmp0: Int,
        rTmp1: Int,
        onLoaded: HbcAssembler.Label,
        onMissing: HbcAssembler.Label,
    ) {
        val turboProxyId = stringIds["__turboModuleProxy"]
        val legacyProxyId = stringIds["nativeModuleProxy"]
        val modNameId = stringIds.getValue("VolumeKeyModule")
        require(turboProxyId != null || legacyProxyId != null) {
            "Bundle lacks both '__turboModuleProxy' and 'nativeModuleProxy'."
        }

        val lblTryLegacy = asm.createLabel("vkTryLegacy")
        val lblCacheMod = asm.createLabel("vkCacheMod")

        // Fast path: rMod = global["VolumeKeyModule"]; if (rMod) goto onLoaded
        asm.getGlobalObject(rTmp0)
        asm.loadConstString(rTmp1, modNameId)
        asm.getByVal(rMod, rTmp0, rTmp1)
        asm.jmpTrue(rMod, onLoaded)

        if (turboProxyId != null) {
            asm.getProp(dst = rMod, obj = rTmp0, keyScratchReg = rTmp1, stringId = turboProxyId)
            asm.jmpFalse(rMod, if (legacyProxyId != null) lblTryLegacy else onMissing)
            asm.loadConstString(rTmp1, modNameId)
            asm.call2(dst = rMod, callee = rMod, thisArg = rTmp0, arg0 = rTmp1)
            if (legacyProxyId != null) {
                asm.jmpTrue(rMod, lblCacheMod)
            } else {
                asm.jmpFalse(rMod, onMissing)
                asm.jmp(lblCacheMod)
            }
        }

        if (legacyProxyId != null) {
            asm.bind(lblTryLegacy)
            asm.getProp(dst = rMod, obj = rTmp0, keyScratchReg = rTmp1, stringId = legacyProxyId)
            asm.jmpFalse(rMod, onMissing)
            asm.loadConstString(rTmp1, modNameId)
            asm.getByVal(rMod, rMod, rTmp1)
            asm.jmpFalse(rMod, onMissing)
        }

        asm.bind(lblCacheMod)
        asm.getGlobalObject(rTmp0)
        asm.loadConstString(rTmp1, modNameId)
        asm.putByVal(rTmp0, rTmp1, rMod)
        asm.jmp(onLoaded)
    }

    private fun emitAttachBridgeLongPressTrampoline(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        propsReg: Int,
        payloadReg: Int,
        tagStrId: Int,
        requireNoExistingHandler: Boolean,
        s0: Int,
        s1: Int,
        s2: Int,
        s3: Int,
        returnPc: Int,
    ) {
        val lblBack = asm.createLabel("copyBack")
        val lblHaveMod = asm.createLabel("copyHaveMod")
        val stringWordId = stringIds.getValue("string")
        val onLongPressId = stringIds.getValue("onLongPress")
        val locketId = stringIds.getValue("locket")
        val colonId = stringIds.getValue(":")
        val addListenerId = stringIds.getValue("addListener")
        val applyId = stringIds.getValue("apply")
        val bindId = stringIds.getValue("bind")

        // Require typeof payloadReg === "string" && payloadReg.length > 0 (truthy)
        asm.typeOf(s0, payloadReg)
        asm.loadConstString(s1, stringWordId)
        asm.jStrictNotEqual(s0, s1, lblBack)
        asm.jmpFalse(payloadReg, lblBack)

        if (requireNoExistingHandler) {
            asm.loadConstString(s1, onLongPressId)
            asm.getByVal(s0, propsReg, s1)
            asm.jmpTrue(s0, lblBack)
        }

        emitLoadVolumeKeyModule(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            rMod = s0,
            rTmp0 = s1,
            rTmp1 = s2,
            onLoaded = lblHaveMod,
            onMissing = lblBack,
        )

        asm.bind(lblHaveMod)
        // Step 1: s0 = mod.addListener.apply.bind(mod.addListener, mod)
        // Using Function.prototype.apply discards RN's trailing SyntheticEvent so TurboModule addListener(String)
        // always receives exactly 1 argument instead of crashing with "called with 2 arguments (expected: 1)".
        asm.getById(s1, s0, addListenerId)
        asm.jmpFalse(s1, lblBack)
        asm.getById(s2, s1, applyId)
        asm.jmpFalse(s2, lblBack)
        asm.getById(s3, s2, bindId)
        asm.jmpFalse(s3, lblBack)
        asm.call3(s0, s3, s2, s1, s0)

        // Step 2: s1 = "locket:<tag>:" + payloadReg; s2 = [s1]
        asm.loadConstString(s1, locketId)
        asm.loadConstString(s2, colonId)
        asm.add(s1, s1, s2)
        asm.loadConstString(s3, tagStrId)
        asm.add(s1, s1, s3)
        asm.add(s1, s1, s2)
        asm.add(s1, s1, payloadReg)
        asm.newArray(s2, 1)
        asm.putOwnByIndex(s2, s1, 0)

        // Step 3: s1 = step1.bind(undefined, [payload])
        asm.getById(s3, s0, bindId)
        asm.jmpFalse(s3, lblBack)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, s1)
        asm.call3(s1, s3, s0, s1, s2)

        // props["onLongPress"] = handler
        asm.loadConstString(s2, onLongPressId)
        asm.putByVal(propsReg, s2, s1)

        asm.bind(lblBack)
        val backPc = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(returnPc - backPc)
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
        require(!orig.overflowed) { "fn#${orig.index} ($siteLabel) unexpectedly uses overflowed header." }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) { "fn#${orig.index} ($siteLabel) unexpectedly carries debug info." }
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

    private fun collectCreateClosureTargets(code: ByteArray): List<Int> {
        val result = ArrayList<Int>()
        var pos = 0
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_CREATE_CLOSURE, OP_CREATE_GENERATOR_CLOSURE, OP_CREATE_GENERATOR ->
                    result.add(HbcOpcodes.readU16Le(code, pos + 3))
                OP_CREATE_CLOSURE_LONG_INDEX, OP_CREATE_GENERATOR_CLOSURE_LONG_INDEX, OP_CREATE_GENERATOR_LONG_INDEX ->
                    result.add(HbcOpcodes.readI32Le(code, pos + 3))
            }
            pos += len
        }
        return result
    }

    private fun findFirstEnv0LoadSlot(code: ByteArray): Int {
        var pos = 0
        var env0Reg = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_GET_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val lvl = code[pos + 2].toInt() and 0xff
                    if (lvl == 0) env0Reg = dst
                }
                OP_LOAD_FROM_ENVIRONMENT -> {
                    val env = code[pos + 2].toInt() and 0xff
                    if (env == env0Reg) return code[pos + 3].toInt() and 0xff
                }
                OP_LOAD_FROM_ENVIRONMENT_L -> {
                    val env = code[pos + 2].toInt() and 0xff
                    if (env == env0Reg) return HbcOpcodes.readU16Le(code, pos + 3)
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not resolve env[0] messages slot in DM unsend closure.")
    }

    private data class GroupWhereClauseSite(
        val whereCallPc: Int,
        val whereFnReg: Int,
        val queryReg: Int,
        val condReg: Int,
        val eqReg: Int,
    )

    private fun findGroupWhereClauseSite(
        code: ByteArray,
        eqId: Int,
        andId: Int,
        isNullId: Int,
        deletedAtId: Int,
    ): GroupWhereClauseSite {
        var pos = 0
        var eqFnReg = -1
        var eqResultReg = -1
        var andFnReg = -1
        var sawIsNull = false
        var sawDeletedAt = false
        var andResultReg = -1

        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            val sid = readGetByIdStringId(code, pos)
            if (sid != null) {
                val dst = code[pos + 1].toInt() and 0xff
                if (sid == eqId) eqFnReg = dst
                if (sid == andId) andFnReg = dst
                if (sid == isNullId) sawIsNull = true
                if (sid == deletedAtId && sawIsNull) sawDeletedAt = true
            } else if (op == OP_CALL3) {
                val dst = code[pos + 1].toInt() and 0xff
                val callee = code[pos + 2].toInt() and 0xff
                if (callee == eqFnReg && eqResultReg < 0) {
                    eqResultReg = dst
                } else if (callee == andFnReg && sawDeletedAt) {
                    andResultReg = dst
                }
            } else if (op == OP_CALL2 && andResultReg >= 0) {
                val callee = code[pos + 2].toInt() and 0xff
                val thisArg = code[pos + 3].toInt() and 0xff
                val arg0 = code[pos + 4].toInt() and 0xff
                if (arg0 == andResultReg && eqResultReg >= 0) {
                    return GroupWhereClauseSite(
                        whereCallPc = pos,
                        whereFnReg = callee,
                        queryReg = thisArg,
                        condReg = arg0,
                        eqReg = eqResultReg,
                    )
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate .where(and(eq(groupId), isNull(deletedAt))) in pageMessages.")
    }

    private fun findSingleRetPc(code: ByteArray, label: String): Int {
        var pos = 0
        var found = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (op == OP_RET) {
                require(found < 0) { "Expected single Ret in $label." }
                found = pos
            }
            pos += len
        }
        require(found >= 0) { "No Ret found in $label." }
        return found
    }

    private data class DynamicTextCallSite(
        val callPc: Int,
        val jsxReg: Int,
        val undefReg: Int,
        val compReg: Int,
        val propsReg: Int,
        val childrenReg: Int,
    )

    private fun findDynamicTextJsxCallSites(code: ByteArray, childrenId: Int): List<DynamicTextCallSite> {
        val result = ArrayList<DynamicTextCallSite>(2)
        var pos = 0
        var lastChildrenKeyReg = -1
        var lastPropsReg = -1
        var lastChildrenReg = -1

        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (op == HbcOpcodes.OP_LOAD_CONST_STRING) {
                val dst = code[pos + 1].toInt() and 0xff
                val sid = HbcOpcodes.readU16Le(code, pos + 2)
                if (sid == childrenId) lastChildrenKeyReg = dst
            } else if (op == HbcOpcodes.OP_LOAD_CONST_STRING_LONG_INDEX) {
                val dst = code[pos + 1].toInt() and 0xff
                val sid = HbcOpcodes.readI32Le(code, pos + 2)
                if (sid == childrenId) lastChildrenKeyReg = dst
            } else if (op == 0x46.toByte()) { // PutOwnByVal obj, val, key, enum
                val obj = code[pos + 1].toInt() and 0xff
                val value = code[pos + 2].toInt() and 0xff
                val key = code[pos + 3].toInt() and 0xff
                if (key == lastChildrenKeyReg) {
                    lastPropsReg = obj
                    lastChildrenReg = value
                }
            } else if (op == OP_CALL3 && lastPropsReg >= 0) {
                val jsxReg = code[pos + 2].toInt() and 0xff
                val undefReg = code[pos + 3].toInt() and 0xff
                val compReg = code[pos + 4].toInt() and 0xff
                val arg1 = code[pos + 5].toInt() and 0xff
                if (arg1 == lastPropsReg) {
                    result.add(
                        DynamicTextCallSite(
                            callPc = pos,
                            jsxReg = jsxReg,
                            undefReg = undefReg,
                            compReg = compReg,
                            propsReg = lastPropsReg,
                            childrenReg = lastChildrenReg,
                        ),
                    )
                    lastPropsReg = -1
                    lastChildrenReg = -1
                }
            }
            pos += len
        }
        return result
    }

    private data class AvatarFastImageSite(
        val afterCallPc: Int,
        val resultElemReg: Int,
        val sourceObjReg: Int,
        val envReg: Int,
        val rnEnvSlot: Int,
        val jsxEnvSlot: Int,
    )

    private fun findAvatarFastImageSite(
        code: ByteArray,
        profileUrlId: Int,
        uriId: Int,
        sourceId: Int,
        imageId: Int,
        jsxId: Int,
    ): AvatarFastImageSite {
        var pos = 0
        var envReg = -1
        var rnEnvSlot = -1
        var jsxEnvSlot = -1
        var lastEnvLoadedReg = -1
        var lastEnvLoadedSlot = -1
        var sawProfileUrlUri = false
        var lastSourceValReg = -1
        var lastPropsObjReg = -1

        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_GET_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val lvl = code[pos + 2].toInt() and 0xff
                    if (lvl == 0) envReg = dst
                }
                OP_LOAD_FROM_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = code[pos + 3].toInt() and 0xff
                    if (env == envReg) {
                        lastEnvLoadedReg = dst
                        lastEnvLoadedSlot = slot
                    }
                }
                OP_LOAD_FROM_ENVIRONMENT_L -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = HbcOpcodes.readU16Le(code, pos + 3)
                    if (env == envReg) {
                        lastEnvLoadedReg = dst
                        lastEnvLoadedSlot = slot
                    }
                }
            }
            val getSid = readGetByIdStringId(code, pos)
            if (getSid != null) {
                val obj = code[pos + 2].toInt() and 0xff
                if (getSid == imageId && obj == lastEnvLoadedReg && rnEnvSlot < 0) {
                    rnEnvSlot = lastEnvLoadedSlot
                }
                if (getSid == jsxId && obj == lastEnvLoadedReg && jsxEnvSlot < 0) {
                    jsxEnvSlot = lastEnvLoadedSlot
                }
            }
            val putSid = readPutNewOwnByIdStringId(code, pos)
            if (putSid != null) {
                val obj = code[pos + 1].toInt() and 0xff
                val valReg = code[pos + 2].toInt() and 0xff
                if (putSid == uriId) {
                    sawProfileUrlUri = true
                } else if (putSid == sourceId && sawProfileUrlUri) {
                    lastPropsObjReg = obj
                    lastSourceValReg = valReg
                }
            }
            if (op == OP_CALL3 && sawProfileUrlUri && lastPropsObjReg >= 0) {
                val dst = code[pos + 1].toInt() and 0xff
                val propsArg = code[pos + 5].toInt() and 0xff
                if (propsArg == lastPropsObjReg && envReg >= 0 && rnEnvSlot >= 0 && jsxEnvSlot >= 0) {
                    return AvatarFastImageSite(
                        afterCallPc = pos + len,
                        resultElemReg = dst,
                        sourceObjReg = lastSourceValReg,
                        envReg = envReg,
                        rnEnvSlot = rnEnvSlot,
                        jsxEnvSlot = jsxEnvSlot,
                    )
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate profile_picture_url FastImage jsx Call3 in AvatarV2InnerCircle.")
    }

    private data class HomeVolumeZoomSlots(
        val onPressFn: FunctionMeta,
        val onCameraTypeChangeFn: FunctionMeta,
        val zoomEnvSlot: Int,
        val deviceEnvSlot: Int,
        val reanimatedModEnvSlot: Int,
    )

    private data class CaptureSendButtonSlots(
        val photoWrapperFn: FunctionMeta,
        val startVideoFn: FunctionMeta,
        val tapFn: FunctionMeta,
        val resetEnvSlot: Int,
        val isRecordingEnvSlot: Int,
    )

    private fun extractHomeVolumeAndZoomSlots(
        doc: HbcDocument,
        homeCode: ByteArray,
        stringIds: Map<String, Int>,
    ): HomeVolumeZoomSlots {
        val useZoomId = stringIds.getValue("useZoom")
        val zoomId = stringIds.getValue("zoom")
        val useCameraDeviceId = stringIds.getValue("useCameraDevice")
        val useSharedValueId = stringIds.getValue("useSharedValue")
        val useVolumeKeysId = stringIds.getValue("useVolumeKeys")
        val onPressId = stringIds.getValue("onPress")
        val onCameraTypeChangeId = stringIds.getValue("onCameraTypeChange")

        var pos = 0
        var modEnvReg = -1
        var homeEnvReg = -1
        var lastModLoadReg = -1
        var lastModLoadSlot = -1
        var reanimatedSlot = -1

        var useDeviceFnReg = -1
        var deviceResultReg = -1
        var deviceSlot = -1

        var sawUseZoom = false
        var zoomResultReg = -1
        var zoomSlot = -1

        var sawUseVolumeKeys = false
        var lastClosureFnIdx = -1
        var onPressFnIdx = -1
        var onCameraTypeChangeFnIdx = -1
        val regToClosureFnIdx = HashMap<Int, Int>()

        while (pos < homeCode.size) {
            val op = homeCode[pos]
            val len = HbcOpcodes.stepInstruction(homeCode, pos, homeCode.size)
            when (op) {
                HbcOpcodes.OP_CREATE_ENVIRONMENT -> {
                    if (homeEnvReg < 0) homeEnvReg = homeCode[pos + 1].toInt() and 0xff
                }
                OP_GET_ENVIRONMENT -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val lvl = homeCode[pos + 2].toInt() and 0xff
                    if (lvl == 0 && modEnvReg < 0) modEnvReg = dst
                }
                OP_LOAD_FROM_ENVIRONMENT -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val env = homeCode[pos + 2].toInt() and 0xff
                    val slot = homeCode[pos + 3].toInt() and 0xff
                    if (env == modEnvReg) {
                        lastModLoadReg = dst
                        lastModLoadSlot = slot
                    }
                }
                OP_LOAD_FROM_ENVIRONMENT_L -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val env = homeCode[pos + 2].toInt() and 0xff
                    val slot = HbcOpcodes.readU16Le(homeCode, pos + 3)
                    if (env == modEnvReg) {
                        lastModLoadReg = dst
                        lastModLoadSlot = slot
                    }
                }
                OP_CREATE_CLOSURE, OP_CREATE_CLOSURE_LONG_INDEX -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val targetIdx = if (op == OP_CREATE_CLOSURE) {
                        HbcOpcodes.readU16Le(homeCode, pos + 3)
                    } else {
                        HbcOpcodes.readI32Le(homeCode, pos + 3)
                    }
                    lastClosureFnIdx = targetIdx
                    regToClosureFnIdx[dst] = targetIdx
                }
                OP_CALL2 -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val callee = homeCode[pos + 2].toInt() and 0xff
                    if (callee == useDeviceFnReg && deviceResultReg < 0) {
                        deviceResultReg = dst
                    }
                }
                OP_CALL3 -> {
                    val dst = homeCode[pos + 1].toInt() and 0xff
                    val arg0 = homeCode[pos + 4].toInt() and 0xff
                    val wrapped = regToClosureFnIdx[arg0]
                    if (wrapped != null) {
                        regToClosureFnIdx[dst] = wrapped
                    }
                }
                OP_STORE_TO_ENVIRONMENT, OP_STORE_TO_ENVIRONMENT_L -> {
                    val env = homeCode[pos + 1].toInt() and 0xff
                    val slot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        homeCode[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(homeCode, pos + 2)
                    }
                    val valReg = homeCode[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                    if (env == homeEnvReg) {
                        if (valReg == deviceResultReg && deviceSlot < 0) deviceSlot = slot
                        if (valReg == zoomResultReg && zoomSlot < 0) zoomSlot = slot
                    }
                }
            }

            val getSid = readGetByIdStringId(homeCode, pos)
            if (getSid != null) {
                val dst = homeCode[pos + 1].toInt() and 0xff
                val obj = homeCode[pos + 2].toInt() and 0xff
                if (getSid == useSharedValueId && obj == lastModLoadReg && reanimatedSlot < 0) {
                    reanimatedSlot = lastModLoadSlot
                }
                if (getSid == useCameraDeviceId && useDeviceFnReg < 0) {
                    useDeviceFnReg = dst
                }
                if (getSid == useZoomId) {
                    sawUseZoom = true
                }
                if (getSid == zoomId && sawUseZoom && zoomResultReg < 0) {
                    zoomResultReg = dst
                }
                if (getSid == useVolumeKeysId) {
                    sawUseVolumeKeys = true
                }
            }

            val putSid = readPutNewOwnByIdStringId(homeCode, pos)
            if (putSid == onPressId && sawUseVolumeKeys && onPressFnIdx < 0 && lastClosureFnIdx >= 0) {
                onPressFnIdx = lastClosureFnIdx
            } else if (putSid == onCameraTypeChangeId && onCameraTypeChangeFnIdx < 0) {
                val valReg = homeCode[pos + 2].toInt() and 0xff
                regToClosureFnIdx[valReg]?.let { onCameraTypeChangeFnIdx = it }
            }

            pos += len
        }

        require(onPressFnIdx >= 0) { "Could not locate Home useVolumeKeys onPress closure." }
        require(onCameraTypeChangeFnIdx >= 0) { "Could not locate Home onCameraTypeChange closure." }
        require(zoomSlot >= 0) { "Could not locate Home zoom env slot." }
        require(deviceSlot >= 0) { "Could not locate Home cameraDevice env slot." }
        require(reanimatedSlot >= 0) { "Could not locate Home react-native-reanimated module env slot." }

        return HomeVolumeZoomSlots(
            onPressFn = doc.readFunctionMeta(onPressFnIdx),
            onCameraTypeChangeFn = doc.readFunctionMeta(onCameraTypeChangeFnIdx),
            zoomEnvSlot = zoomSlot,
            deviceEnvSlot = deviceSlot,
            reanimatedModEnvSlot = reanimatedSlot,
        )
    }

    private fun extractCaptureSendButtonSlots(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
    ): CaptureSendButtonSlots {
        val emptyNameId = stringIds.getValue("")
        val anchorIds = listOf(
            stringIds.getValue("onStartRecording"),
            stringIds.getValue("onStopRecording"),
            stringIds.getValue("putCenterCircleInRecordingMode"),
            stringIds.getValue("handleStartVideoRecording"),
            stringIds.getValue("useImperativeHandle"),
        )
        val candidates = doc.functionsNamed(emptyNameId).filter { fn ->
            fn.paramCount == 3 && HbcDecoder.containsAllStringRefs(doc, fn, anchorIds)
        }
        require(candidates.size == 1) {
            "Expected 1 CaptureSendButton render function, found ${candidates.size}."
        }
        val csbFn = candidates.single()
        val csbCode = doc.copySlice(csbFn.codeOffset, csbFn.codeSize)

        val isRecordingId = stringIds.getValue("isRecording")
        val handleStartVideoId = stringIds.getValue("handleStartVideoRecording")
        val resetId = stringIds.getValue("reset")
        val tapId = stringIds.getValue("tap")
        val startLongPressId = stringIds.getValue("startLongPress")
        val releaseFromTimeoutId = stringIds.getValue("releaseLongPressFromTimeout")
        val cameraTypeId = stringIds.getValue("HomeCameraType")
        val videoConstId = stringIds.getValue("VIDEO")
        val hwTapId = stringIds.getValue("hardware-tap")
        val shouldResetId = stringIds.getValue("CAPTURE_BUTTON_SHOULD_RESET")

        var pos = 0
        var csbEnvReg = -1
        var isRecordingReg = -1
        var isRecordingEnvSlot = -1
        var startVideoFnIdx = -1
        val regToClosureFnIdx = HashMap<Int, Int>()
        val allClosures = ArrayList<Int>()

        while (pos < csbCode.size) {
            val op = csbCode[pos]
            val len = HbcOpcodes.stepInstruction(csbCode, pos, csbCode.size)
            when (op) {
                HbcOpcodes.OP_CREATE_ENVIRONMENT -> {
                    if (csbEnvReg < 0) csbEnvReg = csbCode[pos + 1].toInt() and 0xff
                }
                OP_CREATE_CLOSURE, OP_CREATE_CLOSURE_LONG_INDEX -> {
                    val dst = csbCode[pos + 1].toInt() and 0xff
                    val targetIdx = if (op == OP_CREATE_CLOSURE) {
                        HbcOpcodes.readU16Le(csbCode, pos + 3)
                    } else {
                        HbcOpcodes.readI32Le(csbCode, pos + 3)
                    }
                    regToClosureFnIdx[dst] = targetIdx
                    allClosures.add(targetIdx)
                }
                OP_CALL3 -> {
                    val dst = csbCode[pos + 1].toInt() and 0xff
                    val arg0 = csbCode[pos + 4].toInt() and 0xff
                    regToClosureFnIdx[arg0]?.let { regToClosureFnIdx[dst] = it }
                }
                OP_STORE_TO_ENVIRONMENT, OP_STORE_TO_ENVIRONMENT_L -> {
                    val env = csbCode[pos + 1].toInt() and 0xff
                    val slot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        csbCode[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(csbCode, pos + 2)
                    }
                    val valReg = csbCode[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                    if (env == csbEnvReg && valReg == isRecordingReg && isRecordingEnvSlot < 0) {
                        isRecordingEnvSlot = slot
                    }
                }
            }
            val getSid = readGetByIdStringId(csbCode, pos)
            if (getSid == isRecordingId && isRecordingReg < 0) {
                isRecordingReg = csbCode[pos + 1].toInt() and 0xff
            }
            val putSid = readPutNewOwnByIdStringId(csbCode, pos)
            if (putSid == handleStartVideoId && startVideoFnIdx < 0) {
                val valReg = csbCode[pos + 2].toInt() and 0xff
                regToClosureFnIdx[valReg]?.let { startVideoFnIdx = it }
            }
            pos += len
        }

        val distinctClosures = allClosures.distinct().map { doc.readFunctionMeta(it) }

        val imperativeHandleFn = distinctClosures.singleOrNull { fn ->
            HbcDecoder.containsAllStringRefs(doc, fn, listOf(resetId, tapId, startLongPressId, releaseFromTimeoutId))
        } ?: throw IllegalArgumentException("Could not locate CaptureSendButton useImperativeHandle closure.")
        val resetEnvSlot = findImperativeHandleEnvSlot(
            doc.copySlice(imperativeHandleFn.codeOffset, imperativeHandleFn.codeSize),
            resetId,
        )

        val tapFn = distinctClosures.singleOrNull { fn ->
            HbcDecoder.containsAllStringRefs(doc, fn, listOf(cameraTypeId, videoConstId, hwTapId))
        } ?: throw IllegalArgumentException("Could not locate CaptureSendButton tap closure.")

        var photoWrapperFn: FunctionMeta? = null
        for (cand in distinctClosures) {
            if (cand.codeSize !in 24..64) continue
            val cCode = doc.copySlice(cand.codeOffset, cand.codeSize)
            val genTargets = collectGeneratorClosureTargets(cCode)
            if (genTargets.size != 1) continue
            val genFn = doc.readFunctionMeta(genTargets.single())
            val genCode = doc.copySlice(genFn.codeOffset, genFn.codeSize)
            val innerGens = collectCreateClosureTargets(genCode)
            val matchesPhoto = HbcDecoder.containsAllStringRefs(doc, genFn, listOf(hwTapId, shouldResetId)) ||
                innerGens.any {
                    HbcDecoder.containsAllStringRefs(doc, doc.readFunctionMeta(it), listOf(hwTapId, shouldResetId))
                }
            if (matchesPhoto) {
                val wrappers = collectPlainCreateClosureTargets(cCode)
                if (wrappers.size == 1) {
                    require(photoWrapperFn == null) { "Ambiguous handlePhotoCapture wrapper in CaptureSendButton." }
                    photoWrapperFn = doc.readFunctionMeta(wrappers.single())
                }
            }
        }

        require(isRecordingEnvSlot >= 0) { "Could not locate CaptureSendButton isRecording env slot." }
        require(startVideoFnIdx >= 0) { "Could not locate CaptureSendButton handleStartVideoRecording closure." }
        val resolvedPhotoWrapper = photoWrapperFn
            ?: throw IllegalArgumentException("Could not locate CaptureSendButton handlePhotoCapture wrapper closure.")

        return CaptureSendButtonSlots(
            photoWrapperFn = resolvedPhotoWrapper,
            startVideoFn = doc.readFunctionMeta(startVideoFnIdx),
            tapFn = tapFn,
            resetEnvSlot = resetEnvSlot,
            isRecordingEnvSlot = isRecordingEnvSlot,
        )
    }

    private fun findImperativeHandleEnvSlot(code: ByteArray, propId: Int): Int {
        var pos = 0
        var env0Reg = -1
        val regToSlot = HashMap<Int, Int>()
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_GET_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val lvl = code[pos + 2].toInt() and 0xff
                    if (lvl == 0) env0Reg = dst
                }
                OP_LOAD_FROM_ENVIRONMENT -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = code[pos + 3].toInt() and 0xff
                    if (env == env0Reg) regToSlot[dst] = slot
                }
                OP_LOAD_FROM_ENVIRONMENT_L -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val env = code[pos + 2].toInt() and 0xff
                    val slot = HbcOpcodes.readU16Le(code, pos + 3)
                    if (env == env0Reg) regToSlot[dst] = slot
                }
            }
            val putSid = readPutNewOwnByIdStringId(code, pos)
            if (putSid == propId) {
                val valReg = code[pos + 2].toInt() and 0xff
                return regToSlot[valReg]
                    ?: throw IllegalArgumentException("ImperativeHandle property $propId did not load from env[0].")
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate property $propId in CaptureSendButton useImperativeHandle.")
    }

    private fun findPhotoTapAfterCaptureCallPc(code: ByteArray, hwTapId: Int): Int {
        var pos = 0
        var lastHwTapReg = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                HbcOpcodes.OP_LOAD_CONST_STRING -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val sid = HbcOpcodes.readU16Le(code, pos + 2)
                    if (sid == hwTapId) lastHwTapReg = dst
                }
                HbcOpcodes.OP_LOAD_CONST_STRING_LONG_INDEX -> {
                    val dst = code[pos + 1].toInt() and 0xff
                    val sid = HbcOpcodes.readI32Le(code, pos + 2)
                    if (sid == hwTapId) lastHwTapReg = dst
                }
                OP_CALL2 -> {
                    val arg0 = code[pos + 4].toInt() and 0xff
                    if (arg0 == lastHwTapReg) {
                        return pos + len
                    }
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate handlePhotoCapture('hardware-tap') Call2 in CaptureSendButton.tap.")
    }

    private fun findPhotoTapHapticsTailPc(code: ByteArray, afterCallPc: Int): Int {
        // Walk from afterCallPc to the first Ret; the triggerHaptics() call is the LoadFromEnvironment
        // immediately preceding the final Call1 before that Ret.
        var pos = afterCallPc
        var lastLoadPc = -1
        var lastCall1LoadPc = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_LOAD_FROM_ENVIRONMENT, OP_LOAD_FROM_ENVIRONMENT_L -> lastLoadPc = pos
                HbcOpcodes.OP_CALL1 -> if (lastLoadPc >= 0) lastCall1LoadPc = lastLoadPc
                OP_RET -> {
                    require(lastCall1LoadPc > afterCallPc) {
                        "Could not locate triggerHaptics() tail before Photo Ret in CaptureSendButton.tap."
                    }
                    return lastCall1LoadPc
                }
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate Photo branch Ret in CaptureSendButton.tap.")
    }

    private fun collectGeneratorClosureTargets(code: ByteArray): List<Int> {
        val result = ArrayList<Int>()
        var pos = 0
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_CREATE_GENERATOR_CLOSURE -> result.add(HbcOpcodes.readU16Le(code, pos + 3))
                OP_CREATE_GENERATOR_CLOSURE_LONG_INDEX -> result.add(HbcOpcodes.readI32Le(code, pos + 3))
            }
            pos += len
        }
        return result
    }

    private fun collectPlainCreateClosureTargets(code: ByteArray): List<Int> {
        val result = ArrayList<Int>()
        var pos = 0
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            when (op) {
                OP_CREATE_CLOSURE -> result.add(HbcOpcodes.readU16Le(code, pos + 3))
                OP_CREATE_CLOSURE_LONG_INDEX -> result.add(HbcOpcodes.readI32Le(code, pos + 3))
            }
            pos += len
        }
        return result
    }

    private data class CaptureTapBlockSite(
        val tapBlockPc: Int,
        val captureButtonRefEnvSlot: Int,
    )

    private fun findCaptureTapBlockSite(code: ByteArray, currentId: Int, tapId: Int): CaptureTapBlockSite {
        var pos = 0
        var lastLoadFromEnvPc = -1
        var lastLoadFromEnvSlot = -1
        var sawCurrent = false
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (op == OP_LOAD_FROM_ENVIRONMENT) {
                lastLoadFromEnvPc = pos
                lastLoadFromEnvSlot = code[pos + 3].toInt() and 0xff
            } else if (op == OP_LOAD_FROM_ENVIRONMENT_L) {
                lastLoadFromEnvPc = pos
                lastLoadFromEnvSlot = HbcOpcodes.readU16Le(code, pos + 3)
            }
            val sid = readGetByIdStringId(code, pos)
            if (sid == currentId) {
                sawCurrent = true
            } else if (sid == tapId && sawCurrent && lastLoadFromEnvPc >= 0 && lastLoadFromEnvSlot >= 0) {
                return CaptureTapBlockSite(lastLoadFromEnvPc, lastLoadFromEnvSlot)
            }
            pos += len
        }
        throw IllegalArgumentException("Could not locate captureButtonRef.current.tap() block in Home volume onPress.")
    }

    private fun readGetByIdStringId(code: ByteArray, pos: Int): Int? = when (code[pos]) {
        OP_GET_BY_ID_SHORT -> code[pos + 4].toInt() and 0xff
        OP_GET_BY_ID -> HbcOpcodes.readU16Le(code, pos + 4)
        OP_GET_BY_ID_LONG -> HbcOpcodes.readI32Le(code, pos + 4)
        else -> null
    }

    private fun readPutNewOwnByIdStringId(code: ByteArray, pos: Int): Int? = when (code[pos]) {
        OP_PUT_NEW_OWN_BY_ID_SHORT -> code[pos + 3].toInt() and 0xff
        OP_PUT_NEW_OWN_BY_ID -> HbcOpcodes.readU16Le(code, pos + 3)
        OP_PUT_NEW_OWN_BY_ID_LONG -> HbcOpcodes.readI32Le(code, pos + 3)
        else -> null
    }

    private data class Quad(val a: Int, val b: Int, val c: Int, val d: Int)
}
