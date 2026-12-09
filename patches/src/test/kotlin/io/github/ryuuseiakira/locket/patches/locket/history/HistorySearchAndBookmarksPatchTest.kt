// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/history/HistorySearchAndBookmarksPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit & real-bundle tests for HistorySearchAndBookmarksPatch (#7, #8)

package io.github.ryuuseiakira.locket.patches.locket.history

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.assertValidSha1Footer
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDecoder
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRelocator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRewriterUtils
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcValidator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HistorySearchAndBookmarksPatchTest {

    @Test
    fun `patch metadata, category, compatibility, and dependencies are configured properly`() {
        assertEquals("History search, filters & bookmarks", historySearchAndBookmarksPatch.name)
        assertFalse(historySearchAndBookmarksPatch.description.isNullOrBlank())
        assertTrue(historySearchAndBookmarksPatch.default, "History search, filters & bookmarks patch must default ON.")
        assertEquals(Constants.CATEGORY_FEED_PRIVACY, historySearchAndBookmarksPatch.category)

        val compat = historySearchAndBookmarksPatch.compatibility?.singleOrNull()
        assertEquals("com.locket.Locket", compat?.packageName)
        assertTrue(compat?.targets?.any { it.version == "1.247.3" } == true)
        assertTrue(compat?.targets?.any { it.version == "1.247.2" } == true)
        assertTrue(compat?.targets?.any { it.version == "1.247.1" } == true)

        assertTrue(spoofSignaturePatch in historySearchAndBookmarksPatch.dependencies)
        assertTrue(locketSettingsMenuPatch in historySearchAndBookmarksPatch.dependencies)
    }

    @Test
    fun `feature IDs and default-ON in-app registry contract stay locked`() {
        assertEquals("history_search_filter", PatchFeatureId.HISTORY_SEARCH_FILTER)
        assertEquals("bookmarks_vault", PatchFeatureId.BOOKMARKS_VAULT)

        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repo root from user.dir=${System.getProperty("user.dir")}"
        }
        val featJava = File(
            repoRoot,
            "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchFeature.java",
        ).readText()

        val searchMatch = Regex(
            """HISTORY_SEARCH_FILTER\(\s*"history_search_filter",\s*"[^"]+",\s*"lp_history_search_filter",\s*"filteredHistory",\s*(true|false),\s*Section\.FEED_PRIVACY,\s*ToggleMode\.RESTART""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(featJava)
        assertNotNull(searchMatch, "HISTORY_SEARCH_FILTER must be declared in Section.FEED_PRIVACY with ToggleMode.RESTART.")
        assertEquals("true", searchMatch.groupValues[1], "HISTORY_SEARCH_FILTER must default ON (true) in-app.")

        val bookmarkMatch = Regex(
            """BOOKMARKS_VAULT\(\s*"bookmarks_vault",\s*"[^"]+",\s*"lp_bookmarks_vault",\s*"bookmark",\s*(true|false),\s*Section\.FEED_PRIVACY,\s*ToggleMode\.RESTART""",
            RegexOption.DOT_MATCHES_ALL,
        ).find(featJava)
        assertNotNull(bookmarkMatch, "BOOKMARKS_VAULT must be declared in Section.FEED_PRIVACY with ToggleMode.RESTART.")
        assertEquals("true", bookmarkMatch.groupValues[1], "BOOKMARKS_VAULT must default ON (true) in-app.")
    }

    @Test
    fun `HistorySearchFilter and BookmarksVault validate cleanly in SOLO, FWD, and REV with openHistoryOverflow frameSize 24 and Home untouched`() {
        val rawBundle = HbcTestFixtures.requireRealBundle()
        val origDoc = HbcDocument.parse(rawBundle)
        val homeId = origDoc.resolveStringIds(setOf("Home")).getValue("Home")
        origDoc.indexWantedFunctions(setOf(homeId))
        val origHomeFns = origDoc.functionsNamed(homeId)
        assertTrue(origHomeFns.isNotEmpty(), "Expected Home functions in real bundle.")

        fun verifyBundle(bytes: ByteArray, siteFns: List<Int>, label: String): HbcDocument {
            assertValidSha1Footer(bytes)
            val doc = HbcDocument.parse(bytes)
            assertEquals(origDoc.stringCount, doc.stringCount, "$label must add 0 new HBC strings.")
            for (fnIdx in siteFns.distinct()) {
                val meta = doc.readFunctionMeta(fnIdx)
                if (!meta.overflowed) {
                    assertTrue(
                        meta.frameSize <= HbcDocument.MAX_SMALL_FRAME_SIZE,
                        "$label fn#$fnIdx frameSize=${meta.frameSize} exceeds MAX_SMALL_FRAME_SIZE.",
                    )
                }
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
            for (origHome in origHomeFns) {
                val curHome = doc.readFunctionMeta(origHome.index)
                assertContentEquals(
                    origDoc.copySlice(origHome.codeOffset, origHome.codeSize),
                    doc.copySlice(curHome.codeOffset, curHome.codeSize),
                    "$label must leave Home fn#${origHome.index} unmodified (0 bytes changed).",
                )
            }
            return doc
        }

        // 1. SOLO: HistorySearchFilter
        val searchSolo = HermesPatcher.patch(rawBundle, HermesMutation.HistorySearchFilter())
        val searchDoc = verifyBundle(searchSolo.bytes, searchSolo.appliedSites.map { it.functionIndex }, "HistorySearchFilter SOLO")
        assertTrue(searchSolo.appliedSites.size >= 5, "Expected >= 5 sites for HistorySearchFilter, got ${searchSolo.appliedSites.size}")

        // 2. SOLO: BookmarksVault
        val bookmarkSolo = HermesPatcher.patch(rawBundle, HermesMutation.BookmarksVault())
        val bookmarkDoc = verifyBundle(bookmarkSolo.bytes, bookmarkSolo.appliedSites.map { it.functionIndex }, "BookmarksVault SOLO")
        val overflowSite = bookmarkSolo.appliedSites.firstOrNull { it.label.contains("openHistoryOverflow") }
        assertNotNull(overflowSite, "Expected openHistoryOverflow site in BookmarksVault.")
        val origOverflowMeta = origDoc.readFunctionMeta(overflowSite.functionIndex)
        val patchedOverflowMeta = bookmarkDoc.readFunctionMeta(overflowSite.functionIndex)
        assertEquals(24, origOverflowMeta.frameSize, "Expected stock openHistoryOverflow frameSize == 24.")
        assertEquals(24, patchedOverflowMeta.frameSize, "openHistoryOverflow MUST keep frameSize == 24 unchanged (CallBuiltin stackTop=true).")

        // 2b. Verify HistoryShareSheet TileGrid + actions.save custom category sites (Task 1)
        val tileGridSite = bookmarkSolo.appliedSites.firstOrNull { it.label.contains("TileGrid") }
        assertNotNull(tileGridSite, "Expected HistoryShareSheet.TileGrid site in BookmarksVault.")
        val actionsSaveSite = bookmarkSolo.appliedSites.firstOrNull { it.label.contains("actionsSave") }
        assertNotNull(actionsSaveSite, "Expected actions.save custom dispatcher site in BookmarksVault.")

        val tgMeta = bookmarkDoc.readFunctionMeta(tileGridSite.functionIndex)
        val tgCode = bookmarkDoc.copySlice(tgMeta.codeOffset, tgMeta.codeSize)
        val tgStrIds = bookmarkDoc.resolveStringIds(
            setOf(
                "useCurrentHistoryMoment",
                "useHistoryMomentActions",
                "Custom",
                "ic_gold_heart",
                "ic_heart_outline",
                "ic_search",
                "RNFBConfigModule",
            ),
        )
        val tgPcs = HbcRewriterUtils.collectInsnPcs(tgCode)
        var hookMomentPc = -1
        var hookActionsPc = -1
        var firstConfigPc = -1
        val foundStrs = mutableSetOf<Int>()
        for (pc in tgPcs) {
            val g = HbcDecoder.decodeGetById(tgCode, pc, tgCode.size)
            if (g != null) {
                foundStrs.add(g.stringId)
                if (g.stringId == tgStrIds.getValue("useCurrentHistoryMoment") && hookMomentPc < 0) hookMomentPc = pc
                if (g.stringId == tgStrIds.getValue("useHistoryMomentActions") && hookActionsPc < 0) hookActionsPc = pc
                if (g.stringId == tgStrIds.getValue("RNFBConfigModule") && firstConfigPc < 0) firstConfigPc = pc
            }
            val lcs = HbcRewriterUtils.readLoadConstStringId(tgCode, pc, tgCode.size)
            if (lcs != null) {
                foundStrs.add(lcs)
                if (lcs == tgStrIds.getValue("RNFBConfigModule") && firstConfigPc < 0) firstConfigPc = pc
            }
        }
        assertTrue(hookMomentPc >= 0, "TileGrid must invoke useCurrentHistoryMoment.")
        assertTrue(hookActionsPc >= 0, "TileGrid must invoke useHistoryMomentActions.")
        assertTrue(firstConfigPc > hookMomentPc && firstConfigPc > hookActionsPc, "React hooks in TileGrid MUST run unconditionally before RNFBConfigModule checks.")
        assertTrue(tgStrIds.getValue("Custom") in foundStrs, "TileGrid must render Custom category label.")
        assertTrue(tgStrIds.getValue("ic_gold_heart") in foundStrs, "TileGrid must reference ic_gold_heart.")
        assertTrue(tgStrIds.getValue("ic_heart_outline") in foundStrs, "TileGrid must reference ic_heart_outline.")
        assertTrue(tgStrIds.getValue("ic_search") in foundStrs, "TileGrid must reference ic_search.")

        // 2c. Verify Java bridge routes locket:open:bookmarks gated on BOOKMARKS_VAULT
        val repoRoot = checkNotNull(locateRepoRoot())
        val bridgeJava = File(
            repoRoot,
            "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketBridgeDispatcher.java",
        ).readText()
        assertTrue(
            bridgeJava.contains("\"bookmarks\".equals(target)") && bridgeJava.contains("LocketBookmarksDialog.show("),
            "LocketBridgeDispatcher must route locket:open:bookmarks to LocketBookmarksDialog.show().",
        )

        // 2d. Verify Task 2: openHistoryOverflow separate Custom group + FloatingActionSheet group header
        val ovCode = bookmarkDoc.copySlice(patchedOverflowMeta.codeOffset, patchedOverflowMeta.codeSize)
        val ovStrIds = bookmarkDoc.resolveStringIds(setOf("Custom", "title", "push", "unshift", "ic_heart", "ic_search"))
        val ovFoundStrs = mutableSetOf<Int>()
        for (pc in HbcRewriterUtils.collectInsnPcs(ovCode)) {
            HbcDecoder.decodeGetById(ovCode, pc, ovCode.size)?.let { ovFoundStrs.add(it.stringId) }
            HbcDecoder.decodePutNewOwnById(ovCode, pc, ovCode.size)?.let { ovFoundStrs.add(it.stringId) }
            HbcRewriterUtils.readPutByIdStringId(ovCode, pc)?.let { ovFoundStrs.add(it) }
            HbcRewriterUtils.readLoadConstStringId(ovCode, pc, ovCode.size)?.let { ovFoundStrs.add(it) }
        }
        assertTrue(ovStrIds.getValue("Custom") in ovFoundStrs, "openHistoryOverflow must label custom group with 'Custom'.")
        assertTrue(ovStrIds.getValue("title") in ovFoundStrs, "openHistoryOverflow must set customGroup.title.")
        assertTrue(ovStrIds.getValue("ic_heart") in ovFoundStrs, "openHistoryOverflow must include Bookmarks vault item (ic_heart).")
        assertTrue(ovStrIds.getValue("ic_search") in ovFoundStrs, "openHistoryOverflow must include Search item (ic_search).")
        assertTrue(ovStrIds.getValue("unshift") !in ovFoundStrs, "openHistoryOverflow must push a separate Custom group, not unshift into actionGroups[0].")

        val mapperSite = bookmarkSolo.appliedSites.firstOrNull { it.label.contains("overflowGroupMapper") }
        assertNotNull(mapperSite, "Expected openHistoryOverflow blur group mapper site in BookmarksVault.")
        val mapperMeta = bookmarkDoc.readFunctionMeta(mapperSite.functionIndex)
        val mapperCode = bookmarkDoc.copySlice(mapperMeta.codeOffset, mapperMeta.codeSize)
        val titleStrId = bookmarkDoc.resolveStringIds(setOf("title")).getValue("title")
        val mapperReadsTitle = HbcRewriterUtils.collectInsnPcs(mapperCode)
            .any { HbcDecoder.decodeGetById(mapperCode, it, mapperCode.size)?.stringId == titleStrId }
        val mapperWritesTitle = HbcRewriterUtils.collectInsnPcs(mapperCode).any { pc ->
            HbcDecoder.decodePutNewOwnById(mapperCode, pc, mapperCode.size)?.stringId == titleStrId ||
                HbcRewriterUtils.readPutByIdStringId(mapperCode, pc) == titleStrId
        }
        assertTrue(mapperReadsTitle, "Blur group mapper must read group.title before returning mapped array.")
        assertTrue(mapperWritesTitle, "Blur group mapper must copy group.title onto mapped array.")

        val fasHeaderSite = bookmarkSolo.appliedSites.firstOrNull { it.label.contains("FloatingActionSheet") }
        assertNotNull(fasHeaderSite, "Expected FloatingActionSheet group header site in BookmarksVault.")
        val fasMeta = bookmarkDoc.readFunctionMeta(fasHeaderSite.functionIndex)
        val fasCode = bookmarkDoc.copySlice(fasMeta.codeOffset, fasMeta.codeSize)
        val fasStrIds = bookmarkDoc.resolveStringIds(setOf("title", "LocketText", "uppercase", "letterSpacing"))
        val fasFoundStrs = mutableSetOf<Int>()
        for (pc in HbcRewriterUtils.collectInsnPcs(fasCode)) {
            HbcDecoder.decodeGetById(fasCode, pc, fasCode.size)?.let { fasFoundStrs.add(it.stringId) }
            HbcDecoder.decodePutNewOwnById(fasCode, pc, fasCode.size)?.let { fasFoundStrs.add(it.stringId) }
            HbcRewriterUtils.readLoadConstStringId(fasCode, pc, fasCode.size)?.let { fasFoundStrs.add(it) }
        }
        assertTrue(fasStrIds.getValue("title") in fasFoundStrs, "FloatingActionSheet group renderer must check group.title.")
        assertTrue(fasStrIds.getValue("LocketText") in fasFoundStrs, "FloatingActionSheet group renderer must render LocketText header.")
        assertTrue(fasStrIds.getValue("uppercase") in fasFoundStrs, "FloatingActionSheet header must use uppercase styling.")

        // 3. Combined FWD & REV with all History/Feed/Overflow partners (Review Focus #4)
        val combinedBatch = listOf(
            HermesMutation.CommandChannel,
            HermesMutation.FriendDirectorySync,
            HermesMutation.HistorySearchFilter(),
            HermesMutation.BookmarksVault(),
            HermesMutation.LocalFriendMute(),
            HermesMutation.BulkSaveMoments,
            HermesMutation.GhostMomentManualView(),
            HermesMutation.UnlockUnsendAndDelete(),
            HermesMutation.DoubleTapQuickReact(),
            HermesMutation.CoverScreenLayout(),
        )
        val fwd = HermesPatcher.patch(rawBundle, combinedBatch)
        val rev = HermesPatcher.patch(rawBundle, combinedBatch.reversed())
        val fwdDoc = verifyBundle(fwd.bytes, fwd.appliedSites.map { it.functionIndex }, "Combined FWD")
        val revDoc = verifyBundle(rev.bytes, rev.appliedSites.map { it.functionIndex }, "Combined REV")

        assertEquals(
            fwd.appliedSites.map { it.functionIndex }.toSet(),
            rev.appliedSites.map { it.functionIndex }.toSet(),
            "FWD and REV batches must touch the exact same set of functions.",
        )
        assertEquals(24, fwdDoc.readFunctionMeta(overflowSite.functionIndex).frameSize, "FWD openHistoryOverflow must keep frameSize == 24.")
        assertEquals(24, revDoc.readFunctionMeta(overflowSite.functionIndex).frameSize, "REV openHistoryOverflow must keep frameSize == 24.")
        // Verify HistoryProvider itself has frameSize <= 127 in both FWD & REV
        val hpSite = searchSolo.appliedSites.first { it.label.contains("HistoryProvider") }
        assertTrue(fwdDoc.readFunctionMeta(hpSite.functionIndex).frameSize <= 127)
        assertTrue(revDoc.readFunctionMeta(hpSite.functionIndex).frameSize <= 127)
        assertTrue(searchDoc.readFunctionMeta(hpSite.functionIndex).frameSize <= 127)
    }

    private fun locateRepoRoot(): File? {
        var cur: File? = File(System.getProperty("user.dir")).absoluteFile
        repeat(6) {
            val candidate = cur ?: return null
            if (File(candidate, "extensions/extension").isDirectory && File(candidate, "patches").isDirectory) {
                return candidate
            }
            cur = candidate.parentFile
        }
        return null
    }
}
