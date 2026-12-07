package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Test

class ExportHotfixTest {
    @Test fun codecAndGlErrorsUseCompatibleRetryOnce() {
        for (code in listOf("ERROR_CODE_ENCODING_FAILED", "ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED", "ERROR_CODE_AUDIO_PROCESSING_FAILED", "PRO_START"))
            assertTrue(code, ExportSupport.retryCompatible(code))
        for (code in listOf("ERROR_CODE_IO_FILE_NOT_FOUND", "ERROR_CODE_INSUFFICIENT_STORAGE", "CANCELLED"))
            assertFalse(code, ExportSupport.retryCompatible(code))
    }

    @Test fun diagnosticsNeverIncludeSecretsOrPaths() {
        val ex = IllegalArgumentException("/storage/emulated/0/video.mp4?api_key=topsecret https://example.com")
        val detail = ExportSupport.diagnostic("ERROR_CODE_ENCODING_FAILED", ex)
        assertTrue(detail.contains("ERROR_CODE_ENCODING_FAILED"))
        assertTrue(detail.contains("IllegalArgumentException"))
        assertFalse(detail.contains("storage"))
        assertFalse(detail.contains("topsecret"))
        val report = ExportSupport.report(detail, "BASIC_START (CodecException)", "Galaxy M06", 36)
        assertTrue(report.contains("Galaxy M06"))
        assertFalse(report.contains("mp4"))
    }

    @Test fun compatibilityLadderRetainsCaptionsBeforeCutOnly() {
        val stages = ExportStage.ladder(720)
        assertTrue(stages.any { it.overlay == OverlayLevel.CAPTIONS || it.overlay == OverlayLevel.LIGHT })
        assertTrue(stages.indexOfFirst { it.overlay == OverlayLevel.LIGHT } < stages.indexOfFirst { it.cutOnly })
        assertTrue(stages.last().cutOnly)
        val src = java.io.File("src/main/java/com/nishant/jarvis/ProEngine.kt").readText()
        assertTrue(src.contains(".setVideoMimeType(MimeTypes.VIDEO_H264)"))
        assertTrue(src.contains(".setAudioMimeType(MimeTypes.AUDIO_AAC)"))
        assertTrue(src.contains("setRemoveAudio(true)"))
    }
}
