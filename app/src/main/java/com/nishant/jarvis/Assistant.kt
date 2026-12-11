package com.nishant.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executors

enum class JState { IDLE, WAKE, LISTENING, THINKING, SPEAKING }

data class LogEntry(val who: String, val text: String, val time: Long = System.currentTimeMillis())

/**
 * The brain: owns speech recognition (wake loop + command), TTS, the command log and state.
 * All public methods must be called on the main thread (use [post] otherwise).
 */
object Assistant {
    private const val TAG = "Karen"
    lateinit var app: Context
        private set
    val main = Handler(Looper.getMainLooper())
    val io = Executors.newFixedThreadPool(3)

    // ---- observable state
    var state = JState.IDLE
        private set
    var rms = 0f
        private set
    var partial = ""
        private set
    val log = ArrayList<LogEntry>()
    private val stateListeners = LinkedHashSet<(JState) -> Unit>()
    private val logListeners = LinkedHashSet<(LogEntry) -> Unit>()
    private val partialListeners = LinkedHashSet<(String) -> Unit>()

    fun onState(l: (JState) -> Unit) { stateListeners.add(l) }
    fun offState(l: (JState) -> Unit) { stateListeners.remove(l) }
    fun onLog(l: (LogEntry) -> Unit) { logListeners.add(l) }
    fun offLog(l: (LogEntry) -> Unit) { logListeners.remove(l) }
    fun onPartial(l: (String) -> Unit) { partialListeners.add(l) }
    fun offPartial(l: (String) -> Unit) { partialListeners.remove(l) }

    /** v1.22: a custom AI is waiting on Gemini (keeps the voice-chat loop in "thinking", not "idle"). */
    fun markThinking() { main.post { setState(JState.THINKING) } }

    private fun setState(s: JState) {
        if (state == s) return
        val was = state
        state = s
        if (was == JState.SPEAKING && lipId != null) lipStop()
        if (s != JState.LISTENING && s != JState.WAKE) rms = 0f
        try { when (BtEarbudRoute.wantsRoute(s)) { true -> BtEarbudRoute.apply(app); false -> BtEarbudRoute.release(app); null -> {} } } catch (e: Throwable) { Err.log("Assistant", e) }   // v2.2 earbuds mic while listening
        try { IshaGlowOverlay.onState(app, s) } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.66: ISHA's purple edge glow (only ISHA, only while active)
        stateListeners.toList().forEach { it(s) }
    }

    fun addLog(who: String, text: String) {
        val e = LogEntry(who, text)
        try { HfNotif.onLog(who, text) } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.45: a command typed from the notification gets its answer there
        try { KarenWidgetSession.onLog(who, text) } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.72: a widget command's answer goes back into the widget
        main.post {
            log.add(e)
            while (log.size > 150) log.removeAt(0)
            logListeners.toList().forEach { it(e) }
        }
    }

    private fun setPartial(p: String) {
        partial = p
        partialListeners.toList().forEach { it(p) }
    }

    // ---- service / wake
    var serviceActive = false
    private var wakePaused = false

    fun init(ctx: Context) {
        app = ctx.applicationContext
        initTts()
        restoreVolume()
    }

    fun post(r: () -> Unit) { main.post(r) }

    // =============================== TTS ===============================
    private var tts: TextToSpeech? = null
    var ttsReady = false
        private set
    private val utteranceDone = HashMap<String, () -> Unit>()
    private var utteranceSeq = 0
    private var voiceHi: Voice? = null
    private var voiceMain: Voice? = null

    fun initTts() {
        ttsReady = false
        try { tts?.shutdown() } catch (e: Exception) { Err.log("Assistant", e) }
        val engine = Prefs.ttsEngine
        val listener = TextToSpeech.OnInitListener { status ->
            main.post {
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true
                    configureVoices()
                } else {
                    addLog("SYS", "Text-to-speech start nahi hua. Settings > General management > Text-to-speech check karo.")
                }
            }
        }
        tts = if (engine.isNotBlank()) TextToSpeech(app, listener, engine) else TextToSpeech(app, listener)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { main.post { setState(JState.SPEAKING); lipStart(utteranceId); replyGate.ttsStart(); trace("4 TTS start", "phone voice · $utteranceId") } }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) { main.post { lipRange(utteranceId, start, end) } }
            override fun onDone(utteranceId: String?) { main.post { finishUtterance(utteranceId) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post { trace("⚠ TTS error", "phone voice error · $utteranceId"); finishUtterance(utteranceId) } }
            override fun onError(utteranceId: String?, errorCode: Int) { main.post { trace("⚠ TTS error", "phone voice error $errorCode · $utteranceId"); finishUtterance(utteranceId) } }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { main.post { finishUtterance(utteranceId) } }
        })
    }

    fun engines(): List<Pair<String, String>> = try {
        tts?.engines?.map { it.name to it.label } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    fun allVoices(): List<Voice> = try {
        tts?.voices?.filter {
            val l = it.locale
            (l.language == "hi" || l.language == "en") && !it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }?.sortedWith(compareBy({ voiceRank(it) }, { it.name })) ?: emptyList()
    } catch (_: Exception) { emptyList() }

    private fun voiceRank(v: Voice): Int {
        val l = v.locale
        return when {
            l.language == "en" && l.country == "IN" -> 0
            l.language == "hi" -> 1
            l.language == "en" && l.country == "GB" -> 2
            else -> 3
        }
    }

    /** Heuristic: is this a male voice? (engines don't expose gender) */
    fun looksMale(v: Voice): Boolean {
        val n = v.name.lowercase(Locale.ROOT)
        if (n.contains("female")) return false
        if (n.contains("male")) return true
        if (Regex("-x-(end|ene|hid|hie|rjs|gbd|gbb|iol|iom|tpd|tpc|sfg)").containsMatchIn(n)) return true
        if (Regex("smtm\\d").containsMatchIn(n)) return true // Samsung TTS male voices
        return false
    }

    private fun configureVoices() {
        val t = tts ?: return
        val voices = allVoices()
        val chosen = voices.firstOrNull { it.name == Prefs.voiceName }
        val wantHindi = Prefs.replyStyle == "hindi"
        fun pick(lang: String, country: String?): Voice? {
            val c = voices.filter { it.locale.language == lang && (country == null || it.locale.country == country) }
            val online = NaturalVoice.online(app)
            // v1.3: best-sounding first: very-high quality (Google neural/network voices) > male > works offline
            return c.maxByOrNull { voiceScore(it, online) }
        }
        voiceHi = pick("hi", null)
        voiceMain = chosen ?: if (wantHindi) (voiceHi ?: pick("en", "IN")) else (pick("en", "IN") ?: voiceHi ?: pick("en", "GB"))
        try {
            if (voiceMain != null) t.voice = voiceMain else t.language = Locale("en", "IN")
        } catch (_: Exception) { t.language = Locale.getDefault() }
        t.setSpeechRate(Prefs.speechRate)
        t.setPitch(Prefs.pitch)
    }

    /** v1.3: ranks phone voices; very-high-quality (neural) and male voices win, network voices only when online. */
    fun voiceScore(v: Voice, online: Boolean): Int {
        var s = 0
        s += when {
            v.quality >= Voice.QUALITY_VERY_HIGH -> 40
            v.quality >= Voice.QUALITY_HIGH -> 20
            v.quality >= Voice.QUALITY_NORMAL -> 10
            else -> 0
        }
        if (looksMale(v)) s += 25
        s += if (!v.isNetworkConnectionRequired) 8 else if (online) 5 else -60
        if (v.locale.language == "hi" || v.locale.country == "IN") s += 6
        return s
    }

    fun reloadVoice() { main.post { configureVoices() } }

    // =============================== v1.2 lip sync ===============================
    /** The 3D face (when shown) listens here. All calls arrive on the main thread. */
    interface Lips {
        fun lipStart()
        fun lipWords(json: String, replace: Boolean)
        fun lipStop()
    }
    var lips: Lips? = null
    /** v1.2: MainActivity (when alive) switches orb <-> face; Prefs.faceMode is the remembered value. */
    var faceModeListener: ((Boolean) -> Unit)? = null
    private val utteranceText = HashMap<String, String>()
    private var lipId: String? = null
    private var lipRangeSeen = false

    private fun lipStart(id: String?) {
        if (id == null) return
        lipId = id; lipRangeSeen = false
        lips?.lipStart()
        // Fallback: engines that never send onRangeStart get a timeline estimated from the text and speech rate.
        main.postDelayed({
            if (lipId == id && !lipRangeSeen && utteranceDone.containsKey(id)) {
                val text = utteranceText[id] ?: return@postDelayed
                lips?.lipWords(LipSync.toJson(LipSync.textTimeline(text, Prefs.speechRate)), true)
            }
        }, 320)
    }

    private fun lipRange(id: String?, start: Int, end: Int) {
        if (id == null || id != lipId) return
        val text = utteranceText[id] ?: return
        val a = start.coerceIn(0, text.length); val b = end.coerceIn(a, text.length)
        val chunk = text.substring(a, b).trim()
        if (chunk.isEmpty()) return
        lipRangeSeen = true
        val seq = if (chunk.contains(' ')) LipSync.textTimeline(chunk, Prefs.speechRate)
                  else LipSync.wordTimeline(chunk, LipSync.wordMs(chunk, Prefs.speechRate))
        lips?.lipWords(LipSync.toJson(seq), true)
    }

    private fun lipStop() {
        lipId = null
        lips?.lipStop()
    }

    /** v1.57.1 ROOT CAUSE fix: speech was CUT (mic tap, HUD closed, stop, typed in the overlay, new listen) and nothing is left
     *  to speak. The phone voice reported every cut through onStop → [finishUtterance]; a cut Gemini line reports nothing, so
     *  the echo guard kept "JARVIS is still speaking" for ever and dropped every "Jarvis" / command as its own echo (mic on,
     *  sunta nahi). Same bookkeeping as a finished line: echo clock ends now, audio focus released. */
    private fun speechCut(why: String) {
        if (utteranceDone.isNotEmpty()) return
        val now = System.currentTimeMillis()
        if (wakeMachine.speaking) { wakeMachine.onSpeakEnd(now); trace("5 TTS cut", "$why → awaaz band, mic ab sun sakta hai") }
        lastOwnSoundAt = now
        abandonFocus()
    }

    private fun finishUtterance(id: String?) {
        if (id != null && utteranceDone.containsKey(id)) trace("5 TTS done", "$id khatam" + (if (utteranceDone.size <= 1) " → wake loop ${MicHandoff.RESUME_AFTER_MS} ms baad" else ""))
        if (utteranceDone.size <= 1) BargeIn.disarm()
        if (utteranceDone.size <= 1) replyGate.ttsEnd()   // v1.49.2: the reply finished speaking — only now may the wake loop come back
        id?.let { utteranceText.remove(it) }
        if (id == null || id == lipId) lipStop()
        val cb = id?.let { utteranceDone.remove(it) }
        id?.let { geminiActive.remove(it); GeminiVoice.release(it) }   // v1.57: the Gemini queue may start its next line
        lastOwnSoundAt = System.currentTimeMillis()
        if (utteranceDone.isEmpty()) wakeMachine.onSpeakEnd(System.currentTimeMillis())
        if (utteranceDone.isEmpty() && state == JState.SPEAKING) setState(JState.IDLE)
        abandonFocus()
        cb?.invoke()
        if (utteranceDone.isEmpty() && state == JState.IDLE && OverlaySession.awake && pendingFollowUp == null && convoHook == null) {
            // v1.50: the overlay session decides — job still running → stay awake; else follow-up listen (~7 s) → sleep
            if (wakeMachine.onReplyDone(System.currentTimeMillis()).any { it is WakeMachine.Fx.DoneTick }) flow("done")
            // v1.61.1: no own follow-up mic while a chain / team plan runs (it stalled the steps and heard the app's own sound); wake word stays on
            if (VoiceRoute.followUpAllowed(PowerPack.chainRunning)) sessionFx(OverlaySession.m.speakDone(System.currentTimeMillis()))
            else { val sfx = OverlaySession.m.speakDone(System.currentTimeMillis()); if (sfx.any { it is OverlaySession.Fx.Listen }) { trace("overlay follow-up", "chain chal raha hai → mic band, \"Karen\" bolke roko"); resumeWake() } else sessionFx(sfx) }
            return
        }
        if (utteranceDone.isEmpty() && state == JState.IDLE) {
            // v1.34: reply finished → back to sleep (default), or one follow-up command without the name when "Follow-up mode" is ON
            wakeMachine.followUp = WakeV134Prefs.followUp
            val fx = if (pendingFollowUp == null && convoHook == null) wakeMachine.onReplyDone(System.currentTimeMillis()) else emptyList()
            if (fx.any { it is WakeMachine.Fx.DoneTick }) flow("done")
            if (fx.any { it is WakeMachine.Fx.Listen } && serviceActive && VoiceRoute.followUpAllowed(PowerPack.chainRunning)) { flow("followup"); main.postDelayed({ if (state == JState.IDLE && utteranceDone.isEmpty()) listenNow(withChirp = false, origin = "followup") }, 450) }
            else { if (fx.any { it is WakeMachine.Fx.Listen }) { wakeMachine.onTimeout(Long.MAX_VALUE); flow("sleep") }; resumeWake() }   // v1.61.1: follow-up skipped during a chain → clean sleep
        }
    }

    /** Speak and log. [then] runs after speech finishes (or immediately if TTS is unavailable). */
    /** v1.14: while a multi-step chain runs, the middle steps only log (no speech) so the steps don't talk over each other. */
    @Volatile var quiet = false

    fun say(text: String, log: Boolean = true, then: (() -> Unit)? = null) = sayImpl(text, log, then, null, null)

    /** v1.22: a custom AI speaks with its own name in the log and its own voice (VoiceCatalog id). */
    fun say(text: String, who: String?, voiceId: String?, then: (() -> Unit)? = null) = sayImpl(text, true, then, who, voiceId)

    private fun sayImpl(text: String, log: Boolean, then: (() -> Unit)?, who: String?, voiceId: String?) {
        main.post {
            if (log) addLog(who ?: Persona.name, text)
            if (replyGate.active && !replyGate.replyStarted) trace("3 reply", "\"${text.take(70)}\" · step: $routeStage")
            replyGate.reply(System.currentTimeMillis())
            if (quiet) { trace("reply chup", "chain/quiet mode — sirf likha, bola nahi"); then?.invoke(); return@post }
            // v1.39 Bhasha: a reply in Tamil/Spanish/… is spoken by that language's free neural voice, else the phone's voice for it
            val sl = try { LangRuntime.speakLang(text) } catch (_: Throwable) { null }
            val clean = TtsText.clean(text, sl == null && Prefs.replyStyle != "english")
            var natural = clean.isNotBlank() && NaturalVoice.usable(app)
            var langVoice: String? = null; var langLocale: String? = null
            if (sl != null && clean.isNotBlank()) {
                val plan = LangPolicy.speak(sl.code, voiceId ?: Masti.voiceFor(Persona.voice()), natural) { tag -> LangRuntime.phoneHas(tts, tag) }
                when (plan.engine) {
                    LangPolicy.Engine.NATURAL -> langVoice = plan.voice
                    LangPolicy.Engine.PHONE -> { natural = false; langLocale = plan.locale; plan.note?.let { addLog("SYS", it) } }
                    LangPolicy.Engine.NONE -> { plan.note?.let { addLog("SYS", it) }; LangRuntime.askInstall(sl.code); setState(JState.IDLE); then?.invoke(); resumeWake(); return@post }
                }
            }
            // v1.57 Gemini awaaz: JARVIS/EDITH/FRIDAY speak in their Gemini Live voice first (custom AIs + other languages keep v1.56)
            val gv = if (sl == null && voiceId == null && clean.isNotBlank()) try { GeminiVoice.route(app, Prefs.persona, clean) } catch (_: Throwable) { null } else null
            if (clean.isBlank() || (gv == null && !natural && (tts == null || !ttsReady))) {
                if (OverlaySession.awake && clean.isNotBlank()) OverlaySession.m.reply(text)
                if (clean.isNotBlank()) { trace("⚠ TTS ready nahi", "phone ka text-to-speech ready nahi, natural voice bhi nahi — awaaz nahi aayi"); addLog("SYS", VoiceMiss.OVERLAY_PREFIX + "Awaaz engine ready nahi — Settings › Awaaz check karo"); try { initTts() } catch (e: Throwable) { Err.log("Assistant", e) } }
                replyGate.ttsEnd()
                setState(JState.IDLE)
                then?.invoke()
                resumeWake()
                return@post
            }
            stopRecognizer()
            restoreVolume()
            requestFocus()
            // v0.8.0 barge-in: a light mic watch while the reply plays; his voice stops it and starts the command listen
            BargeIn.arm(6000L + clean.length * 110L + 4000L) { main.post { stopSpeaking(); listenNow(withChirp = false, origin = "barge-in") } }
            val id = "u" + (++utteranceSeq)
            utteranceDone[id] = then ?: {}
            utteranceText[id] = clean
            wakeMachine.onSpeakStart(clean)   // v1.34 echo guard: what it says is never taken as "Friday" / a command
            setState(JState.SPEAKING)
            if (OverlaySession.awake) { OverlaySession.m.reply(text); OverlaySession.m.speakStart() }   // v1.50 chat card + no sleep while speaking
            if (sl != null) utteranceLocale[id] = langLocale ?: (Langs.byCode(sl.code)?.tts ?: "")
            if (gv != null) {
                trace("4 TTS bol raha", "Gemini awaaz ${gv.voice} (${gv.label})")
                geminiActive[id] = { defaultSpeak(id, clean, natural && NaturalVoice.usable(app), langVoice, voiceId) }
                GeminiVoice.speak(app, id, clean, gv, geminiListener)
                // watchdog: never leave the wake loop stuck (a fallback hands the line to the old voice, which has its own)
                val budget = 30000L + clean.length * 150L
                main.postDelayed({ if (geminiActive.containsKey(id) && utteranceDone.containsKey(id)) { geminiActive.remove(id); GeminiVoice.stop(); finishUtterance(id) } }, budget)
                return@post
            }
            defaultSpeak(id, clean, natural, langVoice, voiceId)
        }
    }

    /** v1.56's voice exactly: free natural voice when usable, else the phone voice (also the v1.57 Gemini fallback). */
    private fun defaultSpeak(id: String, clean: String, natural: Boolean, langVoice: String?, voiceId: String?) {
        if (!utteranceDone.containsKey(id)) return
        if (!natural && (tts == null || !ttsReady)) {
            trace("⚠ TTS ready nahi", "phone ka text-to-speech ready nahi, natural voice bhi nahi — awaaz nahi aayi")
            try { initTts() } catch (e: Throwable) { Err.log("Assistant", e) }
            finishUtterance(id); return
        }
        trace("4 TTS bol raha", if (natural) "natural voice (online)" else "phone voice")
        if (natural) {
            NaturalVoice.speak(app, id, clean, naturalListener, voice = langVoice ?: voiceId ?: Masti.voiceFor(Persona.voice()), speed = (Prefs.naturalSpeed * J1Voice.factor(app, Prefs.persona)).coerceIn(0.5f, 2f))
            // watchdog (network + playback): never leave the wake loop stuck
            val budget = 20000L + clean.length * 130L
            main.postDelayed({ if (utteranceDone.containsKey(id)) { NaturalVoice.stop(); finishUtterance(id) } }, budget)
        } else {
            phoneSpeak(id, clean)
        }
    }

    /** v1.57: utterance id → "speak it in the old voice" while Gemini owns the line (removed on start-of-fallback / done). */
    private val geminiActive = HashMap<String, () -> Unit>()

    private val geminiListener = object : GeminiVoice.Listener {
        override fun onStart(id: String) {
            if (!utteranceDone.containsKey(id)) return
            replyGate.ttsStart(); trace("4 TTS start", "Gemini awaaz · $id")
            lipId = id; lipRangeSeen = true
            lips?.lipStart()
            utteranceText[id]?.let { lips?.lipWords(LipSync.toJson(LipSync.textTimeline(it, Prefs.speechRate)), true) }
        }
        override fun onDone(id: String) {
            geminiActive.remove(id)
            if (utteranceDone.containsKey(id)) finishUtterance(id) else speechCut("Gemini line purani")   // v1.57.1
        }
        override fun onFallback(id: String, why: String) {
            val speakOld = geminiActive.remove(id)
            if (!utteranceDone.containsKey(id) || speakOld == null) { GeminiVoice.release(id); return }
            Log.i(TAG, "Gemini voice → old voice: $why")
            trace("⚠ Gemini awaaz nahi", "$why → purani awaaz")
            speakOld()
        }
    }

    /** v1.39: utterance id → phone TTS locale for a non-Hinglish reply (also used when the neural voice fails mid-way). */
    private val utteranceLocale = HashMap<String, String>()

    /** v1.3: callbacks from the free neural voice. A failure finishes the same utterance in the phone voice. */
    private val naturalListener = object : NaturalVoice.Listener {
        override fun onStart(id: String) {
            if (!utteranceDone.containsKey(id)) return
            replyGate.ttsStart(); trace("4 TTS start", "natural voice · $id")
            lipId = id; lipRangeSeen = true
            lips?.lipStart()
        }
        override fun onChunk(id: String, timelineJson: String) { if (lipId == id) lips?.lipWords(timelineJson, true) }
        override fun onDone(id: String) { finishUtterance(id) }
        override fun onFail(id: String, unspoken: String) {
            if (!utteranceDone.containsKey(id)) return
            Log.w(TAG, "natural voice failed (${NaturalVoice.lastError}), phone voice fallback")
            trace("⚠ natural voice fail", "${NaturalVoice.lastError} → phone voice")
            if (tts == null || !ttsReady || unspoken.isBlank()) { finishUtterance(id); return }
            utteranceText[id] = unspoken
            phoneSpeak(id, unspoken)
        }
    }

    private fun phoneSpeak(id: String, clean: String) {
        val t = tts ?: run { finishUtterance(id); return }
        val loc = utteranceLocale.remove(id)?.takeIf { it.isNotBlank() }
        try {
            if (loc != null) t.language = Locale.forLanguageTag(loc)   // v1.39 Bhasha
            else {
            val v0 = if (TextUtil.hasDevanagari(clean) && voiceHi != null) voiceHi else voiceMain
            // v1.63: EDITH's phone-voice fallback (Gemini + online voice both down) is a female voice of the same language when the phone has one
            val v = if (v0 != null && Prefs.persona == Persona.EDITH) (V163Voice.femaleFor(v0.name, v0.locale.language, allVoices().map { it.name to it.locale.language })
                ?.let { n -> allVoices().firstOrNull { it.name == n } } ?: v0) else v0
            if (v != null && t.voice?.name != v.name) t.voice = v
            }
        } catch (e: Exception) { Err.log("Assistant", e) }
        val masti = Masti.active      // v1.14.1: slightly warmer voice in Masti mode (phone voice too)
        val mv = McuHooks.voiceFor(Prefs.persona)   // v1.21: each persona's own phone voice (pitch/speed)
        t.setSpeechRate(Prefs.speechRate * (if (masti) 1.05f else 1f) * (mv?.rate ?: 1f) * J1Voice.factor(app, Prefs.persona))
        t.setPitch(Prefs.pitch * (if (masti) 1.04f else 1f) * (mv?.pitch ?: 1f))
        val params = Bundle()
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        val r = t.speak(clean, TextToSpeech.QUEUE_ADD, params, id)
        if (r != TextToSpeech.SUCCESS) finishUtterance(id)
        else {
            // watchdog: some engines never report onDone; don't let the wake loop stay stuck
            val budget = 6000L + clean.length * 110L
            main.postDelayed({ if (utteranceDone.containsKey(id)) finishUtterance(id) }, budget)
        }
    }

    fun stopSpeaking() {
        BargeIn.disarm()
        main.post {
            try { tts?.stop() } catch (e: Exception) { Err.log("Assistant", e) }
            NaturalVoice.stop()
            GeminiVoice.stop(); geminiActive.clear()
            utteranceDone.clear()
            utteranceText.clear()
            lipStop()
            replyGate.ttsEnd()
            speechCut("stopSpeaking")
            if (state == JState.SPEAKING) setState(JState.IDLE)
        }
    }

    // =============================== Audio focus / beep mute ===============================
    private val audio: AudioManager by lazy { app.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var focusReq: AudioFocusRequest? = null
    private var mutedByUs = false

    private fun requestFocus() {
        try {
            if (focusReq != null) return
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener { }
                .build()
            audio.requestAudioFocus(req)
            focusReq = req
        } catch (e: Exception) { Err.log("Assistant", e) }
    }

    private fun abandonFocus() {
        try { focusReq?.let { audio.abandonAudioFocusRequest(it) } } catch (e: Exception) { Err.log("Assistant", e) }
        focusReq = null
    }

    private fun muteBeep() {
        if (!Prefs.noBeep || mutedByUs) return
        try {
            if (audio.isMusicActive || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
            mutedByUs = true
            main.postDelayed({ restoreVolume() }, 2500) // safety net
        } catch (_: Exception) { mutedByUs = false }
    }

    fun restoreVolume() {
        if (!mutedByUs) return
        try { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) } catch (e: Exception) { Err.log("Assistant", e) }
        mutedByUs = false
    }

    private fun chirp() {
        lastOwnSoundAt = System.currentTimeMillis() + 400   // v1.36: our own chime must never reach the clap detector
        // v1.34: the HUD's soft two-note chime replaces the old beep (Settings → Overlay → Sounds OFF = silent)
        if (BottomFace.hudOn()) { HudSound.chime(); return }
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 45)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 120)
            main.postDelayed({ try { tg.release() } catch (e: Exception) { Err.log("Assistant", e) } }, 400)
        } catch (e: Exception) { Err.log("Assistant", e) }
    }

    // =============================== Speech recognition ===============================
    private enum class Mode { WAKE, COMMAND }
    private var rec: SpeechRecognizer? = null
    // v1.71 mic latency: one warm command recognizer reused between taps (MicWarm), instant listening UI, cached availability
    private var spareCmd: SpeechRecognizer? = null
    private var spareAt = 0L
    private var keepListeningUi = false
    private var recAvailAt = 0L
    private var recAvail = false
    private fun recognitionAvailable(): Boolean {
        val now = System.currentTimeMillis()
        if (MicWarm.needsAvailCheck(recAvailAt, recAvail, now)) { recAvail = try { SpeechRecognizer.isRecognitionAvailable(app) } catch (_: Throwable) { false }; recAvailAt = now }
        return recAvail
    }
    /** Ends a recognizer: a cleanly finished COMMAND one is parked for the next tap, everything else is destroyed. */
    private fun releaseRec(r: SpeechRecognizer?, m: Mode, error: Int?) {
        if (r == null) return
        if (m == Mode.COMMAND && MicWarm.shouldPark(error) && r !== spareCmd) {
            try { r.cancel() } catch (e: Exception) { Err.log("Assistant", e) }
            val old = spareCmd
            spareCmd = r; spareAt = System.currentTimeMillis()
            if (old != null) try { old.destroy() } catch (e: Exception) { Err.log("Assistant", e) }
            return
        }
        try { r.cancel() } catch (e: Exception) { Err.log("Assistant", e) }
        try { r.destroy() } catch (e: Exception) { Err.log("Assistant", e) }
    }
    private fun takeSpare(m: Mode): SpeechRecognizer? {
        if (m != Mode.COMMAND) return null   // the wake loop keeps its own short-lived recognizers; the warm one stays parked
        val s = spareCmd ?: return null
        spareCmd = null
        if (MicWarm.reuse(m == Mode.COMMAND, System.currentTimeMillis() - spareAt)) return s
        try { s.destroy() } catch (e: Exception) { Err.log("Assistant", e) }
        return null
    }
    /**
     * v1.71: called when a screen with the mic button opens — creates the command recognizer ahead of the tap and (API 33+) binds the
     * recognition service now via checkRecognitionSupport, so the first tap does not pay for the bind. Never touches the mic.
     */
    fun prewarmMic() {
        main.post {
            try {
                if (spareCmd != null || !hasMic() || commandPending || state == JState.LISTENING) return@post
                if (!recognitionAvailable()) return@post
                val r = createRecognizer(Mode.COMMAND)
                spareCmd = r; spareAt = System.currentTimeMillis()
                if (Build.VERSION.SDK_INT >= 33) try {
                    r.checkRecognitionSupport(buildIntent(Mode.COMMAND), app.mainExecutor, object : android.speech.RecognitionSupportCallback {
                        override fun onSupportResult(recognitionSupport: android.speech.RecognitionSupport) {}
                        override fun onError(error: Int) {}
                    })
                } catch (e: Throwable) { Err.log("Assistant", e) }
            } catch (e: Throwable) { Err.log("Assistant", e) }
        }
    }
    private var mode = Mode.WAKE
    private var wakeErrors = 0
    private var onDeviceBroken = false
    private var heardWakeInPartial = false
    // v1.28 two-stage wake
    @Volatile var wakeMaxRms = 0f
    @Volatile var cmdMaxRms = 0f
    @Volatile var wakePartial = ""
    @Volatile private var confirmHit: WakeWord.Hit? = null
    @Volatile private var confirmScore = 0.0
    @Volatile private var lastWakeAcceptAt = 0L
    /** v1.36: when the recognizer last heard someone talk / when we last made a sound (chime, tick, TTS) — the clap listener keeps 1.5 s away from both. */
    @Volatile var lastSpeechAt = 0L
    @Volatile var lastOwnSoundAt = 0L
    /** v1.34: the background voice flow (sleep → armed → working → [follow-up] → sleep); see WakeV134.kt. */
    val wakeMachine = WakeMachine()
    /** v1.34: who started the current command listen: "manual" (mic button / tile / side key), "wake", "followup", "gesture". */
    @Volatile var listenOrigin = "manual"
        private set
    /** v1.34 HUD hook: the overlay hears every flow event (wake flash, chime, done, ignored) without the brain knowing about views. */
    @Volatile var flowListener: ((String) -> Unit)? = null
    private fun flow(ev: String) { try { flowListener?.invoke(ev) } catch (e: Throwable) { Err.log("Assistant", e) } }
    private val armWatchdog = Runnable {
        // v1.34: "Jarvis" alone → ONE command within ~6 s; nothing → back to sleep silently (no tease, no sound)
        if (mode == Mode.COMMAND && (state == JState.LISTENING) && (listenOrigin == "wake" || listenOrigin == "followup") && partial.isBlank()) {   // never cuts him off mid-sentence
            val fx = wakeMachine.onTimeout(System.currentTimeMillis() + WakeMachine.ARM_MS)
            if (fx.any { it is WakeMachine.Fx.Sleep }) {
                confirmHit = null
                cancelPendingCommand(); stopRecognizer(); setPartial(""); setState(JState.IDLE); abandonFocus(); flow("sleep"); resumeWake()
            }
        }
    }
    private var commandSession = 0
    /** v1.49.2: one id per recognizer session; an ended session (results / error / cancel) is closed, so its late callbacks are dropped. */
    private val fence = VoiceFlow.Fence()
    /** v1.49.2: the wake loop waits from "heard" until the reply finished speaking. */
    private val replyGate = VoiceFlow.Gate()
    @Volatile private var lastCmdPartial = ""
    private var heardText = ""
    /** v1.49.2: the last handleText step reached (shown in the trace when nothing replied). */
    @Volatile var routeStage = ""
    // v1.49.1 mic hand-off (wake loop → overlay/orb/in-app command): see MicHandoff
    @Volatile private var commandPending = false
    private var wakeStoppedAt = 0L
    private var cmdStartedAt = 0L
    @Volatile private var cmdHeard = false
    private var cmdRetries = 0

    fun hasMic() = app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun stopRecognizer() {
        main.removeCallbacks(wakeRunnable)
        liveSeq++
        GeminiLiveInput.stop()
        val r = rec
        rec = null
        if (r != null) { if (mode == Mode.WAKE) wakeStoppedAt = System.currentTimeMillis(); commandSession++ }   // v1.49.1: a cancelled recognizer's late onError/onResults can no longer restart the wake loop
        if (r != null) fence.end()   // v1.49.2: the session's fence closes with it
        if (r != null) releaseRec(r, mode, MicWarm.CANCELLED)   // v1.71: a command recognizer is parked for reuse; wake ones are destroyed
        restoreVolume()
        if ((state == JState.LISTENING && !keepListeningUi) || state == JState.WAKE) setState(JState.IDLE)
    }

    private val wakeRunnable = Runnable { startWakeNow() }
    /** v1.5: some One UI recognizers stop calling back (no result, no error) and the wake loop silently dies. */
    private val wakeWatchdog = Runnable {
        if (mode == Mode.WAKE && rec != null && state == JState.WAKE) { WakeWord.stalls++; stopRecognizer(); scheduleWakeRetry(300) }
    }

    /** Called after any action finishes; restarts the passive "Jarvis" loop when the service is on. */
    fun resumeWake(delayMs: Long = MicHandoff.RESUME_AFTER_MS) {
        main.removeCallbacks(wakeRunnable)
        if (!serviceActive || !Prefs.wakeWord || wakePaused) return
        if (commandPending) return   // v1.49.1: a command listen is about to take the mic
        if (OverlaySession.awake) { sessionFx(OverlaySession.m.silentDone(System.currentTimeMillis())); return }   // v1.50: no wake loop while the overlay session is awake; a silent action = "Sir, task done."
        if (state == JState.SPEAKING || state == JState.THINKING || state == JState.LISTENING) return
        main.postDelayed(wakeRunnable, delayMs)
    }

    fun pauseWake(p: Boolean) {
        wakePaused = p
        if (p) { if (mode == Mode.WAKE) stopRecognizer() } else resumeWake()
    }

    fun stopAllListening() { cancelPendingCommand(); stopRecognizer() }
    /** v1.49.1: a command listen that was waiting for the mic hand-off is dropped (dismiss / timeout / service stop). */
    private fun cancelPendingCommand() { main.removeCallbacks(pendingCommandStart); commandPending = false; keepListeningUi = false }

    private fun startWakeNow() {
        if (!serviceActive || !Prefs.wakeWord || wakePaused) return
        if (commandPending) return   // v1.49.1
        if (OverlaySession.m.holdsMic()) return   // v1.50
        val hold = replyGate.wakeDelay(System.currentTimeMillis())   // v1.49.2: never grab the mic before the reply has finished speaking
        if (hold > 0) { main.removeCallbacks(wakeRunnable); main.postDelayed(wakeRunnable, hold); return }
        if (state == JState.SPEAKING || state == JState.THINKING || state == JState.LISTENING) return
        if (!hasMic()) { addLog("SYS", "Mic permission nahi hai, wake word band."); return }
        if (!SpeechRecognizer.isRecognitionAvailable(app)) { addLog("SYS", "Is phone pe speech recognition service nahi mili (Google app install/update karo)."); return }
        if (wakeMachine.state != WakeMachine.S.SLEEP) { wakeMachine.reset(); flow("sleep") }   // v1.34: the passive loop only runs in SLEEP
        if (wakeMachine.speaking && utteranceDone.isEmpty()) speechCut("wake loop")   // v1.57.1: nothing is speaking → never treat "Friday" as JARVIS's own echo
        startRecognizer(Mode.WAKE)
    }

    /** Start listening for a command right now (mic button, shake, tile, wake word). */
    fun listenNow(withChirp: Boolean = true, origin: String = "manual", gated: Boolean = false) {
        main.post {
            MicDiag.init(app)
            MicDiag.note("listen", "origin $origin gated $gated · appVisible ${MicGate.appVisible()} · hasMic ${hasMic()} · service ${JarvisService.running}")   // v0.9.3
            // v1.57.2 mic gate: JARVIS not on screen + its mic service has no while-in-use access (cold / started from the
            // background) → Android would hand the recognizer silence. Go through the invisible trampoline first (see MicGate).
            if (!gated) MicGate.retriesThisTap = 0
            liveSkip = false   // v0.6.0: every new listen tries Gemini Live input first
            val gateNow = System.currentTimeMillis()
            if (hasMic() && MicGate.route(MicGate.In(Build.VERSION.SDK_INT, origin, gated, MicGate.appVisible(), JarvisService.running, MicGate.serviceWhileInUse,
                    BottomFace.canOverlay(app), MicGate.inFlight(gateNow))) == MicGate.Route.TRAMPOLINE) {
                trace("mic gate", "app background/band hai, mic service ko mic ki asli permission nahi (${MicGate.lastReason.ifBlank { "service band" }}) → trampoline se mic chalu · $origin")
                if (MicTrampolineActivity.launch(app, origin, withChirp, hold = false)) return@post
                MicDiag.fail("gate", "mic: background se nahi khula", "trampoline band, direct try · $origin")   // v0.9.3
            }
            listenOrigin = origin
            main.removeCallbacks(armWatchdog)
            if (origin == "wake" || origin == "followup") main.postDelayed(armWatchdog, (if (origin == "wake") WakeMachine.ARM_MS else WakeMachine.FOLLOW_MS) + 400L)
            if (origin == "manual" || origin == "gesture") { wakeMachine.onManual(System.currentTimeMillis()); flow("manual") }
            if (!hasMic()) {
                pendingFollowUp = null
                MicDiag.fail("permission", "mic: permission nahi", "RECORD_AUDIO not granted · origin $origin")   // v0.9.3
                say("Boss, mic ki permission chahiye. Setup screen se allow kar do.")
                return@post
            }
            if (!recognitionAvailable()) {   // v1.71: cached (was a PackageManager query on every tap)
                pendingFollowUp = null
                MicDiag.fail("recognizer", "mic: recognizer nahi mila", "isRecognitionAvailable false")   // v0.9.3
                say("Is phone pe speech recognition nahi mila. Google app install ya update kar do.")
                return@post
            }
            try { tts?.stop() } catch (e: Exception) { Err.log("Assistant", e) }
            NaturalVoice.stop(); GeminiVoice.stop(); geminiActive.clear()
            utteranceDone.clear()
            utteranceText.clear()
            lipStop()
            speechCut("naya listen")   // v1.57.1: a cut Gemini line must not leave the echo guard "speaking"
            replyGate.cancel(); main.removeCallbacks(noReplyCheck)   // v1.49.2: a new listen — the last command's reply is over
            if (origin == "overlay") OverlaySession.m.listening() else if (overlayActive) sessionOpen()   // v1.50: an overlay listen = a session that stays awake till the task is done
            if (quiet && !PowerPack.chainRunning) quiet = false   // v1.49.2: a stuck "quiet" (chain that died) must never mute his voice replies
            // v1.49.1 hand-off: the wake loop's recognizer is cancelled + destroyed FIRST (its late callbacks fenced), the wake loop
            // stays off (commandPending) and the command recognizer starts only after the recognition service had time to free the mic
            val wakeWasActive = rec != null && mode == Mode.WAKE
            commandPending = true
            main.removeCallbacks(pendingCommandStart)
            stopRecognizer()
            cmdMaxRms = 0f; cmdRetries = 0
            if (withChirp) chirp()
            // v1.71: the orb / overlay shows "listening" NOW, not after the hand-off wait + recognizer creation
            if (MicWarm.instantUi(origin)) { keepListeningUi = true; setState(JState.LISTENING); setPartial("") }
            main.postDelayed(pendingCommandStart, MicHandoff.startDelay(wakeWasActive || System.currentTimeMillis() - wakeStoppedAt < MicHandoff.SETTLE_AFTER_WAKE_MS, withChirp, System.currentTimeMillis() - wakeStoppedAt))
        }
    }

    private val pendingCommandStart = Runnable { startRecognizer(Mode.COMMAND) }

    // v0.6.0 live voice input: the command listen streams to Gemini Live first (GeminiLiveInput); the phone recognizer is the fallback.
    private var liveSeq = 0
    private var liveSkip = false

    private fun startLiveCommand(): Boolean {
        val id = ++liveSeq
        val ok = try { GeminiLiveInput.start(app, id, object : GeminiLiveInput.Callbacks {
            override fun onPartial(id: Int, text: String) {
                main.post { if (id == liveSeq && mode == Mode.COMMAND && text.isNotBlank()) { lastCmdPartial = text; cmdHeard = true; setPartial(text) } }
            }
            override fun onFinal(id: Int, text: String) {
                main.post {
                    if (id != liveSeq || mode != Mode.COMMAND) return@post
                    liveSeq++
                    if (text.isNotBlank()) lastCmdPartial = text
                    MicDiag.note("live", "final ${text.length} chars")   // v0.9.3
                    trace("live voice", if (text.isBlank()) "Gemini Live ne kuch nahi suna" else "Gemini Live se \"" + text.take(80) + "\"")
                    handleCommandResults(if (text.isBlank()) emptyList() else listOf(text))
                }
            }
            override fun onFail(id: Int, why: String) {
                main.post {
                    if (id != liveSeq || mode != Mode.COMMAND) return@post
                    liveSeq++
                    liveSkip = true
                    MicDiag.fail("live", "mic: Gemini Live nahi chala ($why) → phone mic")   // v0.9.3
                    trace("live voice", "Gemini Live nahi chali ($why) → phone recognizer")
                    startRecognizer(Mode.COMMAND)
                }
            }
        })
        } catch (e: Exception) { MicDiag.fail("live", "mic: Gemini Live nahi khula → phone mic", e.javaClass.simpleName + ": " + (e.message ?: "").take(60)); false }
        if (!ok) return false
        restoreVolume(); requestFocus(); setState(JState.LISTENING); setPartial("")
        trace("mic chalu", "Gemini Live voice input · ${listenOrigin}")
        return true
    }

    private fun buildIntent(m: Mode): Intent {
        val lang = if (m == Mode.WAKE) "en-IN" else (try { LangRuntime.speechTag() } catch (_: Throwable) { Prefs.speechLang })   // v1.39: wake word stays "Jarvis" (en-IN)
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
            if (m == Mode.WAKE) {
                if (Build.VERSION.SDK_INT >= 34) putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("hi-IN"))   // v1.5
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            } else {
                if (Build.VERSION.SDK_INT >= 34 && (try { LangRuntime.active() } catch (_: Throwable) { false })) putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", LangRuntime.extraLangs())   // v1.39
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
            }
        }
    }

    private fun createRecognizer(m: Mode): SpeechRecognizer {
        takeSpare(m)?.let { return it }   // v1.71: warm command recognizer (no new service bind)
        if (m == Mode.WAKE && Prefs.onDeviceWake && !onDeviceBroken && Build.VERSION.SDK_INT >= 31) {
            try {
                if (SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) return SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
            } catch (e: Exception) { onDeviceBroken = true }
        }
        // v1.4: when JARVIS is the default assistant, the phone's voice input points at our own pass-through service;
        // talk to the real recognizer directly instead.
        if (Recognizers.defaultIsUs(app)) {
            // v0.9.3: no other recognizer = the pass-through would answer ERROR_CLIENT silently; say so instead
            val comp = Recognizers.best(app) ?: throw IllegalStateException("recognizer nahi mila (Karen voice input, no other service)")
            return SpeechRecognizer.createSpeechRecognizer(app, comp)
        }
        return SpeechRecognizer.createSpeechRecognizer(app)
    }

    private var usingOnDevice = false

    private fun startRecognizer(m: Mode) {
        if (m == Mode.WAKE && commandPending) return   // v1.49.1: never re-grab the mic between the overlay tap and its listen
        if (m == Mode.COMMAND) { commandPending = false; main.removeCallbacks(pendingCommandStart); cmdStartedAt = System.currentTimeMillis(); cmdHeard = false; lastCmdPartial = "" }
        stopRecognizer()
        keepListeningUi = false
        mode = m
        heardWakeInPartial = false
        if (m == Mode.COMMAND && !liveSkip && GeminiLiveInput.wanted(app) && startLiveCommand()) return
        val r = try { createRecognizer(m) } catch (e: Exception) {
            addLog("SYS", "Speech recognizer error: ${e.message}")
            MicDiag.fail("recognizer", "mic: recognizer nahi khula", "${e.javaClass.simpleName}: ${e.message?.take(80)}")   // v0.9.3
            if (m == Mode.COMMAND) setState(JState.IDLE)
            return
        }
        MicDiag.note("recognizer", "start ${m.name} · origin $listenOrigin · groqKeyOn=${try { GroqBrain.on(app) } catch (_: Throwable) { false }} · liveInputOn=${GeminiLiveInput.isOn(app)}")
        usingOnDevice = m == Mode.WAKE && Prefs.onDeviceWake && !onDeviceBroken && Build.VERSION.SDK_INT >= 31
        rec = r
        ++commandSession
        val session = fence.start()   // v1.49.2
        if (m == Mode.COMMAND) trace("mic chalu", "command recognizer start · ${listenOrigin}" + (if (cmdRetries > 0) " · retry $cmdRetries" else ""))
        r.setRecognitionListener(Listener(m, session))
        if (m == Mode.WAKE) { WakeWord.noteStart(); main.removeCallbacks(wakeWatchdog); main.postDelayed(wakeWatchdog, 20_000) }
        if (m == Mode.WAKE) { muteBeep(); setState(JState.WAKE) } else { restoreVolume(); requestFocus(); setState(JState.LISTENING); setPartial("") }
        try {
            r.startListening(buildIntent(m))
        } catch (e: Exception) {
            Log.w(TAG, "startListening", e)
            MicDiag.fail("start", "mic: start nahi hua", "${m.name} · ${e.javaClass.simpleName}: ${e.message?.take(80)}")   // v0.9.3
            restoreVolume()
            setState(JState.IDLE)
            if (m == Mode.WAKE) scheduleWakeRetry(2000)
        }
    }

    private fun scheduleWakeRetry(ms: Long) {
        main.removeCallbacks(wakeRunnable)
        if (serviceActive && Prefs.wakeWord && !wakePaused && !commandPending) main.postDelayed(wakeRunnable, ms)
    }

    private class Listener(val m: Mode, val session: Int) : RecognitionListener {
        private fun current() = fence.current(session)   // v1.49.2: closed the moment the session ended (no second onError after onResults)
        override fun onReadyForSpeech(params: Bundle?) {
            if (!current()) return
            if (m == Mode.WAKE) { WakeWord.noteReady(); main.postDelayed({ restoreVolume() }, 450) }
        }
        override fun onBeginningOfSpeech() { if (current()) { lastSpeechAt = System.currentTimeMillis(); if (m == Mode.COMMAND) cmdHeard = true } }
        override fun onRmsChanged(rmsdB: Float) {
            if (!current()) return
            rms = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            if (rms > ClapGate.SPEECH_RMS) lastSpeechAt = System.currentTimeMillis()   // v1.36: the clap listener stays quiet while anyone talks
            if (m == Mode.WAKE && rms > wakeMaxRms) wakeMaxRms = rms
            if (m == Mode.COMMAND && rms >= MicGate.LIVE_RMS && cmdMaxRms < MicGate.LIVE_RMS) { try { JarvisHud.micLive() } catch (e: Throwable) { Err.log("Assistant", e) } }   // v1.57.2: "Sun raha hu…" only once real audio arrives
            if (m == Mode.COMMAND && rms > cmdMaxRms) cmdMaxRms = rms   // v1.49.1: logged with the error code (0.00 = the recognizer got silence)
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onError(error: Int) {
            if (!current()) { if (m == Mode.COMMAND) trace("late error", "purane session ka error $error (${VoiceMiss.name(error)}) chhod diya"); return }
            // v0.9.3: every recognizer error lands in friday_mic.log; a real failure (not silence) also shows on the orb
            if (m == Mode.COMMAND) MicDiag.recognizerError(listenOrigin, "command", error, cmdMaxRms) else MicDiag.note("error wake", "code $error (${VoiceMiss.name(error)})")
            restoreVolume()
            if (m == Mode.WAKE) handleWakeError(error) else handleCommandError(error)
        }
        override fun onResults(results: Bundle?) {
            if (!current()) { if (m == Mode.COMMAND) trace("late result", "purane session ka result chhod diya: " + (results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: "")); return }
            restoreVolume()
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
            if (list.any { it.isNotBlank() }) lastSpeechAt = System.currentTimeMillis()
            if (m == Mode.WAKE) handleWakeResults(list, results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()) else handleCommandResults(list)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            if (!current()) return
            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            val p = list.firstOrNull() ?: return
            if (p.isNotBlank()) lastSpeechAt = System.currentTimeMillis()
            if (m == Mode.COMMAND && p.isNotBlank()) { cmdHeard = true; lastCmdPartial = p }   // v1.49.2: kept — used when the final comes back empty / NO_MATCH
            if (m == Mode.COMMAND) setPartial(p)
            else {
                wakePartial = p
                // v1.28: a partial result no longer wakes (it was the main false trigger) unless "fast face" is on and the name is very clear
                (WakeStrict.check(list, WakeV134Prefs.settings(), wakeMachine.lastTts, wakeMachine.echoMs(System.currentTimeMillis())) as? WakeStrict.Result.Wake)?.hit()?.let { hit ->   // v1.34: same strict gate
                    val sc = WakeGate.score(WakeGate.words(hit.heard), hit, null, WakeLog.mediaActive(), 1f).value
                    if (!heardWakeInPartial && !DeskBuddyGate.open && WakeGate.partialMayWake(WakeLog.fastFace, sc, WakeLog.sensitivity) && WakeLog.screenOn()) { heardWakeInPartial = true; setState(JState.LISTENING); BottomFace.onWake(hit, listen = false) }
                }
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleWakeError(error: Int) {
        val r = rec
        rec = null
        fence.end()   // v1.49.2
        try { r?.destroy() } catch (e: Exception) { Err.log("Assistant", e) }
        wakeStoppedAt = System.currentTimeMillis()   // v1.49.1
        if (state == JState.WAKE || state == JState.LISTENING) setState(JState.IDLE)
        WakeWord.noteError(error)
        if (heardWakeInPartial && BottomFace.showing) { heardWakeInPartial = false; BottomFace.dismiss() }   // v1.28: a lost final no longer wakes (false trigger source)
        wakeMaxRms = 0f; wakePartial = ""
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> { wakeErrors = 0; scheduleWakeRetry(150) }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> addLog("SYS", "Mic permission chahiye, wake word ruk gaya.")
            12, 13 /* language not supported / unavailable */ -> {
                if (usingOnDevice) { onDeviceBroken = true; scheduleWakeRetry(300) } else { wakeErrors++; scheduleWakeRetry(3000) }
            }
            else -> {
                wakeErrors++
                if (usingOnDevice && wakeErrors >= 3) onDeviceBroken = true
                val delay = when {
                    wakeErrors > 20 -> 15000L
                    wakeErrors > 8 -> 5000L
                    error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error == SpeechRecognizer.ERROR_CLIENT || error == 11 || error == SpeechRecognizer.ERROR_AUDIO -> WakeWord.backoffMs(error, wakeErrors)
                    error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 2500L
                    error == 10 /* too many requests */ -> 6000L
                    else -> 1000L
                }
                scheduleWakeRetry(delay)
            }
        }
    }

    private fun handleWakeResults(list: List<String>, confidence: Float? = null) {
        val r = rec
        rec = null
        fence.end()   // v1.49.2
        try { r?.destroy() } catch (e: Exception) { Err.log("Assistant", e) }
        wakeStoppedAt = System.currentTimeMillis()   // v1.49.1: a wake hit's command listen waits for this session to free the mic
        wakeErrors = 0
        WakeWord.noteHeard(list)
        val level = wakeMaxRms; wakeMaxRms = 0f; wakePartial = ""
        // v1.34 gate FIRST: only "Jarvis" as the first word (after hey/ok…) or alone; own TTS echo dropped; everything else silently ignored
        wakeMachine.settings = WakeV134Prefs.settings(); wakeMachine.followUp = WakeV134Prefs.followUp
        val now0 = System.currentTimeMillis()
        val fx = wakeMachine.onWakeTranscript(list, now0)
        val ignore = fx.firstOrNull { it is WakeMachine.Fx.Ignore } as? WakeMachine.Fx.Ignore
        val chipHit = WakeChips.match(list, WakeChips.enabled())   // v2.2: "hey google, ..." when that chip is on
        if (ignore != null && chipHit == null) {
            val strict = WakeStrict.check(list, WakeV134Prefs.settings(), wakeMachine.lastTts, wakeMachine.echoMs(now0))
            if ((strict as? WakeStrict.Result.Discard)?.nameSeen == true || WakeWord.detect(list) != null)
                WakeLog.add(WakeGate.Event(now0, list.firstOrNull().orEmpty(), Persona.JARVIS, 0.0, WakeGate.Verdict.REJECT, "v1.34: " + ignore.reason, level, WakeLog.mediaActive(), WakeLog.screenOn()))
            else WakeV134Prefs.ignored = WakeV134Prefs.ignored + 1   // ordinary talk: counted, the words are not stored
            if (heardWakeInPartial && BottomFace.showing) BottomFace.dismiss()
            heardWakeInPartial = false
            if (state == JState.WAKE || state == JState.LISTENING) setState(JState.IDLE)
            scheduleWakeRetry(150)
            return
        }
        val strictHit = (WakeStrict.check(list, WakeV134Prefs.settings(), null) as? WakeStrict.Result.Wake)
        val hit = chipHit ?: strictHit?.hit() ?: WakeWord.detect(list)
        // v1.66: Desk Buddy open → only "ISHA" wakes it ("Hey JARVIS" / "FRIDAY" are dropped, logged on the Wake test screen)
        if (hit != null && DeskBuddyGate.blocks(hit.persona)) {
            WakeLog.add(WakeGate.Event(now0, hit.heard, hit.persona, 0.0, WakeGate.Verdict.REJECT, DeskBuddy.rejectLine(hit.persona), level, WakeLog.mediaActive(), WakeLog.screenOn()))
            heardWakeInPartial = false
            if (state == JState.WAKE || state == JState.LISTENING) setState(JState.IDLE)
            scheduleWakeRetry(150)
            return
        }
        if (hit != null) {
            // v1.28 stage 1 (score: loudness, TV/music, confidence) + cooldown stay as a second filter; every trigger logged for the Wake test screen
            val media = WakeLog.mediaActive(); val screen = WakeLog.screenOn()
            val sc = WakeGate.score(WakeGate.words(hit.heard), WakeWord.Hit(Persona.JARVIS, hit.rest, hit.heard, hit.index), if (hit.heard == list.firstOrNull()) confidence else null, media, level)
            val meaningful = WakeStrict.hasCommand(hit.rest)
            val d = WakeGate.decide(sc, WakeLog.settings(), meaningful, System.currentTimeMillis(), lastWakeAcceptAt, media)
            WakeLog.add(WakeGate.Event(System.currentTimeMillis(), hit.heard, hit.persona, d.score, d.verdict, d.reason, level, media, screen))
            when (d.verdict) {
                WakeGate.Verdict.ACCEPT, WakeGate.Verdict.CONFIRM -> {
                    if (meaningful) {
                        lastWakeAcceptAt = System.currentTimeMillis()
                        if (BottomFace.hudOn()) HudSound.haptic(app)   // v1.34 haptic tick on wake (even with the screen off)
                        if (WakeGate.showFace(screen, WakeLog.wakeScreenOn) && !DeskBuddyGate.open) { if (!heardWakeInPartial) BottomFace.onWake(hit, listen = false) else Persona.route(hit.persona) } else { WakeWord.noteWake(hit); Persona.route(hit.persona) }
                        flow("wake")
                        heardWakeInPartial = false
                        onWake(hit.rest)
                    } else {
                        // "Jarvis" alone → haptic + chime + HUD, ONE command for ~6 s, then back to sleep
                        confirmHit = hit; confirmScore = d.score; heardWakeInPartial = false
                        if (BottomFace.hudOn()) HudSound.haptic(app)
                        if (WakeGate.showFace(screen, WakeLog.wakeScreenOn) && !DeskBuddyGate.open) BottomFace.onWake(hit, listen = false) else { WakeWord.noteWake(hit); Persona.route(hit.persona) }
                        flow("wake")
                        listenNow(withChirp = true, origin = "wake")
                    }
                    return
                }
                else -> { wakeMachine.reset(); if (heardWakeInPartial && BottomFace.showing) BottomFace.dismiss(); heardWakeInPartial = false }
            }
        } else wakeMachine.reset()
        if (state == JState.WAKE || state == JState.LISTENING) setState(JState.IDLE)
        scheduleWakeRetry(150)
    }

    private fun onWake(rest: String) {
        setState(JState.IDLE)
        // v1.14: first "Jarvis" of the day → the wake-up greeting (Power Pack › Greeting)
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ENGLISH).format(java.util.Date())
        if (Prefs.greetOnWake && Prefs.lastGreetDay != day && java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) >= 4) {
            Prefs.lastGreetDay = day
            say(PowerPack.greetingText()) { onWake(rest) }
            return
        }
        // v1.36: only the name (or "jarvis jarvis", fillers) = chime + listen, never an action
        if (ActionGuard.voiceMayAct(rest)) {
            handleText(rest, fromVoice = true)
        } else {
            listenNow(withChirp = true, origin = "wake")
        }
    }

    private fun handleCommandError(error: Int) {
        val r = rec
        rec = null
        fence.end()   // v1.49.2: this session is over — a second callback from it is dropped
        if (r != null && r === spareCmd) spareCmd = null
        releaseRec(r, Mode.COMMAND, error)   // v1.71: no-speech → parked for the next tap; busy / client / server → destroyed
        // v1.49.2 ROOT CAUSE fix: the overlay already showed his words (partials) and the recognizer then ended with NO_MATCH /
        // SPEECH_TIMEOUT / CLIENT / SERVER_DISCONNECTED instead of onResults → the command was thrown away and nothing replied.
        if (VoiceFlow.rescueOnError(error, lastCmdPartial)) {
            trace("error ke baad partial", "error $error (${VoiceMiss.name(error)}) aaya par overlay pe \"${lastCmdPartial.take(40)}\" suna tha → wahi command chala raha hoon")
            handleCommandResults(emptyList()); return
        }
        try { WakeLog.add(WakeGate.Event(System.currentTimeMillis(), "(command)", Persona.JARVIS, 0.0, WakeGate.Verdict.REJECT, VoiceMiss.debugReason(error, listenOrigin, cmdMaxRms), cmdMaxRms, WakeLog.mediaActive(), WakeLog.screenOn())) } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.49.1 debug log
        // v1.57.2: pure silence (rms 0.00) while JARVIS is not on screen = Android muted our mic (while-in-use rule). Once per tap:
        // listen again with the trampoline held on screen for that listen (JARVIS "in use" → the mic really hears).
        if (MicGate.silentRetry(Build.VERSION.SDK_INT, listenOrigin, error, cmdHeard, cmdMaxRms, MicGate.appVisible(), MicGate.retriesThisTap, BottomFace.canOverlay(app))) {
            MicGate.retriesThisTap++
            MicGate.markMuted("mic se sirf khamoshi aayi (${VoiceMiss.name(error)})")
            trace("mic gate", "mic se sirf khamoshi (rms ${"%.2f".format(cmdMaxRms)}) — Android ne background mein mic chup kiya → trampoline ke saath ek baar dobara")
            if (MicTrampolineActivity.launch(app, listenOrigin, false, hold = true)) return
        }
        // v1.49.1: the recognizer refused at start (busy / client / audio / disconnected, nothing heard yet) — the wake session was still
        // letting go of the mic. One fresh try after a short wait, the overlay stays on "listening".
        if (MicHandoff.retryCommand(error, cmdHeard, cmdRetries, System.currentTimeMillis() - cmdStartedAt)) {
            cmdRetries++; commandPending = true
            main.removeCallbacks(pendingCommandStart); main.postDelayed(pendingCommandStart, MicHandoff.RETRY_DELAY_MS)
            return
        }
        abandonFocus()
        setPartial("")
        setState(JState.IDLE)
        val ch = confirmHit
        main.removeCallbacks(armWatchdog)
        // v1.50: overlay session — silence in the follow-up window (or a listen that heard nothing) = done talking → sleep quietly
        if (OverlaySession.awake && pendingFollowUp == null && convoHook == null && ch == null && (listenOrigin == "overlay" || VoiceMiss.isNoSpeech(error)) && !OverlaySession.m.working) {
            if (listenOrigin != "overlay") addLog("SYS", VoiceMiss.OVERLAY_PREFIX + VoiceMiss.TEXT)
            trace("overlay chup", if (listenOrigin == "overlay") "follow-up mein kuch nahi bola (error $error) → sleep" else "kuch nahi suna (error $error) → sleep")
            sessionFx(OverlaySession.m.followMiss(System.currentTimeMillis())); return
        }
        if (listenOrigin == "followup" && confirmHit == null && pendingFollowUp == null && convoHook == null) {   // v1.34 follow-up window ended quietly
            wakeMachine.onTimeout(Long.MAX_VALUE); flow("sleep"); resumeWake(); return
        }
        if (ch != null) {   // v1.28 stage 2: nothing said after the name → it was not him; go back to listening quietly
            confirmHit = null
            wakeMachine.onTimeout(Long.MAX_VALUE); flow("sleep")
            WakeLog.add(WakeGate.Event(System.currentTimeMillis(), ch.heard, ch.persona, confirmScore, WakeGate.Verdict.REJECT, "confirm fail: naam ke baad koi kaam nahi suna", 0f, WakeLog.mediaActive(), WakeLog.screenOn()))
            resumeWake(); return
        }
        val hk = convoHook   // v1.33: voice chat retries its own recognizer errors instead of falling into the (paused) wake loop
        if (hk != null && pendingFollowUp == null && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
            error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && error != 12 && error != 13 && hk.onError(error)) return
        when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                addLog("SYS", VoiceMiss.OVERLAY_PREFIX + VoiceMiss.TEXT)   // v1.49.1: shown on the overlay too
                val h = convoHook
                if (h != null && pendingFollowUp == null) { h.onMiss(); return }
                if (pendingFollowUp != null) { pendingFollowUp = null; say(Masti.line(Masti.Ev.CANCEL, "Theek hai, cancel kar diya.")) }
                // v1.34: never talks on its own after a background listen; the Masti tease only after HE pressed the mic inside the app
                else { val tease = if (listenOrigin == "manual" && PowerPack.isAppForeground()) Masti.idleTease() else null; flow("sleep"); if (tease != null) say(tease) else resumeWake() }
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> say("Boss, mic ki permission chahiye.")
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> say(Masti.maybe("Internet slow hai, sun nahi paaya. Ek baar phir bolo.", Masti.Ev.ERROR))
            12, 13 -> { val l = try { LangRuntime.recognizerMissing() } catch (_: Throwable) { null }   // v1.39: keeps replying in his language
                if (l != null) addLog("SYS", l) else { addLog("SYS", "Ye language is phone ke recognizer mein nahi hai, English (India) try kar raha hoon."); Prefs.speechLang = "en-IN" }; resumeWake() }
            else -> { addLog("SYS", VoiceMiss.overlayText(error)?.let { VoiceMiss.OVERLAY_PREFIX + it } ?: "Mic error ($error). Dobara try karo."); resumeWake(1000) }
        }
    }

    private fun handleCommandResults(list: List<String>) {
        val r = rec
        rec = null
        fence.end()   // v1.49.2: results delivered — nothing may cancel / re-handle this session now
        releaseRec(r, Mode.COMMAND, null)   // v1.71: kept warm for the next tap
        abandonFocus()
        setPartial("")
        setState(JState.IDLE)
        main.removeCallbacks(armWatchdog)
        // v1.49.2: first non-blank final, else the last partial he saw on the overlay (Samsung's recognizer can end with an empty final)
        val picked = VoiceFlow.pickText(list, lastCmdPartial)
        lastCmdPartial = ""
        var text = picked.text
        trace("1 suna", if (picked.src == VoiceFlow.Src.NONE) "final khali, partial bhi khali (${list.size} results)" else "\"$text\"" + (if (picked.src == VoiceFlow.Src.PARTIAL) " (final khali tha → partial se)" else "") + " · $listenOrigin")
        val ch = confirmHit
        // v1.34: a wake / follow-up listen goes through the state machine (echo of its own voice, "jarvis" said again, nothing said → back to sleep)
        if ((listenOrigin == "wake" || listenOrigin == "followup") && pendingFollowUp == null && convoHook == null) {
            val fx = wakeMachine.onCommand(text, System.currentTimeMillis())
            val run = fx.firstOrNull { it is WakeMachine.Fx.Run } as? WakeMachine.Fx.Run
            if (run == null) {
                // v1.50: after a real wake, "hello jarvis" / "jarvis" again gets "Haan sir, boliye" + one more listen (was: silent sleep)
                val why = (fx.firstOrNull { it is WakeMachine.Fx.Ignore } as? WakeMachine.Fx.Ignore)?.reason.orEmpty()
                if (ch == null && text.isNotBlank() && why != "apni hi awaaz" && VoiceFlow.nameKind(text) != VoiceFlow.NameKind.COMMAND) {
                    addLog("YOU", text); trace("naam / greeting", "\"$text\" (wake ke baad) → jawab + phir sun raha hoon")
                    val reply = VoiceFlow.nameReply(VoiceFlow.nameKind(text), java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
                    if (OverlaySession.awake) { OverlaySession.m.heard(text, System.currentTimeMillis()); say(reply) }
                    else say(reply) { main.postDelayed({ if (state == JState.IDLE && utteranceDone.isEmpty()) listenNow(withChirp = false, origin = "manual") }, 350) }
                    return
                }
                if (ch != null) { confirmHit = null; WakeLog.add(WakeGate.Event(System.currentTimeMillis(), ch.heard + " → " + text.take(40), ch.persona, confirmScore, WakeGate.Verdict.REJECT, "v1.34: " + ((fx.firstOrNull() as? WakeMachine.Fx.Ignore)?.reason ?: "kaam nahi suna"), 0f, WakeLog.mediaActive(), WakeLog.screenOn())) }
                flow("sleep"); resumeWake(); return
            }
            text = run.text
            if (run.persona != Persona.JARVIS) Persona.route(run.persona)
        }
        if (ch != null) {
            confirmHit = null
            val ok = WakeGate.confirmed(text)
            WakeLog.add(WakeGate.Event(System.currentTimeMillis(), ch.heard + " → " + text.take(40), ch.persona, confirmScore, if (ok) WakeGate.Verdict.ACCEPT else WakeGate.Verdict.REJECT, if (ok) "confirm: naam ke baad kaam suna" else "confirm fail: kaam samajh nahi aaya", 0f, WakeLog.mediaActive(), WakeLog.screenOn()))
            if (!ok) { resumeWake(); return }
            lastWakeAcceptAt = System.currentTimeMillis()
            if (WakeGate.showFace(WakeLog.screenOn(), WakeLog.wakeScreenOn) && !DeskBuddyGate.open) BottomFace.onWake(ch, listen = false) else { WakeWord.noteWake(ch); Persona.route(ch.persona) }
        }
        if (text.isEmpty()) { addLog("SYS", VoiceMiss.OVERLAY_PREFIX + VoiceMiss.TEXT); val h = convoHook; if (h != null && pendingFollowUp == null) { h.onMiss(); return }; resumeWake(); return }
        convoHook?.let { h -> if (h.onHeard(text)) { addLog("YOU", text); return } }
        if (OverlaySession.awake && OverlaySession.isEndWord(text)) { overlayHeard(text, typed = false); return }   // v1.50: "bas" / "thank you" / "so jao" → bye, then sleep
        // v1.5: "bas" / "band karo" while the bottom face is up = dismiss it (no command)
        if (overlayActive && DismissRules.isStop(text)) { addLog("YOU", text); AssistOverlay.close(); resumeWake(); return }
        // v1.36: "Jarvis" again (only the name) is never a command
        // v1.50 (his 10:14 AM "hello jarvis" → no reply): the bare name / a greeting gets a spoken "Haan sir, boliye" and JARVIS keeps
        // listening (the old line only logged "Sirf naam suna" — silent, not even on the overlay); a sentence with the name loses the name
        val nk = VoiceFlow.nameKind(text)
        if (nk != VoiceFlow.NameKind.COMMAND) {
            addLog("YOU", text)
            trace("naam / greeting", "\"$text\" → ${nk.name.lowercase()} → jawab + phir sun raha hoon")
            val reply = VoiceFlow.nameReply(nk, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
            if (OverlaySession.awake) { OverlaySession.m.heard(text, System.currentTimeMillis()); say(reply) }   // the session's follow-up listens after the reply
            else say(reply) { main.postDelayed({ if (state == JState.IDLE && utteranceDone.isEmpty()) listenNow(withChirp = false, origin = "manual") }, 350) }
            return
        }
        if (WakeStrict.words(text).any { WakeStrict.isJarvis(it) }) text = VoiceFlow.stripName(text)
        heardText = text; routeStage = "start"
        replyGate.heard(System.currentTimeMillis())   // v1.49.2: the wake loop waits for this command's reply to finish speaking
        main.removeCallbacks(noReplyCheck); main.postDelayed(noReplyCheck, VoiceFlow.NO_REPLY_CHECK_MS)
        if (OverlaySession.awake) { overlayHeard(text, typed = false); return }   // v1.50: the overlay session sees every sentence (end words, chat card, stay awake)
        handleText(text, fromVoice = true)
    }

    /** v1.49.2: a heard command that never produced a reply says so on the overlay + in the trace (with the last router step reached). */
    private val noReplyCheck: Runnable = object : Runnable { override fun run() {
        val now = System.currentTimeMillis()
        if (!replyGate.active || replyGate.replyStarted) return
        if (!replyGate.noReply(now, state == JState.THINKING)) { main.postDelayed(this, 3000); return }
        trace("⚠ jawab nahi", "\"${heardText.take(40)}\" ke ${(now - replyGate.heardAt) / 1000}s baad bhi koi reply nahi · step: $routeStage · state $state")
        addLog("SYS", VoiceMiss.OVERLAY_PREFIX + VoiceFlow.noReplyText(heardText, routeStage))
        replyGate.cancel()
        if (OverlaySession.awake && !OverlaySession.m.working) sessionFx(OverlaySession.m.close()) else resumeWake()   // v1.50: never "Sir, task done" for nothing
    } }

    // =============================== v1.50 overlay session ===============================
    private val sessionTick: Runnable = object : Runnable { override fun run() {
        if (!OverlaySession.awake) return
        sessionFx(OverlaySession.m.tick(System.currentTimeMillis()))
        if (OverlaySession.awake) main.postDelayed(this, 2000)
    } }
    private fun sessionOpen() {
        val was = OverlaySession.awake
        OverlaySession.m.open()
        if (!was) { trace("overlay jaga", "session start — kaam pura hone tak sleep nahi"); main.removeCallbacks(sessionTick); main.postDelayed(sessionTick, 2000) }
    }
    /** v1.50: what the overlay session asks for (listen again / say "Sir, task done" / sleep). */
    private fun sessionFx(fx: List<OverlaySession.Fx>) {
        for (f in fx) when (f) {
            is OverlaySession.Fx.Listen -> if (!hasMic() || !SpeechRecognizer.isRecognitionAvailable(app)) sessionFx(OverlaySession.m.close()) else { trace("overlay follow-up", "${OverlaySession.FOLLOW_MS / 1000}s sun raha hoon — bina naam ke bolo"); main.postDelayed({ if (OverlaySession.awake && OverlaySession.m.state == OverlaySession.S.FOLLOWUP && state == JState.IDLE && utteranceDone.isEmpty()) listenNow(withChirp = false, origin = "overlay") }, f.delayMs) }
            is OverlaySession.Fx.Say -> say(f.text)
            OverlaySession.Fx.Sleep -> { trace("overlay so gaya", "task pura + baat khatam → orb, wake loop wapas"); main.removeCallbacks(sessionTick); flow("sleep"); resumeWake() }
        }
    }
    /** v1.50: a long job started from the overlay (image / 3D / video / AI). Returns its id for [overlayJobEnd]. */
    fun overlayJobStart(label: String): Int { val id = OverlaySession.m.jobStart(label, System.currentTimeMillis()); trace("job shuru", label); return id }
    /** v1.50: the job ended — the overlay says "Sir, task done" + [result] (or the reason it failed), then follow-up / sleep. */
    fun overlayJobEnd(id: Int, ok: Boolean, result: String, announce: Boolean = true) { main.post {
        val fx = OverlaySession.m.jobEnd(id, ok, result, System.currentTimeMillis())
        trace("job khatam", (if (ok) "✓ " else "✗ ") + result.take(80))
        if (announce) sessionFx(fx) else if (OverlaySession.awake && state == JState.IDLE && utteranceDone.isEmpty() && !OverlaySession.m.working) sessionFx(OverlaySession.m.speakDone(System.currentTimeMillis()))
    } }
    /** v1.50: typed in the overlay's text box — same pipeline as the in-app chat. */
    fun overlayTyped(text: String) { main.post {
        sessionOpen()
        if (state == JState.LISTENING) stopAllListening()
        try { tts?.stop() } catch (e: Exception) { Err.log("Assistant", e) }; NaturalVoice.stop(); GeminiVoice.stop(); geminiActive.clear(); utteranceDone.clear(); utteranceText.clear(); speechCut("overlay box")
        if (state == JState.SPEAKING) setState(JState.IDLE)
        overlayHeard(text, typed = true)
    } }
    /** v1.50: he swiped the HUD away — session over. */
    fun overlayClosedByUser() { main.post { if (OverlaySession.awake) { OverlaySession.m.close(); main.removeCallbacks(sessionTick); trace("overlay band", "swipe se band kiya") } } }
    private var thinkJob = 0
    /** v1.50: one sentence into the overlay session; end words close it, everything else runs the normal router. */
    private fun overlayHeard(text: String, typed: Boolean) {
        val fx = OverlaySession.m.heard(text, System.currentTimeMillis())
        if (fx.any { it is OverlaySession.Fx.Say }) { addLog("YOU", text); trace("overlay end word", "\"$text\" → bye, phir sleep"); sessionFx(fx); return }
        if (typed) { heardText = text; routeStage = "start"; replyGate.heard(System.currentTimeMillis()); main.removeCallbacks(noReplyCheck); main.postDelayed(noReplyCheck, VoiceFlow.NO_REPLY_CHECK_MS); trace("1 likha", "\"$text\" · overlay box") }
        handleText(text, fromVoice = !typed, source = if (typed) ActionSource.TYPED else null)
    }

    /** v1.49.2: a heard voice command whose reply has not started yet (the HUD stays open for it instead of collapsing). */
    fun awaitingReply(): Boolean = replyGate.active && !replyGate.replyStarted && System.currentTimeMillis() - replyGate.heardAt < VoiceFlow.NO_REPLY_CHECK_MS + 1500

    /** v1.49.2: router / reply / TTS steps are traced only for a voice command heard in the last minute (typed chats stay out of the log). */
    private fun voiceTracing() = replyGate.active && System.currentTimeMillis() - replyGate.heardAt < 60_000L

    /** v1.49.2: one line per step of a voice command in Settings › Wake word test (heard → routed → reply → TTS → wake). */
    fun trace(step: String, detail: String) {
        if (step.startsWith("2 ") || step.startsWith("3 ") || step.startsWith("4 ") || step.startsWith("5 ") || step.startsWith("reply chup") || step.contains("TTS")) { if (!voiceTracing()) return }
        try { WakeLog.add(WakeGate.Event(System.currentTimeMillis(), step, VoiceFlow.PERSONA, 0.0, WakeGate.Verdict.ACCEPT, detail.take(118), 0f, false, true)) } catch (e: Throwable) { Err.log("Assistant", e) }
        try { Log.i(TAG, "voice " + VoiceFlow.traceText(step, detail)) } catch (e: Throwable) { Err.log("Assistant", e) }
    }

    // =============================== Command handling ===============================
    /** v1.21 hands-free voice chat screen: sees every heard sentence first and every "kuch suna nahi". */
    interface ConvoHook { fun onHeard(text: String): Boolean; fun onMiss()
        /** v1.33: recognizer error while a voice chat runs (BUSY/CLIENT right after TTS on Samsung). true = handled (the loop retries). */
        fun onError(code: Int): Boolean = false }
    @Volatile var convoHook: ConvoHook? = null

    /** A question JARVIS asked; the next utterance answers it. */
    /** v1.61.3 (audit §0.3): a pending question now has an age — it expires after [FollowGate.TTL_MS] and a real new command cancels it. */
    @Volatile var pendingFollowUpAt = 0L
    var pendingFollowUp: ((String) -> Unit)? = null
        set(v) { field = v; pendingFollowUpAt = if (v != null) System.currentTimeMillis() else 0L }

    /** The last thing he said/typed (used to tell "bhejo" sends from plain WhatsApp chats). */
    @Volatile var lastHeard: String = ""

    fun handleText(said: String, fromVoice: Boolean, source: ActionSource? = null, langDone: Boolean = false, ownerDone: Boolean = false) {
        CallFollowUp.takeName(said)?.let { name -> handleText("$name ko call karo", fromVoice, source, langDone, ownerDone); return }   // v0.9.0
        if (!langDone && !ownerDone) try { MemoryAuto.learn(said) } catch (e: Throwable) { Err.log("Assistant", e) }   // v0.9.1: durable facts (name, number, likes, dates) saved without "yaad rakh"
        val text = HonestGuard.stripAddress(IshaAlias.toEdith(said))   // v1.65.1: "Friday …" routes exactly like the old "Friday …" (persona id stays "edith"); v1.67.1: "Friday, …" = an address, not a step
        main.post {
            ActionTrigger.begin(source ?: if (fromVoice) ActionSource.VOICE else ActionSource.TYPED, text)   // v1.36: every action knows who asked
            lastHeard = said
            if (!langDone && !ownerDone) try { PersonaGate.newTurn() } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.54
            if (!langDone) addLog("YOU", said)
            // v1.53: "undo" / "ruko" (said or the chip) right after an AUTO action reverses / stops it — only while its 4 s window is open
            if (try { RiskUndo.tryUndo(text) } catch (_: Throwable) { false }) { routeStage = "undo"; addLog("SYS", "↩️ Ruk gaya / wapas kiya"); return@post }
            // v2.4: "haan" / "nahi" answers a send or call the tool registry asked to confirm (2 min window)
            if (try { IshaToolBackend.tryConfirm(text) } catch (_: Throwable) { false }) { routeStage = "confirm"; return@post }
            var follow = pendingFollowUp
            // v1.61.3 (audit §0.3): "whatsapp kholo" while an old question (YouTube pick, "kya message bhejna hai?") waits is a NEW command, not its answer;
            // a question older than 45 s is gone (was: never cleared, so the next command became its answer)
            if (follow != null && !langDone && (System.currentTimeMillis() - pendingFollowUpAt > FollowGate.TTL_MS || (try { FollowGate.isNewCommand(text) } catch (_: Throwable) { false }))) {
                pendingFollowUp = null; follow = null
                try { trace("2 route", "purana sawaal chhoda → naya command") } catch (e: Throwable) { Err.log("Assistant", e) }
            }
            if (follow != null) {
                routeStage = "follow-up answer"   // v1.49.2 trace
                pendingFollowUp = null
                val c = CommandParser.parse(text)
                if (c is Cmd.Stop) { say("Theek hai, cancel."); return@post }
                follow(text)
                return@post
            }
            // v1.67 ISHA = boss: her team's job follow-ups ("open karo", "preview dikhao", "color badlo", "link bhejo", "website band karo",
            // "app install karo", "isko AR mein dikhao", "JARVIS kya kar raha hai") — only while boss mode is live and a teammate job exists
            if (!ownerDone && editorTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { IshaBoss.handleVoice(app, text) } catch (_: Throwable) { false }
                if (took) { routeStage = "isha boss"; return@post }
            }
            // v1.66 ISHA Desk Buddy ("desk buddy chalu karo" / "band karo" / "buddy mode", Latin or Devanagari) — ISHA's feature, before any other layer
            // ("desk buddy chalu karo" must never become "open the app called desk buddy")
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { DeskBuddyAndroid.handleVoice(app, text) } catch (_: Throwable) { false }
                if (took) { routeStage = "desk buddy"; return@post }
            }
            routeStage = "translator"   // v1.49.2 trace
            if (!langDone) try { if (V146J2Translator.intercept(app, text)) { RouteProbe.hit("tool", "translator_mode"); return@post } } catch (e: Throwable) { Err.log("Assistant", e) }   // v1.46: live 2-way translator mode
            // v1.39 Bhasha: "Tamil mein baat karo" switches; in another language the words are turned into a Hinglish command first (offline list / Gemini)
            if (!langDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "bhasha"   // v1.49.2 trace
                val took = try { LangRuntime.preprocess(text) { t2 -> handleText(t2, fromVoice, source, langDone = true) } } catch (_: Throwable) { false }
                if (took) return@post
            }
            // v1.61.1 (his Nov 2 "type karke chal raha hai, bolke nahi"): a spoken command in Devanagari / mixed script / with the recogniser's
            // punctuation is turned into the same Hinglish he types and routed through the SAME router from the top (a Hindi question stays as is)
            if (!ownerDone) {
                val norm = try { VoiceRoute.routeText(text, fromVoice) } catch (_: Throwable) { null }
                if (norm != null) {
                    routeStage = "voice text"
                    try { trace("2 route", "suna \"${text.take(40)}\" → command \"${norm.take(50)}\"") } catch (e: Throwable) { Err.log("Assistant", e) }
                    handleText(norm, fromVoice, source, langDone = true)
                    return@post
                }
            }
            try { McuHooks.onHeard(text) } catch (e: Exception) { Err.log("Assistant", e) }   // v1.21: learns him (on-device only)
            // v1.71 builder only on a clear creation ask: "mujhe ek website chahiye" / "app banana hai" → one Haan/Nahi first (BuildIntent)
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { BuildIntent.handleVoice(text, { q, cb -> ask(q, cb) }, { t -> Actions.execute(Cmd.Edith(t), t) }, { t -> handleText(t, fromVoice = false, source = source, langDone = true) }) } catch (e: Throwable) { Err.log("Assistant", e); false }
                if (took) { routeStage = "build confirm"; return@post }
            }
            // v1.71 Karen free APIs ("Dangal ki rating kya hai", "Dangal ka trailer dikhao", "Panchayat kis app pe hai", "aaj ki India aur tech news") —
            // info only, checked BEFORE movie playback so an info question never starts a film
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { com.nishant.jarvis.os.KarenApiTools.handleVoice(app, text) } catch (e: Throwable) { Err.log("Assistant", e); false }
                if (took) { routeStage = "karen apis"; return@post }
            }
            // v1.68 movies by voice ("Jawan movie chalao", "Netflix pe X chalao", "X watchlist mein daal do", "meri watchlist") — legal sources only
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { MovieAndroid.handleVoice(app, text) } catch (e: Throwable) { Err.log("Assistant", e); false }
                if (took) { routeStage = "movie"; return@post }
            }
            // v1.69 Karen OS ("approvals dikhao", "tasks dikhao", "karen os kholo", "audit log dikhao", "memory mein dhundo X", "X workspace kholo")
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                val took = try { com.nishant.jarvis.os.KarenOsVoice.handleVoice(app, text) } catch (e: Throwable) { Err.log("Assistant", e); false }
                if (took) { routeStage = "karen os"; return@post }
            }
            // v1.56 Modes ("coding mode on", "mode band karo", "kaunsa mode chal raha hai", "naya mode banao Gym: …") — JARVIS-owned, before the
            // owner gate so "coding mode" is not bounced to EDITH by the word "coding" (the mode itself switches the AI)
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null && !PowerPack.chainRunning) {
                val took = try { ModesAndroid.handleVoice(app, text) } catch (_: Throwable) { false }
                if (took) { routeStage = "modes"; RouteProbe.hit("tool", "modes"); return@post }
            }
            // v1.54 "jiska jo kaam hai wo hi kare": ONE owner map decides who does this BEFORE any tool layer runs it —
            // wrong persona addressed / active → one short handoff line, then the owner (its voice + HUD colour) does it
            if (!ownerDone && editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null && !PowerPack.chainRunning) {
                val h = try { PersonaGate.check(text) } catch (_: Throwable) { null }
                if (h != null) {
                    routeStage = "persona owner ${h.owner}"   // v1.54 trace
                    try { trace("2 route", "owner map → ${h.owner} · ${h.tool}" + (if (h.wrongName) " (galat AI ko bola)" else "")) } catch (e: Throwable) { Err.log("Assistant", e) }
                    PersonaGate.handoff(h) { handleText(h.text, fromVoice, source, langDone = true, ownerDone = true) }
                    return@post
                }
            }
            // v1.45 hands-free: new intents (reminders, notes, copy/share, YouTube search, code snippet, App Mixer headless, packs) + data-passing chains
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "HandsFree router"   // v1.49.2 trace
                try { if (HandsFree.handle(app, text)) return@post } catch (e: Throwable) { Err.log("Assistant", e) } }
            // v1.38: "mere samne kya hai" / "camera se dekh" (+ follow-ups while the camera is in context) → live camera vision, before screen reading
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "camera"   // v1.49.2 trace
                val ca = try { CameraVision.parse(text) } catch (_: Throwable) { null }
                if (ca != null) { try { RouteProbe.hit("tool", "camera_look"); CameraVision.handle(app, ca); return@post } catch (e: Throwable) { Err.log("Assistant", e) } } }
            // v1.40 EDITH × CodeAssist: "EDITH ek calculator app bana", "is app mein button add karo", "error theek karo", "mere apps dikhao" (websites stay EDITH web)
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "Karen forge"   // v1.49.2 trace
                val fa = try { ForgeHub.parse(app, text) } catch (_: Throwable) { null }
                if (fa != null) { try { RouteProbe.hit("tool", HfRouter.forgeTool(fa, text)); ForgeHub.handle(app, fa, text); return@post } catch (e: Throwable) { Err.log("Assistant", e) } } }
            // v1.39 Connect apps: "WhatsApp connect karo", "kaunse apps connected hain", "Drive mein meri video save kar", "kal ka schedule batao", "mera latest video"
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "connect apps"   // v1.49.2 trace
                val cn = try { ConnectParser.parse(text) } catch (_: Throwable) { null }
                if (cn != null) { try { RouteProbe.hit("tool", HfRouter.connectTool(cn)); ConnectHub.handle(app, cn, text); return@post } catch (e: Throwable) { Err.log("Assistant", e) } } }
            // v1.37: "screen par kya hai" / "ye kya hai" / "screen padh" read the screen before any tool / router / chat can take them
            routeStage = "screen read"   // v1.49.2 trace
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null && ScreenReadParser.parse(text) != null) {
                try { RouteProbe.hit("tool", "read_screen"); PowerPack.analyzeScreen(text); return@post } catch (e: Throwable) { Err.log("Assistant", e) } }
            routeStage = "ToolExec"   // v1.49.2 trace
            try { if (ToolExec.handle(app, text)) return@post } catch (e: Exception) { Err.log("Assistant", e) }   // v1.28 tool layer: live score, news, links, persona-independent tools
            routeStage = "HomeHooks"   // v1.49.2 trace
            try { if (HomeHooks.handle(app, text)) return@post } catch (e: Exception) { Err.log("Assistant", e) }   // v1.24 JARVIS-first home: "Friday kaha hai", "app dark kar", "is video ko editing studio mein khol", "3D scene ko change kar", "settings khol"
            if (editorTarget == null && edithTarget == null && sceneTarget == null && partsTarget == null) {
                routeStage = "MultiEdit"   // v1.49.2 trace
                try { if (MultiEditHooks.handle(app, text)) return@post } catch (e: Exception) { Err.log("Assistant", e) }   // v1.23 multi-clip "Edit Anything" (FRIDAY)
                routeStage = "AiHooks"   // v1.49.2 trace
                try { if (AiHooks.handle(app, text)) return@post } catch (e: Exception) { Err.log("Assistant", e) }   // v1.22 custom AIs + FRIDAY Creator Studio
                routeStage = "McuHooks"   // v1.49.2 trace
                try { if (McuHooks.handle(app, text)) return@post } catch (e: Exception) { Err.log("Assistant", e) }   // v1.21 MCU commands
            }
            // v1.13: EDITH's screen (when open) gets first look ("button blue kar do", "dark mode add karo")
            val ed2 = edithTarget
            if (ed2 != null && ed2.handleEdithText(text)) return@post
            // v1.4: the FRIDAY editor screen (when open) gets first look ("captions hatao", "music lagao", ...)
            val ed = editorTarget
            if (ed != null && ed.handleEditorText(text)) return@post
            // v1.3: the 3D parts screen (when open) gets first look at every command
            val parts = partsTarget
            if (parts != null && parts.handlePartsText(text)) return@post
            // v1.15: the 3D Scene Studio (when open) gets every edit ("lamp ko left karo aur plant hata do" is ONE scene edit, not a chain)
            val sc = sceneTarget
            if (sc != null && sc.handleSceneText(text)) return@post
            // v1.15: "3D scene banao ... aur ..." / "scene ka video banao" must not be split by the chain runner
            if (SceneIntent.sceneRequest(text) != null || SceneIntent.isVideoRequest(text)) { if (!PowerPack.tryRoute(text)) Actions.execute(CommandParser.parse(text), text); return@post }
            // v1.21: multi-step agent (each step to its owner persona, checklist screen, confirm outward steps)
            routeStage = "agent"   // v1.49.2 trace
            // v1.61.1: a NEW multi-step ask while an older chain / team plan is still marked running → the new one wins
            // (was: the whole sentence fell through as ONE Tap "youtube kholo aur search" → "screen pe nahi mila")
            if (PowerPack.chainRunning && (try { VoiceRoute.isNewChain(text) } catch (_: Throwable) { false })) {
                try { McuAgent.cancelForNew() } catch (e: Throwable) { Err.log("Assistant", e) }
                try { PowerPack.cancelForNew() } catch (e: Throwable) { Err.log("Assistant", e) }
                addLog("SYS", "↪️ Pichla kaam roka, naya shuru")
            }
            if (McuStore.strict && !PowerPack.chainRunning && (try { McuHooks.tryAgent(app, text) } catch (_: Exception) { false })) return@post
            // v1.14: chained commands ("Instagram kholo aur screenshot lo") run as ordered steps
            routeStage = "chain"   // v1.49.2 trace
            if (PowerPack.tryChain(text)) return@post
            // v1.14: smart auto-router (JARVIS phone/general, FRIDAY video, EDITH code)
            routeStage = "auto-router"   // v1.49.2 trace
            if (PowerPack.tryRoute(text)) return@post
            val cmd0 = CommandParser.parse(text)
            routeStage = "Actions ${cmd0::class.java.simpleName}"   // v1.49.2 trace
            if (fromVoice) trace("2 route", "command parser → ${cmd0::class.java.simpleName}")
            Actions.execute(cmd0, text)
        }
    }

    /** v1.4: the default-assistant overlay is on screen. */
    @Volatile var overlayActive = false

    /** v1.4: implemented by AutoEditActivity while it is in the foreground. */
    interface EditorTarget { fun handleEditorText(text: String): Boolean }
    var editorTarget: EditorTarget? = null

    /** v1.13: implemented by EdithActivity while it is in the foreground (build/edit requests go to EDITH's chat). */
    interface EdithTarget { fun handleEdithText(text: String): Boolean }
    @Volatile var edithTarget: EdithTarget? = null

    /** v1.3: implemented by Model3DActivity while it is in the foreground. */
    interface PartsTarget { fun handlePartsText(text: String): Boolean }
    var partsTarget: PartsTarget? = null

    /** v1.15: implemented by SceneActivity while it is in the foreground. */
    interface SceneTarget { fun handleSceneText(text: String): Boolean }
    @Volatile var sceneTarget: SceneTarget? = null

    /** Ask a question and listen for the answer. */
    fun ask(question: String, onAnswer: (String) -> Unit) {
        quiet = false
        pendingFollowUp = onAnswer
        say(question) { listenNow(withChirp = true) }
    }

    fun thinking(on: Boolean) { main.post {
        setState(if (on) JState.THINKING else JState.IDLE)
        // v1.50: AI answer / image / router thinking = a job: the overlay stays awake (no sleep, no timeout) until it ends
        if (on && OverlaySession.awake && thinkJob == 0) thinkJob = OverlaySession.m.jobStart("Soch raha hoon", System.currentTimeMillis(), 3 * 60_000L)
        if (!on && thinkJob != 0) { val id = thinkJob; thinkJob = 0; OverlaySession.m.jobEnd(id, true, "", System.currentTimeMillis()) }
    } }

    fun sleep() {
        wakePaused = true
        stopRecognizer()
    }

    fun wakeUpLoop() { wakePaused = false; resumeWake() }
}
