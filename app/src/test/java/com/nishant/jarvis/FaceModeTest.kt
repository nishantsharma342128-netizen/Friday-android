package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceModeTest {
    private fun p(s: String) = CommandParser.parse(s)

    @Test fun faceOnPhrases() {
        listOf(
            "show your face", "Jarvis show your face", "show me your face", "apna chehra dikhao", "chehra dikhao",
            "face dikhao", "face mode", "apni shakal dikhao", "shakal dikhao", "jarvis apna face dikhao",
            "chehra dikha do", "face mode on", "apna chehra dikhao na", "tumhara chehra dikhao", "3d face",
            "switch to face mode", "आपका चेहरा दिखाओ", "चेहरा दिखाओ", "please show your face", "apni surat dikhao"
        ).forEach { assertEquals(it, Cmd.FaceMode(true), p(it)) }
    }

    @Test fun faceOffPhrases() {
        listOf(
            "orb mode", "face hatao", "orb dikhao", "Jarvis orb mode", "chehra hatao", "face mode off",
            "back to orb", "wapas orb mode", "hide your face", "apna chehra hatao", "orb wapas lao", "face band karo"
        ).forEach { assertEquals(it, Cmd.FaceMode(false), p(it)) }
    }

    @Test fun notFaceCommands() {
        listOf("facebook kholo", "open facebook", "face", "mooh band karo", "stop", "youtube kholo", "ek sher ki image banao")
            .forEach { assertFalse(it, p(it) is Cmd.FaceMode) }
        assertEquals(Cmd.Stop, p("stop"))
        assertTrue(p("3D car banao") is Cmd.Gen3D)
    }
}
