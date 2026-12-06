// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/Media3HookHelper.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Dynamic DEX hooks for VideoTransformer, Media3 DefaultEncoderFactory & GPU video effects
// Wave D GPU video filter, OverlayEffect, No-Crop & PlayerView TextureView hooks adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches.

package io.github.ryuuseiakira.locket.patches.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val VIDEO_TRANSFORMER_CLASS = "Lcom/locket/Locket/VideoTransformer;"
private const val STRING_TYPE = "Ljava/lang/String;"
private const val FILE_TYPE = "Ljava/io/File;"
private const val OBJECT_TYPE = "Ljava/lang/Object;"
private const val REACT_PROMISE_TYPE = "Lcom/facebook/react/bridge/Promise;"

private val cropVideoFingerprint = Fingerprint(
    definingClass = VIDEO_TRANSFORMER_CLASS,
    name = "cropVideo",
    parameters = listOf(STRING_TYPE, "D", "D", REACT_PROMISE_TYPE),
    returnType = "V",
)

private val videoEncoderSettingsToStringFingerprint = Fingerprint(
    strings = listOf("VideoEncoderSettings{bitrate="),
    returnType = STRING_TYPE,
)

private val defaultEncoderFactoryAnchorFingerprint = Fingerprint(
    strings = listOf("No MIME type is supported by both encoder and muxer."),
)

private val defaultShaderProgramDrawFingerprint = Fingerprint(
    parameters = listOf("I", "J"),
    returnType = "V",
    strings = listOf("uRgbMatrix", "aFramePosition"),
)

private val overlayShaderProgramFingerprint = Fingerprint(
    strings = listOf("uOverlayTexSampler%d", "uOverlayAlphaScale%d"),
)

private val bitmapOverlayTexFingerprint = Fingerprint(
    parameters = listOf("J"),
    returnType = "I",
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/Bitmap;", name = "getGenerationId"),
    ),
)

/**
 * Idempotent DEX hook installer shared by `HighQualityMediaPatch`, `VideoPassthroughPatch`, and
 * `VideoUploadPatch`:
 *
 * 1. Hooks `VideoTransformer.cropVideo` right after `File.createTempFile` + both `DOUBLE_TO_INT`
 *    conversions to call `LocketVideoHelper.tryPassthroughOrPrepareTranscode(...)` (returning early
 *    when lossless square passthrough handled the video) and calls `clearTargetVideoBitrate()` on
 *    every normal/catch exit path.
 * 2. Hooks `VideoTransformer`'s completion listener (`onCompleted`) to report the actual finished
 *    `.mp4` output file to `LocketVideoHelper.onTranscodeCompleted(File)` for size telemetry.
 * 3. Dynamically resolves Media3's obfuscated `VideoEncoderSettings`, its `Builder`, its `setBitrate(I)`
 *    and `build()` methods, and `DefaultEncoderFactory.<init>(Builder)` without hardcoding any R8
 *    names, injecting an adaptive bitrate override right before `DefaultEncoderFactory.<init>` returns.
 */
internal fun installVideoTransformerAndEncoderHooks() {
    val cropMethod = cropVideoFingerprint.method
    if (cropMethod.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "tryPassthroughOrPrepareTranscode")) {
        return
    }

    val listenerPrefix = VIDEO_TRANSFORMER_CLASS.removeSuffix(";") + "$"
    val listenerTypes = cropMethod.instructions
        .asSequence()
        .filter { it.opcode == Opcode.NEW_INSTANCE }
        .mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }
        .filter { it.startsWith(listenerPrefix) }
        .distinct()
        .toList()
    if (listenerTypes.size != 1) {
        throw PatchException(
            "Expected 1 VideoTransformer completion listener class in cropVideo, found ${listenerTypes.size}.",
        )
    }
    val listenerType = listenerTypes.single()

    hookVideoTransformerCropVideo(cropMethod)
    hookVideoTransformerCompletionListener(listenerType)
    hookMedia3DefaultEncoderFactory()
}

/**
 * Idempotent Media3 GPU video-effects hook installer (adapted with GPL-3.0 attribution from
 * k4z3x0r/kazexor-patches):
 * 1. Ensures `VideoTransformer.cropVideo` has audio-preserving passthrough/staging hooks installed.
 * 2. Wraps `Presentation.createForWidthAndHeight(w, h, layout)` layout arg via
 *    `LocketVideoHelper.resolveVideoLayout(I)I` (enabling No-Crop Video Fit).
 * 3. Wraps `Effects.<init>(List audio, List video)` videoEffects list via
 *    `LocketVideoHelper.enhanceVideoEffects(List)List` (attaching GPU Retro Date Stamp OverlayEffect).
 * 4. Hooks Media3 `DefaultShaderProgram.drawFrame` right before `GlProgram.setFloatsUniform("uRgbMatrix", [F)`
 *    to apply our 15 film GPU color filters via `LocketVideoHelper.resolveVideoRgbMatrix([F)[F`.
 * 5. Dynamically resolves Media3's obfuscated `OverlayEffect` & `BitmapOverlay` classes (zero
 *    hardcoded R8 names) and registers them in `MainApplication.onCreate`.
 * 6. Hooks `PlayerView.<init>` and `PlayerView.setPlayer` for in-window `TextureView` + wrapper
 *    alpha promotion so recorded video review is never occluded behind `PreviewView`.
 */
internal fun installVideoEffectsAndOverlayHooks() {
    installVideoTransformerAndEncoderHooks()

    val cropMethod = cropVideoFingerprint.method
    if (!cropMethod.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "resolveVideoLayout")) {
        hookCropVideoLayoutAndOverlayEffects(cropMethod)
    }
    hookMedia3DefaultShaderProgramRgbMatrix()
    registerDynamicMedia3OverlayClasses()
    ensurePlayerViewTextureModeHooked()
}

/**
 * Idempotently hooks Media3 `PlayerView.<init>(Context, AttributeSet, int)` right before its
 * `surface_type == SURFACE_TYPE_TEXTURE_VIEW (2)` branch and `PlayerView.setPlayer(...)` so
 * recorded video review and feed playback render via in-window `TextureView` (`z=0`) whenever live
 * camera or video GPU filters are active, preventing `SurfaceView` (`z=-2`) occlusion behind
 * CameraX `TextureView` or AMOLED backdrops.
 */
internal fun ensurePlayerViewTextureModeHooked() {
    val playerViewClass = mutableClassDefBy("Landroidx/media3/ui/PlayerView;")
    val ctor = playerViewClass.methods.firstOrNull { m ->
        m.name == "<init>" && m.parameterTypes.size == 3 && m.returnType == "V"
    } ?: throw PatchException("Could not locate PlayerView.<init>(Context, AttributeSet, int).")

    if (!ctor.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "resolvePlayerSurfaceType")) {
        val insns = ctor.instructions
        val surfaceNewIdx = insns.indexOfFirst { insn ->
            insn.opcode == Opcode.NEW_INSTANCE &&
                ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == "Landroid/view/SurfaceView;"
        }
        if (surfaceNewIdx < 2) {
            throw PatchException("Could not locate SurfaceView creation in PlayerView.<init>.")
        }

        var insertIdx = -1
        var surfaceTypeRawReg = -1
        val lower = (surfaceNewIdx - 14).coerceAtLeast(1)
        for (i in (surfaceNewIdx - 1) downTo lower) {
            val prev = insns[i - 1]
            val curr = insns[i]
            if (prev.opcode == Opcode.CONST_4 &&
                prev is NarrowLiteralInstruction &&
                prev is OneRegisterInstruction &&
                prev.narrowLiteral == 2 &&
                curr.opcode == Opcode.IF_EQ &&
                curr is TwoRegisterInstruction
            ) {
                val constReg = prev.registerA
                val candidate = if (curr.registerA == constReg) {
                    curr.registerB
                } else if (curr.registerB == constReg) {
                    curr.registerA
                } else {
                    -1
                }
                if (candidate in 0..15) {
                    insertIdx = i - 1
                    surfaceTypeRawReg = candidate
                    break
                }
            }
        }
        if (insertIdx < 0 || surfaceTypeRawReg < 0) {
            throw PatchException("Could not locate surface_type == 2 branch in PlayerView.<init>.")
        }

        val surfRegName = ctor.smaliRegisterName(surfaceTypeRawReg)
        ctor.addInstructions(
            insertIdx,
            """
                invoke-static {$surfRegName}, $LOCKET_VIDEO_HELPER_CLASS->resolvePlayerSurfaceType(I)I
                move-result $surfRegName
            """.trimIndent(),
        )
    }

    val setPlayerMethod = playerViewClass.methods.firstOrNull { m ->
        m.name == "setPlayer" && m.parameterTypes.size == 1 && m.returnType == "V"
    }
    if (setPlayerMethod != null && !setPlayerMethod.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "onPlayerViewSetPlayer")) {
        val spInsns = setPlayerMethod.instructions
        for (i in spInsns.indices.reversed()) {
            if (spInsns[i].opcode == Opcode.RETURN_VOID) {
                setPlayerMethod.addInstructions(
                    i,
                    "invoke-static/range {p0 .. p1}, $LOCKET_VIDEO_HELPER_CLASS->onPlayerViewSetPlayer(Landroid/view/View;Ljava/lang/Object;)V",
                )
            }
        }
    }
}

private fun hookCropVideoLayoutAndOverlayEffects(cropMethod: MutableMethod) {
    val insns = cropMethod.instructions
    val lastDoubleToIntIdx = insns.indexOfLast { it.opcode == Opcode.DOUBLE_TO_INT }
    if (lastDoubleToIntIdx < 0) {
        throw PatchException("Expected DOUBLE_TO_INT instructions before Presentation call in VideoTransformer.cropVideo.")
    }

    // Find Presentation.createForWidthAndHeight(int, int, int) -> Presentation static call after DOUBLE_TO_INT.
    var presIdx = -1
    var wRawReg = -1
    var hRawReg = -1
    var layoutRawReg = -1
    var presMethodRef: MethodReference? = null
    for (i in (lastDoubleToIntIdx + 1) until insns.size) {
        val insn = insns[i]
        if (insn.opcode == Opcode.INVOKE_STATIC && insn is FiveRegisterInstruction && insn is ReferenceInstruction) {
            val ref = insn.reference as? MethodReference ?: continue
            if (ref.parameterTypes.size == 3 &&
                ref.parameterTypes.all { it.toString() == "I" } &&
                ref.returnType.startsWith("L") &&
                ref.returnType == ref.definingClass
            ) {
                presIdx = i
                wRawReg = insn.registerC
                hRawReg = insn.registerD
                layoutRawReg = insn.registerE
                presMethodRef = ref
                break
            }
        }
    }
    if (presIdx < 0 || layoutRawReg < 0 || layoutRawReg > 15 || wRawReg !in 0..15 || hRawReg !in 0..15 || presMethodRef == null) {
        throw PatchException(
            "Could not locate Media3 Presentation(III) call in VideoTransformer.cropVideo (idx=$presIdx, reg=$layoutRawReg).",
        )
    }

    // Find Effects.<init>(List audioProcessors, List videoEffects)V call.
    var effectsCtorIdx = -1
    var videoEffectsRawReg = -1
    for (i in (presIdx + 1) until insns.size) {
        val insn = insns[i]
        if (insn.opcode == Opcode.INVOKE_DIRECT && insn is FiveRegisterInstruction && insn is ReferenceInstruction) {
            val ref = insn.reference as? MethodReference ?: continue
            if (ref.name == "<init>" &&
                ref.returnType == "V" &&
                ref.parameterTypes.size == 2 &&
                ref.parameterTypes[0].toString() == "Ljava/util/List;" &&
                ref.parameterTypes[1].toString() == "Ljava/util/List;"
            ) {
                effectsCtorIdx = i
                videoEffectsRawReg = insn.registerE
                break
            }
        }
    }
    if (effectsCtorIdx < 0 || videoEffectsRawReg < 0 || videoEffectsRawReg > 15) {
        throw PatchException(
            "Could not locate Media3 Effects.<init>(List, List) in VideoTransformer.cropVideo (idx=$effectsCtorIdx, reg=$videoEffectsRawReg).",
        )
    }

    val layoutReadLater = isRegisterReadFrom(insns, presIdx + 1, layoutRawReg)
    val deadLayoutScratchReg = if (layoutReadLater) {
        val maxLocal = cropMethod.localRegisterCount().coerceAtMost(16)
        (0 until maxLocal).firstOrNull { r ->
            r != wRawReg && r != hRawReg && !isRegisterReadFrom(insns, presIdx, r)
        } ?: throw PatchException(
            "Layout register r$layoutRawReg is read after Presentation(III) and no dead local < 16 is available in VideoTransformer.cropVideo.",
        )
    } else {
        -1
    }

    val layoutName = cropMethod.smaliRegisterName(layoutRawReg)
    val videoListName = cropMethod.smaliRegisterName(videoEffectsRawReg)

    // Insert in descending index order so presIdx stays exact.
    cropMethod.addInstructions(
        effectsCtorIdx,
        """
            invoke-static {$videoListName}, $LOCKET_VIDEO_HELPER_CLASS->enhanceVideoEffects(Ljava/util/List;)Ljava/util/List;
            move-result-object $videoListName
        """.trimIndent(),
    )
    if (!layoutReadLater) {
        cropMethod.addInstructions(
            presIdx,
            """
                invoke-static {$layoutName}, $LOCKET_VIDEO_HELPER_CLASS->resolveVideoLayout(I)I
                move-result $layoutName
            """.trimIndent(),
        )
    } else {
        val wName = cropMethod.smaliRegisterName(wRawReg)
        val hName = cropMethod.smaliRegisterName(hRawReg)
        val deadName = cropMethod.smaliRegisterName(deadLayoutScratchReg)
        cropMethod.replaceInstruction(
            presIdx,
            "invoke-static {$wName, $hName, $deadName}, ${presMethodRef.definingClass}->${presMethodRef.name}(III)${presMethodRef.returnType}",
        )
        cropMethod.addInstructions(
            presIdx,
            """
                invoke-static {$layoutName}, $LOCKET_VIDEO_HELPER_CLASS->resolveVideoLayout(I)I
                move-result $deadName
            """.trimIndent(),
        )
    }
}

private fun hookMedia3DefaultShaderProgramRgbMatrix() {
    val drawMethod = defaultShaderProgramDrawFingerprint.method
    if (drawMethod.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "resolveVideoRgbMatrix")) {
        return
    }
    val insns = drawMethod.instructions
    val rgbStrIdx = insns.indexOfFirst { insn ->
        insn.opcode == Opcode.CONST_STRING &&
            ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "uRgbMatrix"
    }
    if (rgbStrIdx < 0) {
        throw PatchException("Could not locate 'uRgbMatrix' const-string in ${drawMethod.definingClass}->${drawMethod.name}.")
    }
    var uniformCallIdx = -1
    var matrixRawReg = -1
    val upper = (rgbStrIdx + 6).coerceAtMost(insns.lastIndex)
    for (i in (rgbStrIdx + 1)..upper) {
        val insn = insns[i]
        if (insn.opcode == Opcode.INVOKE_VIRTUAL && insn is FiveRegisterInstruction && insn is ReferenceInstruction) {
            val ref = insn.reference as? MethodReference ?: continue
            if (ref.parameterTypes.size == 2 &&
                ref.parameterTypes[0].toString() == STRING_TYPE &&
                ref.parameterTypes[1].toString() == "[F"
            ) {
                uniformCallIdx = i
                matrixRawReg = insn.registerE
                break
            }
        }
    }
    if (uniformCallIdx < 0 || matrixRawReg < 0 || matrixRawReg > 15) {
        throw PatchException(
            "Could not locate GlProgram.setFloatsUniform(\"uRgbMatrix\", [F) in ${drawMethod.definingClass}->${drawMethod.name}.",
        )
    }
    val matRegName = drawMethod.smaliRegisterName(matrixRawReg)
    drawMethod.addInstructions(
        uniformCallIdx,
        """
            invoke-static {$matRegName}, $LOCKET_VIDEO_HELPER_CLASS->resolveVideoRgbMatrix([F)[F
            move-result-object $matRegName
        """.trimIndent(),
    )
}

private fun registerDynamicMedia3OverlayClasses() {
    val appOnCreate = mainApplicationOnCreateFingerprint.method
    if (appOnCreate.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "registerMedia3OverlaySpec")) {
        return
    }
    val overlayShaderProgramType = overlayShaderProgramFingerprint.classDef.type
    val overlayEffectFingerprint = Fingerprint(
        parameters = listOf("Landroid/content/Context;", "Z"),
        filters = listOf(
            methodCall(definingClass = overlayShaderProgramType, name = "<init>"),
        ),
    )
    val overlayEffectType = overlayEffectFingerprint.classDef.type

    val bitmapOverlayClass = bitmapOverlayTexFingerprint.classDef
    val bitmapOverlayType = bitmapOverlayClass.type
    val factoryMethod = bitmapOverlayClass.methods.singleOrNull { m ->
        AccessFlags.STATIC.isSet(m.accessFlags) &&
            m.parameterTypes.size == 1 &&
            m.parameterTypes[0].toString() == "Landroid/graphics/Bitmap;" &&
            m.returnType == bitmapOverlayType
    } ?: throw PatchException(
        "Could not resolve BitmapOverlay static factory(Bitmap) on $bitmapOverlayType.",
    )

    val overlayJavaName = descriptorToJavaName(overlayEffectType)
    val bitmapOverlayJavaName = descriptorToJavaName(bitmapOverlayType)
    val packedSpec = "$overlayJavaName|$bitmapOverlayJavaName|${factoryMethod.name}"

    appOnCreate.addInstructions(
        appOnCreate.indexAfterSettingsInitOrSuper(),
        """
            const-string v0, "$packedSpec"
            invoke-static {v0}, $LOCKET_VIDEO_HELPER_CLASS->registerMedia3OverlaySpec(Ljava/lang/String;)V
        """.trimIndent(),
    )
}

private fun descriptorToJavaName(descriptor: String): String =
    descriptor.removePrefix("L").removeSuffix(";").replace('/', '.')

private fun hookVideoTransformerCropVideo(cropMethod: MutableMethod) {
    val insns = cropMethod.instructions
    val locals = cropMethod.localRegisterCount()
    val inWords = cropMethod.parameterWordCount()
    if (locals < 2 || inWords < 7) {
        throw PatchException(
            "VideoTransformer.cropVideo has unexpected register layout (locals=$locals, inWords=$inWords).",
        )
    }

    // Locate `File.createTempFile(...)` -> `move-result-object vOutputFile`.
    var outputFileRawReg = -1
    for (i in 0 until insns.size - 1) {
        val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
        if (ref != null && ref.definingClass == FILE_TYPE && ref.name == "createTempFile") {
            val moveInsn = insns[i + 1]
            if (moveInsn.opcode == Opcode.MOVE_RESULT_OBJECT && moveInsn is OneRegisterInstruction) {
                outputFileRawReg = moveInsn.registerA
                break
            }
        }
    }
    if (outputFileRawReg < 0) {
        throw PatchException("Could not locate File.createTempFile output register in VideoTransformer.cropVideo.")
    }

    // Locate the two `double-to-int` conversions producing targetW and targetH.
    val doubleToIntSites = insns.withIndex().filter { it.value.opcode == Opcode.DOUBLE_TO_INT }
    if (doubleToIntSites.size < 2) {
        throw PatchException(
            "Expected >= 2 DOUBLE_TO_INT instructions in VideoTransformer.cropVideo, found ${doubleToIntSites.size}.",
        )
    }
    val targetWRawReg = (doubleToIntSites[0].value as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("Unable to inspect targetW register in VideoTransformer.cropVideo.")
    val targetHRawReg = (doubleToIntSites[1].value as? OneRegisterInstruction)?.registerA
        ?: throw PatchException("Unable to inspect targetH register in VideoTransformer.cropVideo.")
    val insertIndex = doubleToIntSites[1].index + 1

    val uriRawReg = locals + 1 // p1: String uri
    val promiseRawReg = locals + 6 // p6: Promise promise
    val liveLocalRegs = setOf(outputFileRawReg, targetWRawReg, targetHRawReg)
    val scratchRawReg = (0 until locals).firstOrNull { r ->
        r !in liveLocalRegs && !isRegisterReadFrom(insns, insertIndex, r)
    } ?: throw PatchException(
        "No spare local scratch register in VideoTransformer.cropVideo (locals=$locals, live=$liveLocalRegs).",
    )

    val argRegs = listOf(uriRawReg, outputFileRawReg, targetWRawReg, targetHRawReg, promiseRawReg)
    if (argRegs.any { it > 15 } || scratchRawReg > 15) {
        throw PatchException("VideoTransformer.cropVideo register indices exceed 4-bit invoke limit: $argRegs.")
    }

    val uriName = cropMethod.smaliRegisterName(uriRawReg)
    val outFileName = cropMethod.smaliRegisterName(outputFileRawReg)
    val wName = cropMethod.smaliRegisterName(targetWRawReg)
    val hName = cropMethod.smaliRegisterName(targetHRawReg)
    val promiseName = cropMethod.smaliRegisterName(promiseRawReg)
    val scratchName = cropMethod.smaliRegisterName(scratchRawReg)

    // 1. Insert ThreadLocal cleanup before every original `return-void` (descending index order).
    val returnIndices = insns.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_VOID }
        .map { it.index }
        .sortedDescending()
    for (retIdx in returnIndices) {
        cropMethod.addInstructions(
            retIdx,
            "invoke-static {}, $LOCKET_VIDEO_HELPER_CLASS->clearTargetVideoBitrate()V",
        )
    }

    // 2. Insert passthrough / adaptive-bitrate staging right after the two DOUBLE_TO_INT ops.
    val adjustedInsertIndex = insertIndex + returnIndices.count { it <= insertIndex }
    cropMethod.addInstructions(
        adjustedInsertIndex,
        """
            invoke-static {$uriName, $outFileName, $wName, $hName, $promiseName}, $LOCKET_VIDEO_HELPER_CLASS->tryPassthroughOrPrepareTranscode($STRING_TYPE$FILE_TYPE${"II"}$OBJECT_TYPE)Z
            move-result $scratchName
            if-eqz $scratchName, :cond_continue_transcode
            invoke-static {}, $LOCKET_VIDEO_HELPER_CLASS->clearTargetVideoBitrate()V
            return-void
            :cond_continue_transcode
        """.trimIndent(),
    )
}

private fun hookVideoTransformerCompletionListener(listenerType: String) {
    val listenerClass = mutableClassDefBy(listenerType)

    val outputFileFields = listenerClass.fields.filter { field ->
        !AccessFlags.STATIC.isSet(field.accessFlags) && field.type == FILE_TYPE
    }
    if (outputFileFields.size != 1) {
        throw PatchException(
            "Expected 1 $FILE_TYPE instance field on $listenerType, found ${outputFileFields.size}.",
        )
    }
    val outputFileField = outputFileFields.single()

    val onCompletedCandidates = listenerClass.virtualMethods.filter { method ->
        method.returnType == "V" &&
            method.parameterTypes.size == 2 &&
            method.implementation != null &&
            method.invokesPromiseResolve()
    }
    if (onCompletedCandidates.size != 1) {
        throw PatchException(
            "Expected 1 completion method invoking Promise.resolve(Object) on $listenerType, found ${onCompletedCandidates.size}.",
        )
    }
    val onCompleted = onCompletedCandidates.single()
    if (!onCompleted.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "onTranscodeCompleted")) {
        val locals = onCompleted.localRegisterCount()
        val p0RawReg = locals
        if (locals < 1 || p0RawReg > 15) {
            throw PatchException(
                "$listenerType->${onCompleted.name} has unsupported register layout (locals=$locals, p0RawReg=$p0RawReg).",
            )
        }
        onCompleted.addInstructions(
            0,
            """
                iget-object v0, p0, $listenerType->${outputFileField.name}:$FILE_TYPE
                invoke-static {v0}, $LOCKET_VIDEO_HELPER_CLASS->onTranscodeCompleted($FILE_TYPE)V
            """.trimIndent(),
        )
    }

    val onErrorCandidates = listenerClass.virtualMethods.filter { method ->
        method.returnType == "V" &&
            method.parameterTypes.size == 3 &&
            method.implementation != null
    }
    if (onErrorCandidates.size != 1) {
        throw PatchException(
            "Expected 1 3-arg void onError method on $listenerType, found ${onErrorCandidates.size}.",
        )
    }
    val onError = onErrorCandidates.single()
    if (!onError.containsCallToMethod(LOCKET_VIDEO_HELPER_CLASS, "onTranscodeFailed")) {
        onError.addInstructions(
            0,
            "invoke-static {}, $LOCKET_VIDEO_HELPER_CLASS->onTranscodeFailed()V",
        )
    }
}

private fun hookMedia3DefaultEncoderFactory() {
    val vesToStringMethod = videoEncoderSettingsToStringFingerprint.method
    val vesClassType = vesToStringMethod.definingClass
    val vesClass = mutableClassDefBy(vesClassType)

    // 1. Identify bitrate field on VideoEncoderSettings directly from `toString()` after "VideoEncoderSettings{bitrate=".
    val vesBitrateField = findBitrateFieldFromToString(vesToStringMethod, vesClassType)

    // 2. Resolve VideoEncoderSettings$Builder from `<clinit>`'s `new-instance`.
    val clinitMethod = vesClass.methods.firstOrNull { it.name == "<clinit>" }
        ?: throw PatchException("Could not locate <clinit> on $vesClassType.")
    val vesBuilderPrefix = vesClassType.removeSuffix(";") + "$"
    val vesBuilderType = clinitMethod.instructions
        .asSequence()
        .filter { it.opcode == Opcode.NEW_INSTANCE }
        .mapNotNull { ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type }
        .firstOrNull { it.startsWith(vesBuilderPrefix) }
        ?: throw PatchException("Could not resolve VideoEncoderSettings Builder class from $vesClassType.<clinit>.")

    val vesBuilderClass = mutableClassDefBy(vesBuilderType)

    // 3. Identify bitrate field on Builder via `<init>(VideoEncoderSettings)V` copying `ves.<bitrate> -> builder.<field>`.
    val builderCopyCtor = vesBuilderClass.methods.firstOrNull { method ->
        method.name == "<init>" &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString() == vesClassType
    } ?: throw PatchException("Could not locate copy constructor $vesBuilderType.<init>($vesClassType).")
    val builderBitrateField = findBuilderBitrateField(builderCopyCtor, vesClassType, vesBitrateField, vesBuilderType)

    // 4. Identify `setBitrate(I)Builder` and `build()VideoEncoderSettings` on Builder.
    val setBitrateCandidates = vesBuilderClass.virtualMethods.filter { method ->
        method.returnType == vesBuilderType &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString() == "I" &&
            method.writesInstanceField(vesBuilderType, builderBitrateField)
    }
    if (setBitrateCandidates.size != 1) {
        throw PatchException(
            "Expected 1 setBitrate(I) method on $vesBuilderType writing '$builderBitrateField', found ${setBitrateCandidates.size}.",
        )
    }
    val setBitrateName = setBitrateCandidates.single().name

    val buildCandidates = vesBuilderClass.virtualMethods.filter { method ->
        method.returnType == vesClassType && method.parameterTypes.isEmpty()
    }
    if (buildCandidates.size != 1) {
        throw PatchException(
            "Expected 1 build() method on $vesBuilderType returning $vesClassType, found ${buildCandidates.size}.",
        )
    }
    val buildMethodName = buildCandidates.single().name

    // 5. Resolve DefaultEncoderFactory, its `VideoEncoderSettings` field, and `<init>(Builder)V`.
    val defClassType = defaultEncoderFactoryAnchorFingerprint.method.definingClass
    val defClass = mutableClassDefBy(defClassType)

    val settingsFields = defClass.fields.filter { it.type == vesClassType }
    if (settingsFields.size != 1) {
        throw PatchException(
            "Expected 1 $vesClassType field on $defClassType, found ${settingsFields.size}.",
        )
    }
    val settingsFieldName = settingsFields.single().name

    val defBuilderPrefix = defClassType.removeSuffix(";") + "$"
    val defCtorCandidates = defClass.methods.filter { method ->
        method.name == "<init>" &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString().startsWith(defBuilderPrefix)
    }
    if (defCtorCandidates.size != 1) {
        throw PatchException(
            "Expected 1 <init>(Builder) constructor on $defClassType, found ${defCtorCandidates.size}.",
        )
    }
    val defCtor = defCtorCandidates.single()
    if (defCtor.containsCallTo(LOCKET_VIDEO_HELPER_CLASS)) {
        return
    }

    val locals = defCtor.localRegisterCount()
    val totalRegs = defCtor.implementation?.registerCount ?: 0
    if (locals < 1 || totalRegs < 3 || totalRegs > 16) {
        throw PatchException(
            "$defClassType.<init>(Builder) has unsupported register layout (locals=$locals, totalRegs=$totalRegs).",
        )
    }

    val returnIdx = defCtor.instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
    if (returnIdx < 0) {
        throw PatchException("Expected return-void in $defClassType.<init>(Builder).")
    }

    // Right before `return-void`, both `v0` (local) and `p1` (Builder param, never read after return)
    // are dead and <= 15; `p0` is `this` whose `final` VideoEncoderSettings field may be assigned in `<init>`.
    defCtor.addInstructions(
        returnIdx,
        """
            invoke-static {}, $LOCKET_VIDEO_HELPER_CLASS->consumeTargetVideoBitrateBps()I
            move-result p1
            if-lez p1, :cond_keep_stock_bitrate
            new-instance v0, $vesBuilderType
            invoke-direct {v0}, $vesBuilderType-><init>()V
            invoke-virtual {v0, p1}, $vesBuilderType->$setBitrateName(I)$vesBuilderType
            invoke-virtual {v0}, $vesBuilderType->$buildMethodName()$vesClassType
            move-result-object v0
            iput-object v0, p0, $defClassType->$settingsFieldName:$vesClassType
            :cond_keep_stock_bitrate
        """.trimIndent(),
    )
}

private fun findBitrateFieldFromToString(toStringMethod: MutableMethod, vesClassType: String): String {
    val insns = toStringMethod.instructions
    var seenAnchor = false
    for (insn in insns) {
        val ref = (insn as? ReferenceInstruction)?.reference
        if (!seenAnchor) {
            if (ref is StringReference && ref.string == "VideoEncoderSettings{bitrate=") {
                seenAnchor = true
            }
        } else if (insn.opcode == Opcode.IGET && ref is FieldReference && ref.definingClass == vesClassType) {
            return ref.name
        }
    }
    throw PatchException("Could not resolve bitrate field from $vesClassType.toString().")
}

private fun findBuilderBitrateField(
    copyCtor: MutableMethod,
    vesClassType: String,
    vesBitrateField: String,
    vesBuilderType: String,
): String {
    val insns = copyCtor.instructions
    var seenRead = false
    for (insn in insns) {
        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
        if (!seenRead) {
            if (insn.opcode == Opcode.IGET && ref.definingClass == vesClassType && ref.name == vesBitrateField) {
                seenRead = true
            }
        } else if (insn.opcode == Opcode.IPUT && ref.definingClass == vesBuilderType && ref.type == "I") {
            return ref.name
        }
    }
    throw PatchException(
        "Could not resolve Builder bitrate field in $vesBuilderType.<init>($vesClassType).",
    )
}

private fun MutableMethod.writesInstanceField(ownerType: String, fieldName: String): Boolean =
    instructions.any { insn ->
        insn.opcode == Opcode.IPUT &&
            ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let { ref ->
                ref.definingClass == ownerType && ref.name == fieldName
            } == true
    }

private fun MutableMethod.invokesPromiseResolve(): Boolean =
    instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null &&
            ref.definingClass == REACT_PROMISE_TYPE &&
            ref.name == "resolve" &&
            ref.parameterTypes.size == 1 &&
            ref.parameterTypes[0].toString() == OBJECT_TYPE &&
            ref.returnType == "V"
    }

private fun isRegisterReadFrom(
    insns: List<com.android.tools.smali.dexlib2.iface.instruction.Instruction>,
    startIndex: Int,
    reg: Int,
): Boolean {
    if (insns.isEmpty() || startIndex >= insns.size) return false

    val unitOffsets = IntArray(insns.size)
    var unitPos = 0
    for (idx in insns.indices) {
        unitOffsets[idx] = unitPos
        unitPos += insns[idx].codeUnits
    }
    val startUnit = if (startIndex >= 0) unitOffsets[startIndex] else 0
    val hasBackwardBranchBeforeStart = (startIndex.coerceAtLeast(0) until insns.size).any { idx ->
        val offInsn = insns[idx] as? OffsetInstruction ?: return@any false
        offInsn.codeOffset < 0 && (unitOffsets[idx] + offInsn.codeOffset) < startUnit
    }
    val scanFrom = if (hasBackwardBranchBeforeStart) 0 else startIndex.coerceAtLeast(0)

    fun matchesSlot(baseReg: Int, wide: Boolean): Boolean =
        reg == baseReg || (wide && reg == baseReg + 1)

    for (i in scanFrom until insns.size) {
        val insn = insns[i]
        val op = insn.opcode
        val opName = op.name
        when (insn) {
            is FiveRegisterInstruction -> {
                val c = insn.registerCount
                if ((c >= 1 && insn.registerC == reg) ||
                    (c >= 2 && insn.registerD == reg) ||
                    (c >= 3 && insn.registerE == reg) ||
                    (c >= 4 && insn.registerF == reg) ||
                    (c >= 5 && insn.registerG == reg)
                ) {
                    return true
                }
            }
            is RegisterRangeInstruction -> {
                if (reg in insn.startRegister until (insn.startRegister + insn.registerCount)) {
                    return true
                }
            }
            is ThreeRegisterInstruction -> {
                if (!op.setsRegister() && !op.setsWideRegister()) {
                    val aWide = op == Opcode.APUT_WIDE
                    if (matchesSlot(insn.registerA, aWide) || insn.registerB == reg || insn.registerC == reg) {
                        return true
                    }
                } else {
                    val bWide = op == Opcode.CMP_LONG ||
                        op == Opcode.CMPL_DOUBLE ||
                        op == Opcode.CMPG_DOUBLE ||
                        opName.endsWith("_LONG") ||
                        opName.endsWith("_DOUBLE")
                    val cWide = bWide &&
                        op != Opcode.SHL_LONG &&
                        op != Opcode.SHR_LONG &&
                        op != Opcode.USHR_LONG
                    if (matchesSlot(insn.registerB, bWide) || matchesSlot(insn.registerC, cWide)) {
                        return true
                    }
                }
            }
            is TwoRegisterInstruction -> {
                if (opName.endsWith("_2ADDR")) {
                    val aWide = op.setsWideRegister()
                    val bWide = aWide &&
                        op != Opcode.SHL_LONG_2ADDR &&
                        op != Opcode.SHR_LONG_2ADDR &&
                        op != Opcode.USHR_LONG_2ADDR
                    if (matchesSlot(insn.registerA, aWide) || matchesSlot(insn.registerB, bWide)) {
                        return true
                    }
                } else if (!op.setsRegister() && !op.setsWideRegister()) {
                    val aWide = opName.startsWith("IPUT_WIDE")
                    if (matchesSlot(insn.registerA, aWide) || insn.registerB == reg) {
                        return true
                    }
                } else {
                    val bWide = op == Opcode.MOVE_WIDE ||
                        op == Opcode.MOVE_WIDE_FROM16 ||
                        op == Opcode.MOVE_WIDE_16 ||
                        op == Opcode.NEG_LONG ||
                        op == Opcode.NOT_LONG ||
                        op == Opcode.NEG_DOUBLE ||
                        opName.startsWith("LONG_TO_") ||
                        opName.startsWith("DOUBLE_TO_")
                    if (matchesSlot(insn.registerB, bWide)) {
                        return true
                    }
                }
            }
            is OneRegisterInstruction -> {
                if (!op.setsRegister() && !op.setsWideRegister()) {
                    val aWide = op == Opcode.RETURN_WIDE || opName.startsWith("SPUT_WIDE")
                    if (matchesSlot(insn.registerA, aWide)) {
                        return true
                    }
                }
            }
        }
    }
    return false
}

private fun MutableMethod.containsCallTo(targetClass: String): Boolean =
    instructions.any { insn ->
        ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.definingClass == targetClass
    }

internal fun MutableMethod.containsCallToMethod(targetClass: String, methodName: String): Boolean =
    instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == targetClass && ref.name == methodName
    }
