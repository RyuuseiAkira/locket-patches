// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/HbcRelocator.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / HBC v96 function relocation, exception-table shifting & jump widening

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_EXCEPTION_HANDLER
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_BYTECODE_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_OFFSET

/** Outcome of relocating one or more Hermes functions into [HbcDocument]'s append tail. */
internal data class RelocationResult(
    val sites: List<AppliedSite>,
)

/**
 * Result of inserting a bytecode block via [HbcRelocator.insertAndAdjustJumpsWithMap], exposing both
 * the actual post-widening PC of the inserted block ([insertedAtPc]) and the exact mapping from
 * original instruction PCs to new instruction PCs ([origToNewPc]).
 */
internal class InsertionOutcome(
    val code: ByteArray,
    val insertedAtPc: Int,
    val origToNewPc: Map<Int, Int>,
    val origEndToNewPc: Map<Int, Int> = origToNewPc,
)

/** Single mid-body insertion site for [HbcRelocator.insertMultipleAndAdjustJumps]. */
internal data class InsertionSite(
    val origPc: Int,
    val block: ByteArray,
    val redirectTargetsAtInsertOff: Boolean = false,
)

/**
 * Result of inserting a prologue and/or multiple mid-body blocks via [HbcRelocator.insertMultipleAndAdjustJumps].
 * - [insertedAtPc]: maps each site's `origPc` to the actual post-widening start PC of its inserted block.
 * - [origToNewPc]: maps each original instruction PC (and `origCode.size`) to its moved PC AFTER any insertion at that PC.
 * - [origEndToNewPc]: maps each original exclusive end PC to the PC BEFORE any insertion at that PC so preceding
 *   exception handlers with `end == insertOff` do not swallow the newly inserted block.
 */
internal class MultiInsertionOutcome(
    val code: ByteArray,
    val insertedAtPc: Map<Int, Int>,
    val origToNewPc: Map<Int, Int>,
    val origEndToNewPc: Map<Int, Int>,
)

internal object HbcRelocator {

    fun insertAndAdjustJumps(
        origCode: ByteArray,
        insertOff: Int,
        insertedBlock: ByteArray,
        label: String,
    ): ByteArray = insertAndAdjustJumpsWithMap(origCode, insertOff, insertedBlock, label).code

    /**
     * Inserts [insertedBlock] at [insertOff] inside [origCode], updating all relative jump offsets.
     * Automatically widens any `Addr8` short jump whose updated relative distance overflows
     * `[-128, 127]` into its 32-bit `*Long` opcode (+3 bytes) and re-converges all offsets.
     *
     * When [redirectTargetsAtInsertOff] is `true`, existing jumps in [origCode] targeting
     * [insertOff] land on the inserted block entry (`insertedAtPc`) rather than skipping past it.
     */
    fun insertAndAdjustJumpsWithMap(
        origCode: ByteArray,
        insertOff: Int,
        insertedBlock: ByteArray,
        label: String,
        redirectTargetsAtInsertOff: Boolean = false,
    ): InsertionOutcome {
        val multi = insertMultipleAndAdjustJumps(
            origCode = origCode,
            insertions = listOf(InsertionSite(insertOff, insertedBlock, redirectTargetsAtInsertOff)),
            label = label,
        )
        return InsertionOutcome(
            code = multi.code,
            insertedAtPc = multi.insertedAtPc.getValue(insertOff),
            origToNewPc = multi.origToNewPc,
            origEndToNewPc = multi.origEndToNewPc,
        )
    }

    /**
     * Inserts an optional [prologue] (before PC `0`, never targeted by jumps) and any number of
     * mid-body [insertions] inside [origCode] in a single unified jump-widening convergence pass.
     * Returns unified `origToNewPc` / `origEndToNewPc` maps relative to [origCode] PCs.
     */
    fun insertMultipleAndAdjustJumps(
        origCode: ByteArray,
        insertions: List<InsertionSite>,
        label: String,
        prologue: ByteArray? = null,
    ): MultiInsertionOutcome {
        val sorted = insertions.sortedBy { it.origPc }
        for (site in sorted) {
            require(site.origPc in 0..origCode.size) {
                "Insertion offset +${site.origPc} out of bounds [0, ${origCode.size}] in $label."
            }
        }
        for (i in 1 until sorted.size) {
            require(sorted[i].origPc > sorted[i - 1].origPc) {
                "Duplicate insertion PC +${sorted[i].origPc} in $label."
            }
        }
        val siteByPc = sorted.associateBy { it.origPc }
        val prologueSize = prologue?.size ?: 0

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
        var origEndToNew = HashMap<Int, Int>(insns.size + 1)

        fun recomputeOffsets(): Map<Int, Int> {
            val origToNew = HashMap<Int, Int>(insns.size + 1)
            val endMap = HashMap<Int, Int>(insns.size + 1)
            insertedAtPc.clear()
            var cursor = prologueSize
            var nextInsIdx = 0
            for (i in insns.indices) {
                val ins = insns[i]
                endMap[ins.origPc] = cursor
                while (nextInsIdx < sorted.size && sorted[nextInsIdx].origPc <= ins.origPc) {
                    val site = sorted[nextInsIdx++]
                    require(site.origPc == ins.origPc) {
                        "Insertion offset +${site.origPc} is not on an instruction boundary in $label (next instruction at +${ins.origPc})."
                    }
                    insertedAtPc[site.origPc] = cursor
                    cursor += site.block.size
                }
                newOffsets[i] = cursor
                origToNew[ins.origPc] = cursor
                cursor += ins.raw.size + if (widened[i]) 3 else 0
            }
            endMap[origCode.size] = cursor
            while (nextInsIdx < sorted.size) {
                val site = sorted[nextInsIdx++]
                require(site.origPc == origCode.size) {
                    "Insertion offset +${site.origPc} is not on an instruction boundary in $label (codeSize=${origCode.size})."
                }
                insertedAtPc[site.origPc] = cursor
                cursor += site.block.size
            }
            origToNew[origCode.size] = cursor
            origEndToNew = endMap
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

        val totalExtra = prologueSize + sorted.sumOf { it.block.size }
        val out = ByteArrayList(origCode.size + totalExtra + 32)
        if (prologue != null && prologue.isNotEmpty()) {
            out.addBytes(prologue)
        }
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
                    val opHex = (ins.raw[0].toInt() and 0xff).toString(16).padStart(2, '0')
                    require(newRel in Byte.MIN_VALUE..Byte.MAX_VALUE) {
                        "Addr8 jump overflow ($newRel) at +${newOffsets[i]} (orig +${ins.origPc}, op=0x$opHex) in $label."
                    }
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
            origEndToNewPc = origEndToNew,
        )
    }

    /** Remaps [orig]'s existing exception handlers through [origToNewPc] / [origEndToNewPc]. */
    fun remapExceptionHandlers(
        doc: HbcDocument,
        orig: FunctionMeta,
        origToNewPc: Map<Int, Int>? = null,
        origEndToNewPc: Map<Int, Int>? = origToNewPc,
        delta: Int = 0,
    ): List<Triple<Int, Int, Int>> = readExceptionHandlers(doc, orig).map { (start, end, target) ->
        Triple(
            origToNewPc?.getValue(start) ?: (start + delta),
            origEndToNewPc?.getValue(end) ?: origToNewPc?.getValue(end) ?: (end + delta),
            origToNewPc?.getValue(target) ?: (target + delta),
        )
    }

    /** Reads `(start, end, target)` exception-handler triples for [orig], or empty if none exist. */
    fun readExceptionHandlers(doc: HbcDocument, orig: FunctionMeta): List<Triple<Int, Int, Int>> {
        if ((orig.flags and FLAG_HAS_EXCEPTION_HANDLER) == 0) return emptyList()
        val origInfoOff = orig.infoOffset
        require(origInfoOff in 0..(doc.contentEnd - 4)) {
            "fn#${orig.index} has out-of-range exception table offset $origInfoOff."
        }
        val excCount = doc.u32Le(origInfoOff).toInt()
        require(excCount in 1..64 && origInfoOff + 4 + excCount * 12 <= doc.contentEnd) {
            "fn#${orig.index} has invalid exception handler count $excCount."
        }
        val result = ArrayList<Triple<Int, Int, Int>>(excCount)
        for (i in 0 until excCount) {
            val base = origInfoOff + 4 + i * 12
            val start = doc.u32Le(base).toInt()
            val end = doc.u32Le(base + 4).toInt()
            val target = doc.u32Le(base + 8).toInt()
            require(start in 0..orig.codeSize && end in start..orig.codeSize && target in 0..orig.codeSize) {
                "fn#${orig.index} exception entry #$i ($start,$end,$target) out of range 0..${orig.codeSize}."
            }
            result.add(Triple(start, end, target))
        }
        return result
    }

    /**
     * Validates [newCode] (and any shifted exception handlers), appends them into [doc]'s growable
     * tail without copying the whole bundle, updates the `SmallFuncHeader` in-place, and refreshes
     * [doc]'s function index.
     */
    fun relocateSmallFunction(
        doc: HbcDocument,
        orig: FunctionMeta,
        newCode: ByteArray,
        newFrameSize: Int,
        newHighestReadCacheIndex: Int,
        siteLabel: String,
        exceptionHandlerDelta: Int = 0,
        exceptionHandlerMap: Map<Int, Int>? = null,
        exceptionHandlerEndMap: Map<Int, Int>? = null,
        explicitExceptionHandlers: List<Triple<Int, Int, Int>>? = null,
        newEnvSize: Int = orig.envSize,
        newParamCount: Int = orig.paramCount,
    ): RelocationResult {
        require(!orig.overflowed) {
            "Relocated fn#${orig.index} ($siteLabel) unexpectedly uses LargeFuncHeader."
        }
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Relocated fn#${orig.index} frameSize ($newFrameSize) exceeds SmallFuncHeader max ($MAX_SMALL_FRAME_SIZE)."
        }
        require(newHighestReadCacheIndex in 0..0xff) {
            "Relocated fn#${orig.index} ($siteLabel) highestReadCacheIndex ($newHighestReadCacheIndex) out of 8-bit range [0, 255]."
        }
        require(newEnvSize in orig.envSize..0xff) {
            "Relocated fn#${orig.index} ($siteLabel) envSize ($newEnvSize) out of range [${orig.envSize}, 255]."
        }
        require(newParamCount in 1..0x7f) {
            "Relocated fn#${orig.index} ($siteLabel) paramCount ($newParamCount) out of SmallFuncHeader range [1, 127]."
        }
        if (newFrameSize != orig.frameSize) {
            require(!HbcDecoder.containsStackTopCallOp(newCode)) {
                "Cannot change frameSize (${orig.frameSize} -> $newFrameSize) on fn#${orig.index} when relocated code contains stack-top Call/Construct/CallBuiltin opcodes."
            }
        }
        require(newCode.size <= MAX_SMALL_BYTECODE_SIZE) {
            "Relocated fn#${orig.index} code size (${newCode.size}) exceeds SmallFuncHeader max ($MAX_SMALL_BYTECODE_SIZE)."
        }

        val hasOrigExc = (orig.flags and FLAG_HAS_EXCEPTION_HANDLER) != 0
        val hasNewExc = explicitExceptionHandlers != null && explicitExceptionHandlers.isNotEmpty()
        var shiftedExcWords: IntArray? = null
        val shiftedExcTriples = ArrayList<Triple<Int, Int, Int>>()
        if (hasOrigExc || hasNewExc) {
            require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
                "Relocated fn#${orig.index} cannot relocate exception handlers together with debug info."
            }
            val resolvedHandlers = if (explicitExceptionHandlers != null) {
                require(explicitExceptionHandlers.isNotEmpty()) {
                    "Explicit exception handlers for fn#${orig.index} must not be empty."
                }
                explicitExceptionHandlers
            } else {
                val endMap = exceptionHandlerEndMap ?: exceptionHandlerMap
                readExceptionHandlers(doc, orig).map { (start, end, target) ->
                    Triple(
                        exceptionHandlerMap?.getValue(start) ?: (start + exceptionHandlerDelta),
                        endMap?.getValue(end) ?: (end + exceptionHandlerDelta),
                        exceptionHandlerMap?.getValue(target) ?: (target + exceptionHandlerDelta),
                    )
                }
            }
            val words = IntArray(1 + resolvedHandlers.size * 3)
            words[0] = resolvedHandlers.size
            for ((i, handler) in resolvedHandlers.withIndex()) {
                val (newStart, newEnd, newTarget) = handler
                words[1 + i * 3] = newStart
                words[1 + i * 3 + 1] = newEnd
                words[1 + i * 3 + 2] = newTarget
                shiftedExcTriples.add(handler)
            }
            shiftedExcWords = words
        }
        val newFlags = if (shiftedExcWords != null) (orig.flags or FLAG_HAS_EXCEPTION_HANDLER) else orig.flags

        HbcValidator.validateFunction(
            doc = doc,
            code = newCode,
            frameSize = newFrameSize,
            highestReadCacheIndex = newHighestReadCacheIndex,
            exceptionHandlers = shiftedExcTriples,
            highestWriteCacheIndex = orig.highestWriteCacheIndex,
        )

        val relocOff = doc.appendAligned4(newCode)
        require(relocOff <= MAX_SMALL_OFFSET) {
            "Relocated fn#${orig.index} offset ($relocOff) exceeds SmallFuncHeader max ($MAX_SMALL_OFFSET)."
        }

        val newInfoOff = if (shiftedExcWords != null) {
            val infoOff = doc.appendAligned4U32Array(shiftedExcWords)
            require(infoOff <= MAX_SMALL_OFFSET) {
                "Relocated fn#${orig.index} exception table offset ($infoOff) exceeds SmallFuncHeader max."
            }
            infoOff
        } else {
            orig.infoOffset
        }

        doc.writeSmallFuncRelocationHeader(
            funcIdx = orig.index,
            orig = orig,
            newOffset = relocOff,
            newSize = newCode.size,
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = newHighestReadCacheIndex,
            newInfoOffset = newInfoOff,
            newEnvSize = newEnvSize,
            newParamCount = newParamCount,
            newFlags = newFlags,
        )

        val updatedMeta = doc.readFunctionMeta(orig.index)
        doc.refreshFunction(updatedMeta)
        return RelocationResult(
            sites = listOf(
                AppliedSite(
                    label = siteLabel,
                    functionIndex = orig.index,
                    patchOffset = relocOff,
                    byteCount = newCode.size,
                    register = newFrameSize,
                ),
            ),
        )
    }
}
