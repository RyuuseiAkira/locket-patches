// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave2FeaturesRewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / QR code profile & scanner unlock + Custom quick-reaction bar rewriter

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import java.text.BreakIterator
import java.util.Locale

/**
 * Implements two Wave-2 Hermes mutations:
 *
 * 1. **`UnlockQrCode`**: guards `androidQrCodeConfig` (`fn#16892`) to return
 *    `{ profileEnabled: true, scanningEnabled: true }` (matching `QrCodeConfigJsonCodec`'s
 *    camelCase output schema) while preserving `orig.frameSize` (`17`) for its error `Construct` op.
 * 2. **`CustomQuickReactions`**: guards `quickReactionParams` (`fn#16956`) to construct any
 *    user-configured emoji list at runtime via `global.String.fromCodePoint(...)` (chaining
 *    `.concat(...)` for multi-codepoint emojis) using strictly `Call2` instructions so
 *    `orig.frameSize` (`17`) and exception handler tables remain 100% valid.
 */
internal object Wave2FeaturesRewriter {

    /** Locals `r0..r7` used by the quick-reaction stub (array, String ctor, fromCodePoint, temps). */
    private const val QUICK_REACTION_STUB_LOCALS = 8

    private val DELIMITER_REGEX = Regex("[\\s,]+")

    /**
     * Parses a user-supplied emoji configuration string (e.g. `"❤️ 🔥 😂 😭 💀"` or `"❤️🔥😂"`)
     * into 1..9 non-empty Unicode codepoint sequences (`IntArray` per emoji).
     */
    fun parseEmojiCodePoints(raw: String): List<IntArray> {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Quick-reaction emojis string must not be blank." }

        val rawTokens = trimmed
            .split(DELIMITER_REGEX)
            .filter { it.isNotEmpty() }
            .flatMap(::splitGraphemeClusters)

        val emojis = rawTokens.map { token ->
            val cps = ArrayList<Int>(4)
            var i = 0
            while (i < token.length) {
                val cp = Character.codePointAt(token, i)
                cps.add(cp)
                i += Character.charCount(cp)
            }
            cps.toIntArray()
        }.filter { it.isNotEmpty() }

        require(emojis.size in 1..9) {
            "Expected between 1 and 9 quick-reaction emojis, got ${emojis.size}."
        }
        return emojis
    }

    private fun splitGraphemeClusters(text: String): List<String> {
        val iter = BreakIterator.getCharacterInstance(Locale.ROOT)
        iter.setText(text)
        val rawClusters = ArrayList<String>()
        var start = iter.first()
        var end = iter.next()
        while (end != BreakIterator.DONE) {
            val sub = text.substring(start, end).trim()
            if (sub.isNotEmpty()) rawClusters.add(sub)
            start = end
            end = iter.next()
        }

        // Coalesce ZWJ (U+200D), variation selectors, and Fitzpatrick skin-tone modifiers across older ICU tables.
        val merged = ArrayList<String>(rawClusters.size)
        for (cluster in rawClusters) {
            val firstCp = Character.codePointAt(cluster, 0)
            val prevEndsZwj = merged.isNotEmpty() &&
                Character.codePointBefore(merged.last(), merged.last().length) == 0x200D
            val isContinuation = firstCp == 0x200D ||
                firstCp in 0xFE0E..0xFE0F ||
                firstCp == 0x20E3 ||
                firstCp in 0x1F3FB..0x1F3FF
            if (merged.isNotEmpty() && (prevEndsZwj || isContinuation)) {
                merged[merged.lastIndex] = merged.last() + cluster
            } else {
                merged.add(cluster)
            }
        }
        return merged
    }

    fun applyUnlockQrCode(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.UnlockQrCode,
    ): RelocationResult {
        val fn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "androidQrCodeConfig",
            requiredStrings = listOf("android_qr_code_config", "QrCodeConfigJsonCodec"),
        )
        val profileEnabledId = stringIds.getValue("profileEnabled")
        val scanningEnabledId = stringIds.getValue("scanningEnabled")

        return RNFBConfigGuardRewriter.guardFunctionBody(
            doc = doc,
            stringIds = stringIds,
            orig = fn,
            configKey = mutation.configKey,
            siteLabel = mutation.label,
        ) { asm ->
            asm.newObject(0)
            asm.loadConstOp(OP_LOAD_CONST_TRUE, 1)
            asm.putNewOwnById(0, 1, profileEnabledId)
            asm.putNewOwnById(0, 1, scanningEnabledId)
            asm.ret(0)
        }
    }

    fun applyCustomQuickReactions(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.CustomQuickReactions,
    ): RelocationResult {
        require(mutation.emojiCodePoints.size in 1..9) {
            "CustomQuickReactions requires 1..9 emojis, got ${mutation.emojiCodePoints.size}."
        }
        val fn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "quickReactionParams",
            requiredStrings = listOf("quick_reaction_params", "Invalid JSON in quick_reaction_params"),
        )

        val stringCtorId = stringIds.getValue("String")
        val fromCodePointId = stringIds.getValue("fromCodePoint")
        val concatId = stringIds.getValue("concat")
        val suggestionsEnabledId = stringIds.getValue("suggestions_enabled")
        val defaultReactionsId = stringIds.getValue("default_reactions")
        val defaultBonusId = stringIds.getValue("default_bonus_count")
        val freqWeightId = stringIds.getValue("frequency_weight")
        val timeWeightId = stringIds.getValue("time_weight")

        // Note: fn#16956 has frameSize = 17 and a stack-top `Construct` in its Catch handler.
        // Using strictly `Call2` (8 outgoing slots) with locals r0..r7 needs frameSize >= 16, so
        // `orig.frameSize` (`17`) is preserved with zero stack-top register displacement; smaller
        // frames without stack-top ops are bumped to 16 instead of failing validation.
        return RNFBConfigGuardRewriter.guardFunctionBody(
            doc = doc,
            stringIds = stringIds,
            orig = fn,
            configKey = mutation.configKey,
            siteLabel = mutation.label,
            minFrameSize = QUICK_REACTION_STUB_LOCALS + CALL2_OUTGOING_SLOTS,
        ) { asm ->
            // r2 = global.String, r3 = String.fromCodePoint
            asm.getGlobalObject(2)
            asm.getById(2, 2, stringCtorId)
            asm.getById(3, 2, fromCodePointId)

            // r1 = []
            asm.newArray(1, mutation.emojiCodePoints.size)

            for ((idx, cps) in mutation.emojiCodePoints.withIndex()) {
                require(cps.isNotEmpty()) { "Emoji #$idx has empty codepoint sequence." }
                // r4 = String.fromCodePoint(cps[0])
                asm.loadConstInt(5, cps[0])
                asm.call2(4, 3, 2, 5)
                for (k in 1 until cps.size) {
                    // r6 = String.fromCodePoint(cps[k]); r4 = r4.concat(r6)
                    asm.loadConstInt(5, cps[k])
                    asm.call2(6, 3, 2, 5)
                    asm.getById(7, 4, concatId)
                    asm.call2(4, 7, 4, 6)
                }
                asm.putOwnByIndex(1, 4, idx)
            }

            // r0 = { suggestions_enabled: !pinOrder, default_reactions: r1, default_bonus_count: 10, frequency_weight: 1, time_weight: 1 }
            asm.newObject(0)
            asm.loadConstOp(if (mutation.pinOrder) OP_LOAD_CONST_FALSE else OP_LOAD_CONST_TRUE, 4)
            asm.putNewOwnById(0, 4, suggestionsEnabledId)
            asm.putNewOwnById(0, 1, defaultReactionsId)
            asm.loadConstInt(4, 10)
            asm.putNewOwnById(0, 4, defaultBonusId)
            asm.loadConstInt(4, 1)
            asm.putNewOwnById(0, 4, freqWeightId)
            asm.putNewOwnById(0, 4, timeWeightId)
            asm.ret(0)
        }
    }
}
