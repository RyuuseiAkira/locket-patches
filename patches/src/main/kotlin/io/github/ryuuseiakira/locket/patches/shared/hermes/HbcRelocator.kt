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

internal object HbcRelocator {

    /**
     * Inserts [insertedBlock] at [insertOff] inside [origCode], updating all relative jump offsets.
     * Automatically widens any `Addr8` short jump whose updated relative distance overflows
     * `[-128, 127]` into its 32-bit `*Long` opcode (+3 bytes) and re-converges all offsets.
     */
    fun insertAndAdjustJumps(
        origCode: ByteArray,
        insertOff: Int,
        insertedBlock: ByteArray,
        label: String,
    ): ByteArray {
        data class Insn(val origPc: Int, val raw: ByteArray, val jump: JumpMatch?)

        val insns = ArrayList<Insn>()
        var pos = 0
        while (pos < origCode.size) {
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val jmp = HbcDecoder.decodeJump(origCode, pos, origCode.size)
            insns.add(Insn(pos, origCode.copyOfRange(pos, pos + len), jmp))
            pos += len
        }

        val widened = BooleanArray(insns.size)
        val newOffsets = IntArray(insns.size)

        fun recomputeOffsets(): Map<Int, Int> {
            val origToNew = HashMap<Int, Int>(insns.size + 1)
            var cursor = 0
            var inserted = false
            for (i in insns.indices) {
                val ins = insns[i]
                if (!inserted && ins.origPc >= insertOff) {
                    cursor += insertedBlock.size
                    inserted = true
                }
                newOffsets[i] = cursor
                origToNew[ins.origPc] = cursor
                cursor += ins.raw.size + if (widened[i]) 3 else 0
            }
            if (!inserted) {
                cursor += insertedBlock.size
            }
            origToNew[origCode.size] = cursor
            return origToNew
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
                val newTgt = origToNew[jmp.targetRelPc]
                    ?: throw IllegalArgumentException("Unaligned jump target +${jmp.targetRelPc} in $label.")
                val newRel = newTgt - newOffsets[i]
                if (newRel !in Byte.MIN_VALUE..Byte.MAX_VALUE) {
                    widened[i] = true
                    changed = true
                }
            }
            if (changed) origToNew = recomputeOffsets()
        }

        val out = ByteArrayList(origCode.size + insertedBlock.size + 32)
        var inserted = false
        for (i in insns.indices) {
            val ins = insns[i]
            if (!inserted && ins.origPc >= insertOff) {
                out.addBytes(insertedBlock)
                inserted = true
            }
            val jmp = ins.jump
            if (jmp == null) {
                out.addBytes(ins.raw)
            } else {
                val newTgt = origToNew.getValue(jmp.targetRelPc)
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
        if (!inserted) {
            out.addBytes(insertedBlock)
        }
        return out.toByteArray()
    }

    /**
     * Validates [newCode], appends it (plus any shifted exception-handler table) into [doc]'s
     * growable tail without copying the whole bundle, updates the `SmallFuncHeader` in-place, and
     * refreshes [doc]'s function index.
     */
    fun relocateSmallFunction(
        doc: HbcDocument,
        orig: FunctionMeta,
        newCode: ByteArray,
        newFrameSize: Int,
        newHighestReadCacheIndex: Int,
        siteLabel: String,
        exceptionHandlerDelta: Int = 0,
    ): RelocationResult {
        require(!orig.overflowed) {
            "Relocated fn#${orig.index} ($siteLabel) unexpectedly uses LargeFuncHeader."
        }
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Relocated fn#${orig.index} frameSize ($newFrameSize) exceeds SmallFuncHeader max ($MAX_SMALL_FRAME_SIZE)."
        }
        if (newFrameSize != orig.frameSize) {
            val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
            require(!HbcDecoder.containsStackTopCallOp(origCode)) {
                "Cannot change frameSize (${orig.frameSize} -> $newFrameSize) on fn#${orig.index} containing stack-top Call/Construct/CallBuiltin opcodes."
            }
        }
        require(newCode.size <= MAX_SMALL_BYTECODE_SIZE) {
            "Relocated fn#${orig.index} code size (${newCode.size}) exceeds SmallFuncHeader max ($MAX_SMALL_BYTECODE_SIZE)."
        }
        HbcValidator.validateFunction(
            doc = doc,
            code = newCode,
            frameSize = newFrameSize,
            highestReadCacheIndex = newHighestReadCacheIndex,
        )

        val hasExc = (orig.flags and FLAG_HAS_EXCEPTION_HANDLER) != 0
        var shiftedExcWords: IntArray? = null
        if (hasExc) {
            require((orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
                "Relocated fn#${orig.index} cannot relocate exception handlers together with debug info."
            }
            val origInfoOff = orig.infoOffset
            require(origInfoOff in 0..(doc.contentEnd - 4)) {
                "Relocated fn#${orig.index} has out-of-range exception table offset $origInfoOff."
            }
            val excCount = doc.u32Le(origInfoOff).toInt()
            require(excCount in 1..64 && origInfoOff + 4 + excCount * 12 <= doc.contentEnd) {
                "Relocated fn#${orig.index} has invalid exception handler count $excCount."
            }
            val words = IntArray(1 + excCount * 3)
            words[0] = excCount
            for (i in 0 until excCount) {
                val base = origInfoOff + 4 + i * 12
                val start = doc.u32Le(base).toInt()
                val end = doc.u32Le(base + 4).toInt()
                val target = doc.u32Le(base + 8).toInt()
                require(start in 0..orig.codeSize && end in start..orig.codeSize && target in 0..orig.codeSize) {
                    "Relocated fn#${orig.index} exception entry #$i ($start,$end,$target) out of range 0..${orig.codeSize}."
                }
                val newStart = start + exceptionHandlerDelta
                val newEnd = end + exceptionHandlerDelta
                val newTarget = target + exceptionHandlerDelta
                require(newStart in 0..newCode.size && newEnd in newStart..newCode.size && newTarget in 0..newCode.size) {
                    "Relocated fn#${orig.index} shifted exception entry #$i ($newStart,$newEnd,$newTarget) out of range."
                }
                words[1 + i * 3] = newStart
                words[1 + i * 3 + 1] = newEnd
                words[1 + i * 3 + 2] = newTarget
            }
            shiftedExcWords = words
        }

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
