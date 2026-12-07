package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.3: Hinglish phrasings for the 3D parts screen, part-name matching and voice settings. */
class PartsParserTest {
    private fun p(s: String) = PartsParser.parse(s)

    @Test fun explodeAndAssemble() {
        for (s in listOf("isko parts mai convert kar do", "Isko parts mein convert kar do", "parts dikhao", "explode karo", "show parts",
            "parts mai convert karo", "iske parts dikhao", "sab parts dikhao", "alag alag karo", "jarvis isko parts me convert kar do"))
            assertEquals(s, PartCmd.Explode, p(s))
        for (s in listOf("wapas jodo", "assemble", "jod do", "assemble karo", "parts jodo")) assertEquals(s, PartCmd.Assemble, p(s))
        assertEquals(PartCmd.ShowAll, p("sab dikhao"))
        assertEquals(PartCmd.ShowAll, p("pura model dikhao"))
        assertEquals(PartCmd.Unhide, p("sab wapas lao"))
        // the main parser opens parts mode from anywhere
        assertEquals(Cmd.Parts3D, CommandParser.parse("isko parts mai convert kar do"))
        assertEquals(Cmd.Parts3D, CommandParser.parse("Jarvis parts dikhao"))
    }

    @Test fun select() {
        assertEquals(PartCmd.Select("wheel"), p("wheel select karo"))
        assertEquals(PartCmd.Select("part 3"), p("part 3 dikhao"))
        assertEquals(PartCmd.Select("part 3"), p("part teen dikhao"))
        assertEquals(PartCmd.Select("front left wheel"), p("select front left wheel"))
        assertEquals(PartCmd.Select("spoiler"), p("spoiler pe zoom karo"))
        assertEquals(PartCmd.Select("pahiya"), p("pahiya dikhao"))
        assertEquals(PartCmd.Zoom(true), p("zoom karo"))
        assertEquals(PartCmd.Zoom(false), p("zoom out"))
    }

    @Test fun colorAndMaterial() {
        assertEquals(PartCmd.Color("#d81e1e", "laal", null), p("isko laal karo"))
        assertEquals(PartCmd.Color("#d81e1e", "red", null), p("red"))
        assertEquals(PartCmd.Color("#d81e1e", "laal", "wheel"), p("wheel ko laal karo"))
        assertEquals(PartCmd.Color("#1e5bd8", "neela", "body"), p("body ka color neela karo"))
        assertEquals(PartCmd.Color("#00ff88", "#00ff88", null), p("isko #00ff88 karo"))
        assertEquals(PartCmd.Color("#f2c40f", "peela", "spoiler"), p("spoiler peela kar do"))
        assertEquals(PartCmd.Material("chrome", null), p("isko chrome bana do"))
        assertEquals(PartCmd.Material("glass", "windows"), p("windows ko glass ka bana do"))
        assertEquals(PartCmd.Material("matte", null), p("matte karo"))
        assertEquals(PartCmd.Material("glow", "headlight"), p("headlight ko glow karo"))
        assertEquals(PartCmd.Material("gold", null), p("isko gold bana do"))
    }

    @Test fun transformEdits() {
        assertEquals(PartCmd.Scale(1.25f, null), p("bada karo"))
        assertEquals(PartCmd.Scale(0.8f, null), p("isko chhota karo"))
        assertEquals(PartCmd.Scale(2f, "wheel"), p("wheel ko 2x karo"))
        assertEquals(PartCmd.Scale(1.6f, null), p("isko bahut bada karo"))
        assertEquals(PartCmd.Scale(0.5f, null), p("aadha kar do"))
        assertEquals(PartCmd.Move(0f, 1f, 0f, null), p("upar karo"))
        assertEquals(PartCmd.Move(0f, -1f, 0f, null), p("isko neeche karo"))
        assertEquals(PartCmd.Move(-0.5f, 0f, 0f, "spoiler"), p("spoiler ko thoda left le jao"))
        assertEquals(PartCmd.Move(1f, 0f, 0f, null), p("right move karo"))
        assertEquals(PartCmd.Rotate('y', 90f, null), p("ghumao 90 degree"))
        assertEquals(PartCmd.Rotate('y', 45f, null), p("isko 45 degree ghumao"))
        assertEquals(PartCmd.Rotate('y', 90f, "wheel"), p("wheel ko ghumao"))
        assertEquals(PartCmd.Rotate('x', 180f, null), p("ulta kar do"))
        assertEquals(PartCmd.Hide(null), p("hatao"))
        assertEquals(PartCmd.Hide("spoiler"), p("spoiler hatao"))
        assertEquals(PartCmd.Hide("mirror"), p("mirror ko delete karo"))
        assertEquals(PartCmd.Duplicate(null), p("copy karo"))
        assertEquals(PartCmd.Duplicate("wheel"), p("wheel ki copy karo"))
        assertEquals(PartCmd.Undo, p("undo karo"))
        assertEquals(PartCmd.Redo, p("redo"))
        assertEquals(PartCmd.Save, p("save karo"))
    }

    @Test fun aiEdits() {
        assertEquals(PartCmd.AiEdit("isme spoiler add karo", null, true), p("isme spoiler add karo"))
        assertEquals(PartCmd.AiEdit("wheels ko sports rims bana do", "wheels", false), p("wheels ko sports rims bana do"))
        assertEquals(PartCmd.AiEdit("isko wings lagao", null, true), p("isko wings lagao"))
        assertEquals(PartCmd.AiEdit("roof pe ek antenna laga do", null, true), p("roof pe ek antenna laga do"))
    }

    @Test fun normalCommandsFallThrough() {
        for (s in listOf("time kya hai", "ek sher ki image banao", "3D bike banao", "WhatsApp pe bhejo", "weather batao", "youtube kholo", "news sunao"))
            assertNull(s, p(s))
    }

    @Test fun partMatching() {
        val names = listOf("body", "windows", "wheel_FL", "wheel_FR", "wheel_RL", "wheel_RR", "headlight_L", "headlight_R", "spoiler", "mirror_L", "mirror_R")
        assertEquals(listOf(2, 3, 4, 5), PartMatcher.resolve("wheel", names))
        assertEquals(listOf(2, 3, 4, 5), PartMatcher.resolve("wheels", names))
        assertEquals(listOf(2, 3, 4, 5), PartMatcher.resolve("pahiye", names))
        assertEquals(listOf(2), PartMatcher.resolve("front left wheel", names))
        assertEquals(listOf(5), PartMatcher.resolve("rear right wheel", names))
        assertEquals(listOf(8), PartMatcher.resolve("spoiler", names))
        assertEquals(listOf(8), PartMatcher.resolve("spoilr", names))
        assertEquals(listOf(1), PartMatcher.resolve("sheesha", names.map { if (it == "windows") "window glass" else it }))
        assertEquals(listOf(2), PartMatcher.resolve("part 3", names))
        assertEquals(listOf(6, 7), PartMatcher.resolve("headlights", names))
        assertTrue(PartMatcher.resolve("dragon", names).isEmpty())
        assertTrue(PartMatcher.resolve("part 40", names).isEmpty())
        assertEquals("wheel front left", PartMatcher.normalizeName("wheel_FL"))
        assertEquals("headlight left", PartMatcher.normalizeName("headlightL".replace("L", "_L")))
        // labels as a second source
        assertEquals(listOf(0), PartMatcher.resolve("Part 1", listOf("p1", "p2"), listOf("Part 1", "Part 2")))
        assertEquals(listOf(1), PartMatcher.resolve("tail", listOf("mesh_1", "mesh_2"), listOf("Head", "Tail")))
    }
}

class VoiceSettingsParserTest {
    private fun p(s: String) = CommandParser.parse(s)
    @Test fun voiceCommands() {
        assertEquals(Cmd.VoiceSet(mode = "natural"), p("natural voice lagao"))
        assertEquals(Cmd.VoiceSet(mode = "natural"), p("Jarvis natural awaaz on karo"))
        assertEquals(Cmd.VoiceSet(mode = "phone"), p("phone voice use karo"))
        assertEquals(Cmd.VoiceSet(mode = "phone"), p("offline voice"))
        assertEquals(Cmd.VoiceSet(mode = "natural", voice = "hi-IN-SwaraNeural"), p("ladki ki awaaz lagao"))
        assertEquals(Cmd.VoiceSet(mode = "natural", voice = "hi-IN-MadhurNeural"), p("male voice"))
        assertEquals(Cmd.VoiceSet(mode = "natural", voice = "en-IN-PrabhatNeural"), p("english voice lagao"))
        assertEquals(Cmd.VoiceSet(mode = "natural", voice = "en-US-GuyNeural"), p("american voice"))
        assertEquals(Cmd.VoiceSet(speedDelta = -0.1f), p("dheere bolo"))
        assertEquals(Cmd.VoiceSet(speedDelta = -0.1f), p("thoda aaram se bolo"))
        assertEquals(Cmd.VoiceSet(speedDelta = 0.1f), p("tez bolo"))
        assertEquals(Cmd.VoiceSet(speed = 1.0f), p("normal speed"))
        assertEquals(Cmd.VoiceSet(test = true), p("voice test karo"))
        assertEquals(Cmd.VoiceSet(openSettings = true), p("awaaz badlo"))
        // volume commands are untouched
        assertTrue(p("awaaz kam karo") is Cmd.Volume)
        assertTrue(p("awaaz badhao") is Cmd.Volume)
    }
}

class TtsTextTest {
    private fun c(s: String) = TtsText.clean(s)
    @Test fun stripsMarkdownEmojiUrls() {
        assertEquals("Haan boss, ho gaya.", c("**Haan boss**, ho gaya! 🔥".replace("!", ".")))
        assertEquals("Dekho yahan.", c("Dekho yahan: https://example.com/abc?x=1"))
        assertEquals("Pehla point. Doosra point", c("- Pehla point\n- Doosra point"))
        assertEquals("Ek. Do", c("1. Ek\n2. Do"))
        assertEquals("Thik hai", c("`Thik` hai 😊👍"))
        assertEquals("Wow!", c("Wow!!!"))
    }
    @Test fun expandsUnitsMoneyAbbreviations() {
        assertEquals("Price 150000 rupaye hai.", c("Price ₹1,50,000 hai."))
        assertEquals("500 rupaye", c("Rs. 500"))
        assertEquals("Temperature 26 degree hai, humidity 70 percent.", c("Temperature 26°C hai, humidity 70%."))
        assertEquals("5 kilometre door, 2 kilo.", c("5 km door, 2kg."))
        assertEquals("jaise Delhi aur Mumbai", c("e.g. Delhi & Mumbai"))
        assertEquals("Doctor Sharma, lagbhag 10 se 15 minute.", c("Dr. Sharma, approx 10-15 min."))
        assertEquals("first prize", c("1st prize"))
        assertEquals("2 guna fast", c("2x fast"))
        assertEquals("Time 10:30 hai", c("Time 10:30 hai"))
        assertEquals("Price 5 dollar and tax", TtsText.clean("Price $5 & tax", hinglish = false))
    }
    @Test fun chunksSentences() {
        val ch = TtsText.chunks("Haan boss. Aaj mausam accha hai, dhoop nikli hai. Shaam ko baarish ho sakti hai. Chhata le jaana.")
        assertEquals("Haan boss.", ch[0])
        assertEquals("Aaj mausam accha hai, dhoop nikli hai. Shaam ko baarish ho sakti hai. Chhata le jaana.", ch[1])
        assertEquals(2, ch.size)
        val long = (1..40).joinToString(", ") { "shabd$it" } + "."
        assertTrue(TtsText.chunks(long, 120).all { it.length <= 121 })
        assertTrue(TtsText.chunks("").isEmpty())
    }
}

class WordBoundaryLipSyncTest {
    @Test fun followsRealWordTimes() {
        val words = listOf(EdgeTts.Word(100, 240, "Haan"), EdgeTts.Word(340, 430, "boss"), EdgeTts.Word(1000, 390, "main"))
        val tl = LipSync.boundaryTimeline(words)
        // leading silence, then mouth shapes, a pause (comma), then the last word, ending exactly at its end time
        assertEquals('X' to 100, tl.first())
        assertEquals(1390, tl.sumOf { it.second })
        assertTrue(tl.any { it.first == 'A' })
        assertTrue(tl.any { it.first == 'M' })
        // the gap 770..1000 is a closed mouth
        var t = 0
        val atGap = tl.first { seg -> val s = t; t += seg.second; s <= 800 && t > 800 }
        assertEquals('X', atGap.first)
    }
    @Test fun overlappingAndEmpty() {
        assertTrue(LipSync.boundaryTimeline(emptyList()).isEmpty())
        val tl = LipSync.boundaryTimeline(listOf(EdgeTts.Word(0, 300, "ok"), EdgeTts.Word(250, 300, "?!")))
        assertTrue(tl.sumOf { it.second } >= 550)
        assertTrue(tl.all { it.second > 0 })
    }
}
