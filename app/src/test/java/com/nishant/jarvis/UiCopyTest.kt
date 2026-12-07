package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiCopyTest {
    private val raws = listOf(
        0.05f to "Audio sun rahi hoon… pauses + chehra dhoondh rahi hoon", 0.13f to "Captions + edit plan (Gemini)…",
        0.2f to "Chehra check kar rahi hoon: camera ki taraf kab dekh rahe ho…", 0.4f to "Video bana rahi hoon… (9 cuts, 2 B-roll, 14 SFX)",
        0.5f to "Video check: pro 720p…", 0.6f to "Audio master bana rahi hoon (voice + music + SFX)…", 0.95f to "Audio jod rahi hoon…",
        0.3f to "Export test: S1-pro probe…", 0.7f to "S2-pro720 full overlay=FULL", 1f to "D3-grade probe")

    @Test fun status_isPlainHinglish() {
        for ((p, r) in raws) {
            val s = UiCopy.friendlyStatus(p, r)
            assertFalse("$r -> $s", UiCopy.JARGON.containsMatchIn(s))
            assertFalse(UiCopy.JARGON.containsMatchIn(UiCopy.progressLine(p)))
        }
        assertEquals("Video ban rahi hai… 60%", UiCopy.progressLine(0.6f))
        assertEquals("Phone test chal raha hai", UiCopy.friendlyStatus(0.3f, "Export test: S1-pro probe…"))
        assertEquals("Music aur awaaz mix ho rahi hai", UiCopy.friendlyStatus(0.6f, "Audio master bana rahi hoon (voice + music + SFX)…"))
    }

    @Test fun errors_arePlain() {
        val msgs = listOf("java.lang.OutOfMemoryError", "MediaCodec failed S1-pro", "ENOSPC no space", "SecurityException: permission denied",
            "unsupported format decode", "Unable to resolve host", "HTTP 429 quota", "ExportException code 7001 overlay=FULL")
        for (m in msgs) for (fb in listOf(true, false)) {
            val (t, r) = UiCopy.friendlyError(m, fb)
            assertFalse("$m -> $t $r", UiCopy.JARGON.containsMatchIn(t + r))
        }
        assertEquals("Phone ki memory beech mein kam pad gayi.", UiCopy.friendlyError("OutOfMemoryError", true).second)
        assertEquals("Poori video nahi ban paayi", UiCopy.friendlyError("x", true).first)
        assertEquals("Kuch gadbad ho gayi.", UiCopy.friendlyError("weird", false).second)
    }

    @Test fun missingChips_fromRealNote() {
        val note = "Is phone par ye nahi lag paya: captions (speech transcript nahi mila), B-roll (clip/plan nahi mila), music (audio mix nahi bana), SFX (audio mix nahi bana), punch-ins (camera off). Report: \"📋 Export report copy karo\"."
        val c = UiCopy.missingChips(note)
        assertEquals(listOf("Captions nahi lage · Gemini key daalo", "B-roll nahi laga · Pexels key/internet", "Music nahi juda", "Kuch effects is phone pe halke lage"), c)
        for (x in c) assertFalse(UiCopy.JARGON.containsMatchIn(x))
        assertTrue(UiCopy.missingChips("").isEmpty())
    }

    @Test fun cutReasons_plain() {
        for (k in CutKind.values()) assertFalse(UiCopy.JARGON.containsMatchIn(UiCopy.cutReason(k)))
        assertEquals("Dobara bola", UiCopy.cutReason(CutKind.RETAKE))
        assertEquals("Side mein dekh rahe", UiCopy.cutReason(CutKind.LOOKAWAY))
        assertEquals("Simple", UiCopy.styleLabel("Classic PRO"))
    }
}
