// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/privacy/PrivacyExifScrubberPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Lossless Privacy EXIF & GPS metadata scrubber on upload

package io.github.ryuuseiakira.locket.patches.locket.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.AccessFlags
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_EXIF_SCRUBBER_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.containsCallToMethod
import io.github.ryuuseiakira.locket.patches.shared.localRegisterCount
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

private val storagePutFileForExifScrubFingerprint = Fingerprint(
    definingClass = "Lio/invertase/firebase/storage/ReactNativeFirebaseStorageModule;",
    name = "putFile",
    parameters = listOf(
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "Lcom/facebook/react/bridge/ReadableMap;",
        "I",
        "Lcom/facebook/react/bridge/Promise;",
    ),
    returnType = "V",
    accessFlags = listOf(AccessFlags.PUBLIC),
)

/**
 * Attachment: `ReactNativeFirebaseStorageModule.putFile(appName, path, localFilePath, ...)`.
 * Mechanism: Invokes `LocketExifScrubber.scrubBeforeUpload(p3)` right before Firebase Storage reads
 * a local JPEG file, stripping GPS coordinates, device serials, and EXIF comments losslessly while
 * keeping EXIF orientation intact.
 * Constraint: Live toggleable in Akira Patches Settings; non-JPEG uploads pass through untouched.
 */
@Suppress("unused")
val privacyExifScrubberPatch = patch(
    name = "Privacy EXIF & GPS scrubber",
    description = "Losslessly strips GPS location coordinates, serial numbers & private EXIF comments from JPEG uploads before sending while keeping orientation. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val stripCameraModel by booleanOption(
        key = "stripCameraModel",
        default = false,
        title = "Also strip phone make & model",
        description = "Removes camera brand, phone model & software EXIF tags in addition to always scrubbing GPS coordinates.",
        required = false,
    ) { value -> value == null || value == true || value == false }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.PRIVACY_EXIF_SCRUBBER)
        applyPatchDefaultInMainApplication(
            PatchOptionId.EXIF_STRIP_CAMERA_MODEL,
            (stripCameraModel ?: false).toString(),
        )

        val putFile = storagePutFileForExifScrubFingerprint.method
        if (!putFile.containsCallToMethod(LOCKET_EXIF_SCRUBBER_CLASS, "scrubBeforeUpload")) {
            val invokeOp = if (putFile.localRegisterCount() + 3 <= 15) {
                "invoke-static {p3}, $LOCKET_EXIF_SCRUBBER_CLASS->scrubBeforeUpload(Ljava/lang/String;)V"
            } else {
                "invoke-static/range {p3 .. p3}, $LOCKET_EXIF_SCRUBBER_CLASS->scrubBeforeUpload(Ljava/lang/String;)V"
            }
            putFile.addInstructions(0, invokeOp)
        }
    }
}
