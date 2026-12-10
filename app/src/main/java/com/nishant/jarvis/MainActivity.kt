package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    companion object {
        const val ACTION_LISTEN = "com.nishant.jarvis.LISTEN"
        const val ACTION_LISTEN_V21 = "com.nishant.jarvis.ACTION_LISTEN"   // v2.1: "Hey Google, open Friday" / other apps land here
        private const val REQ_MIC = 41
        private const val REQ_AUDIO = 42
        private var greeted = false
    }

    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var battery: TextView
    private lateinit var status: TextView
    private lateinit var stateText: TextView
    private lateinit var partial: TextView
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var wakeSwitch: Switch
    private lateinit var setupBtn: Button
    private var pendingListen = false
    private var syncingSwitch = false
    private lateinit var face: FaceController
    private lateinit var faceBtn: ImageButton

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
    private val dateFmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.ENGLISH)

    private val ticker = object : Runnable {
        override fun run() {
            val now = Date()
            clock.text = timeFmt.format(now)
            date.text = dateFmt.format(now).uppercase(Locale.ENGLISH)
            clock.postDelayed(this, 1000)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            val pct = if (level >= 0) level * 100 / scale else -1
            battery.text = "PWR $pct%" + if (charging) " ⚡" else ""
        }
    }

    private val stateL: (JState) -> Unit = { s -> renderState(s) }
    private val logL: (LogEntry) -> Unit = { e -> appendLog(e); scrollLog() }
    private val partialL: (String) -> Unit = { p -> partial.text = p }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // v1.11: Home (big cards) and Chat (the old orb screen, unchanged inside) share this activity
        chatPanel = findViewById(R.id.root)
        (chatPanel.parent as android.view.ViewGroup).removeView(chatPanel)
        val frame = android.widget.FrameLayout(this).apply { setBackgroundColor(UiKit.BG) }
        frame.addView(chatPanel, android.widget.FrameLayout.LayoutParams(-1, -1))
        homePanel = android.widget.FrameLayout(this)
        frame.addView(homePanel, android.widget.FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
        Perms.applyInsets(frame)

        clock = findViewById(R.id.clock)
        date = findViewById(R.id.date)
        battery = findViewById(R.id.battery)
        status = findViewById(R.id.status)
        stateText = findViewById(R.id.stateText)
        partial = findViewById(R.id.partial)
        logText = findViewById(R.id.logText)
        logScroll = findViewById(R.id.logScroll)
        wrapLogWithReader()   // v1.16: "📖 Poora jawab" reader for long structured answers
        input = findViewById(R.id.input)
        wakeSwitch = findViewById(R.id.wakeSwitch)
        setupBtn = findViewById(R.id.setupBtn)

        findViewById<ImageButton>(R.id.micBtn).setOnClickListener { listen() }
        findViewById<View>(R.id.orb).setOnClickListener { listen() }
        findViewById<ImageButton>(R.id.settingsBtn).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        // v1.2: orb <-> 3D face (voice: "chehra dikhao" / "orb mode", or this button); remembered in Prefs
        face = FaceController(this, findViewById(R.id.orb)) { listen() }
        faceBtn = findViewById(R.id.faceBtn)
        faceBtn.setOnClickListener {
            Prefs.faceMode = !Prefs.faceMode
            face.setFace(Prefs.faceMode)
            renderFaceBtn()
            Assistant.addLog("SYS", if (Prefs.faceMode) "Face mode ON." else "Orb mode ON.")
        }
        renderFaceBtn()
        if (Prefs.faceMode) face.setFace(true)
        findViewById<ImageButton>(R.id.galleryBtn).setOnClickListener { startActivity(Intent(this, GalleryActivity::class.java)) }
        // v1.4: FRIDAY auto video editor
        findViewById<ImageButton>(R.id.editBtn).setOnClickListener { Actions.execute(Cmd.AutoEdit, "shorts bana do") }
        findViewById<ImageButton>(R.id.fridayBtn).setOnClickListener { startActivity(Intent(this, FridayStudioActivity::class.java)) }
        titleText = findViewById(R.id.titleText)
        // v1.11: the hidden persona tap moved to Settings › Advanced ("Naam: JARVIS / FRIDAY")
        renderPersona()
        setupBtn.setOnClickListener { startActivity(Intent(this, OnboardingActivity::class.java)) }
        findViewById<ImageButton>(R.id.sendBtn).setOnClickListener { sendTyped() }
        findViewById<View>(R.id.attachBtn)?.setOnClickListener { startActivity(Intent(this, ImageAskActivity::class.java).putExtra(ImageAskActivity.EXTRA_SOURCE, "gallery")) }   // v1.16 photo Q&A
        input.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEND || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) { sendTyped(); true } else false
        }
        wakeSwitch.setOnCheckedChangeListener { _, on ->
            if (syncingSwitch) return@setOnCheckedChangeListener
            if (on == WakeToggle.isOn() && on == JarvisService.running) return@setOnCheckedChangeListener
            if (on && !Assistant.hasMic()) { wakeSwitch.isChecked = false; Perms.request(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC); return@setOnCheckedChangeListener }
            WakeToggle.set(this, on)   // v1.24: same switch as the bottom ON/OFF pill (persists)
            wakeSwitch.postDelayed({ renderStatus() }, 500)
        }

        // first run: the intro + permission setup opens before anything else can start an activity
        if (!Prefs.onboarded) startActivity(Intent(this, OnboardingActivity::class.java))
        setupChatChrome()
        showChat()   // v1.24: the JARVIS screen is the home
        renderHeader(); renderChat(); maybeIntro()

        renderAllLog()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val a = i?.action ?: return
        if (a == ACTION_LISTEN || a == ACTION_LISTEN_V21 || a == Intent.ACTION_ASSIST) {
            pendingListen = true
            if (::chatPanel.isInitialized) showChat()
            i.action = Intent.ACTION_MAIN
        }
    }

    override fun onResume() {
        super.onResume()
        Assistant.onState(stateL); Assistant.onLog(logL); Assistant.onPartial(partialL)
        try { Assistant.prewarmMic() } catch (_: Throwable) {}   // v1.71: warm command recognizer before the first mic tap
        try { if (!TaskHub.listeners.contains(teamL)) TaskHub.listeners.add(teamL); showTeam(TaskHub.jobs(this).lastOrNull()) } catch (_: Throwable) {}   // v1.67
        // v1.67.1: once per update — an app update can switch Screen Control (Accessibility) off; then WhatsApp only opens the chat (no auto-send). Say it plainly.
        try {
            val sp = getSharedPreferences("jarvis_v1671", 0)
            if (Prefs.onboarded && sp.getInt("a11y_note_vc", 0) != AppVersion.CODE && android.os.Build.FINGERPRINT != "robolectric") {
                window.decorView.postDelayed({
                    if (JarvisAccessibilityService.instance == null && !isFinishing) {
                        sp.edit().putInt("a11y_note_vc", AppVersion.CODE).apply()
                        Assistant.addLog("SYS", "⚠️ Screen Control (Accessibility) band hai — update ke baad Android ise band kar deta hai. Iske bina WhatsApp msg sirf likha aayega, Send tumhe dabana hoga. On karo: Settings › Accessibility › Installed apps › Karen › On")
                    } else if (JarvisAccessibilityService.instance != null) sp.edit().putInt("a11y_note_vc", AppVersion.CODE).apply()
                }, 3000)
            }
        } catch (_: Throwable) {}
        face.onResume()
        if (face.showingFace != Prefs.faceMode) face.setFace(Prefs.faceMode)
        face.refreshMode()   // v1.14: character mode may have been toggled in Power Pack
        findViewById<View>(R.id.orb).requestLayout()
        renderFaceBtn()
        Assistant.faceModeListener = faceModeL
        MainActivityVisible.visible = true
        // v1.14 scroll fix: the wake-word face overlay sits over the bottom of the screen and takes every touch there;
        // once JARVIS's own screen is open and the face is idle, close it so Home/Settings scroll normally.
        if (BottomFace.showing && Assistant.state != JState.LISTENING && Assistant.state != JState.SPEAKING && Assistant.state != JState.THINKING) BottomFace.dismiss()
        PowerPack.faceRefresh = { runOnUiThread { if (Prefs.characterMode && !face.showingFace) { Prefs.faceMode = true; face.setFace(true) }; face.refreshMode(); renderFaceBtn() } }
        Persona.listener = personaL
        renderPersona()
        renderState(Assistant.state)
        ticker.run()
        Rx.register(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        Actions.cacheLocation()
        // (Re)start the mic service while we're in the foreground — Android 14+ only allows it from here.
        if (Prefs.serviceWanted && !JarvisService.running && Assistant.hasMic()) JarvisService.start(this)
        else JarvisService.refresh(this)
        WakePrompts.maybeAsk(this)   // v1.5: one-time "Display over other apps" / battery prompts for the bottom face
        renderStatus()
        ChatStore.on(chatL); HomeBus.on(homeL); HomeLook.on(lookL)
        try { ModesAndroid.on(modesL); renderModeRow() } catch (_: Throwable) {}   // v1.56
        try {   // v1.25 JARVIS Music
            MusicPlayer.init(this); MusicPlayer.on(musicL)
            MusicHooks.askPerm = { p -> requestPermissions(arrayOf(p), REQ_AUDIO) }
            MusicHooks.askBattery = { MusicUi.batteryDialog(this) }
            MusicHooks.askNotifs = { if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) try { requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4126) } catch (_: Throwable) {} }
            mini?.render(); chatPanel.removeCallbacks(musicTick); chatPanel.post(musicTick)
            if (intent?.getBooleanExtra(MusicHooks.EXTRA_ASK_AUDIO, false) == true) { intent?.removeExtra(MusicHooks.EXTRA_ASK_AUDIO); requestPermissions(arrayOf(LocalSongs.PERM), REQ_AUDIO) }
        } catch (_: Throwable) {}
        applyLook(); renderHeader(); renderChat()
        if (pendingListen) showChat()
        if (!greeted && Prefs.onboarded) {
            greeted = true
            if (Prefs.greeting) {
                // v1.14: time-aware customisable Hinglish greeting (Power Pack › Greeting)
                val nowMs = System.currentTimeMillis(); val lastOpen = Prefs.lastAppOpenMs; Prefs.lastAppOpenMs = nowMs
                val longGap = lastOpen > 0 && nowMs - lastOpen > 3 * 3600_000L   // v1.14.1: FRIDAY masti "Itni der baad yaad aayi meri?"
                Assistant.say(PowerPack.greetingText(longGap = longGap)) { if (pendingListen) { pendingListen = false; listen() } }
                if (!pendingListen && Prefs.listenOnOpen) pendingListen = true
                return
            }
        }
        if (pendingListen || (Prefs.listenOnOpen && Prefs.onboarded && Assistant.state != JState.LISTENING)) {
            pendingListen = false
            listen()
        }
    }

    override fun onPause() {
        super.onPause()
        Assistant.offState(stateL); Assistant.offLog(logL); Assistant.offPartial(partialL)
        ChatStore.off(chatL); HomeBus.off(homeL); HomeLook.off(lookL)
        try { ModesAndroid.off(modesL) } catch (_: Throwable) {}   // v1.56
        try { MusicPlayer.off(musicL); MusicHooks.askPerm = null; MusicHooks.askBattery = null; MusicHooks.askNotifs = null; chatPanel.removeCallbacks(musicTick) } catch (_: Throwable) {}
        if (Assistant.faceModeListener === faceModeL) Assistant.faceModeListener = null
        MainActivityVisible.visible = false
        if (Persona.listener === personaL) Persona.listener = null
        face.onPause()
        clock.removeCallbacks(ticker)
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
    }

    private val faceModeL: (Boolean) -> Unit = { on -> face.setFace(on); renderFaceBtn() }

    // v1.4: JARVIS (cyan) <-> FRIDAY (orange/magenta)
    private lateinit var titleText: TextView
    private val personaL: (String) -> Unit = { runOnUiThread { renderPersona() } }

    private fun renderPersona() {
        titleText.text = Persona.title
        titleText.setTextColor(Persona.accent)
        titleText.setShadowLayer(14f, 0f, 0f, Persona.accent)
        face.applyTint()
        if (::headName.isInitialized) renderHeader()
        findViewById<View>(R.id.orb).invalidate()
        renderState(Assistant.state)
        if (::logText.isInitialized) renderAllLog()
    }

    private fun renderFaceBtn() {
        faceBtn.alpha = if (Prefs.faceMode) 1f else 0.75f
        faceBtn.contentDescription = getString(if (Prefs.faceMode) R.string.orb_mode_desc else R.string.face_mode_desc)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean("chat", inChat) }

    // ------------------------------------------------------------------ v1.24 JARVIS-first home
    // His ask (Oct 28, 7:19 PM): app opens straight to JARVIS, chat at the bottom, "EDITH/FRIDAY kaha hai" moves control, everything
    // else behind one ⚙️ in the top corner, simple and clean. (7:21 PM): an ON/OFF for "JARVIS bolke activate" at the bottom.
    private lateinit var chatPanel: View
    private lateinit var homePanel: android.widget.FrameLayout
    private var inChat = true
    private var backCb: Any? = null
    private lateinit var chatList: android.widget.LinearLayout
    private lateinit var headName: TextView
    private lateinit var headSub: TextView
    private lateinit var avatar: TextView
    private lateinit var backToJarvis: TextView
    private var teamPanel: TeamPanel? = null
    private val teamL: (TaskHubCore.Job) -> Unit = { j -> runOnUiThread { showTeam(j) } }
    private fun showTeam(j: TaskHubCore.Job?) {
        val p = teamPanel ?: return
        val show = j != null && IshaBoss.on() && (j.active || System.currentTimeMillis() - j.finished < 30 * 60_000L) && !(j.state == TaskHubCore.State.DONE && j.opened)
        p.visibility = if (show) View.VISIBLE else View.GONE
        if (show) p.bind(j, if (j?.active == true) "" else TaskHub.lastLine)
    }
    private lateinit var customBadge: TextView
    private lateinit var wakePill: TextView
    private lateinit var gear: TextView
    private lateinit var chipsRow: View
    private lateinit var modeRow: android.widget.LinearLayout
    private lateinit var modesBtn: TextView
    private lateinit var modeChip: TextView
    private val modesL: () -> Unit = { runOnUiThread { renderModeRow() } }
    /** v1.56: the Modes tile + "💻 CODING MODE ✕" chip while a mode is on. */
    private fun renderModeRow() {
        if (!::modeChip.isInitialized) return
        modesBtn.setTextColor(HomeLook.text); modesBtn.background = UiKit.bg(this, HomeLook.surface, 22, HomeLook.stroke, 1f)
        val m = ModesAndroid.active(this)
        if (m == null) { modeChip.visibility = View.GONE; return }
        modeChip.visibility = View.VISIBLE; modeChip.text = m.chip + "  ✕"; modeChip.setTextColor(0xFF000000.toInt())
        modeChip.background = UiKit.bg(this, m.color, 22)
    }
    private var mini: MusicUi.Mini? = null
    private val musicL: () -> Unit = { runOnUiThread { mini?.render(); if (::chatPanel.isInitialized) { chatPanel.removeCallbacks(musicTick); if (MusicPlayer.active) chatPanel.postDelayed(musicTick, 1000) }; if (::chatList.isInitialized && ChatStore.lastCard(ChatLog.Kind.MUSIC) != null) renderChat() } }
    private val musicTick = object : Runnable { override fun run() { mini?.render(); if (MusicPlayer.active) chatPanel.postDelayed(this, 1000) } }
    private var introLayer: View? = null
    private val chatL: () -> Unit = { renderChat() }
    private val homeL: () -> Unit = { runOnUiThread { renderHeader(); renderChat() } }
    private val lookL: () -> Unit = { runOnUiThread { applyLook(); renderHeader(); renderChat() } }

    /** Kept for old callers: the JARVIS screen is the home now. */
    private fun showHome() = showChat()
    private fun showChat() {
        if (!::chatPanel.isInitialized) return
        inChat = true
        homePanel.visibility = View.GONE; chatPanel.visibility = View.VISIBLE
    }

    /** Re-lays the old orb screen into the v1.24 home: header (avatar · who has control · ⚙️), orb, chat, input + mic, wake ON/OFF. */
    private fun setupChatChrome() {
        val root = chatPanel as android.widget.LinearLayout
        val ctx = this
        val header = root.getChildAt(0) as android.view.ViewGroup
        val clockPanel = root.getChildAt(1)
        val orbFrame = findViewById<View>(R.id.orb).parent as View
        val wakeRow = wakeSwitch.parent as View
        val inputRow = input.parent as View
        val oldBtns = listOf(R.id.faceBtn, R.id.galleryBtn).mapNotNull { findViewById<View>(it) }
        // old chrome stays in the tree (ids used by tests / old code) but out of sight
        val hidden = android.widget.FrameLayout(ctx).apply { visibility = View.GONE }
        for (v in listOf(header, clockPanel, wakeRow)) { root.removeView(v); hidden.addView(v) }
        for (v in oldBtns) { (v.parent as? android.view.ViewGroup)?.removeView(v); hidden.addView(v) }
        root.background = null
        // header
        val head = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 8), UiKit.dp(ctx, 8), UiKit.dp(ctx, 4)); minimumHeight = UiKit.dp(ctx, 60) }
        avatar = TextView(ctx).apply { gravity = android.view.Gravity.CENTER; textSize = 20f; contentDescription = "Abhi kaun AI" }
        head.addView(avatar, android.widget.LinearLayout.LayoutParams(UiKit.dp(ctx, 44), UiKit.dp(ctx, 44)).apply { marginEnd = UiKit.dp(ctx, 10) })
        val names = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL }
        headName = TextView(ctx).apply { typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL); letterSpacing = 0.03f }
        headSub = TextView(ctx).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        names.addView(headName); names.addView(headSub)
        head.addView(names, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
        backToJarvis = TextView(ctx).apply { text = "↩ Karen"; gravity = android.view.Gravity.CENTER; setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0)
            contentDescription = "Karen wapas"; setOnClickListener { Assistant.handleText("Karen wapas aao", fromVoice = false) } }
        head.addView(backToJarvis, android.widget.LinearLayout.LayoutParams(-2, UiKit.dp(ctx, 40)).apply { marginEnd = UiKit.dp(ctx, 6) })
        gear = TextView(ctx).apply { text = "⚙️"; textSize = 22f; gravity = android.view.Gravity.CENTER; contentDescription = "Settings"
            setOnClickListener { startActivity(SettingsActivity.page(ctx, SettingsTree.TOP))   /* v1.55: Saare features → the 4-card Settings */ } }
        head.addView(gear, android.widget.LinearLayout.LayoutParams(UiKit.dp(ctx, 48), UiKit.dp(ctx, 48)))
        root.addView(head, 0)
        // orb: compact, with an emoji badge when a custom AI (v1.22) has control
        root.removeView(orbFrame)
        val orbWrap = android.widget.FrameLayout(ctx)
        orbWrap.addView(orbFrame, android.widget.FrameLayout.LayoutParams(-1, -1))
        customBadge = TextView(ctx).apply { gravity = android.view.Gravity.CENTER; textSize = 40f; visibility = View.GONE; elevation = 4f }
        orbWrap.addView(customBadge, android.widget.FrameLayout.LayoutParams(UiKit.dp(ctx, 84), UiKit.dp(ctx, 84), android.view.Gravity.CENTER))
        root.addView(orbWrap, 1, android.widget.LinearLayout.LayoutParams(-1, UiKit.dp(ctx, 200)))
        // v1.56 Modes: "🎛️ Modes" tile + the active-mode chip ("💻 CODING MODE ✕") right under the header
        modeRow = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 2), UiKit.dp(ctx, 12), UiKit.dp(ctx, 2)) }
        modesBtn = TextView(ctx).apply { text = "🎛️ Modes"; textSize = 15f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 14), 0); contentDescription = "Modes"; setOnClickListener { startActivity(Intent(ctx, ModesActivity::class.java)) } }
        modeRow.addView(modesBtn, android.widget.LinearLayout.LayoutParams(-2, UiKit.dp(ctx, 44)).apply { marginEnd = UiKit.dp(ctx, 8) })
        modeChip = TextView(ctx).apply { textSize = 14f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; maxLines = 1
            setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0); visibility = View.GONE; contentDescription = "Chalu mode — tap karke band karo"
            setOnClickListener { ModesAndroid.stop(ctx) } }
        modeRow.addView(modeChip, android.widget.LinearLayout.LayoutParams(-2, UiKit.dp(ctx, 44)))
        root.addView(modeRow, 1)
        // v1.66 ISHA Desk Buddy: one slim card at the top (tap = the eyes open; nothing starts by itself)
        val buddyCard = TextView(ctx).apply { text = "👀  Karen Desk Buddy  ·  phone ko desk robot banao"; textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(android.graphics.Color.rgb(216, 180, 254)); gravity = android.view.Gravity.CENTER_VERTICAL; maxLines = 1; tag = "desk_buddy_card"
            setPadding(UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 14), 0); contentDescription = "Karen Desk Buddy kholo"
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = UiKit.dp(ctx, 14).toFloat(); setColor(android.graphics.Color.argb(40, 168, 85, 247)); setStroke(UiKit.dp(ctx, 1), android.graphics.Color.argb(150, 168, 85, 247)) }
            setOnClickListener { DeskBuddyAndroid.open(ctx, speak = false) }; visibility = android.view.View.GONE }   // v2.1: Desk Buddy mode removed from the app (code kept, see TEST_REPORT)
        root.addView(buddyCard, 2, android.widget.LinearLayout.LayoutParams(-1, UiKit.dp(ctx, 44)).apply { setMargins(UiKit.dp(ctx, 12), UiKit.dp(ctx, 2), UiKit.dp(ctx, 12), UiKit.dp(ctx, 4)) })
        // v1.67 "ISHA ki team": shown while a JARVIS / FRIDAY job runs or has just finished (progress, ISHA's line, Open)
        teamPanel = TeamPanel(ctx).apply { visibility = View.GONE }
        root.addView(teamPanel, 3, android.widget.LinearLayout.LayoutParams(-1, -2).apply { setMargins(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), UiKit.dp(ctx, 4)) })
        // chat: bubbles + cards instead of the old log text (logText stays, hidden, for the old reader)
        logScroll.removeView(logText)
        chatList = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 6), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10)) }
        val col = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL }
        col.addView(chatList); col.addView(logText.apply { visibility = View.GONE })
        logScroll.addView(col)
        logScroll.background = null
        (logScroll.layoutParams as? android.widget.LinearLayout.LayoutParams)?.let { it.setMargins(0, 0, 0, 0) }
        // quick chips (one tap = send) above the input
        val chips = listOf(if (IshaBoss.on()) "Karen kya kar raha hai" else "Karen kaha hai", "App dark kar de", "Self check karo", "Kya kya kar sakte ho").map { t ->
            UiKit.chip(ctx, t).apply { minHeight = UiKit.dp(ctx, 40); gravity = android.view.Gravity.CENTER_VERTICAL; setOnClickListener { Assistant.handleText(t, fromVoice = false) } } }
        chipsRow = android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false
            addView(android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; setPadding(UiKit.dp(ctx, 10), 0, UiKit.dp(ctx, 10), 0)
                chips.forEach { c -> addView(c, android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = UiKit.dp(ctx, 6) }) } }) }
        root.addView(chipsRow, root.indexOfChild(inputRow))
        // v1.53: result / question bar ("✅ Rahul ko bhej diya: …  [↩️ Undo]", "Haan / Nahi / Hamesha") above the input
        val riskHolder = android.widget.FrameLayout(ctx).apply { visibility = View.GONE; setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 4)) }
        root.addView(riskHolder, root.indexOfChild(inputRow))
        RiskUi.mainListener = { s -> riskHolder.post { riskHolder.removeAllViews(); if (s == null) riskHolder.visibility = View.GONE else { riskHolder.addView(RiskUi.bar(this, s)); riskHolder.visibility = View.VISIBLE } } }
        // v1.25 JARVIS Music: slim player above the input (hidden while nothing plays)
        mini = MusicUi.Mini(this).also { m -> root.addView(m.view, root.indexOfChild(inputRow), android.widget.LinearLayout.LayoutParams(-1, -2).apply { setMargins(UiKit.dp(ctx, 12), UiKit.dp(ctx, 4), UiKit.dp(ctx, 12), UiKit.dp(ctx, 4)) }) }
        // bottom: the wake ON/OFF pill under the input + mic
        wakePill = TextView(ctx).apply { gravity = android.view.Gravity.CENTER; textSize = 15f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(UiKit.dp(ctx, 14), 0, UiKit.dp(ctx, 14), 0); contentDescription = "Karen bolke jagana on off"
            setOnClickListener { toggleWake() } }
        root.addView(wakePill, root.indexOfChild(inputRow) + 1, android.widget.LinearLayout.LayoutParams(-1, UiKit.dp(ctx, 48)).apply {
            setMargins(UiKit.dp(ctx, 12), UiKit.dp(ctx, 2), UiKit.dp(ctx, 12), UiKit.dp(ctx, 8)) })
        // v0.4.0 Friday home bar (Nishant's reference screen): SLEEP · VISION · big mic · HISTORY. Chips row hidden (the chat does it all).
        chipsRow.visibility = View.VISIBLE   // v0.5.0: quick chips back (Friday chat)
        wakePill.visibility = View.GONE
        val barRow = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 4), UiKit.dp(ctx, 10), UiKit.dp(ctx, 10)) }
        fun barBtn(label: String, desc: String, round: Boolean, onTap: () -> Unit): TextView = TextView(ctx).apply {
            text = label; textSize = if (round) 26f else 12f; gravity = android.view.Gravity.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(android.graphics.Color.rgb(127, 246, 255)); contentDescription = desc
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL.takeIf { round } ?: android.graphics.drawable.GradientDrawable.RECTANGLE
                if (!round) cornerRadius = UiKit.dp(ctx, 22).toFloat()
                setColor(android.graphics.Color.argb(if (round) 90 else 40, 0, 229, 255)); setStroke(UiKit.dp(ctx, 2), android.graphics.Color.argb(170, 0, 229, 255)) }
            setOnClickListener { onTap() } }
        barRow.addView(barBtn("SLEEP", "Karen ko sulao ya jagao", false) { toggleWake() }, android.widget.LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f).apply { marginEnd = UiKit.dp(ctx, 6) })
        barRow.addView(barBtn("VISION", "Camera se dekho", false) { startActivity(Intent(ctx, CameraVisionActivity::class.java)) }, android.widget.LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f).apply { marginEnd = UiKit.dp(ctx, 6) })
        barRow.addView(barBtn("🎙", "Karen se bolo", true) { listen() }, android.widget.LinearLayout.LayoutParams(UiKit.dp(ctx, 68), UiKit.dp(ctx, 68)).apply { marginStart = UiKit.dp(ctx, 4); marginEnd = UiKit.dp(ctx, 4) })
        barRow.addView(barBtn("HISTORY", "Purani baatein dekho", false) { logScroll.post { logScroll.fullScroll(View.FOCUS_UP) } }, android.widget.LinearLayout.LayoutParams(0, UiKit.dp(ctx, 44), 1f).apply { marginStart = UiKit.dp(ctx, 6) })
        root.addView(barRow, root.indexOfChild(wakePill) + 1, android.widget.LinearLayout.LayoutParams(-1, -2))
        root.addView(hidden)
        input.hint = "Karen se bolo ya likho…"
        applyLook()
    }

    private fun toggleWake() {
        val want = !WakeToggle.isOn()
        if (want && !Assistant.hasMic()) { Perms.request(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC); return }
        WakeToggle.set(this, want)
        renderWake(); wakePill.postDelayed({ renderWake(); renderStatus() }, 600)
    }

    private fun renderWake() {
        if (!::wakePill.isInitialized) return
        val on = WakeToggle.isOn()
        wakePill.text = if (on) "🎙️  “Karen” bolke jagao    ●  ON" else "🎙️  “Karen” bolke jagao    ○  OFF"
        wakePill.setTextColor(if (on) UiKit.ON_ACCENT else HomeLook.text)
        wakePill.background = UiKit.bg(this, if (on) UiKit.OK else HomeLook.surface, 24, if (on) UiKit.OK else HomeLook.stroke, 1.5f)
        wakePill.textSize = HomeLook.sp(15f)
    }

    /** Theme: background, text colours and sizes of the home (light mode lives here). */
    private fun applyLook() {
        if (!::chatList.isInitialized) return
        val bg = HomeLook.bg
        (chatPanel.parent as? View)?.setBackgroundColor(bg); chatPanel.setBackgroundColor(bg)
        window?.decorView?.setBackgroundColor(bg)
        if (android.os.Build.VERSION.SDK_INT >= 30) try { window?.insetsController?.setSystemBarsAppearance(if (HomeLook.look.dark) 0 else android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) } catch (_: Throwable) {}
        input.setTextColor(HomeLook.text); input.setHintTextColor(HomeLook.dim)
        input.background = UiKit.bg(this, HomeLook.surface, 24, HomeLook.stroke, 1f); input.textSize = HomeLook.sp(16f)
        stateText.setTextColor(HomeLook.dim); partial.setTextColor(HomeLook.dim)
        gear.background = UiKit.bg(this, HomeLook.surface, 24, HomeLook.stroke, 1f)
        renderWake()
    }

    private fun personaColor(p: String) = Persona.customColor(p) ?: when (p) { Persona.FRIDAY -> 0xFFFF8A3D.toInt(); Persona.EDITH -> 0xFFC08CFF.toInt(); else -> 0xFF22D3EE.toInt() }

    /** Who has control: name, role line, avatar colour; "↩ JARVIS" when it is someone else. */
    private fun renderHeader() {
        if (!::headName.isInitialized) return
        val ai = try { AiStore.activeAi() } catch (_: Throwable) { null }
        val p = Prefs.persona
        val (name, role, color, emoji) = if (ai != null) Quad(ai.name, ai.role.ifBlank { "Custom AI" }, ai.color or 0xFF000000.toInt(), ai.emoji)
            else when (p) {
                Persona.FRIDAY -> Quad("Karen", "Video, YouTube, Insta", personaColor(p), "F")
                Persona.EDITH -> Quad("Karen", if (IshaBoss.on()) "Boss · phone, baat-cheet, coding, video" else "Coding, website, app", personaColor(p), "E")
                else -> Quad("Karen", if (IshaBoss.on()) "Coding · video · phone" else "Aapka main AI", personaColor(p), "J")
            }
        headName.text = name; headName.setTextColor(color); headName.textSize = HomeLook.sp(22f)
        val listening = JarvisService.running && WakeToggle.isOn()
        headSub.text = role + if (listening) "  ·  ● sun raha hai" else ""
        headSub.setTextColor(HomeLook.dim); headSub.textSize = HomeLook.sp(13f)
        avatar.text = emoji; avatar.setTextColor(if (ai != null) HomeLook.text else UiKit.ON_ACCENT)
        avatar.background = UiKit.bg(this, if (ai != null) (color and 0x00FFFFFF) or 0x55000000 else color, 22, color, 2f)
        val notJarvis = ai != null || p != Persona.JARVIS
        backToJarvis.visibility = if (notJarvis && !IshaBoss.active()) View.VISIBLE else View.GONE   // v1.67: ISHA is home in boss mode
        backToJarvis.setTextColor(HomeLook.text); backToJarvis.background = UiKit.bg(this, HomeLook.surface, 20, 0xFF22D3EE.toInt(), 1.5f)
        customBadge.visibility = if (ai != null) View.VISIBLE else View.GONE
        if (ai != null) { customBadge.text = ai.emoji; customBadge.background = UiKit.bg(this, (color and 0x00FFFFFF) or 0x66000000, 42, color, 3f) }
        titleText.text = Persona.title
    }
    private data class Quad(val a: String, val b: String, val c: Int, val d: String)

    /** The chat: on-device history (ChatStore) as bubbles + tappable result cards. */
    private fun renderChat() {
        if (!::chatList.isInitialized) return
        chatList.removeAllViews()
        val items = ChatStore.all().takeLast(80)
        chipsRow.visibility = if (items.size <= 2) View.VISIBLE else View.GONE
        if (items.isEmpty()) { chatList.addView(emptyHint()); return }
        items.forEach { chatList.addView(if (it.card?.kind == ChatLog.Kind.MUSIC) MusicUi.card(this, it) { c, a -> HomeNav.cardAction(this, c, a) } else if (it.card != null) cardView(it) else bubble(it)) }
        if (HomeLook.look.animations) chatList.getChildAt(chatList.childCount - 1)?.let { v -> v.alpha = 0f; v.animate().alpha(1f).setDuration(220).start() }
        scrollLog()
    }

    private fun emptyHint(): View {
        val c = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER_HORIZONTAL; setPadding(0, UiKit.dp(context, 12), 0, 0) }
        val nm = Prefs.userName.ifBlank { "" }
        c.addView(TextView(this).apply { text = "Namaste${if (nm.isNotBlank()) " $nm" else ""} 👋"; textSize = HomeLook.sp(22f); setTextColor(HomeLook.text); typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = android.view.Gravity.CENTER })
        c.addView(TextView(this).apply { text = "Bas bol ya likh. Jo bhi kaam ho, Karen khud sambhaal legi.\n“Karen” ya “Hey Karen” bolke jagao.\nBaaki sab ⚙️ mein."; textSize = HomeLook.sp(15f); setTextColor(HomeLook.dim); gravity = android.view.Gravity.CENTER; setPadding(0, UiKit.dp(context, 6), 0, 0) })
        if (Prefs.apiKey.isBlank()) c.addView(TextView(this).apply { text = "🔑 Gemini key abhi nahi daali — ⚙️ › Saari settings"; textSize = HomeLook.sp(14f); setTextColor(UiKit.ACCENT); gravity = android.view.Gravity.CENTER; setPadding(0, UiKit.dp(context, 10), 0, 0)
            setOnClickListener { KeyHome.open(this@MainActivity, "gemini") } })
        else if (Perms.missingAny(this) > 0) c.addView(TextView(this).apply { text = "🔐 ${Perms.missingAny(this@MainActivity)} permission baaki — tap karo"; textSize = HomeLook.sp(14f); setTextColor(UiKit.ACCENT); gravity = android.view.Gravity.CENTER; setPadding(0, UiKit.dp(context, 10), 0, 0)
            setOnClickListener { startActivity(Intent(this@MainActivity, OnboardingActivity::class.java).putExtra("skipIntro", true)) } })
        return c
    }

    private fun whoColor(who: String): Int = when (IshaAlias.shownTag(who).uppercase(Locale.ROOT)) {
        "KAREN" -> personaColor(Persona.JARVIS)
        else -> try { AiStore.all().firstOrNull { it.name.equals(who, true) }?.color?.or(0xFF000000.toInt()) } catch (_: Throwable) { null } ?: UiKit.ACCENT
    }

    private fun bubble(it: ChatLog.Item): View {
        val ctx = this
        val row = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(0, UiKit.dp(ctx, 4), 0, UiKit.dp(ctx, 4)) }
        if (it.who == "SYS") {
            row.gravity = android.view.Gravity.CENTER_HORIZONTAL
            row.addView(TextView(ctx).apply { text = it.text; textSize = HomeLook.sp(13f); setTextColor(HomeLook.dim); setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 4), UiKit.dp(ctx, 12), UiKit.dp(ctx, 4))
                background = UiKit.bg(ctx, HomeLook.surface2, 14) })
            return row
        }
        val you = it.who == "YOU"
        row.gravity = if (you) android.view.Gravity.END else android.view.Gravity.START
        if (!you) row.addView(TextView(ctx).apply { text = it.who.uppercase(Locale.ROOT); textSize = HomeLook.sp(11f); setTextColor(whoColor(it.who)); typeface = android.graphics.Typeface.DEFAULT_BOLD; letterSpacing = 0.08f; setPadding(UiKit.dp(ctx, 6), 0, 0, UiKit.dp(ctx, 2)) })
        val t = TextView(ctx).apply {
            text = if (!you && MdLook.structured(it.text)) MdRender.render(it.text, HomeLook.text) else it.text
            textSize = HomeLook.sp(16f); setTextColor(HomeLook.text); setLineSpacing(0f, 1.15f); setTextIsSelectable(false)
            setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 10), UiKit.dp(ctx, 14), UiKit.dp(ctx, 10))
            background = if (you) UiKit.bg(ctx, HomeLook.youBubble, 18) else UiKit.bg(ctx, HomeLook.surface, 18, (whoColor(it.who) and 0x00FFFFFF) or 0x66000000, 1f)
            maxWidth = (resources.displayMetrics.widthPixels * 0.82f).toInt()
            setOnLongClickListener { _ -> AnswerSheet.show(this@MainActivity, it.who, it.text); true }
        }
        row.addView(t, android.widget.LinearLayout.LayoutParams(-2, -2))
        return row
    }

    private fun cardView(it: ChatLog.Item): View {
        val ctx = this; val c = it.card!!
        val color = whoColor(it.who)
        val box = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL
            setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12)); background = UiKit.bg(ctx, HomeLook.surface, 18, color, 1.5f) }
        if (it.text.isNotBlank()) box.addView(TextView(ctx).apply { text = it.text; textSize = HomeLook.sp(14f); setTextColor(HomeLook.dim) })
        box.addView(TextView(ctx).apply { text = "${c.kind.emoji}  ${c.kind.label.uppercase(Locale.ROOT)} · ${it.who.uppercase(Locale.ROOT)}"; textSize = HomeLook.sp(11f); setTextColor(color); typeface = android.graphics.Typeface.DEFAULT_BOLD; letterSpacing = 0.08f })
        if (c.title.isNotBlank()) box.addView(TextView(ctx).apply { text = c.title; textSize = HomeLook.sp(17f); setTextColor(HomeLook.text); typeface = android.graphics.Typeface.DEFAULT_BOLD; maxLines = 3; setPadding(0, UiKit.dp(ctx, 2), 0, 0) })
        if (c.sub.isNotBlank()) box.addView(TextView(ctx).apply { text = c.sub; textSize = HomeLook.sp(13f); setTextColor(HomeLook.dim); maxLines = 2 })
        val buttons: List<Pair<String, String>> = if (c.kind == ChatLog.Kind.HELP) c.ref.split(",").mapNotNull { id -> HomeRegistry.byId(id)?.let { d -> "${d.emoji} ${d.title}" to d.id } } else c.actions()
        val bar = android.widget.LinearLayout(ctx).apply { orientation = if (c.kind == ChatLog.Kind.HELP) android.widget.LinearLayout.VERTICAL else android.widget.LinearLayout.HORIZONTAL; setPadding(0, UiKit.dp(ctx, 8), 0, 0) }
        buttons.forEach { (label, action) ->
            bar.addView(TextView(ctx).apply { text = label; textSize = HomeLook.sp(14f); setTextColor(HomeLook.text); typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(UiKit.dp(ctx, 12), 0, UiKit.dp(ctx, 12), 0); minHeight = UiKit.dp(ctx, 42); background = UiKit.bg(ctx, HomeLook.surface2, 21, HomeLook.stroke, 1f)
                setOnClickListener { HomeNav.cardAction(this@MainActivity, c, action) } },
                android.widget.LinearLayout.LayoutParams(if (c.kind == ChatLog.Kind.HELP) -1 else -2, -2).apply { marginEnd = UiKit.dp(ctx, 6); topMargin = UiKit.dp(ctx, 4) })
        }
        if (buttons.isNotEmpty()) box.addView(if (c.kind == ChatLog.Kind.HELP) bar else android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(bar) })
        return android.widget.FrameLayout(ctx).apply { setPadding(0, UiKit.dp(ctx, 6), UiKit.dp(ctx, 24), UiKit.dp(ctx, 6)); addView(box) }
    }

    /** v1.24: a one-time 3-step "naya simple JARVIS" intro over the home (for people who already set the app up). */
    private fun maybeIntro() {
        if (!Prefs.onboarded || Prefs.v124IntroSeen || introLayer != null) return
        showIntroStep(0)
    }
    private val INTRO = listOf(
        Triple("💜", "App khulte hi Karen", "Ye aapki main AI aur boss hai. Jo bhi kaam bolo ya likho, wo sahi AI (Karen / aapki AI) ko de degi."),
        Triple("🧩", "“Ek website bana” bolo", "Karen ko de degi, kaam background mein chalega. Ready hote hi Karen batayegi, “open karo” bolo."),
        Triple("⚙️", "Baaki sab ek jagah", "Upar kone ka ⚙️: saare features aur settings. Ya bas bolo: “Karen studio khol”, “app dark kar de”."))
    private fun showIntroStep(i: Int) {
        val frame = chatPanel.parent as? android.widget.FrameLayout ?: return
        introLayer?.let { frame.removeView(it) }
        val ctx = this
        val layer = android.widget.FrameLayout(ctx).apply { setBackgroundColor(0xCC000000.toInt()); isClickable = true; elevation = 20f }
        val card = UiKit.column(ctx, 20, 18).apply { background = UiKit.bg(ctx, UiKit.SURFACE, 24, UiKit.STROKE2, 1.5f) }
        val s = INTRO[i]
        card.addView(UiKit.text(ctx, s.first, 56f).apply { gravity = android.view.Gravity.CENTER })
        card.addView(UiKit.text(ctx, "NAYA SIMPLE Karen · ${i + 1}/3", 13f, UiKit.ACCENT, bold = true).apply { gravity = android.view.Gravity.CENTER; letterSpacing = 0.08f; setPadding(0, UiKit.dp(ctx, 8), 0, 0) })
        card.addView(UiKit.text(ctx, s.second, 22f, UiKit.TEXT, black = true).apply { gravity = android.view.Gravity.CENTER })
        card.addView(UiKit.text(ctx, s.third, 15f, UiKit.DIM).apply { gravity = android.view.Gravity.CENTER; setPadding(0, UiKit.dp(ctx, 6), 0, UiKit.dp(ctx, 14)) })
        fun done() { Prefs.v124IntroSeen = true; frame.removeView(layer); introLayer = null }
        card.addView(UiKit.primary(ctx, if (i < 2) "Aage →" else "Shuru karo 🚀") { if (i < 2) showIntroStep(i + 1) else done() })
        card.addView(UiKit.ghost(ctx, "Skip") { done() })
        layer.addView(card, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER).apply { setMargins(UiKit.dp(ctx, 22), 0, UiKit.dp(ctx, 22), 0) })
        frame.addView(layer, android.widget.FrameLayout.LayoutParams(-1, -1))
        introLayer = layer
    }

    override fun onDestroy() {
        TaskHub.listeners.remove(teamL)   // v1.67: the job itself keeps running (TaskHubService), only this screen stops listening
        RiskUi.mainListener = null   // v1.53
        face.destroy()
        super.onDestroy()
    }

    private fun listen() {
        showChat()
        if (!Assistant.hasMic()) {
            Perms.request(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        if (Assistant.state == JState.LISTENING) { MicDiag.note("tap", "in-app mic tap while LISTENING → stop, not a new listen"); Assistant.stopAllListening(); return }   // v0.9.3
        Assistant.listenNow()
    }

    private fun sendTyped() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        Assistant.handleText(t, fromVoice = false)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO) MusicHooks.onPermResult(this, grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
        if (requestCode == REQ_MIC) {
            if (Assistant.hasMic()) Assistant.listenNow()
            else Assistant.say("Mic permission ke bina main sun nahi sakta. Settings se allow kar do.")
        }
    }

    private fun renderStatus() {
        val on = JarvisService.running
        syncingSwitch = true; wakeSwitch.isChecked = on; syncingSwitch = false
        val parts = ArrayList<String>()
        parts.add(if (on) "ONLINE" else "STANDBY")
        if (on && Prefs.wakeWord) parts.add("WAKE:Karen")
        if (on && Prefs.shake) parts.add("SHAKE")
        parts.add(if (Prefs.apiKey.isNotBlank()) "AI:OK" else "AI:NO KEY")
        parts.add(if (Perms.a11yEnabled(this)) "SCREEN:OK" else "SCREEN:OFF")
        status.text = parts.joinToString(" • ")
        val missing = Perms.missingAny(this)
        setupBtn.visibility = View.GONE   // v1.11: the home banner says what is missing instead of "SETUP n"
        setupBtn.text = "SETUP $missing"
        renderWake(); renderHeader()
    }

    private fun renderState(s: JState) {
        face.state(s)
        stateText.text = when (s) {
            JState.IDLE -> if (JarvisService.running && Prefs.wakeWord) (if (Persona.isFriday) "◦ SAY “Karen” / “Hey Karen”" else if (Persona.isEdith) "◦ SAY “Karen” / “Hey Karen”" else "◦ SAY “Karen” / “Hey Karen”") else (if (Prefs.faceMode) "◦ TAP FACE OR MIC" else "◦ TAP ORB OR MIC")
            JState.WAKE -> "◦ WAITING FOR “Karen”"
            JState.LISTENING -> "● LISTENING…"
            JState.THINKING -> "◆ THINKING…"
            JState.SPEAKING -> "◉ SPEAKING"
        }
        if (s != JState.LISTENING) partial.text = ""
    }

    private fun renderAllLog() {
        logText.text = ""
        if (Assistant.log.isEmpty()) {
            appendLog(LogEntry("SYS", "Systems ready. Mic dabao ya bolo \"Karen\". Try: \"YouTube kholo\", \"torch on\", \"aaj ka mausam\", \"news sunao\"."))
        }
        Assistant.log.forEach { appendLog(it) }
        scrollLog()
    }

    private val logTime = SimpleDateFormat("HH:mm", Locale.ENGLISH)

    private fun appendLog(e: LogEntry) {
        noteLong(e)
        val sb = SpannableStringBuilder()
        val (tag, color) = when (IshaAlias.shownTag(e.who).uppercase(Locale.ROOT)) {
            "YOU" -> "YOU" to getColor(R.color.text)
            "KAREN" -> "Karen" to getColor(R.color.cyan)
            else -> "SYS" to getColor(R.color.text_dim)
        }
        val head = "[${logTime.format(Date(e.time))}] $tag › "
        sb.append(head)
        sb.setSpan(ForegroundColorSpan(getColor(R.color.text_dim)), 0, head.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val st = sb.length
        val ai = e.who.uppercase(Locale.ROOT) != "YOU" && e.who.uppercase(Locale.ROOT) != "SYS"
        if (ai && MdLook.structured(e.text)) {
            // v1.16: long structured answers (bullets / steps / code) rendered on screen, on a new line under the tag
            sb.append("\n").append(MdRender.render(e.text, color)).append("\n\n")
        } else {
            sb.append(e.text).append("\n")
            sb.setSpan(ForegroundColorSpan(color), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (ai) sb.setSpan(StyleSpan(Typeface.BOLD), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        logText.append(sb)
        // keep the view light
        if (logText.lineCount > 400) logText.text = logText.text.subSequence(logText.text.length / 2, logText.text.length)
    }

    // ---- v1.16: long answers are hard to read in the small log box → a chip opens the full rendered answer (copy / share)
    private var readerChip: TextView? = null
    private var lastLong: LogEntry? = null
    private fun wrapLogWithReader() {
        val parent = logScroll.parent as? android.view.ViewGroup ?: return
        val idx = parent.indexOfChild(logScroll); val lp = logScroll.layoutParams
        parent.removeView(logScroll)
        val frame = android.widget.FrameLayout(this)
        frame.addView(logScroll, android.widget.FrameLayout.LayoutParams(-1, -1))
        val chip = UiKit.chip(this, "📖 Poora jawab").apply { visibility = View.GONE; elevation = 6f; setOnClickListener { lastLong?.let { AnswerSheet.show(this@MainActivity, it.who, it.text) } } }
        frame.addView(chip, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.END).apply { topMargin = Ui.dp(this@MainActivity, 6); marginEnd = Ui.dp(this@MainActivity, 6) })
        parent.addView(frame, idx, lp)
        readerChip = chip
        logText.setOnLongClickListener { lastLong?.let { AnswerSheet.show(this, it.who, it.text) }; lastLong != null }
    }
    private fun noteLong(e: LogEntry) {
        // v1.24: chat bubbles show the whole answer (long-press = reader), so the floating "📖 Poora jawab" chip stays hidden
        if (e.who.uppercase(Locale.ROOT) != "YOU" && e.who.uppercase(Locale.ROOT) != "SYS" && (MdLook.structured(e.text) || e.text.length > 280)) { lastLong = e }
    }

    private fun scrollLog() { logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) } }
}
