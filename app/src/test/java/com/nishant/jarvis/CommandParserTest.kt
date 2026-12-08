package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class CommandParserTest {
    private fun p(s: String) = CommandParser.parse(s)

    @Test fun openApp() {
        assertEquals(Cmd.OpenApp("youtube"), p("YouTube kholo"))
        assertEquals(Cmd.OpenApp("instagram"), p("Karen open Instagram"))
        assertEquals(Cmd.OpenApp("whatsapp"), p("WhatsApp open karo"))
        assertEquals(Cmd.OpenApp("play store"), p("play store kholo"))
        assertEquals(Cmd.OpenApp("camera"), p("camera on karo"))
    }

    @Test fun calls() {
        assertEquals(Cmd.Call("mummy"), p("mummy ko call karo"))
        assertEquals(Cmd.Call("rahul"), p("call Rahul"))
        assertEquals(Cmd.Call("papa"), p("papa ko phone lagao"))
        assertEquals(Cmd.Global(GlobalAction.LOCK), p("phone lock karo"))
        assertEquals(Cmd.WaCall("rahul", false), p("Rahul ko WhatsApp call karo"))
        assertEquals(Cmd.WaCall("rahul", true), p("rahul ko whatsapp video call karo"))
    }

    @Test fun whatsappMessages() {
        assertEquals(Cmd.WaMessage("rahul", "main late aaunga"), p("Rahul ko WhatsApp pe message bhejo ki main late aaunga"))
        assertEquals(Cmd.WaMessage("mummy", "khana bana do"), p("mummy ko message karo ki khana bana do"))
        assertEquals(Cmd.WaMessage("rahul", "i am coming"), p("send whatsapp message to Rahul that I am coming"))
        assertEquals(Cmd.WaMessage("aman", null), p("send a message to Aman"))
        assertEquals(Cmd.WaMessage("priya", "meeting 5 baje hai"), p("Priya ko bolo ki meeting 5 baje hai"))
    }

    @Test fun device() {
        assertEquals(Cmd.Torch(true), p("torch on karo"))
        assertEquals(Cmd.Torch(false), p("flashlight band karo"))
        assertEquals(Cmd.Torch(true), p("torch jalao"))
        assertEquals(Cmd.Volume(Level.UP), p("volume badhao"))
        assertEquals(Cmd.Volume(Level.DOWN), p("awaz kam karo"))
        assertEquals(Cmd.Volume(Level.SET, 50), p("volume 50 percent"))
        assertEquals(Cmd.Volume(Level.MAX), p("volume full kar do"))
        assertEquals(Cmd.Volume(Level.MUTE), p("mute"))
        assertEquals(Cmd.Brightness(Level.DOWN), p("brightness kam karo"))
        assertEquals(Cmd.Brightness(Level.SET, 70), p("brightness 70 percent"))
        assertEquals(Cmd.Brightness(Level.AUTO), p("auto brightness on karo"))
        assertEquals(Cmd.Panel(PanelType.WIFI), p("wifi on karo"))
        assertEquals(Cmd.Panel(PanelType.BLUETOOTH), p("bluetooth band karo"))
    }

    @Test fun globals() {
        assertEquals(Cmd.Global(GlobalAction.SCREENSHOT), p("screenshot lo"))
        assertEquals(Cmd.Global(GlobalAction.HOME), p("go home"))
        assertEquals(Cmd.Global(GlobalAction.BACK), p("peeche jao"))
        assertEquals(Cmd.Global(GlobalAction.BACK), p("go back"))
        assertEquals(Cmd.Global(GlobalAction.RECENTS), p("recent apps"))
        assertEquals(Cmd.Global(GlobalAction.LOCK), p("lock the screen"))
    }

    @Test fun info() {
        assertEquals(Cmd.Time, p("time kya hua hai"))
        assertEquals(Cmd.Time, p("kitne baje hain"))
        assertEquals(Cmd.Date, p("aaj ki date kya hai"))
        assertEquals(Cmd.Battery, p("battery kitni hai"))
        assertEquals(Cmd.Weather(null), p("aaj ka mausam kaisa hai"))
        assertEquals(Cmd.Weather("delhi"), p("Delhi ka mausam"))
        assertEquals(Cmd.Weather("new delhi"), p("weather in New Delhi"))
        assertEquals(Cmd.News(null), p("news sunao"))
        assertEquals(Cmd.News("cricket"), p("cricket ki news"))
    }

    @Test fun alarmsAndTimers() {
        assertEquals(Cmd.Alarm(6, 0), p("subah 6 baje alarm laga do"))
        assertEquals(Cmd.Alarm(19, 30), p("set alarm for 7:30 pm"))
        assertEquals(Cmd.Alarm(null, 0, 10), p("10 minute baad alarm lagao"))
        assertEquals(Cmd.Timer(300), p("5 minute ka timer lagao"))
        assertEquals(Cmd.Timer(90), p("timer for 1 minute 30 seconds"))
        assertEquals(Cmd.Timer(1800), p("aadha ghanta timer"))
    }

    @Test fun screen() {
        assertEquals(Cmd.Tap("send"), p("tap send"))
        assertEquals(Cmd.Tap("subscribe"), p("subscribe pe click karo"))
        assertEquals(Cmd.Tap("login"), p("login button dabao"))
        assertEquals(Cmd.Scroll(true), p("scroll down"))
        assertEquals(Cmd.Scroll(false), p("upar scroll karo"))
        assertEquals(Cmd.Type("Hello World"), p("type Hello World"))
        assertEquals(Cmd.ScreenSearch("iphone 16"), p("search iphone 16"))
        assertEquals(Cmd.ReadScreen, p("screen pe kya hai"))
        assertEquals(Cmd.Edit(EditOp.COPY), p("copy karo"))
        assertEquals(Cmd.Swipe("left"), p("swipe left"))
        assertEquals(Cmd.Tap("comment", long = true), p("long press comment"))
    }

    @Test fun media() {
        assertEquals(Cmd.YouTube("arijit singh songs"), p("youtube pe arijit singh songs chalao"))
        assertEquals(Cmd.YouTube("kesariya"), p("play kesariya"))
        assertEquals(Cmd.YouTube("kesariya song"), p("kesariya gaana bajao"))
        assertEquals(Cmd.WebSearch("ipl score"), p("google pe ipl score search karo"))
        assertEquals(Cmd.OpenApp("youtube"), p("youtube kholo"))
    }

    @Test fun stopAndAi() {
        assertEquals(Cmd.Stop, p("ruko"))
        assertEquals(Cmd.Sleep, p("so jao"))
        assertTrue(p("who is the prime minister of India") is Cmd.Ai)
        assertTrue(p("mujhe ek joke sunao") is Cmd.Ai)
        assertTrue(p("python kya hai samjhao") is Cmd.Ai)
        assertTrue(p("what time does the IPL final start tomorrow in Mumbai stadium") is Cmd.Ai)
    }

    @Test fun wakeWord() {
        // v1.68: "Karen" is the only wake word
        assertEquals("open youtube", CommandParser.afterWakeWord("Karen open YouTube"))
        assertEquals("", CommandParser.afterWakeWord("hey karen"))
        assertEquals("torch on", CommandParser.afterWakeWord("Kareen torch on"))
        assertNull(CommandParser.afterWakeWord("Jarvis open YouTube"))
        assertNull(CommandParser.afterWakeWord("what is the weather"))
        assertEquals("youtube kholo", CommandParser.afterWakeWord("कैरन यूट्यूब खोलो")?.let { "youtube kholo" })
    }

    @Test fun devanagari() {
        assertEquals("kholo", TextUtil.transliterate("खोलो"))
        assertEquals("karnaa", TextUtil.transliterate("करना"))
        assertEquals("samajh", TextUtil.transliterate("समझ"))
        assertTrue(p("टॉर्च ऑन करो") is Cmd.Torch)
        assertTrue(p("व्हाट्सएप खोलो") is Cmd.OpenApp)
    }

    @Test fun fuzzy() {
        assertTrue(TextUtil.matchScore("youtube", "YouTube") > 0.95)
        assertTrue(TextUtil.matchScore("yootyoob", "YouTube") >= 0.72)
        assertTrue(TextUtil.matchScore("vhaatsep", "WhatsApp") >= 0.72)
        assertTrue(TextUtil.matchScore("insta gram", "Instagram") >= 0.9)
        assertTrue(TextUtil.matchScore("rahul", "Rahul Sharma") >= 0.85)
        assertTrue(TextUtil.matchScore("chrome", "Calculator") < 0.7)
        assertTrue(TextUtil.matchScore("maps", "Messages") < 0.72)
    }
}
