package com.nishant.jarvis

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import java.util.TimeZone

/** v1.39: Bhasha (30+ languages) + Connect apps — registry, switch phrases, detection, voice plan, offline command words, connectors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V139Test {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private fun res(n: String) = File("src/test/resources/v139/$n").readText()

    @Before fun setUp() {
        Prefs.init(app); AppCtx.ctx = app; LangRuntime.init(app)
        app.getSharedPreferences("jarvis_v139", Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ------------------------------------------------------------------ languages
    @Test fun registryHas30PlusRealLanguagesWithValidTags() {
        val real = Langs.REAL
        assertTrue("only ${real.size}", real.size >= 30)
        assertEquals(Langs.ALL.size, Langs.ALL.map { it.code }.toSet().size)
        for (l in real) {
            for (tag in listOf(l.speech, l.tts)) {
                val loc = Locale.forLanguageTag(tag)
                assertTrue("$tag", loc.language.isNotEmpty() && loc.country.isNotEmpty())
                assertEquals("$tag round-trip", tag, loc.toLanguageTag())
            }
            assertEquals(l.code, Locale.forLanguageTag(l.speech).language)
            assertTrue(l.name, l.ok.isNotBlank() && l.aliases.isNotEmpty() && l.native.isNotBlank())
            l.voice?.let { assertTrue("${l.code} voice $it", it.startsWith(l.speech.substringBefore('-') + "-") && it.endsWith("Neural")) }
        }
        // the ones he named in Hinglish are all there
        for (c in listOf("hi", "en", "bn", "ta", "te", "mr", "gu", "kn", "ml", "pa", "or", "ur", "as", "ne", "ar", "es", "fr", "de", "pt", "ru", "ja", "ko", "zh", "id", "tr", "it", "th", "vi"))
            assertNotNull(c, Langs.byCode(c))
        assertTrue(Langs.REAL.count { it.voice != null } >= 27)
        assertEquals(Langs.HINGLISH, Langs.fromMlKit("hi-Latn")); assertEquals("ta", Langs.fromMlKit("ta")); assertEquals("fil", Langs.fromMlKit("tl")); assertNull(Langs.fromMlKit("und"))
    }

    @Test fun switchPhrasesInManyLanguages() {
        val cases = listOf(
            "Jarvis Tamil mein baat karo" to "ta", "tamil me bolo" to "ta", "speak in Spanish" to "es", "Jarvis talk in french" to "fr",
            "हिंदी में बोलो" to "hi", "हिन्दी में बात करो" to "hi", "habla español" to "es", "háblame en español" to "es", "parle français" to "fr",
            "sprich deutsch" to "de", "fale em português" to "pt", "parla italiano" to "it", "говори по-русски" to "ru", "日本語で話して" to "ja",
            "한국어로 말해" to "ko", "说中文" to "zh", "தமிழில் பேசு" to "ta", "తెలుగులో మాట్లాడు" to "te", "বাংলায় কথা বলো" to "bn", "मराठीत बोल" to "mr",
            "ગુજરાતીમાં બોલો" to "gu", "ಕನ್ನಡದಲ್ಲಿ ಮಾತನಾಡು" to "kn", "മലയാളത്തിൽ സംസാരിക്കൂ" to "ml", "ਪੰਜਾਬੀ ਵਿੱਚ ਬੋਲੋ" to "pa", "اردو میں بات کرو" to "ur",
            "تكلم بالعربية" to "ar", "türkçe konuş" to "tr", "nói tiếng việt" to "vi", "พูดภาษาไทย" to "th", "bicara bahasa indonesia" to "id",
            "Bengali mein jawab do" to "bn", "switch to Japanese" to "ja", "language Marathi karo" to "mr", "auto language" to Langs.AUTO,
            "kisi bhi bhasha mein baat karo" to Langs.AUTO, "wapas Hinglish mein baat karo" to Langs.HINGLISH, "english mein bolo" to "en", "Punjabi mein baat kar" to "pa")
        val bad = cases.filter { (t, c) -> LangSwitch.parse(t)?.code != c }.map { "${it.first} → ${LangSwitch.parse(it.first)?.code}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        val no = listOf("Hindi gaana bajao", "Hindi mein gaana chalao", "Tamil mein translate karo good morning", "Rahul ko Tamil mein bol hello", "spanish news batao",
            "torch on karo", "kya haal hai", "English movie dikhao", "Japanese food kahan milega", "mere samne kya hai", "normal mode", "Hindi ka matlab kya hai", "English ka word bol", "Spanish seekhna hai bolo kaise")
        val wrong = no.filter { LangSwitch.parse(it) != null }; assertTrue(wrong.joinToString(), wrong.isEmpty())
        assertTrue(LangSwitch.isQuery("kitni bhasha aati hai")); assertTrue(LangSwitch.isQuery("which languages supported")); assertFalse(LangSwitch.isQuery("Tamil mein baat karo"))
    }

    @Test fun detectsScriptsAndWords() {
        val cases = listOf("வணக்கம் எப்படி இருக்கிறீர்கள்" to "ta", "నమస్కారం ఎలా ఉన్నారు" to "te", "আপনি কেমন আছেন" to "bn", "આજે હવામાન કેવું છે" to "gu",
            "ನೀವು ಹೇಗಿದ್ದೀರಿ" to "kn", "സുഖമാണോ" to "ml", "ਤੁਸੀਂ ਕਿਵੇਂ ਹੋ" to "pa", "ଆପଣ କେମିତି ଅଛନ୍ତି" to "or", "আপুনি কেনে আছে? মই ভাল আছোঁ, ধন্যবাদ ৰাতি" to "as",
            "آپ کیسے ہیں؟ میں ٹھیک ہوں" to "ur", "كيف حالك اليوم" to "ar", "حال شما چطور است" to "fa", "お元気ですか" to "ja", "你好，今天天气怎么样" to "zh", "안녕하세요 잘 지내요" to "ko",
            "สวัสดีครับ" to "th", "Привет как дела" to "ru", "Привіт, як справи? Їжа є" to "uk", "मला आज काय करायचं आहे" to "mr", "मुझे क्या करना है" to "hi",
            "तपाईं कस्तो हुनुहुन्छ? मलाई ठीक छ" to "ne", "¿Qué tiempo hace hoy?" to "es", "hola como estas necesito ayuda" to "es", "bonjour comment vous allez" to "fr",
            "Wie spät ist es und was ist das" to "de", "você está bem? obrigado" to "pt", "ciao come stai oggi" to "it", "Merhaba nasılsın" to "tr", "Xin chào, bạn khỏe không" to "vi",
            "apa kabar, terima kasih" to "id", "bhai kya haal hai aaj" to Langs.HINGLISH, "what is the weather today" to "en")
        val bad = cases.filter { (t, c) -> LangDetect.detect(t).code != c }.map { "${it.first} → ${LangDetect.detect(it.first).code}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun replyLanguagePolicyAndGeminiLine() {
        assertEquals("ta", LangPolicy.effective("ta", LangDetect.detect("bhai kya haal"), null))
        assertEquals("es", LangPolicy.effective(Langs.AUTO, LangDetect.detect("hola como estas necesito ayuda"), null))
        assertEquals("ja", LangPolicy.effective(Langs.AUTO, LangDetect.Guess(Langs.HINGLISH, false), "ja"))
        assertEquals(Langs.HINGLISH, LangPolicy.effective(Langs.AUTO, LangDetect.detect("bhai kya haal hai"), "ja"))
        assertTrue(LangPolicy.instruction("ta", "ta")!!.contains("Tamil (தமிழ்)"))
        assertTrue(LangPolicy.instruction("hi", "hi")!!.contains("Devanagari"))
        assertTrue(LangPolicy.instruction(Langs.HINGLISH, Langs.AUTO)!!.contains("same language"))
        assertNull(LangPolicy.instruction(Langs.HINGLISH, Langs.HINGLISH))
        // runtime: Hinglish default = old behaviour untouched
        assertEquals(Langs.HINGLISH, LangRuntime.mode); assertNull(LangRuntime.instruction()); assertFalse(LangRuntime.active())
        LangRuntime.switchTo("es"); assertEquals("es-ES", LangRuntime.speechTag()); assertTrue(LangRuntime.instruction()!!.contains("Spanish"))
        assertEquals("es", LangRuntime.speakLang("Claro, la linterna está encendida y el clima es bueno")?.code)
        assertNull("Hinglish confirmations keep the Hinglish voice", LangRuntime.speakLang("Torch on kar diya bhai, aur kuch?"))
        assertNotNull(LangRuntime.recognizerMissing()); assertEquals("en-IN", LangRuntime.speechTag())
        LangRuntime.switchTo(Langs.HINGLISH); assertEquals(Prefs.speechLang, LangRuntime.speechTag())
    }

    @Test fun voicePlanFallsBackHonestly() {
        val has = { _: String -> true }; val none = { _: String -> false }
        LangPolicy.speak("ta", "boss:ava", true, none).let { assertEquals(LangPolicy.Engine.NATURAL, it.engine); assertEquals("ta-IN-ValluvarNeural", it.voice) }
        LangPolicy.speak("ta", "boss:ava", false, has).let { assertEquals(LangPolicy.Engine.PHONE, it.engine); assertEquals("ta-IN", it.locale) }
        LangPolicy.speak("ta", "boss:ava", false, none).let { assertEquals(LangPolicy.Engine.NONE, it.engine); assertTrue(it.note!!.contains("download")) }
        LangPolicy.speak("pa", "boss:ava", true, has).let { assertEquals(LangPolicy.Engine.PHONE, it.engine); assertEquals("pa-IN", it.locale) }
        LangPolicy.speak("pa", "boss:ava", true, none).let { assertEquals(LangPolicy.Engine.NONE, it.engine); assertTrue(it.note!!.contains("Punjabi")) }
        LangPolicy.speak("as", "boss:ava", true) { it == "bn-IN" }.let { assertEquals("bn-IN", it.locale); assertNotNull(it.note) }
        LangPolicy.speak("hi", "en-GB-RyanNeural", true, has).let { assertEquals("hi-IN-MadhurNeural", it.voice) }
        LangPolicy.speak(Langs.HINGLISH, "boss:ava", true, has).let { assertEquals("boss:ava", it.voice) }
    }

    @Test fun coreCommandsInOtherLanguagesRouteAfterTranslation() {
        val cases = listOf(
            "enciende la linterna" to Cmd.Torch::class, "Taschenlampe aus" to Cmd.Torch::class, "டார்ச் ஆன் செய்" to Cmd.Torch::class, "টর্চ বন্ধ করো" to Cmd.Torch::class,
            "ouvre WhatsApp" to Cmd.OpenApp::class, "YouTube を開いて" to Cmd.OpenApp::class, "abre Instagram" to Cmd.OpenApp::class, "WhatsApp திற" to Cmd.OpenApp::class,
            "llama a Rahul" to Cmd.Call::class, "Rahul కి కాల్ చెయ్యి" to Cmd.Call::class,
            "que horas são" to Cmd.Time::class, "何時ですか" to Cmd.Time::class, "batería" to Cmd.Battery::class,
            "pon una alarma a las 6:30" to Cmd.Alarm::class, "알람 7시" to Cmd.Alarm::class, "baja el volumen" to Cmd.Volume::class, "monte le volume" to Cmd.Volume::class)
        val bad = cases.mapNotNull { (t, k) -> val h = LangCmd.toHinglish(t); val c = h?.let { CommandParser.parse(it) }; if (c != null && k.isInstance(c)) null else "$t → $h → $c" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertEquals(false, (CommandParser.parse(LangCmd.toHinglish("Taschenlampe aus")!!) as Cmd.Torch).on)
        assertEquals(true, (CommandParser.parse(LangCmd.toHinglish("enciende la linterna")!!) as Cmd.Torch).on)
        assertEquals("mere samne kya hai", LangCmd.toHinglish("আমার সামনে কী আছে"))
        assertEquals("mere samne kya hai", LangCmd.toHinglish("qu'est-ce qu'il y a devant moi"))
        assertNotNull(CameraVisionParser.parse("mere samne kya hai"))
        assertEquals("screen par kya hai", LangCmd.toHinglish("¿Qué hay en la pantalla?"))
        assertEquals("screen par kya hai", LangCmd.toHinglish("திரையில் என்ன இருக்கிறது"))
        assertNotNull(ScreenReadParser.parse("screen par kya hai"))
        assertEquals("wallpaper badlo", LangCmd.toHinglish("cambia el fondo de pantalla"))
        for (t in listOf("¿Cuál es la capital de Francia?", "escribe un poema sobre la lluvia", "explique la photosynthèse", "pintar una casa")) assertNull(t, LangCmd.toHinglish(t))
        assertEquals("Rahul ko call karo", LangTranslate.clean("\"Rahul ko call karo\"")); assertNull(LangTranslate.clean("CHAT")); assertNull(LangTranslate.clean(""))
        // the Gemini path is never used for Hinglish / Hindi / English
        assertEquals("torch on karo", LangRuntime.route("torch on karo", Langs.HINGLISH))
        assertEquals("torch on karo", LangRuntime.route("enciende la linterna", "es"))
    }

    // ------------------------------------------------------------------ connectors
    @Test fun connectorRegistryAndHonestStatus() {
        val ids = Connectors.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (id in listOf("whatsapp", "drive", "calendar", "contacts", "gmail", "youtube", "instagram", "canva", "telegram", "spotify", "maps", "chrome", "google_login")) assertTrue(id, id in ids)
        val none = Connectors.Env()
        assertEquals(Connectors.Status.NOT_CONNECTED, Connectors.status(Connectors.byId("whatsapp")!!, none).status)
        val waOnly = Connectors.Env(installed = setOf("com.whatsapp"), linked = setOf("whatsapp"))
        Connectors.status(Connectors.byId("whatsapp")!!, waOnly).let { assertEquals(Connectors.Status.CONNECTED, it.status); assertTrue(Connectors.Need.NOTIF in it.missing) }
        assertEquals(Connectors.Status.NEEDS_SETUP, Connectors.status(Connectors.byId("whatsapp")!!, Connectors.Env(linked = setOf("whatsapp"))).status)
        assertEquals(Connectors.Status.NEEDS_SETUP, Connectors.status(Connectors.byId("calendar")!!, Connectors.Env(linked = setOf("calendar"))).status)
        assertEquals(Connectors.Status.CONNECTED, Connectors.status(Connectors.byId("calendar")!!, Connectors.Env(linked = setOf("calendar"), calendarPerm = true)).status)
        assertEquals(Connectors.Status.ADVANCED, Connectors.status(Connectors.byId("google_login")!!, Connectors.Env(linked = setOf("google_login"))).status)
        val s = Connectors.summary(Connectors.Env(installed = setOf("com.whatsapp", "com.canva.editor"), linked = setOf("whatsapp", "canva", "youtube"), channels = 2,
            autopilot = mapOf("youtube" to "Phone to Code (@phonetocode)")), listOf("Swiggy"))   // v1.60.1: YouTube's status = the Autopilot login
        assertTrue(s, s.contains("WhatsApp") && s.contains("Canva") && s.contains("YouTube") && s.contains("Swiggy"))
        // default: his two channels, YouTube linked
        assertEquals(listOf("@phonetocode", "@phone2codee"), ConnectStore.channels(app).map { it.first })
        assertTrue("youtube" in ConnectStore.linked(app))
    }

    @Test fun connectorVoiceRouting() {
        val cases: List<Pair<String, (ConnectParser.Ask?) -> Boolean>> = listOf(
            "WhatsApp connect karo" to { a -> a == ConnectParser.Ask.Connect("whatsapp") }, "Drive connect karo" to { a -> a == ConnectParser.Ask.Connect("drive") },
            "Jarvis google drive jodo" to { a -> a == ConnectParser.Ask.Connect("drive") }, "connect my canva" to { a -> a == ConnectParser.Ask.Connect("canva") },
            "calendar connect kar do" to { a -> a == ConnectParser.Ask.Connect("calendar") }, "Instagram link karo" to { a -> a == ConnectParser.Ask.Connect("instagram") },
            "Drive disconnect karo" to { a -> a == ConnectParser.Ask.Disconnect("drive") }, "WhatsApp ka connection hatao" to { a -> a == ConnectParser.Ask.Disconnect("whatsapp") },
            "kaunse apps connected hain" to { a -> a == ConnectParser.Ask.ListConnected }, "konse tools connected hai" to { a -> a == ConnectParser.Ask.ListConnected },
            "connect apps kholo" to { a -> a == ConnectParser.Ask.OpenHub }, "connections dikhao" to { a -> a == ConnectParser.Ask.OpenHub },
            "WhatsApp pe kya aaya" to { a -> a == ConnectParser.Ask.ReadNotifs("whatsapp") }, "whatsapp ke naye messages padho" to { a -> a == ConnectParser.Ask.ReadNotifs("whatsapp") },
            "Gmail pe kya aaya" to { a -> a == ConnectParser.Ask.ReadNotifs("gmail") }, "naye email sunao" to { a -> a == ConnectParser.Ask.ReadNotifs("gmail") },
            "Drive mein meri video save kar" to { a -> a == ConnectParser.Ask.DriveSave("video") }, "ye poster drive pe daal do" to { a -> a == ConnectParser.Ask.DriveSave("poster") },
            "Drive se notes.pdf khol" to { a -> (a as? ConnectParser.Ask.DriveOpen)?.name == "notes.pdf" }, "drive mein kya hai" to { a -> a == ConnectParser.Ask.DriveList },
            "drive ki files dikhao" to { a -> a == ConnectParser.Ask.DriveList },
            "kal ka schedule batao" to { a -> a == ConnectParser.Ask.CalDay(1, "Kal") }, "aaj ka schedule kya hai" to { a -> a == ConnectParser.Ask.CalDay(0, "Aaj") },
            "parso ki meetings batao" to { a -> a == ConnectParser.Ask.CalDay(2, "Parso") },
            "meeting add karo 5 baje" to { a -> a == ConnectParser.Ask.CalAdd("Meeting", 0, 17, 0) }, "kal subah 9 baje dentist calendar mein daal do" to { a -> a == ConnectParser.Ask.CalAdd("Dentist", 1, 9, 0) },
            "kal shaam 6:30 baje gym schedule karo" to { a -> a == ConnectParser.Ask.CalAdd("Gym", 1, 18, 30) },
            "mera latest video kaunsa hai" to { a -> a == ConnectParser.Ask.YtLatest(null) }, "phone 2 code ka latest video batao" to { a -> a == ConnectParser.Ask.YtLatest("@phone2codee") },
            "mere channel pe naya video kya aaya" to { a -> a is ConnectParser.Ask.YtLatest }, "channel add karo @mrbeast" to { a -> a == ConnectParser.Ask.YtAdd("@mrbeast") },
            "YouTube studio kholo" to { a -> a == ConnectParser.Ask.YtStudio },
            "Rahul ko mail likho ki main kal aaunga" to { a -> a == ConnectParser.Ask.MailCompose("rahul", "main kal aaunga") },
            "ye poster canva mein bhej" to { a -> a == ConnectParser.Ask.ShareTo("canva", "poster", false) }, "photo insta story pe daal" to { a -> a == ConnectParser.Ask.ShareTo("instagram", "photo", true) },
            "spotify pe arijit singh chalao" to { a -> a == ConnectParser.Ask.Play("spotify", "arijit singh") }, "maps pe india gate dikhao" to { a -> a == ConnectParser.Ask.Play("maps", "india gate") })
        assertTrue(cases.size >= 30)
        val bad = cases.filter { (t, ok) -> !ok(ConnectParser.parse(t)) }.map { "${it.first} → ${ConnectParser.parse(it.first)}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        val neg = listOf("WhatsApp kholo", "Rahul ko WhatsApp pe bol main 5 min mein aa raha", "Rahul ko WhatsApp pe photo bhejo", "kal ka mausam batao", "YouTube pe gaana chalao",
            "Instagram kholo", "screen par kya hai", "mere samne kya hai", "torch on karo", "wifi connect karo", "bluetooth connect karo", "latest news batao",
            "video edit karo", "alarm 5 baje lagao", "kya haal hai", "drive karna seekhna hai", "Tamil mein baat karo", "video upload calendar dikhao", "mummy ko call karo", "Gmail kholo")
        val wrong = neg.filter { ConnectParser.parse(it) != null }.map { "$it → ${ConnectParser.parse(it)}" }; assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
        // the old parser still owns these
        assertEquals(Cmd.WaMessage("rahul", "main 5 min mein aa raha"), CommandParser.parse("Rahul ko WhatsApp pe bol main 5 min mein aa raha"))
        assertTrue(CommandParser.parse("WhatsApp kholo") is Cmd.OpenApp)
    }

    @Test fun youtubeRssAndChannelPageParsers() {
        val f = YtFeed.parse(res("rss_sample.xml"))!!
        assertEquals("Marques Brownlee", f.channel); assertEquals(3, f.videos.size)
        f.videos.forEach { assertEquals(11, it.id.length); assertTrue(it.title.isNotBlank()); assertNotNull(it.views); assertTrue(it.url.contains(it.id)) }
        assertTrue(f.videos.zipWithNext().all { (a, b) -> a.published >= b.published })
        assertTrue(YtFeed.speak(f, System.currentTimeMillis()).startsWith("Marques Brownlee ka latest video"))
        assertNull(YtFeed.parse("<html>Error 404</html>"))
        // his channels' public pages (real, fetched on the box Oct 31)
        val v = YtPage.videos(res("yt_videos_phonetocode.html")); val s = YtPage.shorts(res("yt_shorts_phonetocode.html"))
        assertEquals(3, v.size); assertEquals(3, s.size)
        assertEquals("Phone to Code", YtPage.channelName(res("yt_videos_phonetocode.html")))
        v.forEach { assertEquals(11, it.id.length); assertTrue(it.title.isNotBlank()); assertTrue(it.agoText.endsWith(" ago")) }
        s.forEach { assertTrue(it.short); assertNotNull(it.views) }
        val feed = YtPage.feed(res("yt_videos_phonetocode.html"), res("yt_shorts_phonetocode.html"), "@phonetocode", "UC_VAy1AI0ZtfJWnBjvOgbKA")!!
        val line = YtFeed.speak(feed, System.currentTimeMillis())
        assertTrue(line, line.startsWith("Phone to Code ka latest video: \"") && line.contains("Latest short") && !line.contains("#"))
        assertTrue(YtPage.shorts(res("yt_shorts_phone2codee.html")).isNotEmpty())
        assertEquals(1200L, YtPage.parseViews("1.2K views")); assertEquals(3456L, YtPage.parseViews("3,456 views")); assertEquals("2 hafte pehle", YtPage.agoHinglish("2 weeks ago"))
        // channel id resolving
        assertEquals(YtFeed.Ref.Page("https://www.youtube.com/@phonetocode"), YtFeed.ref("@phonetocode"))
        assertEquals(YtFeed.Ref.Page("https://www.youtube.com/@phone2codee"), YtFeed.ref("https://youtube.com/@phone2codee"))
        assertEquals(YtFeed.Ref.Id("UC_VAy1AI0ZtfJWnBjvOgbKA"), YtFeed.ref("https://www.youtube.com/channel/UC_VAy1AI0ZtfJWnBjvOgbKA"))
        val page = "<link rel=\"canonical\" href=\"https://www.youtube.com/channel/UC_VAy1AI0ZtfJWnBjvOgbKA\"> ... \"channelId\":\"UCBJycsmduvYEL83R_U4JriQ\""
        assertEquals("UC_VAy1AI0ZtfJWnBjvOgbKA", YtFeed.channelIdFromPage(page))
        assertEquals("UChbjZFBAr3rAnr4wBlA2QbQ", YtFeed.channelIdFromPage("{\"externalId\":\"UChbjZFBAr3rAnr4wBlA2QbQ\"}"))
        assertEquals("https://www.youtube.com/feeds/videos.xml?channel_id=UC_VAy1AI0ZtfJWnBjvOgbKA", YtFeed.feedUrl("UC_VAy1AI0ZtfJWnBjvOgbKA"))
    }

    @Test fun youtubeFallsBackToChannelPageWhenRssFails() {
        ConnectHub.fetchText = { url -> when {
            url.contains("feeds/videos.xml") -> throw NetError(404, "rss 404")
            url.endsWith("/videos") -> res("yt_videos_phonetocode.html")
            url.endsWith("/shorts") -> res("yt_shorts_phonetocode.html")
            else -> "" } }
        try {
            val f = ConnectHub.ytFeed("@phonetocode", "UC_VAy1AI0ZtfJWnBjvOgbKA")!!
            assertEquals("Phone to Code", f.channel); assertTrue(f.videos.size >= 6)
            assertTrue(ConnectHub.ytLatest(app, "@phonetocode").startsWith("Phone to Code ka latest video"))
        } finally { ConnectHub.fetchText = { url -> Net.getUa(url, "Mozilla/5.0") } }
    }

    @Test fun driveFolderPersistenceAndMatching() {
        val f = FolderLink.Saved("content://com.google.android.apps.docs.storage/tree/acc%3D1%3Bdoc%3Dencoded%3Dabc", "JARVIS", "com.google.android.apps.docs.storage")
        assertEquals(f, FolderLink.decode(FolderLink.encode(f))); assertNull(FolderLink.decode("garbage")); assertNull(FolderLink.decode(null))
        assertTrue(FolderLink.isDrive(f.provider)); assertFalse(FolderLink.isDrive("com.android.externalstorage.documents"))
        ConnectStore.setFolder(app, f); assertEquals(f, ConnectStore.folder(app)); ConnectStore.setFolder(app, null); assertNull(ConnectStore.folder(app))
        val names = listOf("notes.pdf", "Resume 2026.docx", "JARVIS_20261031_0700.mp4", "class notes physics.pdf", "poster.png")
        assertEquals("notes.pdf", FolderLink.match("notes.pdf", names)); assertEquals("notes.pdf", FolderLink.match("notes pdf", names))
        assertEquals("Resume 2026.docx", FolderLink.match("resume", names)); assertEquals("class notes physics.pdf", FolderLink.match("physics notes", names)); assertNull(FolderLink.match("invoice", names))
        assertEquals("application/pdf", FolderLink.mimeFor("a.PDF")); assertEquals("video/mp4", FolderLink.mimeFor("x.mp4"))
        ConnectHub.disconnect(app, "drive"); assertFalse("drive" in ConnectStore.linked(app))
    }

    @Test fun calendarRangeAndNewEvent() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val now = 1793410800000L   // 2026-10-31 07:10 IST (Sat)
        val r = CalPlan.day(1, now, tz)
        assertEquals(24 * 3600_000L, r.end - r.begin)
        val c = java.util.Calendar.getInstance(tz).apply { timeInMillis = r.begin }
        assertEquals(0, c.get(java.util.Calendar.HOUR_OF_DAY)); assertEquals(1, c.get(java.util.Calendar.DAY_OF_MONTH)); assertEquals(java.util.Calendar.NOVEMBER, c.get(java.util.Calendar.MONTH))
        assertEquals("instances/when/${r.begin}/${r.end}", CalPlan.instancesPath(r))
        val s = CalPlan.start(0, 17, 0, now, tz); val cs = java.util.Calendar.getInstance(tz).apply { timeInMillis = s }
        assertEquals(17, cs.get(java.util.Calendar.HOUR_OF_DAY)); assertEquals(31, cs.get(java.util.Calendar.DAY_OF_MONTH))
        val early = CalPlan.start(0, 6, 0, now, tz); assertEquals(1, java.util.Calendar.getInstance(tz).apply { timeInMillis = early }.get(java.util.Calendar.DAY_OF_MONTH))   // 6 AM already passed → tomorrow
        assertEquals(17 to 0, ConnectParser.time("5 baje")); assertEquals(9 to 0, ConnectParser.time("subah 9 baje")); assertEquals(18 to 30, ConnectParser.time("shaam 6:30"))
        assertEquals(21 to 0, ConnectParser.time("9 pm")); assertEquals(11 to 0, ConnectParser.time("11 baje")); assertNull(ConnectParser.time("meeting add karo"))
        assertEquals("Dentist", ConnectParser.eventTitle("kal subah 9 baje dentist calendar mein daal do"))
        assertEquals("Kal ke calendar mein kuch nahi hai. Free ho!", CalPlan.speak("Kal", emptyList(), tz))
        val line = CalPlan.speak("Kal", listOf(CalPlan.Ev("Standup", r.begin + 10 * 3600_000L, r.begin + 11 * 3600_000L, false), CalPlan.Ev("Diwali shopping", r.begin, r.end, true)), tz)
        assertEquals("Kal 2 cheezein: poore din Diwali shopping, 10:00 AM Standup.", line)
    }

    @Test fun whatsappAndShareIntentBuilders() {
        val w = ShareSpec.waText("98765 43210", "main 5 min mein aa raha")
        assertEquals("android.intent.action.VIEW", w.action); assertEquals("com.whatsapp", w.pkg)
        assertEquals("https://api.whatsapp.com/send?phone=919876543210&text=main%205%20min%20mein%20aa%20raha", w.data)
        assertEquals("text/plain", ShareSpec.waText(null, "hi").mime)
        assertEquals("com.instagram.share.ADD_TO_STORY", ShareSpec.file("instagram", "image/jpeg", true).action)
        assertEquals("com.canva.editor", ShareSpec.file("canva", "image/jpeg", false).pkg)
        assertEquals("mailto:rahul@x.com", ShareSpec.mail("rahul@x.com", "s", "b").data); assertEquals("mailto:", ShareSpec.mail("Rahul", "s", "b").data)
        assertEquals("spotify:search:arijit+singh", ShareSpec.search("spotify", "arijit singh").data)
        // confirm before sending, unless auto-send is on for that contact
        assertTrue(ConnectStore.mustConfirm("Rahul Sharma"))
        ConnectStore.setAutoSend(app, setOf("Mummy")); assertFalse(ConnectStore.mustConfirm("mummy")); assertTrue(ConnectStore.mustConfirm("Rahul"))
        ConnectStore.waConfirm = false; assertFalse(ConnectStore.mustConfirm("Rahul")); ConnectStore.waConfirm = true
    }
}
