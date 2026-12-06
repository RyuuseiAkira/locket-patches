// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/shared/HermesHbc96Test.kt
// Kotlin / JUnit 5 test suite for the layered Hermes HBC v96 patching engine

package io.github.ryuuseiakira.locket.patches.shared

import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.assertValidSha1Footer
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.buildBundle
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.i32Le
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcAssembler
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDecoder
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRelocator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcValidator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import io.github.ryuuseiakira.locket.patches.shared.hermes.MomentSaveShareRewriter
import io.github.ryuuseiakira.locket.patches.shared.hermes.TaggedMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.Wave2FeaturesRewriter
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HermesHbc96Test {

    @Test
    fun `patches LoadConstString Call2 for boolean zero null undefined and true`() {
        val cases = listOf(
            "fnTrue" to ("android_gold_subscription_override" to HbcOpcodes.OP_LOAD_CONST_TRUE),
            "fnFalse" to ("android_history_ads_enabled" to HbcOpcodes.OP_LOAD_CONST_FALSE),
            "fnZero" to ("sentry_sample_rate" to HbcOpcodes.OP_LOAD_CONST_ZERO),
        )
        val prefix = byteArrayOf(0x29, 0x00, 0x00, 0x51, 0x02, 0x01, 0x00)
        val strings = mutableListOf("getBoolean", "getNumber")
        val functions = mutableListOf<SyntheticFunction>()
        val mutations = mutableListOf<HermesMutation>()

        for ((fnName, pair) in cases) {
            val (keyName, opcode) = pair
            val getter = if (opcode == HbcOpcodes.OP_LOAD_CONST_ZERO) "getNumber" else "getBoolean"
            val getterId = strings.indexOf(getter)
            val fnId = strings.size.also { strings.add(fnName) }
            val keyId = strings.size.also { strings.add(keyName) }
            val seq = byteArrayOf(
                HbcOpcodes.OP_GET_BY_ID, 0x01, 0x02, 0x03, getterId.toByte(), 0x00,
                HbcOpcodes.OP_LOAD_CONST_STRING, 0x00, keyId.toByte(), 0x00,
                HbcOpcodes.OP_CALL2, 0x04, 0x01, 0x02, 0x00,
                HbcOpcodes.OP_RET, 0x04,
            )
            functions.add(SyntheticFunction(nameId = fnId, code = prefix + seq))
            mutations.add(HermesMutation.RemoteConfigReturnConst(fnName, getter, keyName, opcode))
        }

        val bundle = buildBundle(strings = strings, functions = functions)
        val result = HermesPatcher.patch(bundle, mutations)

        assertEquals(3, result.appliedSites.size)
        for ((index, site) in result.appliedSites.withIndex()) {
            val expectedOp = (mutations[index] as HermesMutation.RemoteConfigReturnConst).returnOpcode
            val actualSlice = result.bytes.copyOfRange(site.patchOffset, site.patchOffset + 5)
            assertTrue(
                byteArrayOf(expectedOp, 0x04, HbcOpcodes.OP_RET, 0x04, HbcOpcodes.OP_UNREACHABLE)
                    .contentEquals(actualSlice),
            )
        }
        assertValidSha1Footer(result.bytes)
    }

    @Test
    fun `patches GetByIdLong and LoadConstStringLongIndex when string indices exceed uint16`() {
        val strings = MutableList(65542) { index ->
            when (index) {
                0 -> "androidGoldSubscriptionOverride"
                65538 -> "getBoolean"
                65539 -> "android_gold_subscription_override"
                else -> "s"
            }
        }
        val getterId = 65538
        val keyId = 65539
        val seq = byteArrayOf(
            HbcOpcodes.OP_GET_BY_ID_LONG, 0x01, 0x02, 0x00,
            (getterId and 0xff).toByte(),
            ((getterId ushr 8) and 0xff).toByte(),
            ((getterId ushr 16) and 0xff).toByte(),
            ((getterId ushr 24) and 0xff).toByte(),
            HbcOpcodes.OP_LOAD_CONST_STRING_LONG_INDEX, 0x05,
            (keyId and 0xff).toByte(),
            ((keyId ushr 8) and 0xff).toByte(),
            ((keyId ushr 16) and 0xff).toByte(),
            ((keyId ushr 24) and 0xff).toByte(),
            HbcOpcodes.OP_CALL2, 0x00, 0x01, 0x02, 0x05,
            HbcOpcodes.OP_RET, 0x00,
        )
        val bundle = buildBundle(
            strings = strings,
            functions = listOf(SyntheticFunction(nameId = 0, code = seq)),
            includeStringKindTable = false,
        )

        val result = HermesPatcher.patch(
            bundle,
            HermesMutation.RemoteConfigReturnConst(
                "androidGoldSubscriptionOverride",
                "getBoolean",
                "android_gold_subscription_override",
                HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
        )
        val site = result.appliedSites.single()
        assertEquals(0, site.register)
        val actualSlice = result.bytes.copyOfRange(site.patchOffset, site.patchOffset + 5)
        assertTrue(byteArrayOf(0x78, 0x00, 0x5c, 0x00, 0x00).contentEquals(actualSlice))
    }

    @Test
    fun `matches PutNewOwnById accurately and ignores unaligned operand bytes`() {
        val strings = listOf("targetFn", "prop", "trapStr")
        val fakeOperandDouble = byteArrayOf(
            0x70, 0x00,
            HbcOpcodes.OP_GET_BY_ID, 0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00,
        )
        val decoyCode = fakeOperandDouble + byteArrayOf(HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0x00, HbcOpcodes.OP_RET, 0x00)
        val realCode = byteArrayOf(
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID, 0x01, 0x02, 0x02, 0x00,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )

        val bundle = buildBundle(
            strings = strings,
            functions = listOf(
                SyntheticFunction(nameId = 0, code = decoyCode),
                SyntheticFunction(nameId = 0, code = realCode),
            ),
        )
        val res = HermesPatcher.patch(
            bundle,
            HermesMutation.FunctionEarlyReturn(
                functionName = "targetFn",
                replacement = byteArrayOf(HbcOpcodes.OP_LOAD_CONST_FALSE, 0x00, HbcOpcodes.OP_RET, 0x00),
                requiredStrings = listOf("trapStr"),
            ),
        )
        assertEquals(1, res.appliedSites.single().functionIndex)
        assertValidSha1Footer(res.bytes)
    }

    @Test
    fun `patches function resolved via LargeFuncHeader overflow entry`() {
        val seq = byteArrayOf(
            0x37, 0x02, 0x03, 0x01, 0x01, 0x00,
            0x73, 0x04, 0x02, 0x00,
            0x53, 0x07, 0x02, 0x03, 0x04,
            0x5c, 0x07,
        )
        val bundle = buildBundle(
            strings = listOf("androidGoldSubscriptionOverride", "getBoolean", "android_gold_subscription_override"),
            functions = listOf(SyntheticFunction(nameId = 0, code = seq, useLargeHeader = true)),
        )

        val result = HermesPatcher.patch(
            bundle,
            HermesMutation.RemoteConfigReturnConst(
                "androidGoldSubscriptionOverride",
                "getBoolean",
                "android_gold_subscription_override",
                HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
        )
        val site = result.appliedSites.single()
        assertEquals(7, site.register)
        val actualSlice = result.bytes.copyOfRange(site.patchOffset, site.patchOffset + 5)
        assertTrue(byteArrayOf(0x78, 0x07, 0x5c, 0x07, 0x00).contentEquals(actualSlice))
    }

    @Test
    fun `patches synchronous helper early return and async JmpTrue and JmpTrueLong generators`() {
        val strings = listOf("?anon_0_", "initAppsFlyer", "appsFlyer", "forceUpgrade", "getNumSentLockets")
        val syncCode = byteArrayOf(
            0x37, 0x01, 0x02, 0x00, 0x02, 0x00,
            0x76, 0x00, 0x5c, 0x00,
        )
        val shortGenCode = byteArrayOf(
            HbcOpcodes.OP_START_GENERATOR,
            HbcOpcodes.OP_RESUME_GENERATOR, 0x00, 0x01,
            HbcOpcodes.OP_JMP_TRUE, 0x10, 0x01,
            0x73, 0x02, 0x04, 0x00,
            HbcOpcodes.OP_COMPLETE_GENERATOR, 0x5c, 0x00,
        )
        val longGenCode = byteArrayOf(
            HbcOpcodes.OP_START_GENERATOR,
            HbcOpcodes.OP_RESUME_GENERATOR, 0x00, 0x01,
            HbcOpcodes.OP_JMP_TRUE_LONG, 0x15, 0x00, 0x00, 0x00, 0x01,
            0x73, 0x02, 0x03, 0x00,
            HbcOpcodes.OP_COMPLETE_GENERATOR, 0x5c, 0x00,
        )

        val bundle = buildBundle(
            strings = strings,
            functions = listOf(
                SyntheticFunction(nameId = 1, code = syncCode),
                SyntheticFunction(nameId = 0, code = shortGenCode),
                SyntheticFunction(nameId = 0, code = longGenCode),
            ),
        )

        val result = HermesPatcher.patch(
            bundle,
            listOf(
                HermesMutation.FunctionEarlyReturn(
                    functionName = "initAppsFlyer",
                    replacement = byteArrayOf(HbcOpcodes.OP_NEW_OBJECT, 0x00, HbcOpcodes.OP_RET, 0x00),
                    requiredStrings = listOf("appsFlyer"),
                ),
                HermesMutation.GeneratorEarlyReturn(
                    functionName = "?anon_0_",
                    requiredStrings = listOf("getNumSentLockets"),
                    returnOpcode = HbcOpcodes.OP_LOAD_CONST_FALSE,
                ),
                HermesMutation.GeneratorEarlyReturn(
                    functionName = "?anon_0_",
                    requiredStrings = listOf("forceUpgrade"),
                    returnOpcode = HbcOpcodes.OP_LOAD_CONST_UNDEFINED,
                ),
            ),
        )

        assertEquals(3, result.appliedSites.size)
        val s1 = result.appliedSites[1]
        assertEquals(1, s1.functionIndex)
        assertTrue(
            byteArrayOf(HbcOpcodes.OP_LOAD_CONST_FALSE, 0x01, HbcOpcodes.OP_COMPLETE_GENERATOR, HbcOpcodes.OP_RET, 0x01)
                .contentEquals(result.bytes.copyOfRange(s1.patchOffset, s1.patchOffset + 5)),
        )
        val s2 = result.appliedSites[2]
        assertEquals(2, s2.functionIndex)
        assertTrue(
            byteArrayOf(HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0x01, HbcOpcodes.OP_COMPLETE_GENERATOR, HbcOpcodes.OP_RET, 0x01)
                .contentEquals(result.bytes.copyOfRange(s2.patchOffset, s2.patchOffset + 5)),
        )
        assertValidSha1Footer(result.bytes)
    }

    @Test
    fun `patches ForceEntryJumpTrue for short JmpTrue and long JmpTrueLong and validates operands`() {
        val strings = listOf("shortInit", "longInit", "badInit", "integrations", "SENTRY_DEFAULT_SAMPLE_RATE")
        val shortFn = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0x00, 0x01,
            HbcOpcodes.OP_JMP_TRUE, 0x07, 0x00,
            HbcOpcodes.OP_NEW_OBJECT, 0x00,
            HbcOpcodes.OP_RET, 0x00,
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x01, 0x03, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )
        val longFn = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0x02, 0x01,
            HbcOpcodes.OP_JMP_TRUE_LONG, 0x0a, 0x00, 0x00, 0x00, 0x02,
            HbcOpcodes.OP_NEW_OBJECT, 0x02,
            HbcOpcodes.OP_RET, 0x02,
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x00, 0x04, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )
        val badFn = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_FALSE, 0x00,
            HbcOpcodes.OP_JMP_TRUE, 0x05, 0x00,
            HbcOpcodes.OP_RET, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )

        val bundle = buildBundle(
            strings = strings,
            functions = listOf(
                SyntheticFunction(nameId = 0, code = shortFn),
                SyntheticFunction(nameId = 1, code = longFn),
                SyntheticFunction(nameId = 2, code = badFn),
            ),
        )

        val result = HermesPatcher.patch(
            bundle,
            listOf(
                HermesMutation.ForceEntryJumpTrue("shortInit", listOf("integrations")),
                HermesMutation.ForceEntryJumpTrue("longInit", listOf("SENTRY_DEFAULT_SAMPLE_RATE")),
            ),
        )
        assertEquals(2, result.appliedSites.size)
        assertTrue(
            byteArrayOf(HbcOpcodes.OP_JMP, 0x07, HbcOpcodes.OP_UNREACHABLE)
                .contentEquals(result.bytes.copyOfRange(result.appliedSites[0].patchOffset, result.appliedSites[0].patchOffset + 3)),
        )
        assertTrue(
            byteArrayOf(HbcOpcodes.OP_JMP_LONG, 0x0a, 0x00, 0x00, 0x00, HbcOpcodes.OP_UNREACHABLE)
                .contentEquals(result.bytes.copyOfRange(result.appliedSites[1].patchOffset, result.appliedSites[1].patchOffset + 6)),
        )
        assertValidSha1Footer(result.bytes)

        assertFailsWith<IllegalArgumentException> {
            HermesPatcher.patch(bundle, HermesMutation.ForceEntryJumpTrue("badInit"))
        }
    }

    @Test
    fun `patchTagged aggregates every failing mutation and attributes missing strings to owning patches`() {
        val badFn = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_FALSE, 0x00,
            HbcOpcodes.OP_JMP_TRUE, 0x05, 0x00,
            HbcOpcodes.OP_RET, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )
        val bundle = buildBundle(
            strings = listOf("badA", "badB"),
            functions = listOf(
                SyntheticFunction(nameId = 0, code = badFn),
                SyntheticFunction(nameId = 1, code = badFn),
            ),
        )

        // Apply-phase failures from two patches are reported together instead of stopping at the first.
        val applyError = assertFailsWith<IllegalArgumentException> {
            HermesPatcher.patchTagged(
                bundle,
                listOf(
                    TaggedMutation("PatchA", HermesMutation.ForceEntryJumpTrue("badA")),
                    TaggedMutation("PatchB", HermesMutation.ForceEntryJumpTrue("badB")),
                ),
            )
        }
        val applyMessage = applyError.message.orEmpty()
        assertTrue(applyMessage.startsWith("2 Hermes bundle mutations failed across 2 patch(es): PatchA, PatchB."), applyMessage)
        assertTrue(applyMessage.contains("\n- [PatchA] ForceEntryJumpTrue(badA): "), applyMessage)
        assertTrue(applyMessage.contains("\n- [PatchB] ForceEntryJumpTrue(badB): "), applyMessage)
        assertEquals(1, applyError.suppressed.size)

        // Missing strings are attributed to the patch that needs them; a single failure keeps the legacy format.
        val missingError = assertFailsWith<IllegalArgumentException> {
            HermesPatcher.patchTagged(
                bundle,
                listOf(TaggedMutation("PatchC", HermesMutation.ForceEntryJumpTrue("absentFn", listOf("absentKey")))),
            )
        }
        assertEquals(
            "[PatchC] ForceEntryJumpTrue(absentFn): Target Hermes bundle is missing required string(s): absentFn, absentKey.",
            missingError.message,
        )
    }

    @Test
    fun `rejects unsupported Hermes bytecode version and corrupted SHA-1 footer`() {
        val seq = byteArrayOf(
            0x37, 0x01, 0x02, 0x00, 0x01, 0x00,
            0x73, 0x00, 0x02, 0x00,
            0x53, 0x00, 0x01, 0x02, 0x00,
            0x5c, 0x00,
        )
        val target = HermesMutation.RemoteConfigReturnConst(
            "androidGoldSubscriptionOverride",
            "getBoolean",
            "android_gold_subscription_override",
            HbcOpcodes.OP_LOAD_CONST_TRUE,
        )

        val wrongVersionBundle = buildBundle(
            version = 95,
            strings = listOf("androidGoldSubscriptionOverride", "getBoolean", "android_gold_subscription_override"),
            functions = listOf(SyntheticFunction(nameId = 0, code = seq)),
        )
        assertFailsWith<IllegalArgumentException> { HermesPatcher.patch(wrongVersionBundle, target) }

        val corruptedFooterBundle = buildBundle(
            strings = listOf("androidGoldSubscriptionOverride", "getBoolean", "android_gold_subscription_override"),
            functions = listOf(SyntheticFunction(nameId = 0, code = seq)),
        )
        corruptedFooterBundle[corruptedFooterBundle.lastIndex] =
            (corruptedFooterBundle[corruptedFooterBundle.lastIndex].toInt() xor 0xff).toByte()
        assertFailsWith<IllegalArgumentException> { HermesPatcher.patch(corruptedFooterBundle, target) }
    }

    @Test
    fun `rejects bundle missing target function or containing ambiguous call sites`() {
        val seq = byteArrayOf(
            0x37, 0x01, 0x02, 0x00, 0x01, 0x00,
            0x73, 0x00, 0x02, 0x00,
            0x53, 0x00, 0x01, 0x02, 0x00,
            0x5c, 0x00,
        )
        val target = HermesMutation.RemoteConfigReturnConst(
            "androidGoldSubscriptionOverride",
            "getBoolean",
            "android_gold_subscription_override",
            HbcOpcodes.OP_LOAD_CONST_TRUE,
        )

        val missingFnBundle = buildBundle(
            strings = listOf("androidGoldSubscriptionOverride", "getBoolean", "android_gold_subscription_override", "other"),
            functions = listOf(SyntheticFunction(nameId = 3, code = seq)),
        )
        assertFailsWith<IllegalArgumentException> { HermesPatcher.patch(missingFnBundle, target) }

        val duplicateCallBundle = buildBundle(
            strings = listOf("androidGoldSubscriptionOverride", "getBoolean", "android_gold_subscription_override"),
            functions = listOf(SyntheticFunction(nameId = 0, code = seq + seq)),
        )
        assertFailsWith<IllegalArgumentException> { HermesPatcher.patch(duplicateCallBundle, target) }
    }

    @Test
    fun `hermesIdentifierHash matches HBC v96 identifier table hashes`() {
        assertEquals(0x7ed1937f, HermesPatcher.hermesIdentifierHash("constructor"))
        assertEquals(0x0001d735, HermesPatcher.hermesIdentifierHash("t"))
        assertEquals(0x00018a52, HermesPatcher.hermesIdentifierHash("c"))
        assertEquals(0xcc9ef5af.toInt(), HermesPatcher.hermesIdentifierHash("useAnimatedStyle"))
    }

    @Test
    fun `GuardWithRNFBConfig handles non-identifier keys, exception tables, and stack-top frames`() {
        val strings = listOf(
            "isApiLevelInRange",
            "__turboModuleProxy",
            "nativeModuleProxy",
            "RNFBConfigModule",
            "getConstants",
            "take_photo_api_levels",
        )
        val nonIdents = setOf("RNFBConfigModule", "take_photo_api_levels")
        val origBody = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_FALSE, 0x00,
            HbcOpcodes.OP_RET, 0x00,
        )
        val bundle = buildBundle(
            strings = strings,
            nonIdentifierStrings = nonIdents,
            functions = listOf(
                SyntheticFunction(
                    nameId = 0,
                    code = origBody,
                    frameSize = 2,
                    exceptionHandlers = listOf(Triple(0, 2, 2)),
                ),
            ),
        )
        val res = HermesPatcher.patch(
            bundle,
            HermesMutation.GuardWithRNFBConfig(
                functionName = "isApiLevelInRange",
                configKey = "take_photo_api_levels",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_FALSE,
            ),
        )
        assertValidSha1Footer(res.bytes)
        val site = res.appliedSites.single()
        assertEquals(11, site.register) // bumped 2 -> 11 (r0..r2 + 8 Call2 outgoing slots)

        // Verify exception handler table was relocated and shifted by exact prefixLen.
        val doc = HbcDocument.parse(res.bytes)
        val updated = doc.readFunctionMeta(0)
        assertTrue(updated.infoOffset > bundle.size - HbcDocument.SHA1_SIZE)
        assertEquals(1, i32Le(res.bytes, updated.infoOffset))
        val shiftedStart = i32Le(res.bytes, updated.infoOffset + 4)
        val shiftedEnd = i32Le(res.bytes, updated.infoOffset + 8)
        assertTrue(shiftedStart > 0)
        assertEquals(shiftedStart + 2, shiftedEnd)

        // Stack-top Construct preserves exact frameSize when orig.frameSize >= 11.
        val constructBody = byteArrayOf(
            HbcOpcodes.OP_CONSTRUCT, 0x00, 0x00, 0x02,
            HbcOpcodes.OP_RET, 0x00,
        )
        val constructBundle = buildBundle(
            strings = strings,
            nonIdentifierStrings = nonIdents,
            functions = listOf(SyntheticFunction(nameId = 0, code = constructBody, frameSize = 11)),
        )
        val constructRes = HermesPatcher.patch(
            constructBundle,
            HermesMutation.GuardWithRNFBConfig(
                functionName = "isApiLevelInRange",
                configKey = "take_photo_api_levels",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_FALSE,
            ),
        )
        assertValidSha1Footer(constructRes.bytes)
        assertEquals(11, constructRes.appliedSites.single().register)
    }

    @Test
    fun `ForceSelfGoldBadge and ForceGoldAvatarRing pass full VM validation with non-identifier keys`() {
        val strings = listOf(
            "",
            "currentUser",
            "mutateUser",
            "updateCurrentUser",
            "__turboModuleProxy",
            "nativeModuleProxy",
            "RNFBConfigModule",
            "getConstants",
            "gold_badge_enabled",
            "Object",
            "assign",
            "badge",
            "locket_gold",
            "getDynamicStyles",
            "OUTER_CIRCLE_SIZE_VARIANTS",
            "withBorderInGold",
            "DEFAULT_BORDER_COLOR",
            "YELLOW",
        )
        val nonIdents = setOf("RNFBConfigModule", "gold_badge_enabled")

        val memoBody = byteArrayOf(
            HbcOpcodes.OP_NEW_OBJECT, 0x00,
            HbcOpcodes.OP_LOAD_CONST_NULL, 0x01,
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x00, 0x01, 0x01,
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x00, 0x01, 0x02,
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x00, 0x01, 0x03,
            HbcOpcodes.OP_RET, 0x00,
        )
        // getDynamicStyles with CallBuiltin (frameSize=19) and JmpTrue -> YELLOW branch
        val stylesBody = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x00, 14, 0, // OUTER_CIRCLE_SIZE_VARIANTS
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x01, 15, 0, // withBorderInGold
            HbcOpcodes.OP_JMP_TRUE, 9, 1,                 // +8 -> +17 (YELLOW)
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x02, 16, 0, // +11 DEFAULT_BORDER_COLOR
            HbcOpcodes.OP_JMP, 6,                         // +15 -> +21
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x02, 17, 0, // +17 YELLOW
            HbcOpcodes.OP_CALL_BUILTIN, 0x00, 0x00, 0x01, // +21 stack-top CallBuiltin
            HbcOpcodes.OP_RET, 0x02,
        )

        val bundle = buildBundle(
            strings = strings,
            nonIdentifierStrings = nonIdents,
            functions = listOf(
                SyntheticFunction(nameId = 0, code = memoBody, frameSize = 3),
                SyntheticFunction(nameId = 13, code = stylesBody, frameSize = 19),
            ),
        )
        val res = HermesPatcher.patch(
            bundle,
            listOf(
                HermesMutation.ForceSelfGoldBadge(configKey = "gold_badge_enabled"),
                HermesMutation.ForceGoldAvatarRing(configKey = "withBorderInGold"),
            ),
        )
        assertValidSha1Footer(res.bytes)
        assertEquals(2, res.appliedSites.size)
        assertEquals(15, res.appliedSites[0].register) // r0..r5 + 9 Call3 outgoing slots
        assertEquals(19, res.appliedSites[1].register) // preserved exact frameSize on CallBuiltin fn
    }

    @Test
    fun `FixHistoryReactionPayload repurposes exclusive identifier and rewrites payload`() {
        val strings = listOf(
            "?anon_0_",
            "",
            "owner_uid",
            "reaction",
            "intensity",
            "reactToMoment",
            "propeller-3",
        )
        val genCode = byteArrayOf(
            HbcOpcodes.OP_START_GENERATOR,
            HbcOpcodes.OP_RESUME_GENERATOR, 0x00, 0x01,
            HbcOpcodes.OP_JMP_TRUE, 0x04, 0x01,
            HbcOpcodes.OP_LOAD_CONST_STRING, 0x04, 0x05, 0x00, // reactToMoment
            HbcOpcodes.OP_LOAD_PARAM, 0x03, 0x03,              // intensity param
            HbcOpcodes.OP_NEW_OBJECT, 0x02,
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x02, 0x00, 0x02, // owner_uid
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x02, 0x01, 0x03, // reaction
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, 0x02, 0x03, 0x04, // intensity
            HbcOpcodes.OP_COMPLETE_GENERATOR,
            HbcOpcodes.OP_RET, 0x02,
        )
        val bundle = buildBundle(
            strings = strings,
            functions = listOf(SyntheticFunction(nameId = 0, code = genCode, frameSize = 8)),
        )
        val res = HermesPatcher.patch(bundle, HermesMutation.FixHistoryReactionPayload())
        assertValidSha1Footer(res.bytes)
        assertTrue(String(res.bytes, StandardCharsets.ISO_8859_1).contains("from_memory"))
        val site = res.appliedSites.single()
        assertEquals(HbcOpcodes.OP_LOAD_CONST_TRUE, res.bytes[site.patchOffset])
    }

    @Test
    fun `HbcValidator rejects non-identifier GetById, undersized Call3 frames, and unaligned jumps`() {
        val bundle = buildBundle(
            strings = listOf("identKey", "stringOnlyKey"),
            nonIdentifierStrings = setOf("stringOnlyKey"),
            functions = listOf(SyntheticFunction(nameId = 0, code = byteArrayOf(HbcOpcodes.OP_RET, 0x00))),
        )
        val doc = HbcDocument.parse(bundle)

        // 1. Non-identifier GetById must fail closed.
        val badGetById = byteArrayOf(HbcOpcodes.OP_GET_BY_ID_SHORT, 0, 0, 0, 1, HbcOpcodes.OP_RET, 0)
        assertFailsWith<IllegalArgumentException> {
            HbcValidator.validateFunction(doc, badGetById, frameSize = 4, highestReadCacheIndex = 1)
        }

        // 2. Call3 using r4 in frameSize=12 (safe local limit = 12 - 9 = 3) must fail closed.
        val badCall3Frame = byteArrayOf(HbcOpcodes.OP_CALL3, 4, 2, 1, 3, 4, HbcOpcodes.OP_RET, 4)
        assertFailsWith<IllegalArgumentException> {
            HbcValidator.validateFunction(doc, badCall3Frame, frameSize = 12, highestReadCacheIndex = 0)
        }

        // 3. Unaligned jump landing in the middle of a multi-byte instruction must fail closed.
        val badJump = byteArrayOf(HbcOpcodes.OP_JMP, 3, HbcOpcodes.OP_LOAD_CONST_STRING, 0, 0, 0, HbcOpcodes.OP_RET, 0)
        assertFailsWith<IllegalArgumentException> {
            HbcValidator.validateFunction(doc, badJump, frameSize = 4, highestReadCacheIndex = 0)
        }

        // 4. Exception handler targeting a mid-instruction byte must fail closed.
        val validCode = byteArrayOf(HbcOpcodes.OP_LOAD_CONST_STRING, 0, 0, 0, HbcOpcodes.OP_RET, 0)
        assertFailsWith<IllegalArgumentException> {
            HbcValidator.validateFunction(
                doc = doc,
                code = validCode,
                frameSize = 4,
                highestReadCacheIndex = 0,
                exceptionHandlers = listOf(Triple(0, 4, 2)), // +2 is mid-instruction!
            )
        }

        // 5. HbcAssembler rejects unbound labels on finish() and negative Reg8 indices on emit.
        assertFailsWith<IllegalArgumentException> {
            val asm = HbcAssembler(doc)
            val unbound = asm.createLabel("dangling")
            asm.jmp(unbound)
            asm.finish()
        }
        assertFailsWith<IllegalArgumentException> {
            HbcAssembler(doc).ret(-1)
        }
    }

    @Test
    fun `insertAndAdjustJumpsWithMap tracks exact PCs when pre-insert short jumps widen`() {
        // +0: Jmp +4 (short, crosses insertOff=2 -> widens by +3B to JmpLong!)
        // +2: LoadConstUndefined r0 (insertOff = 2)
        // +4: Ret r0
        val orig = byteArrayOf(
            HbcOpcodes.OP_JMP, 4,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0,
            HbcOpcodes.OP_RET, 0,
        )
        val filler = ByteArray(140) { HbcOpcodes.OP_ASYNC_BREAK_CHECK }
        val outcome = HbcRelocator.insertAndAdjustJumpsWithMap(orig, insertOff = 2, insertedBlock = filler, label = "mapTest")

        // Jmp widened 2B -> 5B, so filler was actually inserted at +5 (not +2),
        // orig +2 shifted to 5 + 140 = 145, and orig +4 shifted to 147.
        assertEquals(5, outcome.insertedAtPc)
        assertEquals(145, outcome.origToNewPc[2])
        assertEquals(147, outcome.origToNewPc[4])
    }

    @Test
    fun `insertAndAdjustJumps automatically widens overflowing short Addr8 jumps to long Addr32`() {
        // Jmp +4 (short) -> LoadConstUndefined r0 (2B) -> Ret r0 (2B)
        val orig = byteArrayOf(
            HbcOpcodes.OP_JMP, 4,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0,
            HbcOpcodes.OP_RET, 0,
        )
        // Insert 140 bytes between Jmp (+0) and Ret (+4), overflowing signed 8-bit max (+127).
        val filler = ByteArray(140) { HbcOpcodes.OP_ASYNC_BREAK_CHECK }
        val patched = HbcRelocator.insertAndAdjustJumps(orig, insertOff = 2, insertedBlock = filler, label = "widenTest")

        assertEquals(HbcOpcodes.OP_JMP_LONG, patched[0])
        // New target PC for Ret: 5 (widened JmpLong) + 140 (filler) + 2 (LoadConstUndefined) = 147
        assertEquals(147, i32Le(patched, 1))
        assertEquals(HbcOpcodes.OP_RET, patched[147])
    }

    @Test
    fun `LocketBundleSession queues and drains tagged mutations deterministically`() {
        LocketBundleSession.reset()
        assertEquals(0, LocketBundleSession.pendingCount())
        queueBundleMutations(
            "TestPatch",
            HermesMutation.ForceGoldAvatarRing("withBorderInGold"),
            HermesMutation.ForceSelfGoldBadge("gold_badge_enabled"),
        )
        assertEquals(2, LocketBundleSession.pendingCount())
        val drained = LocketBundleSession.drain()
        assertEquals(2, drained.size)
        assertEquals("TestPatch", drained[0].ownerPatch)
        assertEquals(0, LocketBundleSession.pendingCount())
    }

    @Test
    fun `applies all real Locket mutations sequentially when bundle path is supplied`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val expectedSha256 = System.getenv("LOCKET_EXPECTED_SHA256")
        val rawBundle = bundlePath.readBytes()

        val gold = HermesPatcher.patch(
            rawBundle,
            HermesMutation.RemoteConfigReturnConst(
                "androidGoldSubscriptionOverride",
                "getBoolean",
                "android_gold_subscription_override",
                HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
        )
        assertValidSha1Footer(gold.bytes)

        if (!expectedSha256.isNullOrBlank()) {
            val actualSha256 = MessageDigest.getInstance("SHA-256")
                .digest(gold.bytes)
                .joinToString("") { "%02x".format(it) }
            assertEquals(expectedSha256.lowercase(), actualSha256)
        }

        val earlyReturnUndefined = byteArrayOf(HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0x00, HbcOpcodes.OP_RET, 0x00)
        val productionMutations = listOf(
            // Settings menu
            HermesMutation.RemoteConfigReturnConst("betaFeaturesEnabled", "getBoolean", "beta_features_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.InjectSettingsRowInAccountManagementSheet(),
            // Unlock Gold
            HermesMutation.GuardWithRNFBConfig("androidGoldSubscriptionOverride", "android_gold_subscription_override", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.GuardWithRNFBConfig("GoldSubscriptionWatcher", "android_gold_subscription_override", HbcOpcodes.OP_LOAD_CONST_NULL),
            HermesMutation.GuardWithRNFBConfig("androidYearOfTheHorseIconEnabled", "android_gold_subscription_override", HbcOpcodes.OP_LOAD_CONST_TRUE),
            // Gold ring & self-only badge
            HermesMutation.ForceGoldAvatarRing("withBorderInGold"),
            HermesMutation.ForceSelfGoldBadge("gold_badge_enabled"),
            // Privacy / UI / Camera
            HermesMutation.GhostMomentManualView("android_mark_moment_as_viewed"),
            HermesMutation.GuardWithRNFBConfig("androidBackgroundBlurEnabled", "android_background_blur_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.GuardWithRNFBConfig("androidHapticsEnabled", "android_haptics_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.GuardWithRNFBConfig("isApiLevelInRange", "take_photo_api_levels", HbcOpcodes.OP_LOAD_CONST_FALSE),
            // Ads
            HermesMutation.GuardWithRNFBConfig("androidHistoryAdsEnabled", "android_history_ads_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.GuardWithRNFBConfig("androidHistoryAdsReportingEnabled", "android_history_ads_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.GuardWithRNFBConfig("isUserEligibleForAds", "android_history_ads_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE, listOf("historyAdsEarliestLegalNoticeDate")),
            // Hide upsells
            HermesMutation.GuardWithRNFBConfig("androidSubscribeGoldButtonEnabled", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.GuardWithRNFBConfig("getFeatureDiscoveryPopupConfig", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_LOAD_CONST_NULL, listOf("feature_discovery_popup_config")),
            HermesMutation.GuardWithRNFBConfig("settingsUpsellFeatures", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_NEW_OBJECT, listOf("android_upsell_features")),
            HermesMutation.GuardWithRNFBConfig("rewardedReferralsConfig", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_LOAD_CONST_NULL, listOf("rewarded_referrals_popup_config")),
            HermesMutation.GuardWithRNFBConfig("linkReferralsEnabled", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE, listOf("rewardedReferralsConfig", "gold")),
            HermesMutation.GuardWithRNFBConfig("isEligibleForRewardedReferralsPopup", "android_subscribe_gold_button_enabled", HbcOpcodes.OP_LOAD_CONST_FALSE, listOf("linkReferralsEnabled", "isPaidGoldSubscriber")),
            // Bypass forced updates
            HermesMutation.GeneratorEarlyReturn("?anon_0_", listOf("forceUpgradeVersionPattern", "recommendUpgradeVersionPattern"), HbcOpcodes.OP_LOAD_CONST_UNDEFINED),
            HermesMutation.GeneratorEarlyReturn("?anon_0_", listOf("currentUser", "getNumSentLockets"), HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.GeneratorEarlyReturn("?anon_0_", listOf("logPromptedForStoreReview", "requestReview"), HbcOpcodes.OP_LOAD_CONST_UNDEFINED),
            // Disable tracking
            HermesMutation.RemoteConfigReturnConst("androidReadopsAmplitudeLogging", "getBoolean", "android_readops_amplitude_logging", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.RemoteConfigReturnConst("androidSendDebugInfo", "getBoolean", "android_send_debug_info", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.RemoteConfigReturnConst("sentryPerformanceTracking", "getBoolean", "sentry_performance_tracking", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.RemoteConfigReturnConst("sentrySessionTracking", "getBoolean", "sentry_session_tracking", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.RemoteConfigReturnConst("sentryTombstone", "getBoolean", "sentry_tombstone", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.RemoteConfigReturnConst("sentrySampleRate", "getNumber", "sentry_sample_rate", HbcOpcodes.OP_LOAD_CONST_ZERO),
            HermesMutation.RemoteConfigReturnConst("sentryTracesSampleRate", "getNumber", "sentry_trace_sample_rate", HbcOpcodes.OP_LOAD_CONST_ZERO),
            HermesMutation.RemoteConfigReturnConst("sentryProfilesSampleRate", "getNumber", "sentry_profiles_sample_rate", HbcOpcodes.OP_LOAD_CONST_ZERO),
            HermesMutation.ForceEntryJumpTrue("getSentryInitConfig", listOf("SENTRY_DEFAULT_SAMPLE_RATE", "integrations")),
            HermesMutation.FunctionEarlyReturn("identifySentryUser", earlyReturnUndefined, listOf("setUser", "id")),
            HermesMutation.FunctionEarlyReturn("initAppsFlyer", earlyReturnUndefined, listOf("appsFlyer", "initSdk")),
            HermesMutation.FunctionEarlyReturn("logAppsFlyerEvent", earlyReturnUndefined, listOf("logEvent")),
            HermesMutation.FunctionEarlyReturn("logEventToAppsFlyer", earlyReturnUndefined, listOf("logAppsFlyerEvent")),
            HermesMutation.FunctionEarlyReturn("enableAdServicesAttributionTokenCollection", earlyReturnUndefined),
            HermesMutation.FunctionEarlyReturn("initAmplitudeFlags", earlyReturnUndefined, listOf("Identify", "identify")),
            HermesMutation.FunctionEarlyReturn("logEventToAmplitudeIfEnabled", earlyReturnUndefined, listOf("isAmplitudeEventRemotelyEnabled", "logEvent")),
            HermesMutation.FunctionEarlyReturn("setAnalyticsUserId", earlyReturnUndefined, listOf("setUserId", "user_uid")),
            HermesMutation.FunctionEarlyReturn("logEventToFirebase", earlyReturnUndefined, listOf("logEvent", "Failed to log event \"")),
            HermesMutation.FunctionEarlyReturn("trackEvent", earlyReturnUndefined, listOf("Skipping event tracking, the EventsTracker is silent", "eventsQueue")),
            HermesMutation.FunctionEarlyReturn("setNativeTelemetryEnabled", earlyReturnUndefined, listOf("CameraDebug", "setTelemetryEnabled")),
            // History reactions + camera roll video upload + default back camera (runtime-guarded)
            HermesMutation.FixHistoryReactionPayload(),
            HermesMutation.EnableCameraRollVideoUpload(maxSizeValueKey = "maxSize"),
            HermesMutation.GuardInitialCameraFacing("cameraPosition"),
            // Wave-3 camera enhancements (captureMethod bypass, async capture overrides, snapshot fallback catch filter)
            HermesMutation.BypassCaptureMethodTakePhoto("take_photo_api_levels"),
            HermesMutation.ReturnTrueFromAsyncCaptureOverrides,
            HermesMutation.FilterSnapshotFallbackCatch("Camera is not ready for a snapshot"),
            // 7 next-wave patches (High-quality media, Overlays, Save moments, Chat ghost, Screenshot privacy, Captions, Unmirror)
            HermesMutation.GuardDoubleWithRNFBConfig("androidUploadThumbnailImageQuality", "android_use_thumbnails_in_timeline", 0.92, valueKey = "android_upload_thumbnail_image_quality"),
            HermesMutation.GuardIntWithRNFBConfig("androidUploadThumbnailImageSize", "android_use_thumbnails_in_timeline", 1440, valueKey = "android_upload_thumbnail_image_size"),
            HermesMutation.GuardWithRNFBConfig("androidUseThumbnailsInTimeline", "android_use_thumbnails_in_timeline", HbcOpcodes.OP_LOAD_CONST_FALSE),
            HermesMutation.UpgradeCameraQualityAndVideoConfig("android_use_thumbnails_in_timeline", 1080, 15_000),
            HermesMutation.GuardWithRNFBConfig("androidMusicCaptionSendEnabled", "android_overlay_items_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.UnlockAllCaptionOverlays("android_overlay_items_enabled"),
            HermesMutation.UnlockMomentSavingAndSharing("android_history_share_config"),
            HermesMutation.GuardChatReadReceipts("read_receipts"),
            HermesMutation.GuardWithRNFBConfig("androidUnsendMessageEnabled", "android_unsend_message_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.UnlockUnsendAndDelete("android_unsend_message_enabled", skipConfirmation = false),
            HermesMutation.FunctionEarlyReturn("captureScreenshot", byteArrayOf(HbcOpcodes.OP_LOAD_CONST_NULL, 0x00, HbcOpcodes.OP_RET, 0x00)),
            HermesMutation.UnlockUnlimitedCaptions("MULTILINE_MAX_CHARS", 12, 1000, 240, uncapHistoryLines = true),
            HermesMutation.UnmirrorFrontCameraSelfie("is_mirrored"),
            // Wave-2 patches (QR code & scanner, Catch Up deck, Custom quick reactions, Account export & copy link)
            HermesMutation.UnlockQrCode("android_qr_code_config"),
            HermesMutation.GuardWithRNFBConfig("androidQrCodeDiscoveryTooltipsEnabled", "android_qr_code_config", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.GuardWithRNFBConfig("androidCatchUpEnabled", "android_catch_up_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.GuardWithRNFBConfig("androidCatchUpSkeletonDismissEnabled", "android_catch_up_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.UnlockCatchUpPreview("android_catch_up_enabled"),
            HermesMutation.GuardWithRNFBConfig("isCatchUpAlwaysOpenDebugActive", "android_catch_up_debug_always_open", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.CustomQuickReactions(
                configKey = "quick_reaction_params",
                emojiCodePoints = Wave2FeaturesRewriter.parseEmojiCodePoints("❤️ 🔥 😂 😭 💀"),
                pinOrder = true,
            ),
            HermesMutation.GuardWithRNFBConfig("androidUserDataExportEnabled", "android_user_data_export_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            HermesMutation.GuardWithRNFBConfig("androidCopyLinkEnabled", "android_user_data_export_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
            // Wave-4 Phase 1 patches (Zoom tap stops, Exact timestamps)
            HermesMutation.ZoomTapStops("neutralZoom", defaultStops = listOf(0.5, 1.0, 2.0, 3.0)),
            HermesMutation.ExactTimestamps("createdAtString", use24Hour = false, alwaysShowInChat = false),
            // Wave-4 Phase 2 patches (Anti-unsend, Copy text, Full-res avatar save, Volume zoom & timer)
            HermesMutation.AntiUnsend("deletedMessageUids", showBadge = true),
            HermesMutation.CopyText("getBodyText"),
            HermesMutation.FullResAvatarSave,
            HermesMutation.VolumeZoomAndTimer(defaultStops = listOf(0.5, 1.0, 2.0, 3.0)),
            HermesMutation.ViewfinderDrawerStageSync,
            // Wave-4 Phase 3 patches (Streak & nudge silencer)
            HermesMutation.StreakNudgeSilencer("streak_count", hideStreakCountersDefault = false),
            // Wave-5 Stage 1 patches (CommandChannel, AppChatLock, DefaultStartTab, SelfieScreenFlash)
            HermesMutation.CommandChannel,
            HermesMutation.AppChatLock,
            HermesMutation.DefaultStartTab(),
            HermesMutation.SelfieScreenFlash(),
            // Always-on flash (hold icon)
            HermesMutation.AlwaysOnTorch("torchMode", "delayLongPress", "enableTorch"),
            // Wave-5 Stage 2 patches (FriendDirectorySync, LocalFriendMute, BulkSaveMoments, ChatExport, VideoPlaybackControl)
            HermesMutation.FriendDirectorySync,
            HermesMutation.LocalFriendMute("toggleFriendHidden", "friendsMinusHidden"),
            HermesMutation.BulkSaveMoments,
            HermesMutation.ChatExport,
            HermesMutation.VideoPlaybackControl("videoPlaybackEnabled", "autoPlay", "cellular"),
        )

        // Single-pass patch matching real Morphe finalize execution!
        val fullResult = HermesPatcher.patch(rawBundle, productionMutations)
        assertValidSha1Footer(fullResult.bytes)
        // Multi-site mutations: GhostMomentManualView (+4), EnableCameraRollVideoUpload (+3),
        // UpgradeCameraQualityAndVideoConfig (+1), UnlockMomentSavingAndSharing (+2),
        // GuardChatReadReceipts (+6, sharing ghostActionDispatcher with GhostMomentManualView),
        // UnlockUnsendAndDelete (+6), UnlockUnlimitedCaptions (+3), UnmirrorFrontCameraSelfie (+3),
        // UnlockCatchUpPreview (+1), ExactTimestamps (+3), AntiUnsend (+6), CopyText (+1),
        // VolumeZoomAndTimer (+5), StreakNudgeSilencer (+1), CommandChannel (+1), AppChatLock (+1),
        // DefaultStartTab (+1), SelfieScreenFlash (+3), AlwaysOnTorch (+9), FriendDirectorySync (+1),
        // LocalFriendMute (+1), VideoPlaybackControl (+4) = +66 extra sites over productionMutations.size.
        assertEquals(productionMutations.size + 66, fullResult.appliedSites.size)

        // Verify all Hermes-wired runtime option value keys + Wave-5/torch keys + quick-reaction split strings resolve in the real bundle.
        val stockDoc = HbcDocument.parse(rawBundle)
        val runtimeValueKeys = setOf(
            "android_upload_thumbnail_image_size",
            "android_upload_thumbnail_image_quality",
            "android_camera_video_recording",
            "maximumDuration",
            "MULTILINE_MAX_LINES",
            "maxLength",
            "MAX_CHARS",
            "max_lines",
            "maxSize",
            "default_reactions",
            "suggestions_enabled",
            "android_catch_up_debug_always_open",
            "unsend_message_confirmation_title",
            "maxZoom",
            "hour12",
            "showsTimestamp",
            "pendingDeletions",
            "ttl",
            "deletedAt",
            "enableStreakRecord",
            "initialRoute",
            "coldStart",
            "initialPage",
            "HomeFauxFlash",
            "fauxFlash",
            "brightness",
            "torchMode",
            "delayLongPress",
            "enableTorch",
            "toggleFriendHidden",
            "friendsMinusHidden",
            "videoPlaybackEnabled",
            "autoPlay",
            "cellular",
            "split",
            "|",
        )
        val resolvedKeys = stockDoc.resolveStringIds(runtimeValueKeys)
        assertEquals(runtimeValueKeys, resolvedKeys.keys, "Every runtime option valueKey must exist in the Locket bundle.")

        // Also verify alternate option modes (skipConfirmation = true, uncapHistoryLines = false,
        // pinOrder = false, alwaysOpenFromWidget = true) and reverse AccountManagementSheet composition.
        val skipConfirmResult = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.UnlockCatchUpPreview("android_catch_up_enabled"),
                HermesMutation.InjectSettingsRowInAccountManagementSheet(),
                HermesMutation.GuardWithRNFBConfig("isCatchUpAlwaysOpenDebugActive", "android_catch_up_enabled", HbcOpcodes.OP_LOAD_CONST_TRUE),
                HermesMutation.UnlockMomentSavingAndSharing("android_history_share_config"),
                HermesMutation.UnlockUnsendAndDelete("android_unsend_message_enabled", skipConfirmation = true),
                HermesMutation.UnlockUnlimitedCaptions("MULTILINE_MAX_CHARS", 12, 1000, 240, uncapHistoryLines = false),
                HermesMutation.CustomQuickReactions(
                    configKey = "quick_reaction_params",
                    emojiCodePoints = Wave2FeaturesRewriter.parseEmojiCodePoints("👨‍👩‍👧‍👦 🫶 💯"),
                    pinOrder = false,
                ),
            ),
        )
        assertValidSha1Footer(skipConfirmResult.bytes)
        assertEquals(2 + 1 + 1 + 3 + 7 + 4 + 1, skipConfirmResult.appliedSites.size)

        // Verify 3-way composition on captureButtonOnPress (fn#52297) and 2-way composition on captureStage useEffect (fn#52263) in reverse order too!
        val reverseComposition = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.FilterSnapshotFallbackCatch("Camera is not ready for a snapshot"),
                HermesMutation.BypassCaptureMethodTakePhoto("take_photo_api_levels"),
                HermesMutation.UnmirrorFrontCameraSelfie("is_mirrored"),
                HermesMutation.AlwaysOnTorch("torchMode", "delayLongPress", "enableTorch"),
                HermesMutation.ViewfinderDrawerStageSync,
            ),
        )
        assertValidSha1Footer(reverseComposition.bytes)
        assertEquals(1 + 1 + 4 + 10 + 1, reverseComposition.appliedSites.size)

        // Verify Wave-5 Stage 1 bidirectional compositions:
        // (1) CommandChannel <-> VolumeZoomAndTimer (both orders)
        val cmdVolReverse = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.CommandChannel,
                HermesMutation.VolumeZoomAndTimer(),
            ),
        )
        assertValidSha1Footer(cmdVolReverse.bytes)
        assertEquals(2 + 6, cmdVolReverse.appliedSites.size)

        // (2) DefaultStartTab <-> AppChatLock (both orders on shared HomeTabs fn#49659)
        val homeTabsReverse = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.DefaultStartTab(),
                HermesMutation.AppChatLock,
            ),
        )
        assertValidSha1Footer(homeTabsReverse.bytes)
        assertEquals(2 + 2, homeTabsReverse.appliedSites.size)

        // Regression: verify HomeTabs short-circuit JmpTrue after DraftConversation lands on the
        // AppChatLock:chatRoute JmpLong trampoline (not skipping past it) and frameSize stays compact.
        val postDoc = HbcDocument.parse(homeTabsReverse.bytes)
        val chatRouteSite = homeTabsReverse.appliedSites.single { it.label == "AppChatLock:chatRoute" }
        val homeTabsMeta = postDoc.readFunctionMeta(chatRouteSite.functionIndex)
        assertTrue(
            homeTabsMeta.frameSize <= 52,
            "Expected compact HomeTabs frameSize after two Wave-5 passes, got ${homeTabsMeta.frameSize}.",
        )
        val htCode = postDoc.copySlice(homeTabsMeta.codeOffset, homeTabsMeta.codeSize)
        val sids = postDoc.resolveStringIds(setOf("DraftConversation", "GroupConversation"))
        val draftId = sids.getValue("DraftConversation")
        val groupId = sids.getValue("GroupConversation")
        var pos = 0
        var sawDraft = false
        var draftJmpTarget = -1
        var sawGroup = false
        var groupStrictEqEnd = -1
        while (pos < htCode.size) {
            val op = htCode[pos]
            val len = HbcOpcodes.stepInstruction(htCode, pos, htCode.size)
            val strId = when (op) {
                HbcOpcodes.OP_LOAD_CONST_STRING -> HbcOpcodes.readU16Le(htCode, pos + 2)
                HbcOpcodes.OP_LOAD_CONST_STRING_LONG_INDEX -> HbcOpcodes.readI32Le(htCode, pos + 2)
                else -> null
            }
            if (strId == draftId && !sawDraft) {
                sawDraft = true
            } else if (sawDraft && draftJmpTarget < 0) {
                val jmp = HbcDecoder.decodeJump(htCode, pos, htCode.size)
                if (jmp != null) draftJmpTarget = jmp.targetRelPc
            }
            if (strId == groupId && !sawGroup) {
                sawGroup = true
            } else if (sawGroup && groupStrictEqEnd < 0 && op == HbcOpcodes.OP_STRICT_EQ) {
                groupStrictEqEnd = pos + len
                break
            }
            pos += len
        }
        assertTrue(draftJmpTarget > 0 && groupStrictEqEnd > 0, "Could not locate DraftConversation/GroupConversation anchors.")
        assertEquals(
            groupStrictEqEnd,
            draftJmpTarget,
            "DraftConversation JmpTrue must land directly on AppChatLock:chatRoute trampoline at +$groupStrictEqEnd.",
        )
        assertEquals(
            HbcOpcodes.OP_JMP_LONG,
            htCode[draftJmpTarget],
            "Instruction at redirected DraftConversation jump target must be the JmpLong trampoline.",
        )
    }

    @Test
    fun `GuardIntWithRNFBConfig and GuardDoubleWithRNFBConfig relocate and pass HbcValidator`() {
        val strings = listOf(
            "androidUploadThumbnailImageSize",
            "androidUploadThumbnailImageQuality",
            "android_use_thumbnails_in_timeline",
            "android_upload_thumbnail_image_size",
            "android_upload_thumbnail_image_quality",
            "__turboModuleProxy",
            "RNFBConfigModule",
            "getConstants",
            "__lp_cfg",
        )
        val stockBody = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_UINT8, 0x00, 0x2a,
            HbcOpcodes.OP_RET, 0x00,
        )
        val bundle = buildBundle(
            strings = strings,
            functions = listOf(
                SyntheticFunction(nameId = 0, code = stockBody, frameSize = 4),
                SyntheticFunction(nameId = 1, code = stockBody, frameSize = 4),
            ),
        )
        val result = HermesPatcher.patch(
            bundle,
            listOf(
                HermesMutation.GuardIntWithRNFBConfig("androidUploadThumbnailImageSize", "android_use_thumbnails_in_timeline", 1440, valueKey = "android_upload_thumbnail_image_size"),
                HermesMutation.GuardDoubleWithRNFBConfig("androidUploadThumbnailImageQuality", "android_use_thumbnails_in_timeline", 0.92, valueKey = "android_upload_thumbnail_image_quality"),
            ),
        )
        assertEquals(2, result.appliedSites.size)
        assertValidSha1Footer(result.bytes)

        val doc = HbcDocument.parse(result.bytes)
        val sizeMeta = doc.readFunctionMeta(0)
        val qualMeta = doc.readFunctionMeta(1)
        val sizeCode = doc.copySlice(sizeMeta.codeOffset, sizeMeta.codeSize)
        val qualCode = doc.copySlice(qualMeta.codeOffset, qualMeta.codeSize)
        assertTrue(sizeCode.contains(HbcOpcodes.OP_LOAD_CONST_INT), "Expected LoadConstInt for 1440.")
        assertTrue(qualCode.contains(HbcOpcodes.OP_LOAD_CONST_DOUBLE), "Expected LoadConstDouble for 1.0.")
    }

    @Test
    fun `findDeadLowRegisters treats registers read in Catch handlers as live`() {
        // +0: LoadConstZero r0 (2B)
        // +2: Ret r0 (2B)          <-- atPc = 2; inside try [0..4) -> catch at +4
        // +4: Catch r5 (2B)
        // +6: Mov r1, r2 (3B)      <-- reads r2 only inside Catch handler!
        // +9: Ret r1 (2B)
        val code = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_ZERO, 0,
            HbcOpcodes.OP_RET, 0,
            0x5d, 5, // Catch r5
            HbcOpcodes.OP_MOV, 1, 2,
            HbcOpcodes.OP_RET, 1,
        )
        val dead = MomentSaveShareRewriter.findDeadLowRegisters(
            code = code,
            atPc = 2,
            frameSize = 14, // maxReg = 14 - 8 - 1 = 5
            exclude = emptySet(),
            count = 3,
            exceptionHandlers = listOf(Triple(0, 4, 4)),
        )
        assertTrue(0 !in dead, "r0 is read by Ret r0 at +2.")
        assertTrue(2 !in dead, "r2 is read in Catch handler at +6 and must not be reused as scratch.")
        assertEquals(3, dead.size)
    }

    @Test
    fun `parseEmojiCodePoints segments variation selectors, ZWJ clusters, and contiguous emojis`() {
        // Space-separated with VS-16 ("❤️" = U+2764 U+FE0F) and supplementary planes
        val classic = Wave2FeaturesRewriter.parseEmojiCodePoints("❤️ 🔥 😂 😭 💀")
        assertEquals(5, classic.size)
        assertEquals(listOf(0x2764, 0xFE0F), classic[0].toList())
        assertEquals(listOf(0x1F525), classic[1].toList())
        assertEquals(listOf(0x1F602), classic[2].toList())

        // Contiguous + comma-separated + multi-codepoint ZWJ sequence ("👨‍💻" = Man + ZWJ + Laptop)
        val contiguousAndZwj = Wave2FeaturesRewriter.parseEmojiCodePoints("🔥💀,👨‍💻")
        assertEquals(3, contiguousAndZwj.size)
        assertEquals(listOf(0x1F525), contiguousAndZwj[0].toList())
        assertEquals(listOf(0x1F480), contiguousAndZwj[1].toList())
        assertEquals(listOf(0x1F468, 0x200D, 0x1F4BB), contiguousAndZwj[2].toList())

        assertFailsWith<IllegalArgumentException> {
            Wave2FeaturesRewriter.parseEmojiCodePoints(" ,  ")
        }
        assertFailsWith<IllegalArgumentException> {
            Wave2FeaturesRewriter.parseEmojiCodePoints("1 2 3 4 5 6 7 8 9 10")
        }
    }

    @Test
    fun `ZoomTapStops relocates getNextZoomValue with customizable JSON stop array loop and passes HbcValidator`() {
        val strings = listOf(
            "getNextZoomValue",
            "neutralZoom",
            "maxZoom",
            "string",
            "JSON",
            "parse",
            "Array",
            "isArray",
            "length",
            "__turboModuleProxy",
            "RNFBConfigModule",
            "getConstants",
        )
        val stockBody = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0, 1,
            HbcOpcodes.OP_LOAD_PARAM, 2, 2,
            HbcOpcodes.OP_LOAD_PARAM, 1, 3,
            HbcOpcodes.OP_RET, 0,
        )
        val bundle = buildBundle(
            strings = strings,
            functions = listOf(
                SyntheticFunction(nameId = 0, code = stockBody, paramCount = 4, frameSize = 4),
            ),
        )
        val result = HermesPatcher.patch(
            bundle,
            HermesMutation.ZoomTapStops(
                configKey = "neutralZoom",
                defaultStops = listOf(0.5, 1.0, 3.0),
                stopsValueKey = "maxZoom",
            ),
        )
        assertEquals(1, result.appliedSites.size)
        assertValidSha1Footer(result.bytes)

        val doc = HbcDocument.parse(result.bytes)
        val meta = doc.readFunctionMeta(0)
        val code = doc.copySlice(meta.codeOffset, meta.codeSize)
        assertTrue(meta.frameSize >= 17, "Relocated getNextZoomValue must enlarge frameSize >= 17.")
        assertTrue(code.contains(HbcOpcodes.OP_TYPEOF), "Expected TypeOf check on RNFBConfigModule['maxZoom'].")
        assertTrue(code.contains(HbcOpcodes.OP_SUB), "Expected Sub for float epsilon zoom comparison.")
        assertTrue(code.contains(HbcOpcodes.OP_INC), "Expected Inc in dynamic zoom stop loop.")
    }

    @Test
    fun `Wave-4 Phase 1 alternate modes (custom 0_5-1-3 zoom, 24h + always chat timestamps) pass HbcValidator on real bundle`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        val result = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.ZoomTapStops("neutralZoom", defaultStops = listOf(0.5, 1.0, 3.0)),
                HermesMutation.ExactTimestamps("createdAtString", use24Hour = true, alwaysShowInChat = true),
            ),
        )
        assertValidSha1Footer(result.bytes)
        // ZoomTapStops (1) + ExactTimestamps (4: shortDateString, createdAtString, getShortDateString, conversationsStateReducer)
        assertEquals(5, result.appliedSites.size)
    }

    @Test
    fun `AlwaysOnTorch applies solo and composes bidirectionally with all camera and Home patches on real bundle`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        val torchMutation = HermesMutation.AlwaysOnTorch(
            configKey = "torchMode",
            holdDelayValueKey = "delayLongPress",
            autoOffValueKey = "enableTorch",
        )

        // 1. Solo AlwaysOnTorch pass on real Locket bundle.
        val solo = HermesPatcher.patch(rawBundle, torchMutation)
        assertValidSha1Footer(solo.bytes)
        assertEquals(10, solo.appliedSites.size)

        val expectedSuffixes = listOf(
            ":Home",
            ":onToggleFlash",
            ":flashReducer",
            ":cameraFlip",
            ":captureStageAutoOff",
            ":HomeCameraView",
            ":CameraOverlayButton",
            ":CameraOverlayFlashButton",
            ":IconButton",
            ":FallbackFlashButton",
        )
        assertEquals(
            expectedSuffixes.map { "AlwaysOnTorch(torchMode)$it" },
            solo.appliedSites.map { it.label },
        )

        // Re-parse the emitted bundle and statically validate every relocated function via HbcValidator.
        val soloDoc = HbcDocument.parse(solo.bytes)
        for (site in solo.appliedSites) {
            val meta = soloDoc.readFunctionMeta(site.functionIndex)
            val code = soloDoc.copySlice(meta.codeOffset, meta.codeSize)
            val exc = HbcRelocator.readExceptionHandlers(soloDoc, meta)
            HbcValidator.validateFunction(
                doc = soloDoc,
                code = code,
                frameSize = meta.frameSize,
                highestReadCacheIndex = meta.highestReadCacheIndex,
                exceptionHandlers = exc,
            )
        }

        // Verify Home kept its original compact frameSize (125) and VIDEO_RECORDING jump targets our JmpLong trampoline.
        val homeSite = solo.appliedSites.single { it.label.endsWith(":Home") }
        val homeMeta = soloDoc.readFunctionMeta(homeSite.functionIndex)
        assertEquals(125, homeMeta.frameSize, "Home frameSize should remain unchanged at 125.")
        val homeCode = soloDoc.copySlice(homeMeta.codeOffset, homeMeta.codeSize)
        val homeSids = soloDoc.resolveStringIds(setOf("VIDEO_RECORDING"))
        val videoRecId = homeSids.getValue("VIDEO_RECORDING")
        var pos = 0
        var sawVideoRec = false
        var torchJmpTarget = -1
        while (pos < homeCode.size) {
            val len = HbcOpcodes.stepInstruction(homeCode, pos, homeCode.size)
            val g = HbcDecoder.decodeGetById(homeCode, pos)
            if (g != null && g.stringId == videoRecId && !sawVideoRec) {
                sawVideoRec = true
            } else if (sawVideoRec) {
                val jmp = HbcDecoder.decodeJump(homeCode, pos, homeCode.size)
                if (jmp != null) {
                    torchJmpTarget = jmp.targetRelPc
                    break
                }
            }
            pos += len
        }
        assertTrue(torchJmpTarget > 0, "Expected VIDEO_RECORDING JStrictNotEqual jump in patched Home.")
        assertEquals(
            HbcOpcodes.OP_JMP_LONG,
            homeCode[torchJmpTarget],
            "VIDEO_RECORDING early-exit jump must land on the inserted JmpLong torchMode trampoline.",
        )

        // Verify CameraOverlayButton bumped c(10) -> c(12) and IconButton bumped c(7) -> c(10).
        fun readMemoCacheSize(siteSuffix: String): Int {
            val site = solo.appliedSites.single { it.label.endsWith(siteSuffix) }
            val meta = soloDoc.readFunctionMeta(site.functionIndex)
            val code = soloDoc.copySlice(meta.codeOffset, meta.codeSize)
            val cId = soloDoc.resolveStringIds(setOf("c")).getValue("c")
            var p = 0
            var sawC = false
            while (p < code.size) {
                val len = HbcOpcodes.stepInstruction(code, p, code.size)
                val g = HbcDecoder.decodeGetById(code, p)
                if (g != null && g.stringId == cId) sawC = true
                else if (sawC && code[p] == HbcOpcodes.OP_LOAD_CONST_UINT8) return code[p + 2].toInt() and 0xff
                p += len
            }
            return -1
        }
        assertEquals(12, readMemoCacheSize(":CameraOverlayButton"))
        assertEquals(10, readMemoCacheSize(":IconButton"))

        // 2. Full camera/Home stacked composition: existing patches BEFORE AlwaysOnTorch.
        val cameraHomeStack = listOf(
            HermesMutation.GuardInitialCameraFacing("cameraPosition"),
            HermesMutation.DefaultStartTab(),
            HermesMutation.SelfieScreenFlash(),
            HermesMutation.BypassCaptureMethodTakePhoto("take_photo_api_levels"),
            HermesMutation.FilterSnapshotFallbackCatch("Camera is not ready for a snapshot"),
            HermesMutation.VolumeZoomAndTimer(),
        )
        val forwardStacked = HermesPatcher.patch(rawBundle, cameraHomeStack + torchMutation)
        assertValidSha1Footer(forwardStacked.bytes)
        assertEquals(1 + 2 + 4 + 1 + 1 + 6 + 10, forwardStacked.appliedSites.size)

        // 3. Reverse stacked composition: AlwaysOnTorch BEFORE all other camera/Home patches!
        val reverseStacked = HermesPatcher.patch(rawBundle, listOf(torchMutation) + cameraHomeStack)
        assertValidSha1Footer(reverseStacked.bytes)
        assertEquals(forwardStacked.appliedSites.size, reverseStacked.appliedSites.size)

        for (bytes in listOf(forwardStacked.bytes, reverseStacked.bytes)) {
            val doc = HbcDocument.parse(bytes)
            for (site in forwardStacked.appliedSites.map { it.functionIndex }.distinct()) {
                val meta = doc.readFunctionMeta(site)
                val code = doc.copySlice(meta.codeOffset, meta.codeSize)
                val exc = HbcRelocator.readExceptionHandlers(doc, meta)
                HbcValidator.validateFunction(
                    doc = doc,
                    code = code,
                    frameSize = meta.frameSize,
                    highestReadCacheIndex = meta.highestReadCacheIndex,
                    exceptionHandlers = exc,
                )
            }
        }
    }

    @Test
    fun `AlwaysOnTorch rewrites synthetic fixture across all 7 sites and passes HbcValidator`() {
        val strings = listOf(
            "Home", "", "CameraOverlayButton",
            "useCameraDevice", "HomeCaptureStage", "VIDEO_RECORDING", "torchMode", "torch",
            "useState", "off", "on", "back", "front", "hasTorch",
            "POSTCAPTURE", "SENDING", "MEDIA_LOADING", "PRECAPTURE", "runOnUI",
            "useCameraDebugOverlayEnabled", "onPreviewStarted", "onPreviewStopped", "isActive",
            "HapticPressable", "withHapticFeedback", "isDisabled", "animatedStyle",
            "onPress", "onPressIn", "hitSlop", "disabled", "children", "style", "jsx", "c",
            "onLongPress", "delayLongPress", "bind", "number", "onToggleFlash", "flashMode",
            "ic_flash_small", "WHITE", "YELLOW", "default", "backgroundColor", "#000000",
            "isCameraRollEnabled", "onCameraRollPress", "flashAvailable", "GOLD_PRIMARY",
            "ic_flash_big_off", "ic_flash_big_on", "IconButton", "iconContainer", "borderRadius",
            "enableTorch", "__turboModuleProxy", "nativeModuleProxy", "RNFBConfigModule", "getConstants",
        )
        fun sid(s: String): Int = strings.indexOf(s).also { require(it >= 0) { "Missing $s" } }

        // Helper builders using raw HBC v96 bytes (all string IDs < 255).
        fun getByIdShort(dst: Int, obj: Int, cache: Int, s: String) = byteArrayOf(
            HbcOpcodes.OP_GET_BY_ID_SHORT, dst.toByte(), obj.toByte(), cache.toByte(), sid(s).toByte(),
        )
        fun putNewOwnShort(obj: Int, v: Int, s: String) = byteArrayOf(
            HbcOpcodes.OP_PUT_NEW_OWN_BY_ID_SHORT, obj.toByte(), v.toByte(), sid(s).toByte(),
        )
        fun loadStr(dst: Int, s: String) = byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_STRING, dst.toByte(), sid(s).toByte(), 0,
        )
        fun createClosure(dst: Int, env: Int, fnIdx: Int) = byteArrayOf(
            HbcOpcodes.OP_CREATE_CLOSURE, dst.toByte(), env.toByte(), (fnIdx and 0xff).toByte(), (fnIdx ushr 8).toByte(),
        )
        fun createGenClosure(dst: Int, env: Int, fnIdx: Int) = byteArrayOf(
            HbcOpcodes.OP_CREATE_GENERATOR_CLOSURE, dst.toByte(), env.toByte(), (fnIdx and 0xff).toByte(), (fnIdx ushr 8).toByte(),
        )
        fun createGen(dst: Int, env: Int, fnIdx: Int) = byteArrayOf(
            HbcOpcodes.OP_CREATE_GENERATOR, dst.toByte(), env.toByte(), (fnIdx and 0xff).toByte(), (fnIdx ushr 8).toByte(),
        )

        // fn#0: Home
        val homeCode = byteArrayOf(
            HbcOpcodes.OP_CREATE_ENVIRONMENT, 11,
            HbcOpcodes.OP_GET_ENVIRONMENT, 9, 0,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 3,
            HbcOpcodes.OP_LOAD_CONST_ZERO, 12,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 13, 1,
            // cameraPosition + setCameraPosition stored at slots 74 & 75
            HbcOpcodes.OP_STORE_TO_ENVIRONMENT, 11, 74, 5,
            HbcOpcodes.OP_STORE_TO_ENVIRONMENT, 11, 75, 6,
            // useCameraDevice(r5) -> r8
        ) + getByIdShort(1, 9, 1, "useCameraDevice") + byteArrayOf(
            HbcOpcodes.OP_CALL2, 8, 1, 3, 5,
            // useState("off") -> flashMode r7 (slot 83), setFlashMode (slot 84)
        ) + getByIdShort(1, 9, 2, "useState") + loadStr(2, "off") + byteArrayOf(
            HbcOpcodes.OP_CALL2, 4, 1, 3, 2,
            HbcOpcodes.OP_GET_BY_VAL, 7, 4, 12,
            HbcOpcodes.OP_STORE_TO_ENVIRONMENT, 11, 83, 7,
            HbcOpcodes.OP_GET_BY_VAL, 4, 4, 13,
            HbcOpcodes.OP_STORE_TO_ENVIRONMENT, 11, 84, 4,
            // torchMode (r10) computed after VIDEO_RECORDING check
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 1, 9, 29,
        ) + getByIdShort(1, 1, 3, "HomeCaptureStage") + getByIdShort(1, 1, 4, "VIDEO_RECORDING") + byteArrayOf(
            HbcOpcodes.OP_MOV, 10, 2,
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 7, 14, 1, // +4 + 3 = +7 (jumps over Mov r10, r2)
            HbcOpcodes.OP_MOV, 10, 2,
            // Create child closures: fn#1 (onToggleFlash), fn#3 (flipWrap), fn#7 (captureStageEffect)
        ) + createClosure(1, 11, 1) + createGenClosure(1, 11, 3) + createClosure(1, 11, 7) + byteArrayOf(
            HbcOpcodes.OP_NEW_OBJECT, 1,
        ) + putNewOwnShort(1, 10, "torchMode") + byteArrayOf(
            HbcOpcodes.OP_RET, 1,
        )

        // fn#1: onToggleFlash -> calls fn#2 (flashReducer)
        val onToggleFlashCode = byteArrayOf(
            HbcOpcodes.OP_GET_ENVIRONMENT, 0, 0,
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 2, 0, 84,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0,
            HbcOpcodes.OP_CREATE_ENVIRONMENT, 1,
        ) + createClosure(1, 1, 2) + byteArrayOf(
            HbcOpcodes.OP_CALL2, 1, 2, 0, 1,
            HbcOpcodes.OP_RET, 0,
        )

        // fn#2: flashReducer(prev)
        val flashReducerCode = loadStr(0, "off") + byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 1, 1,
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 8, 1, 0,
        ) + loadStr(0, "on") + byteArrayOf(HbcOpcodes.OP_RET, 0)

        // fn#3: flipWrap -> fn#4 (flipGen) -> fn#5 (flipTimeout) -> fn#6 (flipPosReducer)
        val flipWrapCode = byteArrayOf(HbcOpcodes.OP_CREATE_ENVIRONMENT, 0) + createGen(0, 0, 4) + byteArrayOf(HbcOpcodes.OP_RET, 0)
        val flipGenCode = byteArrayOf(HbcOpcodes.OP_CREATE_ENVIRONMENT, 0) + createClosure(0, 0, 5) + byteArrayOf(HbcOpcodes.OP_RET, 0)
        val flipTimeoutCode = byteArrayOf(
            HbcOpcodes.OP_GET_ENVIRONMENT, 1, 2,
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 3, 1, 75,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0,
            HbcOpcodes.OP_CREATE_ENVIRONMENT, 2,
        ) + createClosure(2, 2, 6) + byteArrayOf(
            HbcOpcodes.OP_CALL2, 2, 3, 0, 2,
            HbcOpcodes.OP_RET, 0,
        )
        val flipPosReducerCode = loadStr(0, "back") + byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 1, 1,
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 8, 1, 0,
        ) + loadStr(0, "front") + byteArrayOf(HbcOpcodes.OP_RET, 0)

        // fn#7: captureStageEffect
        val stageEffectCode = byteArrayOf(
            HbcOpcodes.OP_GET_ENVIRONMENT, 0, 0,
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 3, 0, 16,
            HbcOpcodes.OP_GET_ENVIRONMENT, 1, 1,
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 2, 1, 29,
        ) + getByIdShort(2, 2, 1, "HomeCaptureStage") + getByIdShort(2, 2, 2, "PRECAPTURE") + byteArrayOf(
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 9, 3, 2,
        ) + getByIdShort(2, 1, 3, "runOnUI") + byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 0,
            HbcOpcodes.OP_RET, 0,
        )

        // fn#8: HomeCameraView + fn#9: onPreviewStarted
        val onPreviewStartedCode = byteArrayOf(
            HbcOpcodes.OP_GET_ENVIRONMENT, 0, 0,
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 2, 0, 24,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 1,
            HbcOpcodes.OP_LOAD_CONST_TRUE, 0,
            HbcOpcodes.OP_CALL2, 0, 2, 1, 0,
            HbcOpcodes.OP_RET, 0,
        )
        val homeCamViewCode = byteArrayOf(
            HbcOpcodes.OP_CREATE_ENVIRONMENT, 0,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 3,
            HbcOpcodes.OP_LOAD_CONST_ZERO, 10,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 11, 1,
        ) + getByIdShort(1, 0, 1, "useCameraDebugOverlayEnabled") + byteArrayOf(
            HbcOpcodes.OP_GET_BY_VAL, 7, 1, 10,
            HbcOpcodes.OP_GET_BY_VAL, 2, 1, 11,
            HbcOpcodes.OP_STORE_TO_ENVIRONMENT, 0, 24, 2,
        ) + createClosure(4, 0, 9) + byteArrayOf(
            HbcOpcodes.OP_CALL3, 5, 1, 3, 4, 2,
            HbcOpcodes.OP_NEW_OBJECT, 6,
            HbcOpcodes.OP_LOAD_CONST_TRUE, 8,
        ) + putNewOwnShort(6, 8, "torchMode") +
            putNewOwnShort(6, 8, "isActive") +
            putNewOwnShort(6, 5, "onPreviewStarted") +
            putNewOwnShort(6, 5, "onPreviewStopped") +
            byteArrayOf(HbcOpcodes.OP_RET, 6)

        // fn#10: CameraOverlayButton (c(10))
        val overlayBtnCode = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0, 1,
            HbcOpcodes.OP_GET_ENVIRONMENT, 9, 0,
        ) + getByIdShort(2, 9, 1, "c") + byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 8,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 1, 10,
            HbcOpcodes.OP_CALL2, 3, 2, 8, 1,
        ) + getByIdShort(7, 0, 2, "isDisabled") +
            getByIdShort(6, 0, 3, "onPress") +
            getByIdShort(4, 0, 4, "style") +
            getByIdShort(10, 0, 5, "children") +
            getByIdShort(5, 0, 6, "animatedStyle") + byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_UINT8, 1, 2,
            HbcOpcodes.OP_GET_BY_VAL, 0, 3, 1,
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 13, 0, 10, // +4 + 3 + 4 + 2 = +13 -> missPc
            HbcOpcodes.OP_LOAD_CONST_UINT8, 0, 6,
            HbcOpcodes.OP_GET_BY_VAL, 4, 3, 0,
            HbcOpcodes.OP_JMP, 43, // jumps to Ret r4 (len of miss block below)
        ) + getByIdShort(12, 9, 7, "jsx") + getByIdShort(11, 9, 8, "HapticPressable") + byteArrayOf(
            HbcOpcodes.OP_NEW_OBJECT, 0,
            HbcOpcodes.OP_LOAD_CONST_TRUE, 13,
        ) + putNewOwnShort(0, 13, "withHapticFeedback") +
            putNewOwnShort(0, 6, "onPress") +
            putNewOwnShort(0, 10, "children") + byteArrayOf(
            HbcOpcodes.OP_CALL3, 0, 12, 8, 11, 0,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 1, 6,
            HbcOpcodes.OP_PUT_BY_VAL, 3, 1, 0,
            HbcOpcodes.OP_MOV, 4, 0,
            HbcOpcodes.OP_RET, 4,
        )
        // Fix exact Jmp offset over miss block in overlayBtnCode:
        // miss block = 5+5+2+2+4+4+4+6+3+4+3 = 42 bytes; Jmp is 2 bytes so rel = 2 + 42 = 44!
        val overlayBtnFixed = overlayBtnCode.copyOf().also { buf ->
            val jmpIdx = buf.indexOf(HbcOpcodes.OP_JMP)
            buf[jmpIdx + 1] = (buf.size - 2 - jmpIdx).toByte()
        }

        // fn#11: CameraOverlayFlashButton
        val overlayFlashBtnCode = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0, 1,
            HbcOpcodes.OP_GET_ENVIRONMENT, 1, 0,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 8,
        ) + getByIdShort(5, 0, 1, "onToggleFlash") +
            getByIdShort(2, 0, 2, "flashMode") +
            loadStr(6, "ic_flash_small") +
            byteArrayOf(HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 0, 1, 4) +
            getByIdShort(0, 0, 3, "default") +
            getByIdShort(4, 0, 4, "WHITE") +
            byteArrayOf(HbcOpcodes.OP_JMP, 16) +
            byteArrayOf(HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 0, 1, 4) +
            getByIdShort(0, 0, 3, "default") +
            getByIdShort(4, 0, 5, "YELLOW") +
            getByIdShort(7, 1, 6, "jsx") +
            getByIdShort(6, 1, 7, "CameraOverlayButton") +
            byteArrayOf(HbcOpcodes.OP_NEW_OBJECT, 1) +
            putNewOwnShort(1, 5, "onPress") +
            putNewOwnShort(1, 4, "children") +
            byteArrayOf(
                HbcOpcodes.OP_CALL3, 1, 7, 8, 6, 1,
                HbcOpcodes.OP_RET, 1,
            )

        // fn#12: IconButton (c(7))
        val iconBtnCode = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0, 1,
            HbcOpcodes.OP_GET_ENVIRONMENT, 1, 0,
        ) + getByIdShort(3, 1, 1, "c") + byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 12,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 2, 7,
            HbcOpcodes.OP_CALL2, 3, 3, 12, 2,
        ) + getByIdShort(6, 0, 2, "onPress") +
            getByIdShort(5, 0, 3, "onPressIn") +
            getByIdShort(4, 0, 4, "style") +
            getByIdShort(8, 0, 5, "disabled") +
            getByIdShort(7, 0, 6, "hitSlop") +
            getByIdShort(9, 0, 7, "children") + byteArrayOf(
            HbcOpcodes.OP_LOAD_CONST_ZERO, 2,
            HbcOpcodes.OP_GET_BY_VAL, 0, 3, 2,
            HbcOpcodes.OP_JSTRICT_NOT_EQUAL, 13, 0, 9,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 0, 6,
            HbcOpcodes.OP_GET_BY_VAL, 0, 3, 0,
            HbcOpcodes.OP_JMP, 36,
        ) + getByIdShort(11, 1, 8, "jsx") + byteArrayOf(
            HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 10, 1, 14,
            HbcOpcodes.OP_NEW_OBJECT, 1,
        ) + putNewOwnShort(1, 6, "onPress") +
            putNewOwnShort(1, 9, "children") + byteArrayOf(
            HbcOpcodes.OP_CALL3, 1, 11, 12, 10, 1,
            HbcOpcodes.OP_LOAD_CONST_UINT8, 2, 6,
            HbcOpcodes.OP_PUT_BY_VAL, 3, 2, 1,
            HbcOpcodes.OP_MOV, 0, 1,
            HbcOpcodes.OP_RET, 0,
        )
        val iconBtnFixed = iconBtnCode.copyOf().also { buf ->
            val jmpIdx = buf.indexOf(HbcOpcodes.OP_JMP)
            buf[jmpIdx + 1] = (buf.size - 2 - jmpIdx).toByte()
        }

        // fn#13: Fallback flash button renderer
        val fallbackBtnCode = byteArrayOf(
            HbcOpcodes.OP_LOAD_PARAM, 0, 1,
            HbcOpcodes.OP_GET_ENVIRONMENT, 1, 0,
            HbcOpcodes.OP_LOAD_CONST_UNDEFINED, 7,
        ) + getByIdShort(5, 0, 1, "isCameraRollEnabled") +
            getByIdShort(4, 0, 2, "onCameraRollPress") +
            getByIdShort(9, 0, 3, "onToggleFlash") +
            getByIdShort(2, 0, 4, "flashMode") +
            getByIdShort(0, 0, 5, "flashAvailable") +
            byteArrayOf(HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT, 6, 1, 10) +
            getByIdShort(6, 6, 6, "default") +
            getByIdShort(12, 6, 7, "GOLD_PRIMARY") +
            loadStr(5, "ic_flash_big_off") +
            loadStr(5, "ic_flash_big_on") +
            getByIdShort(11, 1, 8, "jsx") +
            getByIdShort(10, 1, 9, "IconButton") +
            byteArrayOf(HbcOpcodes.OP_NEW_OBJECT, 2) +
            getByIdShort(12, 1, 10, "iconContainer") +
            putNewOwnShort(2, 12, "style") +
            byteArrayOf(
                HbcOpcodes.OP_CALL3, 2, 11, 7, 10, 2,
                HbcOpcodes.OP_RET, 2,
            )

        val bundle = buildBundle(
            strings = strings,
            nonIdentifierStrings = setOf("RNFBConfigModule", "#000000"),
            functions = listOf(
                SyntheticFunction(nameId = sid("Home"), code = homeCode, paramCount = 2, frameSize = 30),
                SyntheticFunction(nameId = sid(""), code = onToggleFlashCode, paramCount = 1, frameSize = 11),
                SyntheticFunction(nameId = sid(""), code = flashReducerCode, paramCount = 2, frameSize = 2),
                SyntheticFunction(nameId = sid(""), code = flipWrapCode, paramCount = 1, frameSize = 2),
                SyntheticFunction(nameId = sid(""), code = flipGenCode, paramCount = 1, frameSize = 2),
                SyntheticFunction(nameId = sid(""), code = flipTimeoutCode, paramCount = 1, frameSize = 12),
                SyntheticFunction(nameId = sid(""), code = flipPosReducerCode, paramCount = 2, frameSize = 2),
                SyntheticFunction(nameId = sid(""), code = stageEffectCode, paramCount = 1, frameSize = 12),
                SyntheticFunction(nameId = sid(""), code = homeCamViewCode, paramCount = 2, frameSize = 22),
                SyntheticFunction(nameId = sid(""), code = onPreviewStartedCode, paramCount = 1, frameSize = 11),
                SyntheticFunction(nameId = sid("CameraOverlayButton"), code = overlayBtnFixed, paramCount = 2, frameSize = 23),
                SyntheticFunction(nameId = sid(""), code = overlayFlashBtnCode, paramCount = 2, frameSize = 23),
                SyntheticFunction(nameId = sid(""), code = iconBtnFixed, paramCount = 2, frameSize = 23),
                SyntheticFunction(nameId = sid(""), code = fallbackBtnCode, paramCount = 2, frameSize = 24),
            ),
        )

        val res = HermesPatcher.patch(
            bundle,
            HermesMutation.AlwaysOnTorch("torchMode", "delayLongPress", "enableTorch"),
        )
        assertValidSha1Footer(res.bytes)
        assertEquals(10, res.appliedSites.size)

        val postDoc = HbcDocument.parse(res.bytes)
        for (site in res.appliedSites) {
            val meta = postDoc.readFunctionMeta(site.functionIndex)
            HbcValidator.validateFunction(
                doc = postDoc,
                code = postDoc.copySlice(meta.codeOffset, meta.codeSize),
                frameSize = meta.frameSize,
                highestReadCacheIndex = meta.highestReadCacheIndex,
            )
        }
    }

    @Test
    fun `Wave-5 Stage 2 mutations apply solo, deduplicate singletons, and compose bidirectionally on real bundle`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        fun assertAllSitesValid(bytes: ByteArray, siteFunctionIndices: List<Int>) {
            assertValidSha1Footer(bytes)
            val doc = HbcDocument.parse(bytes)
            for (fnIdx in siteFunctionIndices.distinct()) {
                val meta = doc.readFunctionMeta(fnIdx)
                val code = doc.copySlice(meta.codeOffset, meta.codeSize)
                val exc = HbcRelocator.readExceptionHandlers(doc, meta)
                HbcValidator.validateFunction(
                    doc = doc,
                    code = code,
                    frameSize = meta.frameSize,
                    highestReadCacheIndex = meta.highestReadCacheIndex,
                    exceptionHandlers = exc,
                )
            }
        }

        // 1. Solo verification for each of the 5 Stage 2 mutations + CommandChannel.
        val soloCmd = HermesPatcher.patch(rawBundle, HermesMutation.CommandChannel)
        assertEquals(2, soloCmd.appliedSites.size)
        assertAllSitesValid(soloCmd.bytes, soloCmd.appliedSites.map { it.functionIndex })

        val soloFds = HermesPatcher.patch(rawBundle, HermesMutation.FriendDirectorySync)
        assertEquals(2, soloFds.appliedSites.size)
        assertEquals(
            listOf("FriendDirectorySync:nativeModules", "FriendDirectorySync:sync"),
            soloFds.appliedSites.map { it.label },
        )
        assertAllSitesValid(soloFds.bytes, soloFds.appliedSites.map { it.functionIndex })

        val soloLfm = HermesPatcher.patch(rawBundle, HermesMutation.LocalFriendMute())
        assertEquals(2, soloLfm.appliedSites.size)
        assertEquals(
            listOf("LocalFriendMute(toggleFriendHidden):isVisibleInHistory", "LocalFriendMute(toggleFriendHidden):isEligible"),
            soloLfm.appliedSites.map { it.label },
        )
        assertAllSitesValid(soloLfm.bytes, soloLfm.appliedSites.map { it.functionIndex })

        val soloBsm = HermesPatcher.patch(rawBundle, HermesMutation.BulkSaveMoments)
        assertEquals(1, soloBsm.appliedSites.size)
        assertEquals(61, soloBsm.appliedSites.single().register, "HistoryProvider frameSize must stay unchanged at 61.")
        assertAllSitesValid(soloBsm.bytes, soloBsm.appliedSites.map { it.functionIndex })

        val soloCe = HermesPatcher.patch(rawBundle, HermesMutation.ChatExport)
        assertEquals(1, soloCe.appliedSites.size)
        assertEquals(25, soloCe.appliedSites.single().register, "ConversationsProvider frameSize must stay unchanged at 25.")
        assertAllSitesValid(soloCe.bytes, soloCe.appliedSites.map { it.functionIndex })

        val soloVpc = HermesPatcher.patch(rawBundle, HermesMutation.VideoPlaybackControl())
        assertEquals(5, soloVpc.appliedSites.size)
        val vpcDoc = HbcDocument.parse(soloVpc.bytes)
        val vmSite = soloVpc.appliedSites.single { it.label.endsWith(":VideoMoment") }
        val cacheGenSite = soloVpc.appliedSites.single { it.label.endsWith(":cacheVideoAsync") }
        val tsSite = soloVpc.appliedSites.single { it.label.endsWith(":onTouchStart") }
        val teSite = soloVpc.appliedSites.single { it.label.endsWith(":onTouchEnd") }
        assertEquals(17, vpcDoc.readFunctionMeta(vmSite.functionIndex).envSize, "VideoMoment envSize must expand to 17.")
        assertEquals(18, vpcDoc.readFunctionMeta(cacheGenSite.functionIndex).frameSize, "_cacheVideoAsync frameSize must stay 18 for Construct.")
        assertEquals(2, vpcDoc.readFunctionMeta(tsSite.functionIndex).paramCount, "onTouchStart paramCount must be 2.")
        assertEquals(2, vpcDoc.readFunctionMeta(teSite.functionIndex).paramCount, "onTouchEnd paramCount must be 2.")
        assertAllSitesValid(soloVpc.bytes, soloVpc.appliedSites.map { it.functionIndex })

        // 2. Singleton deduplication when multiple patches enqueue CommandChannel, FriendDirectorySync, and ViewfinderDrawerStageSync.
        val dedupRes = HermesPatcher.patchTagged(
            rawBundle,
            listOf(
                TaggedMutation("PatchA", HermesMutation.CommandChannel),
                TaggedMutation("PatchA", HermesMutation.FriendDirectorySync),
                TaggedMutation("PatchB", HermesMutation.CommandChannel),
                TaggedMutation("PatchB", HermesMutation.FriendDirectorySync),
                TaggedMutation("PatchB", HermesMutation.BulkSaveMoments),
                TaggedMutation("PatchC", HermesMutation.BulkSaveMoments),
                TaggedMutation("PatchC", HermesMutation.ChatExport),
                TaggedMutation("PatchD", HermesMutation.ChatExport),
                TaggedMutation("PatchD", HermesMutation.ViewfinderDrawerStageSync),
                TaggedMutation("PatchE", HermesMutation.ViewfinderDrawerStageSync),
            ),
        )
        assertEquals(2 + 2 + 1 + 1 + 1, dedupRes.appliedSites.size)
        assertAllSitesValid(dedupRes.bytes, dedupRes.appliedSites.map { it.functionIndex })

        // 3. Bidirectional composition on ConversationsProvider (ChatExport <-> AntiUnsend <-> ExactTimestamps).
        val chatForward = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.ExactTimestamps(),
                HermesMutation.AntiUnsend(),
                HermesMutation.ChatExport,
            ),
        )
        val chatReverse = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.ChatExport,
                HermesMutation.AntiUnsend(),
                HermesMutation.ExactTimestamps(),
            ),
        )
        assertEquals(4 + 7 + 1, chatForward.appliedSites.size)
        assertEquals(chatForward.appliedSites.size, chatReverse.appliedSites.size)
        for (res in listOf(chatForward, chatReverse)) {
            assertAllSitesValid(res.bytes, res.appliedSites.map { it.functionIndex })
            val convSite = res.appliedSites.first { it.label.endsWith(":ConversationsProvider") }
            val convDoc = HbcDocument.parse(res.bytes)
            assertEquals(25, convDoc.readFunctionMeta(convSite.functionIndex).frameSize)
        }

        // 4. Bidirectional composition on HistoryProvider (BulkSaveMoments <-> GhostMomentManualView).
        val histForward = HermesPatcher.patch(
            rawBundle,
            listOf(HermesMutation.GhostMomentManualView(), HermesMutation.BulkSaveMoments),
        )
        val histReverse = HermesPatcher.patch(
            rawBundle,
            listOf(HermesMutation.BulkSaveMoments, HermesMutation.GhostMomentManualView()),
        )
        assertEquals(5 + 1, histForward.appliedSites.size)
        assertEquals(histForward.appliedSites.size, histReverse.appliedSites.size)
        for (res in listOf(histForward, histReverse)) {
            assertAllSitesValid(res.bytes, res.appliedSites.map { it.functionIndex })
            val hpSite = res.appliedSites.first { it.label.endsWith(":HistoryProvider") }
            val hpDoc = HbcDocument.parse(res.bytes)
            assertEquals(61, hpDoc.readFunctionMeta(hpSite.functionIndex).frameSize)
        }

        // 5. Full CommandChannel + VolumeZoomAndTimer + all 5 Stage 2 mutations (both orders).
        val stage2All = listOf(
            HermesMutation.FriendDirectorySync,
            HermesMutation.LocalFriendMute(),
            HermesMutation.BulkSaveMoments,
            HermesMutation.ChatExport,
            HermesMutation.VideoPlaybackControl(),
        )
        val cmdVolStage2A = HermesPatcher.patch(
            rawBundle,
            listOf(HermesMutation.CommandChannel, HermesMutation.VolumeZoomAndTimer()) + stage2All,
        )
        val cmdVolStage2B = HermesPatcher.patch(
            rawBundle,
            stage2All.reversed() + listOf(HermesMutation.VolumeZoomAndTimer(), HermesMutation.CommandChannel),
        )
        assertEquals(2 + 6 + 2 + 2 + 1 + 1 + 5, cmdVolStage2A.appliedSites.size)
        assertEquals(cmdVolStage2A.appliedSites.size, cmdVolStage2B.appliedSites.size)
        assertAllSitesValid(cmdVolStage2A.bytes, cmdVolStage2A.appliedSites.map { it.functionIndex })
        assertAllSitesValid(cmdVolStage2B.bytes, cmdVolStage2B.appliedSites.map { it.functionIndex })
    }
}
