// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/Wave5Stage2Rewriter.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Wave-5 Stage 2 Hermes rewriters (FriendDirectorySync, LocalFriendMute, BulkSaveMoments, ChatExport, VideoPlaybackControl)

package io.github.ryuuseiakira.locket.patches.shared.hermes

import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.FLAG_HAS_DEBUG_INFO
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument.Companion.MAX_SMALL_FRAME_SIZE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL2_OUTGOING_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.CALL_HEADER_SLOTS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL2
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CALL3
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_COMPLETE_GENERATOR
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_CREATE_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_DEFINE_OWN_BY_INDEX
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_GET_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JEQUAL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JEQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JGREATER
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JGREATER_EQUAL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JGREATER_EQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JGREATER_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JLESS
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JLESS_EQUAL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JLESS_EQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JLESS_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_FALSE_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JMP_TRUE_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JNOT_EQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JSTRICT_EQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JSTRICT_NOT_EQUAL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_JSTRICT_NOT_EQUAL_LONG
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_FALSE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_NULL
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_TRUE
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_CONST_UNDEFINED
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_LOAD_FROM_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_NEW_ARRAY
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_NEW_OBJECT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_RET
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes.OP_STORE_TO_ENVIRONMENT_L

/**
 * Hermes HBC v96 rewriters for Wave-5 Stage 2 ("Feed, Friends & Data"):
 *
 * - [applyFriendDirectorySync]: caches `globalThis.NativeModules` at entry of `MainNavigator` and
 *   emits throttled `"locket:friends:" + json` updates from `FriendsProvider`'s sync helper.
 * - [applyLocalFriendMute]: filters feed-muted friend UIDs out of `isVisibleInHistory` and
 *   `resolveCatchUpStack` -> `isEligible` (never filtering `authUserId` or touching recipient pickers).
 * - [applyBulkSaveMoments]: publishes live `globalThis.moments` and `globalThis.authUserId` from
 *   `HistoryProvider` within its existing `frameSize` (composing cleanly with `GhostMomentManualView`).
 * - [applyChatExport]: publishes live `globalThis.conversations` and `globalThis.authUserId` from
 *   `ConversationsProvider` within its existing `frameSize` (composing bidirectionally with `AntiUnsend`).
 * - [applyVideoPlaybackControl]: gates `useCatchUpPrefetch`, `VideoMoment` playback (`env[2]`), and
 *   `_cacheVideoAsync` `.mp4` downloads (`env[12]`, preserving `frameSize = 18` for `Construct`),
 *   wires `<Video paused={!effectiveShouldPlay}>`, repurposes `VideoMoment`'s two private memo
 *   closures into passive slop-checked `onTouchStart` / `onTouchEnd` tap-to-play/pause handlers,
 *   and renders a frosted bottom-right play badge on full-screen cards whenever paused.
 */
internal object Wave5Stage2Rewriter {

    private const val CALL3_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 3 // 9 slots
    private const val CALL4_OUTGOING_SLOTS = CALL_HEADER_SLOTS + 4 // 10 slots
    private const val OP_NOT: Byte = 0x0b
    private const val OP_JNOT_EQUAL: Byte = 0xba.toByte()
    private const val OP_JSTRICT_EQUAL: Byte = 0xbc.toByte()

    // Extended VideoMoment environment slots (orig.envSize = 12 -> newEnvSize = 17).
    private const val VM_ENV_SHOULD_PLAY = 2
    private const val VM_ENV_IS_LOCAL = 3
    private const val VM_ENV_CAN_DOWNLOAD = 12
    private const val VM_ENV_TOUCH_X = 13
    private const val VM_ENV_TOUCH_Y = 14
    private const val VM_ENV_TOUCH_TS = 15
    private const val VM_ENV_SET_PLAY_OVERRIDE = 16
    private const val VM_NEW_ENV_SIZE = 17

    private const val TAP_SLOP_PX = 14
    private const val TAP_MAX_DURATION_MS = 400
    private const val FULL_CARD_MIN_SIZE_DP = 200

    // =========================================================================
    // 1. FRIEND DIRECTORY SYNC (MainNavigator + FriendsProvider sync helper)
    // =========================================================================

    fun applyFriendDirectorySync(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.FriendDirectorySync,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(2)
        sites.addAll(patchMainNavNativeModulesCache(doc, stringIds, mutation).sites)
        sites.addAll(patchFriendsProviderSyncHelper(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    /**
     * Caches `globalThis["NativeModules"] = rnMod.NativeModules` at entry of `MainNavigator`
     * so top-down rendering populates `NativeModules` before child `useEffect`s fire.
     */
    private fun patchMainNavNativeModulesCache(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.FriendDirectorySync,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "MainNavigator",
            requiredStrings = listOf("useNavigationContainerRef", "useAuthState", "useNavigationMode", "main_navigation"),
        )
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "MainNavigator fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val appStateId = stringIds.getValue("AppState")
        val addEventListenerId = stringIds.getValue("addEventListener")
        val nativeModulesId = stringIds.getValue("NativeModules")

        val effectFn = HbcDecoder.collectChildClosures(origCode, generatorsOnly = false)
            .distinct()
            .map(doc::readFunctionMeta)
            .firstOrNull { fn ->
                fn.paramCount == 1 && HbcDecoder.containsAllStringRefs(doc, fn, listOf(appStateId, addEventListenerId))
            } ?: throw IllegalArgumentException("Could not locate AppState useEffect closure in MainNavigator fn#${orig.index}.")

        val effectCode = doc.copySlice(effectFn.codeOffset, effectFn.codeSize)
        val rnModEnvSlot = findEnvSlotBeforeGetById(effectCode, envLevel = 1, targetStringId = appStateId)
        require(rnModEnvSlot >= 0) {
            "Could not resolve react-native module env slot from MainNavigator useEffect fn#${effectFn.index}."
        }

        // Stock MainNavigator begins with CreateEnvironment r1; GetEnvironment r13, 0; LoadFromEnvironment r0, r13, 1;
        // GetByIdShort r2, ... -> r0, r1, r2 are dead on entry and require zero extra frame slots.
        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 48)
        val lblOrig = asm.createLabel("mnOrig")

        asm.getEnvironment(0, 0)
        asm.loadFromEnv(0, 0, rnModEnvSlot)
        asm.jmpFalse(0, lblOrig)
        asm.getProp(1, 0, 2, nativeModulesId)
        asm.jmpFalse(1, lblOrig)
        asm.getGlobalObject(0)
        asm.loadConstString(2, nativeModulesId)
        asm.putByVal(0, 2, 1)

        asm.bind(lblOrig)
        val prefixLen = asm.pc
        asm.emitRaw(origCode)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:nativeModules",
            exceptionHandlerDelta = prefixLen,
        )
    }

    /**
     * Hooks `FriendsProvider`'s persistence closure right after `JSON.stringify(friendsArr)` to
     * emit `"locket:friends:" + json` whenever the serialized directory changes.
     */
    private fun patchFriendsProviderSyncHelper(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.FriendDirectorySync,
    ): RelocationResult {
        val provider = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "FriendsProvider",
            requiredStrings = listOf("useAuthState", "authUserId", "friends", "friendsMinusHidden", "hiddenFriendUids"),
        )
        val providerCode = doc.copySlice(provider.codeOffset, provider.codeSize)

        val setFriendsCountId = stringIds.getValue("setFriendsCount")
        val mmkvId = stringIds.getValue("MMKVStorage")
        val sharedKeysId = stringIds.getValue("WIDGET_SHARED_STORAGE_KEYS")
        val friendsObjectsId = stringIds.getValue("FRIENDS_OBJECTS")
        val stringifyId = stringIds.getValue("stringify")
        val friendsId = stringIds.getValue("friends")

        val syncCandidates = HbcDecoder.collectChildClosures(providerCode, generatorsOnly = false)
            .distinct()
            .map(doc::readFunctionMeta)
            .filter { fn ->
                fn.paramCount == 4 &&
                    HbcDecoder.containsAllStringRefs(
                        doc,
                        fn,
                        listOf(setFriendsCountId, mmkvId, sharedKeysId, friendsObjectsId),
                    )
            }
        require(syncCandidates.size == 1) {
            "Expected 1 paramCount=4 sync closure in FriendsProvider fn#${provider.index}, found ${syncCandidates.size}."
        }
        val orig = syncCandidates.single()
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "FriendsProvider sync fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        var pos = 0
        var stringifyReg = -1
        var jsonReg = -1
        var insertPc = -1
        while (pos < origCode.size) {
            val op = origCode[pos]
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val g = HbcDecoder.decodeGetById(origCode, pos)
            if (g != null && g.stringId == stringifyId) {
                stringifyReg = g.dstReg
            } else if (stringifyReg >= 0 && op == OP_CALL2 && (origCode[pos + 2].toInt() and 0xff) == stringifyReg) {
                jsonReg = origCode[pos + 1].toInt() and 0xff
                insertPc = pos + len
                break
            }
            pos += len
        }
        require(jsonReg >= 0 && insertPc > 0) {
            "Could not locate JSON.stringify Call2 anchor in FriendsProvider sync fn#${orig.index}."
        }

        // Allocate 5 fresh scratch registers above stock maxReg; stock fn ends with Call3.
        val maxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = maxReg + 1
        val s1 = maxReg + 2
        val s2 = maxReg + 3
        val s3 = maxReg + 4
        val s4 = maxReg + 5
        val newFrameSize = maxOf(orig.frameSize, s4 + 1 + CALL3_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "FriendsProvider sync fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertPc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:sync",
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 180)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblSkip = asm.createLabel("fdsSkip")
        asm.getGlobalObject(s0)
        asm.loadConstString(s1, friendsId)
        asm.getByVal(s2, s0, s1)
        asm.jStrictEqual(jsonReg, s2, lblSkip)
        asm.putByVal(s0, s1, jsonReg) // globalThis["friends"] = jsonStr

        Wave5Stage1Rewriter.emitVolumeBridgeTaggedPayload(
            asm = asm,
            stringIds = stringIds,
            rTagStr = s1, // "friends"
            rPayloadStr = jsonReg,
            rMod = s0,
            rTmp0 = s2,
            rTmp1 = s3,
            rTmp2 = s4,
        )

        asm.bind(lblSkip)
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
            siteLabel = "${mutation.label}:sync",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    // =========================================================================
    // 2. LOCAL FRIEND FEED MUTE (isVisibleInHistory + CatchUp isEligible)
    // =========================================================================

    fun applyLocalFriendMute(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.LocalFriendMute,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(2)
        sites.addAll(patchIsVisibleInHistory(doc, stringIds, mutation).sites)
        sites.addAll(patchCatchUpIsEligible(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    private fun patchIsVisibleInHistory(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.LocalFriendMute,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "isVisibleInHistory",
            requiredStrings = listOf("user", "group_id", "friendsUids", "hiddenFriendUids"),
        )
        return prependMutedMomentGuard(
            doc = doc,
            stringIds = stringIds,
            orig = orig,
            momentParamIdx = 3,
            extraOwnUidEnvSlot = -1,
            mutation = mutation,
            siteLabel = "${mutation.label}:isVisibleInHistory",
        )
    }

    private fun patchCatchUpIsEligible(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.LocalFriendMute,
    ): RelocationResult {
        val resolveFn = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "resolveCatchUpStack",
            requiredStrings = listOf("enabled", "lastSeenMs", "cachedMoment", "historyMoments", "currentUserUid"),
        )
        val resolveCode = doc.copySlice(resolveFn.codeOffset, resolveFn.codeSize)
        val userId = stringIds.getValue("user")
        val curUserUidId = stringIds.getValue("currentUserUid")

        val ownUidSlot = findStoredEnvSlotAfterGetById(resolveCode, curUserUidId)
        require(ownUidSlot >= 0) {
            "Could not resolve currentUserUid env slot in resolveCatchUpStack fn#${resolveFn.index}."
        }

        // In HBC, 2 JS parameters = paramCount 3 (including implicit `this` at param 0).
        val eligibleCandidates = HbcDecoder.collectChildClosures(resolveCode, generatorsOnly = false)
            .distinct()
            .map(doc::readFunctionMeta)
            .filter { fn ->
                fn.paramCount == 3 && HbcDecoder.containsAllStringRefs(doc, fn, listOf(userId))
            }
        require(eligibleCandidates.size == 1) {
            "Expected 1 isEligible child closure in resolveCatchUpStack fn#${resolveFn.index}, found ${eligibleCandidates.size}."
        }

        return prependMutedMomentGuard(
            doc = doc,
            stringIds = stringIds,
            orig = eligibleCandidates.single(),
            momentParamIdx = 1,
            extraOwnUidEnvSlot = ownUidSlot,
            mutation = mutation,
            siteLabel = "${mutation.label}:isEligible",
        )
    }

    /**
     * Prepends a lazy-initialized `globalThis.hiddenFriendUids` (`Array<string>`) membership guard
     * at entry of [orig], returning `false` when `param[momentParamIdx]?.user` belongs to a
     * locally muted friend (never muting `authUserId` / `currentUserUid`).
     */
    private fun prependMutedMomentGuard(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        momentParamIdx: Int,
        extraOwnUidEnvSlot: Int,
        mutation: HermesMutation.LocalFriendMute,
        siteLabel: String,
    ): RelocationResult {
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "Target fn#${orig.index} ($siteLabel) uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)

        val configKeyId = stringIds.getValue(mutation.configKey)
        val mutedUidsKeyId = stringIds.getValue(mutation.mutedUidsValueKey)
        val hiddenFriendUidsId = stringIds.getValue("hiddenFriendUids")
        val authUserIdId = stringIds.getValue("authUserId")
        val userId = stringIds.getValue("user")
        val arrayId = stringIds.getValue("Array")
        val isArrayId = stringIds.getValue("isArray")
        val includesId = stringIds.getValue("includes")
        val lengthId = stringIds.getValue("length")
        val stringWordId = stringIds.getValue("string")
        val jsonId = stringIds.getValue("JSON")
        val parseId = stringIds.getValue("parse")

        // Uses r0..r6 (7 locals) + Call2 (8 outgoing slots) = 15 <= 127.
        val newFrameSize = maxOf(orig.frameSize, 7 + CALL2_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "Muted moment guard frameSize=$newFrameSize exceeds small header on fn#${orig.index}."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 280)

        val lblEnabled = asm.createLabel("lfmEnabled")
        val lblHaveArr = asm.createLabel("lfmHaveArr")
        val lblParseInit = asm.createLabel("lfmParseInit")
        val lblInitEmpty = asm.createLabel("lfmInitEmpty")
        val lblStoreArr = asm.createLabel("lfmStoreArr")
        val lblOrig = asm.createLabel("lfmOrig")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = 0,
            r1 = 1,
            r2 = 2,
            configKeyId = configKeyId,
            onTrue = lblEnabled,
            onFalse = lblOrig,
        )

        asm.bind(lblEnabled)
        // r1 holds cached constants; check if Array.isArray(globalThis["hiddenFriendUids"]).
        asm.getGlobalObject(0)
        asm.loadConstString(2, hiddenFriendUidsId)
        asm.getByVal(3, 0, 2)
        asm.getProp(4, 0, 5, arrayId)
        asm.jmpFalse(4, lblOrig)
        asm.getProp(5, 4, 6, isArrayId)
        asm.jmpFalse(5, lblOrig)
        asm.call2(5, 5, 4, 3)
        asm.jmpTrue(5, lblHaveArr)

        // Lazy cold-init from RNFBConfigModule[mutedUidsValueKey] JSON array.
        asm.loadConstString(4, mutedUidsKeyId)
        asm.getByVal(4, 1, 4)
        asm.typeOf(5, 4)
        asm.loadConstString(6, stringWordId)
        asm.jStrictEqual(5, 6, lblParseInit)
        asm.jmp(lblInitEmpty)

        asm.bind(lblParseInit)
        asm.getProp(5, 0, 6, jsonId)
        asm.jmpFalse(5, lblInitEmpty)
        asm.getProp(6, 5, 3, parseId)
        asm.jmpFalse(6, lblInitEmpty)
        asm.call2(3, 6, 5, 4)
        asm.jmpTrue(3, lblStoreArr)

        asm.bind(lblInitEmpty)
        asm.newArray(3, 0)

        asm.bind(lblStoreArr)
        asm.getGlobalObject(0)
        asm.loadConstString(2, hiddenFriendUidsId)
        asm.putByVal(0, 2, 3)

        asm.bind(lblHaveArr)
        asm.getProp(4, 3, 5, lengthId)
        asm.jmpFalse(4, lblOrig)

        asm.loadParam(4, momentParamIdx)
        asm.jmpFalse(4, lblOrig)
        asm.getProp(4, 4, 5, userId)
        asm.jmpFalse(4, lblOrig)

        // Never mute the signed-in user's own moments.
        asm.getGlobalObject(0)
        asm.loadConstString(5, authUserIdId)
        asm.getByVal(5, 0, 5)
        asm.jStrictEqual(4, 5, lblOrig)
        if (extraOwnUidEnvSlot >= 0) {
            asm.getEnvironment(5, 0)
            asm.loadFromEnv(5, 5, extraOwnUidEnvSlot)
            asm.jStrictEqual(4, 5, lblOrig)
        }

        asm.getProp(5, 3, 6, includesId)
        asm.jmpFalse(5, lblOrig)
        asm.call2(5, 5, 3, 4)
        asm.jmpFalse(5, lblOrig)

        asm.loadConstOp(OP_LOAD_CONST_FALSE, 0)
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
            siteLabel = siteLabel,
            exceptionHandlerDelta = prefixLen,
        )
    }

    // =========================================================================
    // 3. BULK SAVE MOMENTS (HistoryProvider snapshot publisher)
    // =========================================================================

    fun applyBulkSaveMoments(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.BulkSaveMoments,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "HistoryProvider",
            requiredStrings = listOf("useAuthState", "authUserId", "moments", "filteredAndSorted"),
        )
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "HistoryProvider fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val authUserIdId = stringIds.getValue("authUserId")
        val momentsId = stringIds.getValue("moments")

        var pos = 0
        var envReg = -1
        var authGetReg = -1
        var authEnvSlot = -1
        var momentsGetReg = -1
        var insertPc = -1
        while (pos < origCode.size) {
            val op = origCode[pos]
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val g = HbcDecoder.decodeGetById(origCode, pos)
            if (g != null && g.stringId == authUserIdId && authGetReg < 0) {
                authGetReg = g.dstReg
            } else if (authGetReg >= 0 && authEnvSlot < 0 &&
                (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L)
            ) {
                val valReg = origCode[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                if (valReg == authGetReg) {
                    envReg = origCode[pos + 1].toInt() and 0xff
                    authEnvSlot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        origCode[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(origCode, pos + 2)
                    }
                }
            }

            if (g != null && g.stringId == momentsId && momentsGetReg < 0) {
                momentsGetReg = g.dstReg
            } else if (momentsGetReg >= 0 && insertPc < 0 &&
                (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L)
            ) {
                val sEnv = origCode[pos + 1].toInt() and 0xff
                val valReg = origCode[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                if (sEnv == envReg && valReg == momentsGetReg) {
                    insertPc = pos + len
                    break
                }
            }
            pos += len
        }
        require(envReg >= 0 && authEnvSlot >= 0 && momentsGetReg >= 0 && insertPc > 0) {
            "Could not locate authUserId/moments StoreToEnvironment anchors in HistoryProvider fn#${orig.index}."
        }

        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)
        val (s0, s1, s2) = MomentSaveShareRewriter.findDeadLowRegisters(
            code = origCode,
            atPc = insertPc,
            frameSize = orig.frameSize,
            exclude = setOf(envReg, momentsGetReg),
            count = 3,
            exceptionHandlers = excHandlers,
        )

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertPc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:HistoryProvider",
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 64)
        asm.emitRaw(body)

        val trampPc = asm.pc
        asm.getGlobalObject(s0)
        asm.loadConstString(s1, momentsId)
        asm.putByVal(s0, s1, momentsGetReg)
        asm.loadFromEnv(s2, envReg, authEnvSlot)
        asm.loadConstString(s1, authUserIdId)
        asm.putByVal(s0, s1, s2)

        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:HistoryProvider",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    // =========================================================================
    // 4. CHAT CONVERSATION EXPORT (ConversationsProvider snapshot publisher)
    // =========================================================================

    fun applyChatExport(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.ChatExport,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "ConversationsProvider",
            requiredStrings = listOf("useAuthState", "authUserId", "conversations"),
        )
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "ConversationsProvider fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val authUserIdId = stringIds.getValue("authUserId")
        val conversationsId = stringIds.getValue("conversations")

        var pos = 0
        var authReg = -1
        var convReg = -1
        var insertPc = -1
        while (pos < origCode.size) {
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            val g = HbcDecoder.decodeGetById(origCode, pos)
            if (g != null && g.stringId == authUserIdId && authReg < 0) {
                authReg = g.dstReg
            } else if (g != null && g.stringId == conversationsId && convReg < 0) {
                convReg = g.dstReg
                insertPc = pos + len
                break
            }
            pos += len
        }
        require(authReg >= 0 && convReg >= 0 && insertPc > 0) {
            "Could not locate authUserId/conversations GetById anchors in ConversationsProvider fn#${orig.index}."
        }

        val excHandlers = HbcRelocator.readExceptionHandlers(doc, orig)
        val dead = MomentSaveShareRewriter.findDeadLowRegisters(
            code = origCode,
            atPc = insertPc,
            frameSize = orig.frameSize,
            exclude = setOf(authReg, convReg),
            count = 2,
            exceptionHandlers = excHandlers,
        )
        val s0 = dead[0]
        val s1 = dead[1]

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertPc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:ConversationsProvider",
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 64)
        asm.emitRaw(body)

        val trampPc = asm.pc
        asm.getGlobalObject(s0)
        asm.loadConstString(s1, conversationsId)
        asm.putByVal(s0, s1, convReg)
        asm.loadConstString(s1, authUserIdId)
        asm.putByVal(s0, s1, authReg)

        val backOff = asm.pc
        asm.emitByte(OP_JMP_LONG)
        asm.emitI32Le(resumePc - backOff)

        val finalCode = asm.finish()
        HbcOpcodes.writeU32Le(finalCode, stubOff + 1, (trampPc - stubOff).toLong() and 0xffffffffL)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = finalCode,
            newFrameSize = orig.frameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:ConversationsProvider",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    // =========================================================================
    // 5. VIDEO AUTOPLAY & DATA SAVER (useCatchUpPrefetch + VideoMoment suite)
    // =========================================================================

    fun applyVideoPlaybackControl(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        val sites = ArrayList<AppliedSite>(5)
        sites.addAll(patchUseCatchUpPrefetch(doc, stringIds, mutation).sites)
        sites.addAll(patchVideoMomentSuite(doc, stringIds, mutation).sites)
        return RelocationResult(sites)
    }

    /**
     * Gates `useCatchUpPrefetch` (`fn#50729`) right before storing `videoUrlsJoined` into `env[1]`
     * so `FastImage.preload(imageUrls)` stays intact while `.mp4` prefetching is skipped whenever
     * `!autoAllowed` (and automatically resumes if `autoAllowed` becomes true on Wi-Fi).
     */
    private fun patchUseCatchUpPrefetch(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        val orig = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "useCatchUpPrefetch",
            requiredStrings = listOf("getCatchUpPrefetchMedia", "PixelRatio", "getPixelSizeForLayoutSize"),
        )
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "useCatchUpPrefetch fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val pixelRatioId = stringIds.getValue("PixelRatio")
        val emptyStrId = stringIds.getValue("")

        // Locate `StoreToEnvironment envReg, 1, videoUrlsReg` immediately preceding `PixelRatio`.
        var pos = 0
        var lastStoreSlot1Pc = -1
        var lastStoreSlot1ValReg = -1
        var insertPc = -1
        var videoUrlsReg = -1
        while (pos < origCode.size) {
            val op = origCode[pos]
            val len = HbcOpcodes.stepInstruction(origCode, pos, origCode.size)
            if (op == OP_STORE_TO_ENVIRONMENT && (origCode[pos + 2].toInt() and 0xff) == 1) {
                lastStoreSlot1Pc = pos
                lastStoreSlot1ValReg = origCode[pos + 3].toInt() and 0xff
            }
            val g = HbcDecoder.decodeGetById(origCode, pos)
            if (g != null && g.stringId == pixelRatioId && lastStoreSlot1Pc >= 0) {
                insertPc = lastStoreSlot1Pc
                videoUrlsReg = lastStoreSlot1ValReg
                break
            }
            pos += len
        }
        require(insertPc > 0 && videoUrlsReg >= 0) {
            "Could not locate videoUrlsJoined StoreToEnvironment(slot=1) anchor in useCatchUpPrefetch fn#${orig.index}."
        }

        // Stock fn#50729 contains Call4 at +0095 -> reserve CALL4_OUTGOING_SLOTS at frame top.
        val maxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val s0 = maxReg + 1
        val s1 = maxReg + 2
        val s2 = maxReg + 3
        val s3 = maxReg + 4
        val newFrameSize = maxOf(orig.frameSize, s3 + 1 + CALL4_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "useCatchUpPrefetch fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val jumpStub = byteArrayOf(OP_JMP_LONG, 0, 0, 0, 0)
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertPc,
            insertedBlock = jumpStub,
            label = "${mutation.label}:useCatchUpPrefetch",
            redirectTargetsAtInsertOff = true,
        )
        val body = inserted.code
        val stubOff = inserted.insertedAtPc
        val resumePc = inserted.origToNewPc.getValue(insertPc)

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(body)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = body.size + 180)
        asm.emitRaw(body)

        val trampPc = asm.pc
        val lblBack = asm.createLabel("cupBack")
        val lblDisallowed = asm.createLabel("cupDisallowed")
        emitBranchOnAutoAllowed(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            mutation = mutation,
            r0 = s0,
            r1 = s1,
            r2 = s2,
            r3 = s3,
            onAllowed = lblBack,
            onDisallowed = lblDisallowed,
        )

        asm.bind(lblDisallowed)
        asm.loadConstString(videoUrlsReg, emptyStrId)

        asm.bind(lblBack)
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
            siteLabel = "${mutation.label}:useCatchUpPrefetch",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    private fun patchVideoMomentSuite(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        val cjsModule = RNFBConfigGuardRewriter.findUniqueTarget(
            doc = doc,
            stringIds = stringIds,
            functionName = "",
            requiredStrings = listOf("videosBeingCachedAtom", "VideoMoment", "cacheVideoAsync", "purgeVideoCache"),
        )
        val cjsCode = doc.copySlice(cjsModule.codeOffset, cjsModule.codeSize)

        val cacheSizeMbId = stringIds.getValue("cacheSizeMB")
        val videoUrlId = stringIds.getValue("videoUrl")
        val thumbnailUrlId = stringIds.getValue("thumbnailUrl")
        val shouldVideoPlayId = stringIds.getValue("shouldVideoPlay")
        val isLocalMomentId = stringIds.getValue("isLocalMoment")
        val onPlaybackStateChangedId = stringIds.getValue("onPlaybackStateChanged")
        val disableFocusId = stringIds.getValue("disableFocus")

        // 1. Discover getVideoBufferConfig (fn#33297) and its module env slot (13), plus VideoMoment (fn#33298).
        var bufferCfgFn: FunctionMeta? = null
        var bufferCfgModSlot = -1
        var videoMomentFn: FunctionMeta? = null

        var pos = 0
        var pendingBufferClosureReg = -1
        while (pos < cjsCode.size) {
            val op = cjsCode[pos]
            val len = HbcOpcodes.stepInstruction(cjsCode, pos, cjsCode.size)
            val cl = HbcDecoder.decodeCreateClosure(cjsCode, pos, generatorsOnly = false)
            if (cl != null) {
                val meta = doc.readFunctionMeta(cl.funcIdx)
                if (meta.paramCount == 1 && HbcDecoder.containsAllStringRefs(doc, meta, listOf(cacheSizeMbId))) {
                    require(bufferCfgFn == null) { "Ambiguous getVideoBufferConfig closure in VideoMoment module fn#${cjsModule.index}." }
                    bufferCfgFn = meta
                    pendingBufferClosureReg = cl.dstReg
                } else if (meta.paramCount == 2 &&
                    HbcDecoder.containsAllStringRefs(
                        doc,
                        meta,
                        listOf(
                            videoUrlId,
                            thumbnailUrlId,
                            shouldVideoPlayId,
                            isLocalMomentId,
                            onPlaybackStateChangedId,
                            disableFocusId,
                        ),
                    )
                ) {
                    require(videoMomentFn == null) { "Ambiguous VideoMoment memo closure in fn#${cjsModule.index}." }
                    videoMomentFn = meta
                }
            } else if (pendingBufferClosureReg >= 0 && bufferCfgModSlot < 0 &&
                (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L)
            ) {
                val valReg = cjsCode[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                if (valReg == pendingBufferClosureReg) {
                    bufferCfgModSlot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        cjsCode[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(cjsCode, pos + 2)
                    }
                    pendingBufferClosureReg = -1
                }
            }
            pos += len
        }
        val touchStartTarget = requireNotNull(bufferCfgFn) {
            "Could not locate getVideoBufferConfig closure in VideoMoment module fn#${cjsModule.index}."
        }
        require(bufferCfgModSlot >= 0) {
            "Could not resolve getVideoBufferConfig module env slot in fn#${cjsModule.index}."
        }
        val vmTarget = requireNotNull(videoMomentFn) {
            "Could not locate VideoMoment inner component in fn#${cjsModule.index}."
        }

        // 2. Patch VideoMoment (fn#33298) and discover loadVideo generator (fn#33304) + source memo (fn#33312).
        val vmPatch = patchVideoMomentComponent(
            doc = doc,
            stringIds = stringIds,
            orig = vmTarget,
            bufferCfgModSlot = bufferCfgModSlot,
            touchStartFnIdx = touchStartTarget.index,
            mutation = mutation,
        )

        val sites = ArrayList<AppliedSite>(4)
        sites.addAll(vmPatch.relocation.sites)
        sites.addAll(patchVideoCacheGenerator(doc, stringIds, vmPatch.cacheGenFn, mutation).sites)
        sites.addAll(patchTouchStartHandler(doc, stringIds, touchStartTarget, mutation).sites)
        sites.addAll(patchTouchEndHandler(doc, stringIds, vmPatch.sourceMemoFn, mutation).sites)
        return RelocationResult(sites)
    }

    private class VideoMomentPatchOutcome(
        val relocation: RelocationResult,
        val cacheGenFn: FunctionMeta,
        val sourceMemoFn: FunctionMeta,
    )

    private fun patchVideoMomentComponent(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        bufferCfgModSlot: Int,
        touchStartFnIdx: Int,
        mutation: HermesMutation.VideoPlaybackControl,
    ): VideoMomentPatchOutcome {
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "VideoMoment fn#${orig.index} uses unsupported header/debug flags."
        }
        require(HbcRelocator.readExceptionHandlers(doc, orig).isEmpty()) {
            "VideoMoment fn#${orig.index} unexpectedly carries exception handlers."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insnPcs = collectInsnPcs(origCode)

        val sizeId = stringIds.getValue("size")
        val shouldVideoPlayId = stringIds.getValue("shouldVideoPlay")
        val isLocalMomentId = stringIds.getValue("isLocalMoment")
        val useStateId = stringIds.getValue("useState")
        val useEffectId = stringIds.getValue("useEffect")
        val useMemoId = stringIds.getValue("useMemo")
        val viewId = stringIds.getValue("View")
        val jsxsId = stringIds.getValue("jsxs")
        val childrenId = stringIds.getValue("children")
        val disableFocusId = stringIds.getValue("disableFocus")
        val cacheSizeMbId = stringIds.getValue("cacheSizeMB")
        val uriId = stringIds.getValue("uri")
        val pausedId = stringIds.getValue("paused")
        val onTouchStartId = stringIds.getValue("onTouchStart")
        val onTouchEndId = stringIds.getValue("onTouchEnd")
        val videoLoadingErrId = stringIds.getValue("Video loading error")
        val videoMomentNameId = stringIds.getValue("VideoMoment")

        // Dynamically extract VideoMoment registers and anchor PCs.
        require(origCode[0] == OP_CREATE_ENVIRONMENT) {
            "Expected CreateEnvironment at +0 in VideoMoment fn#${orig.index}."
        }
        val compEnvInitReg = origCode[1].toInt() and 0xff
        val afterEnvCreatePc = HbcOpcodes.stepInstruction(origCode, 0, origCode.size)

        var shouldPlayReg = -1
        var isLocalReg = -1
        var rawSizeReg = -1
        var sizeEnvSlot = -1
        var reactReg = -1
        var undefReg = -1
        var firstUseEffectPc = -1
        var secondUseEffectIdx = -1

        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            val op = origCode[pc]
            if (op == OP_LOAD_CONST_UNDEFINED && undefReg < 0) {
                undefReg = origCode[pc + 1].toInt() and 0xff
            }
            if (rawSizeReg >= 0 && sizeEnvSlot < 0 &&
                (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L)
            ) {
                val envReg = origCode[pc + 1].toInt() and 0xff
                val valReg = origCode[pc + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                if (envReg == compEnvInitReg && valReg == rawSizeReg) {
                    sizeEnvSlot = if (op == OP_STORE_TO_ENVIRONMENT) {
                        origCode[pc + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(origCode, pc + 2)
                    }
                }
            }
            val g = HbcDecoder.decodeGetById(origCode, pc)
            if (g != null) {
                when (g.stringId) {
                    shouldVideoPlayId -> if (shouldPlayReg < 0) shouldPlayReg = g.dstReg
                    isLocalMomentId -> if (isLocalReg < 0) isLocalReg = g.dstReg
                    sizeId -> if (rawSizeReg < 0) {
                        rawSizeReg = g.dstReg
                    }
                    useStateId -> if (reactReg < 0) reactReg = g.objReg
                    useEffectId -> if (firstUseEffectPc < 0) {
                        firstUseEffectPc = pc
                    } else if (secondUseEffectIdx < 0) {
                        secondUseEffectIdx = i
                    }
                }
            }
        }
        require(
            shouldPlayReg >= 0 && isLocalReg >= 0 && rawSizeReg >= 0 && sizeEnvSlot >= 0 &&
                reactReg >= 0 && undefReg >= 0 && firstUseEffectPc > 0 && secondUseEffectIdx > 0,
        ) {
            "Could not resolve core prop/hook registers in VideoMoment fn#${orig.index}."
        }

        // Second useEffect: GetById(useEffect) -> NewArray(depsReg, 2) -> PutOwnByIndex*2 -> CreateClosure(_, _, fn#33300).
        val loadDepsArrayPc = insnPcs[secondUseEffectIdx + 1]
        require(origCode[loadDepsArrayPc] == OP_NEW_ARRAY && HbcOpcodes.readU16Le(origCode, loadDepsArrayPc + 2) == 2) {
            "Expected NewArray(size=2) after second useEffect in VideoMoment fn#${orig.index}."
        }
        val loadDepsReg = origCode[loadDepsArrayPc + 1].toInt() and 0xff
        val loadClosurePc = insnPcs[secondUseEffectIdx + 4]
        val loadEffectClosure = HbcDecoder.decodeCreateClosure(origCode, loadClosurePc, generatorsOnly = false)
            ?: throw IllegalArgumentException("Expected CreateClosure for video load useEffect in fn#${orig.index}.")

        // Follow loadEffectClosure (fn#33300) -> _loadVideo (fn#33302) -> wrapper (fn#33303) -> ?anon_0_ (fn#33304).
        val cacheGenFn = resolveVideoCacheGenerator(
            doc = doc,
            loadEffectFnIdx = loadEffectClosure.funcIdx,
            requiredIds = listOf(videoLoadingErrId, videoMomentNameId),
        )

        // Locate bufferConfig useMemo (loads bufferCfgModSlot) and source useMemo (creates closure referencing 'uri').
        var bufMemoStartPc = -1
        var bufMemoEndPc = -1
        var bufDstReg = -1
        var srcMemoStartPc = -1
        var srcMemoEndPc = -1
        var srcDstReg = -1
        var localUriReg = -1
        var sourceMemoFn: FunctionMeta? = null

        for (i in 0 until insnPcs.size - 4) {
            val p0 = insnPcs[i]
            val g0 = HbcDecoder.decodeGetById(origCode, p0) ?: continue
            if (g0.stringId != useMemoId) continue

            // Pattern 1: GetById(useMemo) -> LoadFromEnvironment(_, _, bufferCfgModSlot) -> NewArray(_, 0) -> Call3(bufDstReg, ...)
            val loadEnv = HbcDecoder.decodeLoadFromEnvironment(origCode, insnPcs[i + 1])
            val pArr1 = insnPcs[i + 2]
            val pCall1 = insnPcs[i + 3]
            if (loadEnv != null && loadEnv.slot == bufferCfgModSlot &&
                origCode[pArr1] == OP_NEW_ARRAY && origCode[pCall1] == OP_CALL3
            ) {
                bufMemoStartPc = p0
                bufMemoEndPc = pCall1 + HbcOpcodes.stepInstruction(origCode, pCall1, origCode.size)
                bufDstReg = origCode[pCall1 + 1].toInt() and 0xff
                continue
            }

            // Pattern 2: GetById(useMemo) -> NewArray(_, 1) -> PutOwnByIndex(_, localUriReg, 0) -> CreateClosure(_, _, srcFn) -> Call3(srcDstReg, ...)
            if (i + 4 < insnPcs.size) {
                val pArr2 = insnPcs[i + 1]
                val pPut2 = insnPcs[i + 2]
                val pCl2 = insnPcs[i + 3]
                val pCall2 = insnPcs[i + 4]
                val cl2 = HbcDecoder.decodeCreateClosure(origCode, pCl2, generatorsOnly = false)
                if (origCode[pArr2] == OP_NEW_ARRAY &&
                    origCode[pPut2] == OP_DEFINE_OWN_BY_INDEX &&
                    cl2 != null &&
                    origCode[pCall2] == OP_CALL3
                ) {
                    val candMeta = doc.readFunctionMeta(cl2.funcIdx)
                    if (candMeta.paramCount == 1 && HbcDecoder.containsAllStringRefs(doc, candMeta, listOf(uriId))) {
                        srcMemoStartPc = p0
                        srcMemoEndPc = pCall2 + HbcOpcodes.stepInstruction(origCode, pCall2, origCode.size)
                        localUriReg = origCode[pPut2 + 2].toInt() and 0xff
                        srcDstReg = origCode[pCall2 + 1].toInt() and 0xff
                        sourceMemoFn = candMeta
                    }
                }
            }
        }
        require(bufMemoStartPc > 0 && bufDstReg >= 0) {
            "Could not locate bufferConfig useMemo in VideoMoment fn#${orig.index}."
        }
        val resolvedSourceMemoFn = requireNotNull(sourceMemoFn) {
            "Could not locate source { uri } useMemo in VideoMoment fn#${orig.index}."
        }
        require(srcMemoStartPc > 0 && srcDstReg >= 0 && localUriReg >= 0) {
            "Invalid source useMemo registers in VideoMoment fn#${orig.index}."
        }

        // Locate root `<View>` props, jsxRuntime module slot, root children `NewArray(..., 2)`,
        // `<Video>` `PutNewOwnById(..., 'disableFocus')`, and final `PutNewOwnById(viewPropsReg, childrenReg, 'children')`.
        var jsxModSlot = -1
        var rootViewPropsEndPc = -1
        var viewPropsReg = -1
        var rootViewCompReg = -1
        var rootChildrenArrayPc = -1
        var rootChildrenArrayReg = -1
        var videoDisableFocusEndPc = -1
        var videoPropsReg = -1
        var rootChildrenPutPc = -1
        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            if (pc < srcMemoEndPc) continue
            val g = HbcDecoder.decodeGetById(origCode, pc)
            if (jsxModSlot < 0 && g != null && g.stringId == jsxsId && i > 0) {
                val prevLoad = HbcDecoder.decodeLoadFromEnvironment(origCode, insnPcs[i - 1])
                if (prevLoad != null && prevLoad.dstReg == g.objReg) {
                    jsxModSlot = prevLoad.slot
                }
            }
            if (rootViewPropsEndPc < 0 && g != null && g.stringId == viewId && i + 1 < insnPcs.size) {
                val nextPc = insnPcs[i + 1]
                if (origCode[nextPc] == OP_NEW_OBJECT) {
                    rootViewCompReg = g.dstReg
                    viewPropsReg = origCode[nextPc + 1].toInt() and 0xff
                    rootViewPropsEndPc = nextPc + HbcOpcodes.stepInstruction(origCode, nextPc, origCode.size)
                }
            }
            if (rootViewPropsEndPc > 0 && rootChildrenArrayPc < 0 &&
                origCode[pc] == OP_NEW_ARRAY && HbcOpcodes.readU16Le(origCode, pc + 2) == 2
            ) {
                rootChildrenArrayPc = pc
                rootChildrenArrayReg = origCode[pc + 1].toInt() and 0xff
            }
            val put = HbcDecoder.decodePutNewOwnById(origCode, pc)
            if (put != null && put.stringId == disableFocusId) {
                videoPropsReg = put.objReg
                videoDisableFocusEndPc = pc + put.len
            }
            if (put != null && put.stringId == childrenId &&
                put.objReg == viewPropsReg && put.valReg == rootChildrenArrayReg
            ) {
                rootChildrenPutPc = pc
            }
        }
        require(
            jsxModSlot >= 0 &&
                rootViewPropsEndPc > 0 && viewPropsReg >= 0 && rootViewCompReg >= 0 &&
                rootChildrenArrayPc > rootViewPropsEndPc && rootChildrenArrayReg >= 0 &&
                videoDisableFocusEndPc > rootChildrenArrayPc && videoPropsReg >= 0 &&
                rootChildrenPutPc > videoDisableFocusEndPc,
        ) {
            "Could not locate root View / children / Video props anchors in VideoMoment fn#${orig.index}."
        }

        // Allocate 10 dedicated high registers completely disjoint from stock r0..maxReg.
        val maxReg = HbcDecoder.maxUsedLocalRegister(origCode)
        val rEnv = maxReg + 1
        val rEnabled = maxReg + 2
        val rCanDl = maxReg + 3
        val rRawShouldPlay = maxReg + 4
        val rAutoAllowed = maxReg + 5
        val rS0 = maxReg + 6
        val rS1 = maxReg + 7
        val rS2 = maxReg + 8
        val rS3 = maxReg + 9
        val rS4 = maxReg + 10
        val newFrameSize = maxOf(orig.frameSize, rS4 + 1 + CALL3_OUTGOING_SLOTS)
        require(newFrameSize <= MAX_SMALL_FRAME_SIZE) {
            "VideoMoment fn#${orig.index} frameSize=$newFrameSize exceeds small header."
        }

        val baseCache = maxOf(orig.highestReadCacheIndex, HbcDecoder.maxUsedReadCacheIndex(origCode)) + 1
        val asm = HbcAssembler(doc, initialReadCacheIndex = baseCache, initialCapacity = origCode.size + 720)

        // Pre-bind symbolic labels for every jump target in origCode.
        val jumpTargetLabels = HashMap<Int, HbcAssembler.Label>()
        for (pc in insnPcs) {
            val jmp = HbcDecoder.decodeJump(origCode, pc, origCode.size) ?: continue
            require(jmp.targetRelPc !in (bufMemoStartPc + 1) until bufMemoEndPc && jmp.targetRelPc !in (srcMemoStartPc + 1) until srcMemoEndPc) {
                "Unexpected jump into inlined useMemo range at +$pc -> +${jmp.targetRelPc} in VideoMoment fn#${orig.index}."
            }
            jumpTargetLabels.getOrPut(jmp.targetRelPc) { asm.createLabel("vmOrig_${jmp.targetRelPc}") }
        }

        var cursor = 0
        while (cursor < origCode.size) {
            jumpTargetLabels[cursor]?.let(asm::bind)

            if (cursor == afterEnvCreatePc) {
                asm.mov(rEnv, compEnvInitReg)
            }
            if (cursor == firstUseEffectPc) {
                emitVideoMomentStateAndGateBlock(
                    asm = asm,
                    doc = doc,
                    stringIds = stringIds,
                    mutation = mutation,
                    reactReg = reactReg,
                    undefReg = undefReg,
                    shouldPlayReg = shouldPlayReg,
                    isLocalReg = isLocalReg,
                    rEnv = rEnv,
                    rEnabled = rEnabled,
                    rCanDl = rCanDl,
                    rRawShouldPlay = rRawShouldPlay,
                    rAutoAllowed = rAutoAllowed,
                    rS0 = rS0,
                    rS1 = rS1,
                    rS2 = rS2,
                    rS3 = rS3,
                    useStateId = useStateId,
                )
            }
            if (cursor == loadClosurePc) {
                asm.putOwnByIndex(loadDepsReg, rCanDl, 2)
            }
            if (cursor == rootViewPropsEndPc) {
                val lblAttachTouch = asm.createLabel("vmAttachTouch")
                val lblSkipTouch = asm.createLabel("vmSkipTouch")
                asm.jmpFalse(rEnabled, lblSkipTouch)
                asm.loadFromEnv(rS0, rEnv, sizeEnvSlot)
                asm.loadConstInt(rS1, FULL_CARD_MIN_SIZE_DP)
                asm.jGreaterEqual(rS0, rS1, lblAttachTouch)
                asm.jmp(lblSkipTouch)
                asm.bind(lblAttachTouch)
                asm.createClosure(rS0, rEnv, touchStartFnIdx)
                asm.putNewOwnById(viewPropsReg, rS0, onTouchStartId)
                asm.createClosure(rS0, rEnv, resolvedSourceMemoFn.index)
                asm.putNewOwnById(viewPropsReg, rS0, onTouchEndId)
                asm.bind(lblSkipTouch)
            }
            if (cursor == videoDisableFocusEndPc) {
                val lblSkipPaused = asm.createLabel("vmSkipPaused")
                asm.jmpFalse(rEnabled, lblSkipPaused)
                asm.loadFromEnv(rS0, rEnv, VM_ENV_SHOULD_PLAY)
                asm.emitByte(OP_NOT); asm.emitByte(rS0.toByte()); asm.emitByte(rS0.toByte())
                asm.putNewOwnById(videoPropsReg, rS0, pausedId)
                asm.bind(lblSkipPaused)
            }
            if (cursor == rootChildrenPutPc) {
                emitPausedIndicatorBadgeChild(
                    asm = asm,
                    stringIds = stringIds,
                    jsxModSlot = jsxModSlot,
                    sizeEnvSlot = sizeEnvSlot,
                    rootViewCompReg = rootViewCompReg,
                    undefReg = undefReg,
                    rootChildrenArrayReg = rootChildrenArrayReg,
                    rEnv = rEnv,
                    rEnabled = rEnabled,
                    rRawShouldPlay = rRawShouldPlay,
                    rAutoAllowed = rAutoAllowed,
                    rS0 = rS0,
                    rS1 = rS1,
                    rS2 = rS2,
                    rS3 = rS3,
                    rS4 = rS4,
                )
            }

            if (cursor == bufMemoStartPc) {
                asm.newObject(bufDstReg)
                asm.loadConstInt(rS0, 0)
                asm.putNewOwnById(bufDstReg, rS0, cacheSizeMbId)
                cursor = bufMemoEndPc
                continue
            }
            if (cursor == srcMemoStartPc) {
                val lblUriReady = asm.createLabel("vmUriReady")
                asm.newObject(srcDstReg)
                asm.mov(rS0, localUriReg)
                asm.loadConstOp(OP_LOAD_CONST_NULL, rS1)
                asm.jNotEqual(rS0, rS1, lblUriReady)
                asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, rS0)
                asm.bind(lblUriReady)
                asm.putNewOwnById(srcDstReg, rS0, uriId)
                cursor = srcMemoEndPc
                continue
            }

            val len = HbcOpcodes.stepInstruction(origCode, cursor, origCode.size)
            if (cursor == loadDepsArrayPc) {
                asm.newArray(loadDepsReg, 3)
            } else if (cursor == rootChildrenArrayPc) {
                asm.newArray(rootChildrenArrayReg, 3)
            } else {
                val jmp = HbcDecoder.decodeJump(origCode, cursor, origCode.size)
                if (jmp != null) {
                    emitReboundJump(asm, origCode, cursor, jmp, jumpTargetLabels.getValue(jmp.targetRelPc))
                } else {
                    asm.emitRaw(origCode, cursor, len)
                }
            }
            cursor += len
        }
        jumpTargetLabels[origCode.size]?.let(asm::bind)

        val reloc = HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:VideoMoment",
            newEnvSize = maxOf(orig.envSize, VM_NEW_ENV_SIZE),
        )
        return VideoMomentPatchOutcome(
            relocation = reloc,
            cacheGenFn = cacheGenFn,
            sourceMemoFn = resolvedSourceMemoFn,
        )
    }

    private fun emitVideoMomentStateAndGateBlock(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VideoPlaybackControl,
        reactReg: Int,
        undefReg: Int,
        shouldPlayReg: Int,
        isLocalReg: Int,
        rEnv: Int,
        rEnabled: Int,
        rCanDl: Int,
        rRawShouldPlay: Int,
        rAutoAllowed: Int,
        rS0: Int,
        rS1: Int,
        rS2: Int,
        rS3: Int,
        useStateId: Int,
    ) {
        val configKeyId = stringIds.getValue(mutation.configKey)
        val autoplayModeKeyId = stringIds.getValue(mutation.autoplayModeValueKey)
        val cellularKeyId = stringIds.getValue(mutation.cellularValueKey)
        val alwaysId = stringIds.getValue("always") // StringKind::String — LoadConstString only!
        val offId = stringIds.getValue("off")

        val lblCfgLoaded = asm.createLabel("vmCfgLoaded")
        val lblHaveCel = asm.createLabel("vmHaveCel")
        val lblAutoDisallowed = asm.createLabel("vmAutoDisallowed")
        val lblCfgDone = asm.createLabel("vmCfgDone")

        asm.mov(rRawShouldPlay, shouldPlayReg)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rEnabled)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rAutoAllowed)

        RNFBConfigGuardRewriter.emitLoadConfigObject(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = rS0,
            r1 = rS1,
            r2 = rS2,
            onLoaded = lblCfgLoaded,
            onMissing = lblCfgDone,
        )

        asm.bind(lblCfgLoaded)
        asm.loadConstString(rS2, configKeyId)
        asm.getByVal(rS0, rS1, rS2)
        asm.jmpFalse(rS0, lblCfgDone)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rEnabled)

        asm.loadConstString(rS2, autoplayModeKeyId)
        asm.getByVal(rS0, rS1, rS2)
        asm.jStrictEqual(rS0, undefReg, lblCfgDone)
        asm.loadConstString(rS2, alwaysId)
        asm.jStrictEqual(rS0, rS2, lblCfgDone)
        asm.loadConstString(rS2, offId)
        asm.jStrictEqual(rS0, rS2, lblAutoDisallowed)

        // Wi-Fi / unmetered only: prefer live globalThis["cellular"] over startup cfg["cellular"].
        asm.getGlobalObject(rS0)
        asm.loadConstString(rS2, cellularKeyId)
        asm.getByVal(rS0, rS0, rS2)
        asm.jStrictNotEqual(rS0, undefReg, lblHaveCel)
        asm.getByVal(rS0, rS1, rS2)

        asm.bind(lblHaveCel)
        asm.jmpFalse(rS0, lblCfgDone)

        asm.bind(lblAutoDisallowed)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rAutoAllowed)

        asm.bind(lblCfgDone)
        // Unconditional Hook: [playOverride, setPlayOverride] = React.useState(null)
        // null = follow autoAllowed, true = user tapped play, false = user tapped pause.
        asm.getById(rS0, reactReg, useStateId)
        asm.loadConstOp(OP_LOAD_CONST_NULL, rS1)
        asm.call2(rS0, rS0, undefReg, rS1)
        asm.loadConstInt(rS2, 0)
        asm.getByVal(rS1, rS0, rS2) // rS1 = playOverride
        asm.loadConstInt(rS2, 1)
        asm.getByVal(rS2, rS0, rS2) // rS2 = setPlayOverride
        asm.storeToEnv(rEnv, VM_ENV_SET_PLAY_OVERRIDE, rS2)

        // Reset playOverride -> null when card leaves focus (!rRawShouldPlay && playOverride !== null).
        val lblComputeCanDl = asm.createLabel("vmComputeCanDl")
        val lblCanDlTrue = asm.createLabel("vmCanDlTrue")
        val lblCanDlDone = asm.createLabel("vmCanDlDone")
        val lblEffTrue = asm.createLabel("vmEffTrue")
        val lblEffFalse = asm.createLabel("vmEffFalse")
        val lblEffDone = asm.createLabel("vmEffDone")

        asm.jmpTrue(rRawShouldPlay, lblComputeCanDl)
        asm.loadConstOp(OP_LOAD_CONST_NULL, rS3)
        asm.jStrictEqual(rS1, rS3, lblComputeCanDl)
        asm.loadFromEnv(rS0, rEnv, VM_ENV_SET_PLAY_OVERRIDE)
        asm.call2(rS2, rS0, undefReg, rS3)
        asm.mov(rS1, rS3)

        // canDownload = isLocalMoment || autoAllowed || (playOverride === true).
        asm.bind(lblComputeCanDl)
        asm.jmpTrue(isLocalReg, lblCanDlTrue)
        asm.jmpTrue(rAutoAllowed, lblCanDlTrue)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rS3)
        asm.jStrictEqual(rS1, rS3, lblCanDlTrue)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rCanDl)
        asm.jmp(lblCanDlDone)

        asm.bind(lblCanDlTrue)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rCanDl)

        asm.bind(lblCanDlDone)
        asm.storeToEnv(rEnv, VM_ENV_CAN_DOWNLOAD, rCanDl)

        // effectiveShouldPlay = rRawShouldPlay && (!rEnabled || (playOverride === null ? (isLocal || autoAllowed) : playOverride === true))
        asm.jmpFalse(rRawShouldPlay, lblEffFalse)
        asm.jmpFalse(rEnabled, lblEffTrue)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, rS3)
        asm.jStrictEqual(rS1, rS3, lblEffTrue)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, rS3)
        asm.jStrictEqual(rS1, rS3, lblEffFalse)
        asm.jmpTrue(isLocalReg, lblEffTrue)
        asm.jmpTrue(rAutoAllowed, lblEffTrue)

        asm.bind(lblEffFalse)
        asm.loadConstOp(OP_LOAD_CONST_FALSE, shouldPlayReg)
        asm.jmp(lblEffDone)

        asm.bind(lblEffTrue)
        asm.loadConstOp(OP_LOAD_CONST_TRUE, shouldPlayReg)

        asm.bind(lblEffDone)
        asm.storeToEnv(rEnv, VM_ENV_SHOULD_PLAY, shouldPlayReg)
    }

    /**
     * Emits index `2` of `VideoMoment`'s root `<View>` children array: a frosted bottom-right
     * `36x36` circular play badge (`right: 20, bottom: 20`, clearing Locket's rounded card corner)
     * whenever a full-size video card (`resolvedSize >= 200`, covering History, Catch Up, Pager,
     * and chat replies while excluding 3-column grid thumbnails) is paused, or `null` while playing / disabled.
     */
    private fun emitPausedIndicatorBadgeChild(
        asm: HbcAssembler,
        stringIds: Map<String, Int>,
        jsxModSlot: Int,
        sizeEnvSlot: Int,
        rootViewCompReg: Int,
        undefReg: Int,
        rootChildrenArrayReg: Int,
        rEnv: Int,
        rEnabled: Int,
        rRawShouldPlay: Int,
        rAutoAllowed: Int,
        rS0: Int,
        rS1: Int,
        rS2: Int,
        rS3: Int,
        rS4: Int,
    ) {
        val jsxId = stringIds.getValue("jsx")
        val styleId = stringIds.getValue("style")
        val childrenId = stringIds.getValue("children")
        val pointerEventsId = stringIds.getValue("pointerEvents")
        val noneId = stringIds.getValue("none")
        val positionId = stringIds.getValue("position")
        val absoluteId = stringIds.getValue("absolute")
        val rightId = stringIds.getValue("right")
        val bottomId = stringIds.getValue("bottom")
        val widthId = stringIds.getValue("width")
        val heightId = stringIds.getValue("height")
        val borderRadiusId = stringIds.getValue("borderRadius")
        val backgroundColorId = stringIds.getValue("backgroundColor")
        val borderWidthId = stringIds.getValue("borderWidth")
        val borderColorId = stringIds.getValue("borderColor")
        val alignItemsId = stringIds.getValue("alignItems")
        val justifyContentId = stringIds.getValue("justifyContent")
        val centerId = stringIds.getValue("center")
        val marginLeftId = stringIds.getValue("marginLeft")
        val borderStyleId = stringIds.getValue("borderStyle")
        val solidId = stringIds.getValue("solid")
        val borderLeftWidthId = stringIds.getValue("borderLeftWidth")
        val borderTopWidthId = stringIds.getValue("borderTopWidth")
        val borderBottomWidthId = stringIds.getValue("borderBottomWidth")
        val borderLeftColorId = stringIds.getValue("borderLeftColor")
        val borderTopColorId = stringIds.getValue("borderTopColor")
        val borderBottomColorId = stringIds.getValue("borderBottomColor")
        val transparentId = stringIds.getValue("transparent")
        val pillBgId = stringIds.getValue("rgba(0, 0, 0, 0.6)")
        val pillBorderId = stringIds.getValue("rgba(255, 255, 255, 0.25)")
        val whiteHexId = stringIds.getValue("#FFFFFF")

        val lblSizeOk = asm.createLabel("vmBadgeSizeOk")
        val lblCheckOffscreen = asm.createLabel("vmBadgeCheckOffscreen")
        val lblRenderBadge = asm.createLabel("vmBadgeRender")
        val lblHideBadge = asm.createLabel("vmBadgeHide")
        val lblPutBadge = asm.createLabel("vmBadgePut")

        // Only show on full-size cards (rEnabled && resolvedSize >= 200; NaN-safe positive branch).
        asm.jmpFalse(rEnabled, lblHideBadge)
        asm.loadFromEnv(rS0, rEnv, sizeEnvSlot)
        asm.loadConstInt(rS1, FULL_CARD_MIN_SIZE_DP)
        asm.jGreaterEqual(rS0, rS1, lblSizeOk)
        asm.jmp(lblHideBadge)
        asm.bind(lblSizeOk)

        // When focused (rRawShouldPlay): show iff !effectiveShouldPlay.
        // When off-screen during swipe (!rRawShouldPlay): show iff !isLocalMoment && !autoAllowed (prevents flash on Always mode).
        asm.jmpFalse(rRawShouldPlay, lblCheckOffscreen)
        asm.loadFromEnv(rS0, rEnv, VM_ENV_SHOULD_PLAY)
        asm.jmpTrue(rS0, lblHideBadge)
        asm.jmp(lblRenderBadge)

        asm.bind(lblCheckOffscreen)
        asm.jmpTrue(rAutoAllowed, lblHideBadge)
        asm.loadFromEnv(rS0, rEnv, VM_ENV_IS_LOCAL)
        asm.jmpTrue(rS0, lblHideBadge)

        asm.bind(lblRenderBadge)
        // rS0 = moduleEnv[jsxModSlot].jsx
        asm.getEnvironment(rS0, 0)
        asm.loadFromEnv(rS0, rS0, jsxModSlot)
        asm.getById(rS0, rS0, jsxId)

        // Inner play triangle: pure RN border triangle <View style={...} />
        asm.newObject(rS3)
        asm.loadConstInt(rS1, 0)
        asm.putNewOwnById(rS3, rS1, widthId)
        asm.putNewOwnById(rS3, rS1, heightId)
        asm.loadConstInt(rS1, 3)
        asm.putNewOwnById(rS3, rS1, marginLeftId)
        asm.loadConstString(rS1, solidId)
        asm.putNewOwnById(rS3, rS1, borderStyleId)
        asm.loadConstInt(rS1, 11)
        asm.putNewOwnById(rS3, rS1, borderLeftWidthId)
        asm.loadConstInt(rS1, 7)
        asm.putNewOwnById(rS3, rS1, borderTopWidthId)
        asm.putNewOwnById(rS3, rS1, borderBottomWidthId)
        asm.loadConstString(rS1, whiteHexId)
        asm.putNewOwnById(rS3, rS1, borderLeftColorId)
        asm.loadConstString(rS1, transparentId)
        asm.putNewOwnById(rS3, rS1, borderTopColorId)
        asm.putNewOwnById(rS3, rS1, borderBottomColorId)

        asm.newObject(rS2)
        asm.putNewOwnById(rS2, rS3, styleId)
        asm.call3(rS4, rS0, undefReg, rootViewCompReg, rS2)

        // Outer circular frosted pill: <View pointerEvents="none" style={...}>{triangle}</View>
        asm.newObject(rS3)
        asm.loadConstString(rS1, absoluteId)
        asm.putNewOwnById(rS3, rS1, positionId)
        asm.loadConstInt(rS1, 20)
        asm.putNewOwnById(rS3, rS1, rightId)
        asm.putNewOwnById(rS3, rS1, bottomId)
        asm.loadConstInt(rS1, 36)
        asm.putNewOwnById(rS3, rS1, widthId)
        asm.putNewOwnById(rS3, rS1, heightId)
        asm.loadConstInt(rS1, 18)
        asm.putNewOwnById(rS3, rS1, borderRadiusId)
        asm.loadConstString(rS1, pillBgId)
        asm.putNewOwnById(rS3, rS1, backgroundColorId)
        asm.loadConstInt(rS1, 1)
        asm.putNewOwnById(rS3, rS1, borderWidthId)
        asm.loadConstString(rS1, pillBorderId)
        asm.putNewOwnById(rS3, rS1, borderColorId)
        asm.loadConstString(rS1, centerId)
        asm.putNewOwnById(rS3, rS1, alignItemsId)
        asm.putNewOwnById(rS3, rS1, justifyContentId)

        asm.newObject(rS2)
        asm.loadConstString(rS1, noneId)
        asm.putNewOwnById(rS2, rS1, pointerEventsId)
        asm.putNewOwnById(rS2, rS3, styleId)
        asm.putNewOwnById(rS2, rS4, childrenId)
        asm.call3(rS4, rS0, undefReg, rootViewCompReg, rS2)
        asm.jmp(lblPutBadge)

        asm.bind(lblHideBadge)
        asm.loadConstOp(OP_LOAD_CONST_NULL, rS4)

        asm.bind(lblPutBadge)
        asm.putOwnByIndex(rootChildrenArrayReg, rS4, 2)
    }

    /**
     * Inserts a 10-byte zero-call `!canDownload` early-completion check into `_cacheVideoAsync`
     * (`fn#33304`), preserving `newFrameSize = orig.frameSize` (`18`) because `fn#33304` contains
     * stack-top `Construct`.
     */
    private fun patchVideoCacheGenerator(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "_cacheVideoAsync generator fn#${orig.index} uses unsupported header/debug flags."
        }
        val origCode = doc.copySlice(orig.codeOffset, orig.codeSize)
        val insnPcs = collectInsnPcs(origCode)

        // Locate `LoadConstUndefined undefReg` followed by `GetEnvironment envReg, 3` -> `LoadFromEnvironment isLocalReg, envReg, 3` -> `JmpTrue*`.
        var undefReg = -1
        var vmEnvReg = -1
        var isLocalReg = -1
        var insertOff = -1
        var completeGenOrigPc = -1

        for (i in insnPcs.indices) {
            val pc = insnPcs[i]
            val op = origCode[pc]
            if (op == OP_LOAD_CONST_UNDEFINED && undefReg < 0) {
                undefReg = origCode[pc + 1].toInt() and 0xff
            }
            if (insertOff < 0 && i + 2 < insnPcs.size &&
                op == OP_GET_ENVIRONMENT && (origCode[pc + 2].toInt() and 0xff) == 3
            ) {
                val candEnvReg = origCode[pc + 1].toInt() and 0xff
                val load = HbcDecoder.decodeLoadFromEnvironment(origCode, insnPcs[i + 1])
                val pJmp = insnPcs[i + 2]
                val opJmp = origCode[pJmp]
                if (load != null && load.envReg == candEnvReg && load.slot == VM_ENV_IS_LOCAL &&
                    (opJmp == OP_JMP_TRUE || opJmp == OP_JMP_TRUE_LONG)
                ) {
                    vmEnvReg = candEnvReg
                    isLocalReg = load.dstReg
                    insertOff = pJmp + HbcOpcodes.stepInstruction(origCode, pJmp, origCode.size)
                }
            }
            if (completeGenOrigPc < 0 && undefReg >= 0 && op == OP_COMPLETE_GENERATOR && i + 1 < insnPcs.size) {
                val pRet = insnPcs[i + 1]
                if (origCode[pRet] == OP_RET && (origCode[pRet + 1].toInt() and 0xff) == undefReg) {
                    completeGenOrigPc = pc
                }
            }
        }
        require(vmEnvReg >= 0 && isLocalReg >= 0 && insertOff > 0 && completeGenOrigPc > insertOff) {
            "Could not locate isLocalMoment / CompleteGenerator anchors in _cacheVideoAsync fn#${orig.index}."
        }

        // 10-byte inline check: LoadFromEnvironment isLocalReg, vmEnvReg, 12; JmpFalseLong ->completeGenOrigPc, isLocalReg.
        val gateBytes = byteArrayOf(
            OP_LOAD_FROM_ENVIRONMENT,
            isLocalReg.toByte(),
            vmEnvReg.toByte(),
            VM_ENV_CAN_DOWNLOAD.toByte(),
            OP_JMP_FALSE_LONG,
            0, 0, 0, 0,
            isLocalReg.toByte(),
        )
        val inserted = HbcRelocator.insertAndAdjustJumpsWithMap(
            origCode = origCode,
            insertOff = insertOff,
            insertedBlock = gateBytes,
            label = "${mutation.label}:cacheVideoAsync",
            redirectTargetsAtInsertOff = false,
        )
        val jmpFalsePc = inserted.insertedAtPc + 4
        val newCompletePc = inserted.origToNewPc.getValue(completeGenOrigPc)
        HbcOpcodes.writeU32Le(
            inserted.code,
            jmpFalsePc + 1,
            (newCompletePc - jmpFalsePc).toLong() and 0xffffffffL,
        )

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = inserted.code,
            newFrameSize = orig.frameSize, // MUST stay 18 because fn#33304 contains Construct!
            newHighestReadCacheIndex = orig.highestReadCacheIndex,
            siteLabel = "${mutation.label}:cacheVideoAsync",
            exceptionHandlerMap = inserted.origToNewPc,
        )
    }

    /**
     * Repurposes `fn#33297` (`newParamCount = 2`) as `VideoMoment`'s passive `onTouchStart(e)`
     * handler recording `pageX`, `pageY`, and `timestamp` into `env[13..15]`.
     */
    private fun patchTouchStartHandler(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "onTouchStart target fn#${orig.index} uses unsupported header/debug flags."
        }
        val nativeEventId = stringIds.getValue("nativeEvent")
        val pageXId = stringIds.getValue("pageX")
        val pageYId = stringIds.getValue("pageY")
        val timestampId = stringIds.getValue("timestamp")

        val newFrameSize = maxOf(orig.frameSize, 5)
        val asm = HbcAssembler(doc, initialReadCacheIndex = 1, initialCapacity = 64)
        val lblRet = asm.createLabel("tsRet")

        asm.loadParam(0, 1)
        asm.jmpFalse(0, lblRet)
        asm.getProp(1, 0, 2, nativeEventId)
        asm.jmpFalse(1, lblRet)
        asm.getEnvironment(2, 0)
        asm.getProp(3, 1, 4, pageXId)
        asm.storeToEnv(2, VM_ENV_TOUCH_X, 3)
        asm.getProp(3, 1, 4, pageYId)
        asm.storeToEnv(2, VM_ENV_TOUCH_Y, 3)
        asm.getProp(3, 1, 4, timestampId)
        asm.storeToEnv(2, VM_ENV_TOUCH_TS, 3)

        asm.bind(lblRet)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:onTouchStart",
            newParamCount = 2,
        )
    }

    /**
     * Repurposes `fn#33312` (`newParamCount = 2`) as `VideoMoment`'s passive `onTouchEnd(e)`
     * handler: when `|dx| <= 14`, `|dy| <= 14`, and `0 <= dt <= 400`, toggles playback via
     * `setPlayOverride(!effectiveShouldPlay)`.
     */
    private fun patchTouchEndHandler(
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        orig: FunctionMeta,
        mutation: HermesMutation.VideoPlaybackControl,
    ): RelocationResult {
        require(!orig.overflowed && (orig.flags and FLAG_HAS_DEBUG_INFO) == 0) {
            "onTouchEnd target fn#${orig.index} uses unsupported header/debug flags."
        }
        val nativeEventId = stringIds.getValue("nativeEvent")
        val pageXId = stringIds.getValue("pageX")
        val pageYId = stringIds.getValue("pageY")
        val timestampId = stringIds.getValue("timestamp")
        val numberWordId = stringIds.getValue("number")
        val mathId = stringIds.getValue("Math")
        val absId = stringIds.getValue("abs")

        // Uses r0..r8 (9 locals) + Call2 (8 outgoing slots) = 17 <= 127.
        val newFrameSize = maxOf(orig.frameSize, 9 + CALL2_OUTGOING_SLOTS)
        val asm = HbcAssembler(doc, initialReadCacheIndex = 1, initialCapacity = 192)

        val lblXOk = asm.createLabel("teXOk")
        val lblYOk = asm.createLabel("teYOk")
        val lblDtMinOk = asm.createLabel("teDtMinOk")
        val lblDtMaxOk = asm.createLabel("teDtMaxOk")
        val lblRet = asm.createLabel("teRet")

        asm.loadParam(0, 1)
        asm.jmpFalse(0, lblRet)
        asm.getProp(1, 0, 2, nativeEventId)
        asm.jmpFalse(1, lblRet)

        asm.getEnvironment(2, 0)
        asm.loadFromEnv(3, 2, VM_ENV_TOUCH_X)
        asm.typeOf(4, 3)
        asm.loadConstString(5, numberWordId)
        asm.jStrictNotEqual(4, 5, lblRet)

        asm.getGlobalObject(4)
        asm.getProp(4, 4, 5, mathId)
        asm.jmpFalse(4, lblRet)
        asm.getProp(5, 4, 6, absId)
        asm.jmpFalse(5, lblRet)

        // Check Math.abs(pageX - startX) <= 14 (NaN-safe positive branch).
        asm.getProp(6, 1, 7, pageXId)
        asm.sub(6, 6, 3)
        asm.call2(6, 5, 4, 6)
        asm.loadConstInt(7, TAP_SLOP_PX)
        asm.jLessEqual(6, 7, lblXOk)
        asm.jmp(lblRet)
        asm.bind(lblXOk)

        // Check Math.abs(pageY - startY) <= 14.
        asm.loadFromEnv(3, 2, VM_ENV_TOUCH_Y)
        asm.getProp(6, 1, 8, pageYId)
        asm.sub(6, 6, 3)
        asm.call2(6, 5, 4, 6)
        asm.jLessEqual(6, 7, lblYOk)
        asm.jmp(lblRet)
        asm.bind(lblYOk)

        // Check 0 <= (timestamp - startTs) <= 400.
        asm.loadFromEnv(3, 2, VM_ENV_TOUCH_TS)
        asm.getProp(6, 1, 8, timestampId)
        asm.sub(6, 6, 3)
        asm.loadConstInt(7, 0)
        asm.jGreaterEqual(6, 7, lblDtMinOk)
        asm.jmp(lblRet)
        asm.bind(lblDtMinOk)
        asm.loadConstInt(7, TAP_MAX_DURATION_MS)
        asm.jLessEqual(6, 7, lblDtMaxOk)
        asm.jmp(lblRet)
        asm.bind(lblDtMaxOk)

        // Toggle play <-> pause: setPlayOverride(!effectiveShouldPlay).
        asm.loadFromEnv(4, 2, VM_ENV_SET_PLAY_OVERRIDE)
        asm.jmpFalse(4, lblRet)
        asm.loadFromEnv(6, 2, VM_ENV_SHOULD_PLAY)
        asm.emitByte(OP_NOT); asm.emitByte(6); asm.emitByte(6)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 5)
        asm.call2(0, 4, 5, 6)

        asm.bind(lblRet)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, 0)
        asm.ret(0)

        return HbcRelocator.relocateSmallFunction(
            doc = doc,
            orig = orig,
            newCode = asm.finish(),
            newFrameSize = newFrameSize,
            newHighestReadCacheIndex = maxOf(orig.highestReadCacheIndex, asm.highestReadCacheIndex),
            siteLabel = "${mutation.label}:onTouchEnd",
            newParamCount = 2,
        )
    }

    // =========================================================================
    // SHARED INTERNAL HELPERS
    // =========================================================================

    private fun emitBranchOnAutoAllowed(
        asm: HbcAssembler,
        doc: HbcDocument,
        stringIds: Map<String, Int>,
        mutation: HermesMutation.VideoPlaybackControl,
        r0: Int,
        r1: Int,
        r2: Int,
        r3: Int,
        onAllowed: HbcAssembler.Label,
        onDisallowed: HbcAssembler.Label,
    ) {
        val configKeyId = stringIds.getValue(mutation.configKey)
        val autoplayModeKeyId = stringIds.getValue(mutation.autoplayModeValueKey)
        val cellularKeyId = stringIds.getValue(mutation.cellularValueKey)
        val alwaysId = stringIds.getValue("always") // StringKind::String — LoadConstString only!
        val offId = stringIds.getValue("off")

        val lblEnabled = asm.createLabel("vpEnabled")
        val lblHaveCel = asm.createLabel("vpHaveCel")

        RNFBConfigGuardRewriter.emitCachedConfigCheck(
            asm = asm,
            doc = doc,
            stringIds = stringIds,
            r0 = r0,
            r1 = r1,
            r2 = r2,
            configKeyId = configKeyId,
            onTrue = lblEnabled,
            onFalse = onAllowed,
        )

        asm.bind(lblEnabled)
        asm.loadConstOp(OP_LOAD_CONST_UNDEFINED, r3)
        asm.loadConstString(r2, autoplayModeKeyId)
        asm.getByVal(r0, r1, r2)
        asm.jStrictEqual(r0, r3, onAllowed)
        asm.loadConstString(r2, alwaysId)
        asm.jStrictEqual(r0, r2, onAllowed)
        asm.loadConstString(r2, offId)
        asm.jStrictEqual(r0, r2, onDisallowed)

        asm.getGlobalObject(r0)
        asm.loadConstString(r2, cellularKeyId)
        asm.getByVal(r0, r0, r2)
        asm.jStrictNotEqual(r0, r3, lblHaveCel)
        asm.getByVal(r0, r1, r2)

        asm.bind(lblHaveCel)
        asm.jmpTrue(r0, onDisallowed)
        asm.jmp(onAllowed)
    }

    private fun resolveVideoCacheGenerator(
        doc: HbcDocument,
        loadEffectFnIdx: Int,
        requiredIds: List<Int>,
    ): FunctionMeta {
        val effectMeta = doc.readFunctionMeta(loadEffectFnIdx)
        val effectCode = doc.copySlice(effectMeta.codeOffset, effectMeta.codeSize)
        val matches = ArrayList<FunctionMeta>(1)
        for (l1 in HbcDecoder.collectChildClosures(effectCode, generatorsOnly = false).distinct()) {
            val m1 = doc.readFunctionMeta(l1)
            val c1 = doc.copySlice(m1.codeOffset, m1.codeSize)
            for (l2 in HbcDecoder.collectChildClosures(c1, generatorsOnly = true).distinct()) {
                val m2 = doc.readFunctionMeta(l2)
                val c2 = doc.copySlice(m2.codeOffset, m2.codeSize)
                for (l3 in HbcDecoder.collectChildClosures(c2, generatorsOnly = true).distinct()) {
                    val m3 = doc.readFunctionMeta(l3)
                    if (HbcDecoder.containsAllStringRefs(doc, m3, requiredIds)) {
                        matches.add(m3)
                    }
                }
            }
        }
        require(matches.size == 1) {
            "Expected 1 _cacheVideoAsync generator reachable from VideoMoment useEffect fn#$loadEffectFnIdx, found ${matches.size}."
        }
        return matches.single()
    }

    private fun emitReboundJump(
        asm: HbcAssembler,
        origCode: ByteArray,
        pos: Int,
        jmp: JumpMatch,
        target: HbcAssembler.Label,
    ) {
        val op = origCode[pos]
        val regOff = if (jmp.isLong) 5 else 2
        when (op) {
            OP_JMP, OP_JMP_LONG -> asm.jmp(target)
            OP_JMP_TRUE, OP_JMP_TRUE_LONG -> asm.jmpTrue(origCode[pos + regOff].toInt() and 0xff, target)
            OP_JMP_FALSE, OP_JMP_FALSE_LONG -> asm.jmpFalse(origCode[pos + regOff].toInt() and 0xff, target)
            OP_JLESS, OP_JLESS_LONG -> asm.jLess(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JLESS_EQUAL, OP_JLESS_EQUAL_LONG -> asm.jLessEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JGREATER, OP_JGREATER_LONG -> asm.jGreater(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JGREATER_EQUAL, OP_JGREATER_EQUAL_LONG -> asm.jGreaterEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JEQUAL, OP_JEQUAL_LONG -> asm.jEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JNOT_EQUAL, OP_JNOT_EQUAL_LONG -> asm.jNotEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JSTRICT_EQUAL, OP_JSTRICT_EQUAL_LONG -> asm.jStrictEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            OP_JSTRICT_NOT_EQUAL, OP_JSTRICT_NOT_EQUAL_LONG -> asm.jStrictNotEqual(
                origCode[pos + regOff].toInt() and 0xff,
                origCode[pos + regOff + 1].toInt() and 0xff,
                target,
            )
            else -> error("Unsupported jump opcode 0x${(op.toInt() and 0xff).toString(16)} at +$pos.")
        }
    }

    private fun collectInsnPcs(code: ByteArray): IntArray {
        val pcs = ArrayList<Int>(code.size / 3 + 1)
        var pos = 0
        while (pos < code.size) {
            pcs.add(pos)
            pos += HbcOpcodes.stepInstruction(code, pos, code.size)
        }
        return pcs.toIntArray()
    }

    private fun findEnvSlotBeforeGetById(code: ByteArray, envLevel: Int, targetStringId: Int): Int {
        var pos = 0
        var envReg = -1
        var lastReg = -1
        var lastSlot = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            if (op == OP_GET_ENVIRONMENT) {
                val dst = code[pos + 1].toInt() and 0xff
                val lvl = code[pos + 2].toInt() and 0xff
                if (lvl == envLevel) envReg = dst
            } else {
                val load = HbcDecoder.decodeLoadFromEnvironment(code, pos)
                if (load != null && load.envReg == envReg) {
                    lastReg = load.dstReg
                    lastSlot = load.slot
                }
            }
            val g = HbcDecoder.decodeGetById(code, pos)
            if (g != null && g.stringId == targetStringId && g.objReg == lastReg && lastSlot >= 0) {
                return lastSlot
            }
            pos += len
        }
        return -1
    }

    private fun findStoredEnvSlotAfterGetById(code: ByteArray, targetStringId: Int): Int {
        var pos = 0
        var targetReg = -1
        while (pos < code.size) {
            val op = code[pos]
            val len = HbcOpcodes.stepInstruction(code, pos, code.size)
            val g = HbcDecoder.decodeGetById(code, pos)
            if (g != null && g.stringId == targetStringId && targetReg < 0) {
                targetReg = g.dstReg
            } else if (targetReg >= 0 && (op == OP_STORE_TO_ENVIRONMENT || op == OP_STORE_TO_ENVIRONMENT_L)) {
                val valReg = code[pos + if (op == OP_STORE_TO_ENVIRONMENT) 3 else 4].toInt() and 0xff
                if (valReg == targetReg) {
                    return if (op == OP_STORE_TO_ENVIRONMENT) {
                        code[pos + 2].toInt() and 0xff
                    } else {
                        HbcOpcodes.readU16Le(code, pos + 2)
                    }
                }
            }
            pos += len
        }
        return -1
    }
}
