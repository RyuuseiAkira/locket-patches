// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/CommunityEnhancementsRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Monthly Rewind 24/7, friend-list @username & camera fallback HBC v96 rewriters
// Adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches & toidicakhia/morphe-app-patches.

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_FALSE_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_UNREACHABLE

/**
 * Structured HBC v96 rewriters for community-inspired enhancements integrated into the single-pass
 * [HermesPatcher] session (GPL-3.0 credit: `k4z3x0r/kazexor-patches` and
 * `toidicakhia/morphe-app-patches`):
 *
 * 1. [applyUnlockMonthlyRewind247]: guards `androidWidgetRewindMonthlySchedule()` behind
 *    `RNFBConfigModule[configKey]`, loading a schema-validated 24/7 monthly schedule JSON string
 *    from `RNFBConfigModule[scheduleValueKey]` directly into Locket's own
 *    `RewindScheduleJsonCodec.safeParse(...)` path.
 * 2. [applyShowUsernamesInFriendLists]: structurally locates the `mutualCount !== undefined &&
 *    mutualCount <= 0` short-circuit guard preceding `<LocketText>{username}</LocketText>` inside
 *    `AddFriendFromContact` via [HbcDecoder] (zero raw byte-pattern matching) and rewrites it to
 *    branch straight to the `!!username` check so every friend result renders its `@username`.
 * 3. [applyCapCameraPhotoResolution]: structurally locates `CommonResolutions.UHD_4_3` inside
 *    `usePhotoOutput` via [HbcDecoder.decodeGetById] and rewrites its identifier operand in-place
 *    to `FHD_4_3` (1440x1920), validated with [HbcValidator].
 * 4. [applyFasterPhotoFallback]: structurally locates the `"balanced"` string literal fallback for
 *    `qualityPrioritization` inside `usePhotoOutput` via [HbcDecoder.matchLoadConstString] and
 *    rewrites its string operand in-place to `"speed"`, validated with [HbcValidator].
 * 5. [applyInjectVietnameseCaptionPresets]: structurally guards `overlayItems()` behind
 *    `RNFBConfigModule[configKey]`, returning the full dynamic JSON published under
 *    `RNFBConfigModule[payloadValueKey]` (combining Stock + Trend VN + custom gradient caption
 *    cards) and falling back to stock `overlayItems()` when disabled or empty.
 */
internal object CommunityEnhancementsRewriter {

    private const val OP_NOT: Byte = 0x0b
    private const val OP_LESS_EQ: Byte = 0x13

    private data class DecodedInsn(val pc: Int, val len: Int)

    /**
     * Guards `androidWidgetRewindMonthlySchedule()` behind `RNFBConfigModule[configKey]`: when
     * active, reads the dynamic 24/7 schedule JSON string from `RNFBConfigModule[scheduleValueKey]`
     * into the `safeParse` argument register, initializes `envReg = GetEnvironment(0)`, and jumps
     * directly into Locket's own `RewindScheduleJsonCodec.safeParse(...)` path.
     */
    fun applyUnlockMonthlyRewind247(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.UnlockMonthlyRewind247,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "androidWidgetRewindMonthlySchedule",
            requiredStrings = listOf("widget_rewind_monthly_schedule", "RewindScheduleJsonCodec", "safeParse"),
        )
        require(!orig.overflowed) {
            "fn#${orig.index} (androidWidgetRewindMonthlySchedule) unexpectedly uses overflowed header."
        }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "fn#${orig.index} (androidWidgetRewindMonthlySchedule) unexpectedly carries debug info."
        }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val codecStrId = stringIds.getValue("RewindScheduleJsonCodec")
        val safeParseStrId = stringIds.getValue("safeParse")
        val insns = decodeAll(origCode)

        // Locate LoadFromEnvironment -> GetById(RewindScheduleJsonCodec) -> GetById(safeParse) -> Call2(..., jsonReg).
        var parseStartOffset = -1
        var envReg = -1
        var jsonReg = -1
        for (i in 1 until insns.size - 2) {
            val codecGet = HbcDecoder.decodeGetById(origCode, insns[i].pc) ?: continue
            if (codecGet.stringId != codecStrId) continue

            val loadEnv = HbcDecoder.decodeLoadFromEnvironment(origCode, insns[i - 1].pc)
                ?: throw IllegalArgumentException(
                    "Expected LoadFromEnvironment before RewindScheduleJsonCodec in androidWidgetRewindMonthlySchedule.",
                )
            val safeParseGet = HbcDecoder.decodeGetById(origCode, insns[i + 1].pc)
            require(safeParseGet != null && safeParseGet.stringId == safeParseStrId) {
                "Expected GetById(safeParse) after RewindScheduleJsonCodec in androidWidgetRewindMonthlySchedule."
            }
            val safeParseCall = HbcDecoder.decodeCall(origCode, insns[i + 2].pc)
            require(safeParseCall != null && safeParseCall.argRegs.size >= 2) {
                "Expected Call2 invoking RewindScheduleJsonCodec.safeParse in androidWidgetRewindMonthlySchedule."
            }
            require(parseStartOffset < 0) {
                "Ambiguous RewindScheduleJsonCodec.safeParse site in androidWidgetRewindMonthlySchedule."
            }
            parseStartOffset = insns[i - 1].pc
            envReg = loadEnv.envReg
            jsonReg = safeParseCall.argRegs[1]
        }
        require(parseStartOffset > 0 && envReg >= 0 && jsonReg >= 0) {
            "Could not locate RewindScheduleJsonCodec.safeParse entry in androidWidgetRewindMonthlySchedule."
        }
        require(jsonReg != envReg) {
            "Unexpected register collision between envReg (r$envReg) and safeParse jsonReg (r$jsonReg)."
        }

        val prefixWrites = LinkedHashMap<Int, MutableList<Byte>>()
        for (insn in insns) {
            if (insn.pc >= parseStartOffset) break
            val access = HbcOpcodes.instructionRegAccess(origCode, insn.pc, origCode.size)
            val op = origCode[insn.pc]
            for (r in access.writes) {
                prefixWrites.getOrPut(r) { ArrayList(2) }.add(op)
            }
        }
        val skippedWrites = (prefixWrites.keys + setOf(0, 1, 2)) - setOf(envReg, jsonReg)
        val undefinedRegsToInit = ArrayList<Int>()
        for (r in skippedWrites) {
            if (HbcDecoder.canReadBeforeWrite(origCode, listOf(parseStartOffset), r)) {
                val writes = prefixWrites[r]
                val exclusivelyUndefined = !writes.isNullOrEmpty() && writes.all { it == OP_LOAD_CONST_UNDEFINED }
                require(exclusivelyUndefined) {
                    "Skipped prefix in androidWidgetRewindMonthlySchedule writes live register r$r with non-undefined value before safeParse."
                }
                undefinedRegsToInit.add(r)
            }
        }

        val configKeyId = stringIds.getValue(mutation.configKey)
        val scheduleKeyId = stringIds.getValue(mutation.scheduleValueKey)
        val maxUndefReg = undefinedRegsToInit.maxOrNull() ?: -1
        val minNeededFrame = maxOf(3, jsonReg + 1, envReg + 1, maxUndefReg + 1) + CALL2_OUTGOING_SLOTS
        val newFrameSize = maxOf(orig.frameSize, minNeededFrame)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Guarded androidWidgetRewindMonthlySchedule frameSize ($newFrameSize) exceeds SmallFuncHeader max."
        }
        if (HbcDecoder.containsStackTopCallOp(origCode)) {
            require(newFrameSize == orig.frameSize) {
                "androidWidgetRewindMonthlySchedule contains stack-top call/construct op and cannot change frameSize " +
                    "(${orig.frameSize} -> $newFrameSize)."
            }
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 180)
        val lblStub = asm.createLabel("rewindStub")
        val lblOrig = asm.createLabel("rewindOrig")
        val lblParse = asm.createLabel("rewindParse")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 0,
            r1 = 1,
            r2 = 2,
            configKeyId = configKeyId,
            onTrue = lblStub,
            onFalse = lblOrig,
        )

        // Emit stock origCode contiguously so all internal short jumps inside origCode remain exact.
        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode, 0, parseStartOffset)
        asm.bind(lblParse)
        asm.emitRaw(origCode, parseStartOffset, origCode.size - parseStartOffset)

        asm.bind(lblStub)
        // r1 holds cached RNFBConfigModule constants; load dynamic 24/7 JSON string into jsonReg.
        asm.loadConstString(2, scheduleKeyId)
        asm.getByVal(jsonReg, 1, 2)
        asm.jmpFalse(jsonReg, lblOrig)
        // Initialize environment register expected by LoadFromEnvironment at lblParse, plus any undefined-only prefix registers.
        asm.emitRaw(byteArrayOf(OP_GET_ENVIRONMENT, envReg.toByte(), 0x00))
        for (undefReg in undefinedRegsToInit) {
            asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, undefReg)
        }
        asm.jmp(lblParse)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = mutation.label,
            exceptionHandlerDelta = prefixLen,
        )
    }

    /**
     * Guards `overlayItems()` behind `RNFBConfigModule[configKey]`: when active, returns the full
     * dynamic JSON string published by `LocketPatchesRuntime` under `mutation.payloadValueKey`
     * (combining Stock + Trend VN + custom caption cards with no in-place UTF-16LE length cap);
     * when disabled or empty, falls back cleanly to the stock `overlayItems()` body.
     *
     * Adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches (zero raw hex byte patterns;
     * validated through [HbcRelocator.relocateSmallFunction] + [HbcValidator]).
     */
    fun applyInjectVietnameseCaptionPresets(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.InjectVietnameseCaptionPresets,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "overlayItems",
            requiredStrings = listOf("overlay_items"),
        )
        require(!orig.overflowed) {
            "fn#${orig.index} (overlayItems) unexpectedly uses overflowed header."
        }
        require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "fn#${orig.index} (overlayItems) unexpectedly carries debug info."
        }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val configKeyId = stringIds.getValue(mutation.configKey)
        val payloadKeyId = stringIds.getValue(mutation.payloadValueKey)
        val newFrameSize = maxOf(orig.frameSize, 3 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Guarded overlayItems frameSize ($newFrameSize) exceeds SmallFuncHeader max."
        }
        if (HbcDecoder.containsStackTopCallOp(origCode)) {
            require(newFrameSize == orig.frameSize) {
                "overlayItems contains stack-top call/construct op and cannot change frameSize " +
                    "(${orig.frameSize} -> $newFrameSize)."
            }
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 180)
        val lblStub = asm.createLabel("vnStub")
        val lblOrig = asm.createLabel("vnOrig")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 0,
            r1 = 1,
            r2 = 2,
            configKeyId = configKeyId,
            onTrue = lblStub,
            onFalse = lblOrig,
        )

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        asm.bind(lblStub)
        // r1 holds the cached RNFBConfigModule constants snapshot.
        asm.loadConstString(2, payloadKeyId)
        asm.getByVal(0, 1, 2)
        asm.jmpFalse(0, lblOrig)
        asm.ret(0)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = mutation.label,
            exceptionHandlerDelta = prefixLen,
        )
    }

    /**
     * Removes the `mutualCount !== undefined && mutualCount <= 0` guard in `AddFriendFromContact`
     * so every friend search result and contact suggestion displays its `@username` whenever the
     * contact has a truthy `username` field.
     *
     * Locates the exact guard structurally via [HbcDecoder]:
     * 1. Finds the unique `GetById*` loading `"username"` into `usernameReg`.
     * 2. Finds the unique `PutNewOwnById*` storing `usernameReg` into `"children"` (`<LocketText>`).
     * 3. Matches the unique preceding short-circuit chain:
     *    `JmpFalse -> jmp2 ; LessEq boolReg, ... ; JmpFalse(boolReg) -> jmp3 ; Not tmp, usernameReg ;
     *     Not boolReg, tmp ; JmpFalse(boolReg) -> afterRender`.
     * 4. Rewrites the first `JmpFalse` in-place to an unconditional `Jmp` to `Not tmp, usernameReg`
     *    (preserving the earlier `StrictNeq` result used by sibling JSX elements) and validates the
     *    resulting function with [HbcValidator].
     */
    fun applyShowUsernamesInFriendLists(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ShowUsernamesInFriendLists,
    ): AppliedSite {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "AddFriendFromContact",
            requiredStrings = listOf("username", "mutualFriendCount", "LocketText", "children"),
        )
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insns = decodeAll(origCode)
        val usernameStrId = stringIds.getValue("username")
        val childrenStrId = stringIds.getValue("children")

        // 1. Locate unique `GetById* usernameReg, ..., "username"`.
        var usernameLoadIdx = -1
        var usernameReg = -1
        for (i in insns.indices) {
            val g = HbcDecoder.decodeGetById(origCode, insns[i].pc) ?: continue
            if (g.stringId == usernameStrId) {
                require(usernameLoadIdx < 0) {
                    "Ambiguous 'username' GetById site in AddFriendFromContact fn#${orig.index}."
                }
                usernameLoadIdx = i
                usernameReg = g.dstReg
            }
        }
        require(usernameLoadIdx >= 0) {
            "Could not locate 'username' property load in AddFriendFromContact fn#${orig.index}."
        }

        // 2. Locate unique `PutNewOwnById* ..., usernameReg, "children"` rendering the username text.
        var childrenPutIdx = -1
        for (i in (usernameLoadIdx + 1) until insns.size) {
            val p = HbcDecoder.decodePutNewOwnById(origCode, insns[i].pc) ?: continue
            if (p.stringId == childrenStrId && p.valReg == usernameReg) {
                require(childrenPutIdx < 0) {
                    "Ambiguous 'children' PutNewOwnById site for username r$usernameReg in AddFriendFromContact fn#${orig.index}."
                }
                childrenPutIdx = i
            }
        }
        require(childrenPutIdx > usernameLoadIdx) {
            "Could not locate <LocketText>{username}</LocketText> children prop in AddFriendFromContact fn#${orig.index}."
        }
        val childrenPutPc = insns[childrenPutIdx].pc

        // 3. Locate the unique `Not tmp, usernameReg ; Not boolReg, tmp ; JmpFalse(boolReg) -> afterRender`
        //    guard chain preceded by `JmpFalse -> jmp2 ; LessEq boolReg ; JmpFalse(boolReg) -> jmp3`.
        var matchedGuardIdx = -1
        var matchedNot1Pc = -1
        for (i in (usernameLoadIdx + 4) until (childrenPutIdx - 2)) {
            val not1Pc = insns[i].pc
            if (origCode[not1Pc] != OP_NOT) continue
            val not1Dst = origCode[not1Pc + 1].toInt() and 0xff
            val not1Src = origCode[not1Pc + 2].toInt() and 0xff
            if (not1Src != usernameReg) continue

            val not2Pc = insns[i + 1].pc
            if (origCode[not2Pc] != OP_NOT) continue
            val boolReg = origCode[not2Pc + 1].toInt() and 0xff
            val not2Src = origCode[not2Pc + 2].toInt() and 0xff
            if (not2Src != not1Dst) continue

            val jmp3Pc = insns[i + 2].pc
            val jmp3 = decodeJmpFalse(origCode, jmp3Pc) ?: continue
            if (jmp3.condReg != boolReg || jmp3.targetRelPc <= childrenPutPc) continue

            val jmp2Pc = insns[i - 1].pc
            val jmp2 = decodeJmpFalse(origCode, jmp2Pc) ?: continue
            if (jmp2.condReg != boolReg || jmp2.targetRelPc != jmp3Pc) continue

            val lessEqPc = insns[i - 2].pc
            if (origCode[lessEqPc] != OP_LESS_EQ) continue
            val lessEqDst = origCode[lessEqPc + 1].toInt() and 0xff
            if (lessEqDst != boolReg) continue

            val jmp1Pc = insns[i - 3].pc
            val jmp1 = decodeJmpFalse(origCode, jmp1Pc) ?: continue
            if (jmp1.targetRelPc != jmp2Pc) continue

            require(matchedGuardIdx < 0) {
                "Ambiguous username visibility guard in AddFriendFromContact fn#${orig.index}."
            }
            matchedGuardIdx = i - 3
            matchedNot1Pc = not1Pc
        }
        require(matchedGuardIdx >= 0) {
            "Could not locate mutual-friends username guard in AddFriendFromContact fn#${orig.index}."
        }

        val jmp1Pc = insns[matchedGuardIdx].pc
        val jmp1Len = insns[matchedGuardIdx].len
        val jmp1Op = origCode[jmp1Pc]
        val delta = matchedNot1Pc - jmp1Pc

        val replacement = when (jmp1Op) {
            OP_JMP_FALSE -> {
                require(jmp1Len == 3) { "Unexpected JmpFalse instruction length ($jmp1Len)." }
                require(delta in Byte.MIN_VALUE..Byte.MAX_VALUE) {
                    "Username guard Jmp delta ($delta) exceeds Addr8 range."
                }
                byteArrayOf(OP_JMP, delta.toByte(), OP_UNREACHABLE)
            }
            OP_JMP_FALSE_LONG -> {
                require(jmp1Len == 6) { "Unexpected JmpFalseLong instruction length ($jmp1Len)." }
                ByteArray(6).also { out ->
                    out[0] = OP_JMP_LONG
                    HbcOpcodes.writeU32Le(out, 1, delta.toLong() and 0xffffffffL)
                    out[5] = OP_UNREACHABLE
                }
            }
            else -> throw IllegalArgumentException(
                "Unexpected opcode 0x${(jmp1Op.toInt() and 0xff).toString(16)} at username guard +$jmp1Pc.",
            )
        }

        val patchedCode = origCode.copyOf()
        replacement.copyInto(patchedCode, destinationOffset = jmp1Pc)
        require(!HbcDecoder.hasBranchIntoRange(patchedCode, jmp1Pc + 1, matchedNot1Pc)) {
            "External branch targets bypassed mutual-friends check [+$jmp1Pc..+$matchedNot1Pc) in AddFriendFromContact."
        }
        HbcValidator.validateFunction(
            doc = doc,
            code = patchedCode,
            frameSize = orig.frameSize,
            highestReadCacheIndex = orig.highestReadCacheIndex,
        )

        val patchOffset = orig.codeOffset + jmp1Pc
        doc.writeBytes(patchOffset, replacement)
        return AppliedSite(
            label = mutation.label,
            functionIndex = orig.index,
            patchOffset = patchOffset,
            byteCount = replacement.size,
            register = usernameReg,
        )
    }

    /**
     * Replaces VisionCamera's `CommonResolutions.UHD_4_3` (12MP+) fallback inside `usePhotoOutput()`
     * with `CommonResolutions.FHD_4_3` (1440x1920) in-place, cutting intermediate bitmap allocation
     * and capture latency ~4x while allowing explicit camera-config `photo.resolution` overrides.
     *
     * Locates the property lookup structurally via [HbcDecoder.decodeGetById] (zero raw byte
     * patterns) and validates the mutated bytecode with [HbcValidator] before committing.
     */
    fun applyCapCameraPhotoResolution(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CapCameraPhotoResolution,
    ): AppliedSite {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "usePhotoOutput",
            requiredStrings = listOf("CommonResolutions", "UHD_4_3"),
        )
        val uhdId = stringIds.getValue("UHD_4_3")
        val fhdId = stringIds.getValue("FHD_4_3")
        require(doc.isIdentifier(fhdId)) {
            "Replacement string 'FHD_4_3' (id=$fhdId) is not StringKind::Identifier."
        }

        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insns = decodeAll(origCode)
        var matched: GetByIdMatch? = null
        for (insn in insns) {
            val getById = HbcDecoder.decodeGetById(origCode, insn.pc) ?: continue
            if (getById.stringId == uhdId) {
                require(matched == null) {
                    "Ambiguous UHD_4_3 GetById site in usePhotoOutput fn#${orig.index}."
                }
                matched = getById
            }
        }
        val target = requireNotNull(matched) {
            "Could not locate CommonResolutions.UHD_4_3 fallback inside usePhotoOutput fn#${orig.index}."
        }

        val patchedCode = origCode.copyOf()
        writeStringIdToSlice(patchedCode, target.idOffset, target.idWidth, fhdId, "FHD_4_3")
        HbcValidator.validateFunction(
            doc = doc,
            code = patchedCode,
            frameSize = orig.frameSize,
            highestReadCacheIndex = orig.highestReadCacheIndex,
        )

        val patchOffset = orig.codeOffset + target.idOffset
        doc.writeStringIdOperand(patchOffset, target.idWidth, fhdId, "FHD_4_3")
        return AppliedSite(
            label = mutation.label,
            functionIndex = orig.index,
            patchOffset = patchOffset,
            byteCount = target.idWidth,
            register = target.dstReg,
        )
    }

    /**
     * Rewrites VisionCamera's `qualityPrioritization` fallback inside `usePhotoOutput()` from
     * `"balanced"` to `"speed"` in-place so CameraX uses its fastest ZSL capture path whenever
     * Remote Config leaves `photo.qualityPrioritization` unset.
     *
     * Locates the string literal load structurally via [HbcDecoder.matchLoadConstString] (zero raw
     * byte patterns) and validates the mutated bytecode with [HbcValidator] before committing.
     */
    fun applyFasterPhotoFallback(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.FasterPhotoFallback,
    ): AppliedSite {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "usePhotoOutput",
            requiredStrings = listOf("qualityPrioritization", "balanced"),
        )
        val balancedId = stringIds.getValue("balanced")
        val speedId = stringIds.getValue("speed")
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insns = decodeAll(origCode)

        var matchPc = -1
        var matchLen = 0
        for (insn in insns) {
            val matchedLen = HbcDecoder.matchLoadConstString(origCode, insn.pc, balancedId)
            if (matchedLen > 0) {
                require(matchPc < 0) {
                    "Ambiguous 'balanced' LoadConstString site in usePhotoOutput fn#${orig.index}."
                }
                matchPc = insn.pc
                matchLen = matchedLen
            }
        }
        require(matchPc >= 0) {
            "Could not locate qualityPrioritization 'balanced' fallback inside usePhotoOutput fn#${orig.index}."
        }

        val idOffset = matchPc + 2
        val idWidth = if (matchLen == 6) 4 else 2
        val dstReg = origCode[matchPc + 1].toInt() and 0xff

        val patchedCode = origCode.copyOf()
        writeStringIdToSlice(patchedCode, idOffset, idWidth, speedId, "speed")
        HbcValidator.validateFunction(
            doc = doc,
            code = patchedCode,
            frameSize = orig.frameSize,
            highestReadCacheIndex = orig.highestReadCacheIndex,
        )

        val patchOffset = orig.codeOffset + idOffset
        doc.writeStringIdOperand(patchOffset, idWidth, speedId, "speed")
        return AppliedSite(
            label = mutation.label,
            functionIndex = orig.index,
            patchOffset = patchOffset,
            byteCount = idWidth,
            register = dstReg,
        )
    }

    /**
     * Structurally locates the two `deletedMoments` reducer mutator closures (`setDeletedMoments`
     * and `addDeletedMoments` inside the History reducer function referencing `addDeletedMoments`,
     * `setDeletedMoments`, and `deletedMomentsInitTimestamp`) and guards each with
     * `RNFBConfigModule[configKey]` so cached Moments stay in History after friends delete them
     * while leaving the user's own manual `deleteMoment` actions untouched.
     *
     * Concept & upstream attribution (GPL-3.0): `toidicakhia/morphe-app-patches` (`79ee42de`).
     */
    fun applyKeepDeletedLockets(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.KeepDeletedLockets,
    ): RelocationResult {
        val parentIds = listOf(
            stringIds.getValue("addDeletedMoments"),
            stringIds.getValue("setDeletedMoments"),
            stringIds.getValue("deletedMomentsInitTimestamp"),
        )
        val reducerMatches = ArrayList<FunctionMeta>(1)
        for (idx in 0 until doc.functionCount) {
            val meta = doc.readFunctionMeta(idx)
            if (HbcDecoder.containsAllStringRefs(doc, meta, parentIds)) {
                reducerMatches.add(meta)
            }
        }
        require(reducerMatches.size == 1) {
            "Expected 1 History deletedMoments reducer parent, found ${reducerMatches.size}."
        }

        val reducer = reducerMatches.single()
        val reducerCode = doc.copySlice(reducer.codeOffset, reducer.codeSize)
        val mutatorReqIds = listOf(
            stringIds.getValue("deletedMoments"),
            stringIds.getValue("unsortedMoments"),
            stringIds.getValue("filteredAndSorted"),
            stringIds.getValue("momentsByFriend"),
            stringIds.getValue("splice"),
        )

        val seenFuncIds = LinkedHashSet<Int>(2)
        val mutators = ArrayList<FunctionMeta>(2)
        var pos = 0
        while (pos < reducerCode.size) {
            val cl = HbcDecoder.decodeCreateClosure(reducerCode, pos, reducerCode.size, generatorsOnly = false)
            if (cl != null && cl.funcIdx in 0 until doc.functionCount && seenFuncIds.add(cl.funcIdx)) {
                val cm = doc.readFunctionMeta(cl.funcIdx)
                if (HbcDecoder.containsAllStringRefs(doc, cm, mutatorReqIds)) {
                    mutators.add(cm)
                }
            }
            pos += HbcOpcodes.stepInstruction(reducerCode, pos, reducerCode.size)
        }
        require(mutators.size == 2) {
            "Expected 2 deletedMoments mutator closures inside fn#${reducer.index}, found ${mutators.size}."
        }

        val sites = ArrayList<AppliedSite>(2)
        for (mutator in mutators) {
            val reloc = RNFBConfigGuardRewriter.guardFunctionBody(
                doc = doc,
                stringIds = stringIds,
                orig = mutator,
                configKey = mutation.configKey,
                siteLabel = "${mutation.label}:fn#${mutator.index}",
            ) { asm ->
                asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
                asm.ret(0)
            }
            sites.addAll(reloc.sites)
        }
        return RelocationResult(sites)
    }

    /**
     * Structurally locates the unique `GetById(..., "startDate")` check inside `isItemEnabled`
     * (after the `source === "local"` branch) and splices a non-clobbering `RNFBConfig` guard
     * trampoline that returns `true` when enabled so holiday/dated Remote Config captions remain
     * available year-round. Composes bidirectionally with `UnlockAllCaptionOverlays`.
     *
     * Concept & upstream attribution (GPL-3.0): `toidicakhia/morphe-app-patches` (`79ee42de`).
     */
    fun applyKeepHolidayCaptions(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.KeepHolidayCaptions,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "isItemEnabled",
            requiredStrings = listOf("startDate", "endDate", "local", "source"),
        )
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "isItemEnabled fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val startDateId = stringIds.getValue("startDate")
        val configKeyId = stringIds.getValue(mutation.configKey)

        var startDatePc = -1
        var pos = 0
        while (pos < origCode.size) {
            val g = HbcDecoder.decodeGetById(origCode, pos, origCode.size)
            if (g != null && g.stringId == startDateId) {
                require(startDatePc < 0) {
                    "Ambiguous GetById('startDate') site in isItemEnabled fn#${orig.index}."
                }
                startDatePc = pos
            }
            pos += HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
        }
        require(startDatePc > 0) {
            "Could not locate GetById('startDate') anchor in isItemEnabled fn#${orig.index}."
        }

        val maxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = maxReg + 1
        val s1 = maxReg + 2
        val s2 = maxReg + 3
        val newFrameSize = maxOf(orig.frameSize, s2 + 1 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "isItemEnabled fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = startDatePc,
            insertedBlock = jumpStub,
            label = mutation.label,
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(startDatePc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 128)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblBypass = asm.createLabel("holidayBypass")
        val lblResume = asm.createLabel("holidayResume")
        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            configKeyId = configKeyId,
            onTrue = lblBypass,
            onFalse = lblResume,
        )
        asm.bind(lblBypass)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, s0)
        asm.ret(s0)

        asm.bind(lblResume)
        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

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

    /**
     * Structurally locates the Gold theme object inside the HBC v96 object-value buffer (`#FFD871`
     * identity + accent pair `[0x51, goldLo, goldHi, 0x01, 0x53, <labelLo>, <labelHi>, goldLo, goldHi]`)
     * and replaces both 16-bit string IDs in-place with the target built-in palette color string ID.
     *
     * Concept & upstream attribution (GPL-3.0): `toidicakhia/morphe-app-patches` (`79ee42de`).
     */
    fun applyReplaceGoldAccentColor(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ReplaceGoldAccentColor,
    ): AppliedSite? {
        val target = mutation.targetHex.trim().uppercase()
        require(target in HermesMutation.ALLOWED_GOLD_HEX_COLORS) {
            "Unsupported Gold accent colour '$target'."
        }
        if (target == HermesMutation.STOCK_GOLD_HEX) {
            return null
        }

        val stockId = stringIds.getValue(HermesMutation.STOCK_GOLD_HEX)
        val targetId = stringIds.getValue(target)
        require(stockId <= 0xffff && targetId <= 0xffff) {
            "Gold colour string ID exceeds 16-bit object-value buffer width (stock=$stockId, target=$targetId)."
        }
        require(doc.objValueBufferSize >= 9) {
            "Bundle lacks a valid HBC v96 object-value buffer for Gold colour patching."
        }

        val stockLo = (stockId and 0xff).toByte()
        val stockHi = ((stockId ushr 8) and 0xff).toByte()
        val buf = doc.copySlice(doc.objValueBufferOff, doc.objValueBufferSize)

        var matchRel = -1
        for (i in 0..(buf.size - 9)) {
            if (buf[i] == 0x51.toByte() &&
                buf[i + 1] == stockLo &&
                buf[i + 2] == stockHi &&
                buf[i + 3] == 0x01.toByte() &&
                buf[i + 4] == 0x53.toByte() &&
                buf[i + 7] == stockLo &&
                buf[i + 8] == stockHi
            ) {
                require(matchRel < 0) {
                    "Ambiguous Gold theme object-value buffer match inside HBC bundle."
                }
                matchRel = i
            }
        }
        require(matchRel >= 0) {
            "Could not locate Gold theme (#FFD871) entry inside HBC object-value buffer."
        }

        val absOff = doc.objValueBufferOff + matchRel
        doc.writeU16Le(absOff + 1, targetId)
        doc.writeU16Le(absOff + 7, targetId)
        return AppliedSite(
            label = mutation.label,
            functionIndex = -1,
            patchOffset = absOff + 1,
            byteCount = 4,
            register = 0,
        )
    }

    private fun writeStringIdToSlice(
        code: ByteArray,
        offset: Int,
        width: Int,
        stringId: Int,
        label: String,
    ) {
        when (width) {
            1 -> {
                require(stringId <= 0xff) {
                    "Replacement string '$label' ID $stringId exceeds 8-bit short operand width."
                }
                code[offset] = stringId.toByte()
            }
            2 -> {
                require(stringId <= 0xffff) {
                    "Replacement string '$label' ID $stringId exceeds 16-bit operand width."
                }
                code[offset] = (stringId and 0xff).toByte()
                code[offset + 1] = ((stringId ushr 8) and 0xff).toByte()
            }
            4 -> {
                HbcOpcodes.writeU32Le(code, offset, stringId.toLong() and 0xffffffffL)
            }
            else -> error("Unsupported string operand width $width.")
        }
    }

    private data class JmpFalseMatch(val condReg: Int, val targetRelPc: Int, val len: Int)

    private fun decodeJmpFalse(code: ByteArray, pos: Int): JmpFalseMatch? = when (code[pos]) {
        OP_JMP_FALSE -> {
            val jmp = HbcDecoder.decodeJump(code, pos) ?: return null
            JmpFalseMatch(condReg = code[pos + 2].toInt() and 0xff, targetRelPc = jmp.targetRelPc, len = jmp.len)
        }
        OP_JMP_FALSE_LONG -> {
            val jmp = HbcDecoder.decodeJump(code, pos) ?: return null
            JmpFalseMatch(condReg = code[pos + 5].toInt() and 0xff, targetRelPc = jmp.targetRelPc, len = jmp.len)
        }
        else -> null
    }

    private fun decodeAll(code: ByteArray): List<DecodedInsn> {
        val out = ArrayList<DecodedInsn>(code.size / 3 + 1)
        var pos = 0
        while (pos < code.size) {
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            out.add(DecodedInsn(pos, len))
            pos += len
        }
        return out
    }
}
