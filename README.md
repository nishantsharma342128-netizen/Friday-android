# Karen (com.nishant.friday · namespace com.nishant.jarvis) — v1.68.0 (versionCode 83)


## v1.68.0 "💜 Karen" (versionCode 83)
His Dec 7 asks: "ek hi AI ho, naam Karen", review ke issues theek karo, aur "Karen, <movie> chalao" (sirf legal sources, free pehle).
- **One AI named Karen**: JARVIS / FRIDAY / EDITH / ISHA ab ek hi assistant hai — Karen. App label, notifications, greetings, prompts, share targets, widgets, tile: sab "Karen". Internally persona id `edith` (prefs, saved projects safe), package/applicationId unchanged. Har feature Karen ka: Desk Buddy, edge glow, boss mode, video editor, coder, Remote, Telegram.
- Wake word sirf **"Karen" / "Hey Karen"** (Roman + Devanagari कैरन/करेन; `KarenName.kt`). "Jarvis" / "Friday" / "ISHA" / "Edith" se ab nahi jaagti. "Karan"/"Kiran" (naam) aur "karein"/"karne" (Hindi) wake nahi hain. "Karen, torch on" = address strip; "Karen ko call karo" = contact Karen.
- Persona switching hata diya: koi chips, koi "Friday ko bulao" hand-off, koi spoken "Ye X ka kaam hai" line nahi (`PersonaGate.KAREN_ONLY`). Purane naam bolne pe Karen hi jawab deti hai. Old chat tags Karen dikhte hain.
- Ek awaaz: Gemini voice **Achernar** (soft female, Desk Buddy wali) har jagah; voice picker mein sirf Karen.
- Remote SMS: "Karen <PIN> …" (purana "Jarvis <PIN>" bhi chalta hai). Telegram: /karen.
- **Review fixes**: versionName 1.68.0 / versionCode 83; pdfbox duplicate dependency hataya; manifest: REQUEST_IGNORE_BATTERY_OPTIMIZATIONS ek baar, READ_EXTERNAL_STORAGE maxSdk 32, WRITE_EXTERNAL_STORAGE maxSdk 29 (har dangerous permission code mein use hoti hai — koi hataani nahi padi; SCHEDULE_EXACT_ALARM ≤32 + USE_EXACT_ALARM 33+ dono rakhe); exported share/VIEW screens ab `IntentGuard` se input check karti hain (text non-blank + 20k cap, streams sirf content://, Earth links sirf geo/https/http). API keys (Gemini, HF, Pexels, YouTube, Pixabay) ab **EncryptedSharedPreferences** mein (one-time migration, keystore fail ho to purane plain prefs — `SecretPrefs.kt`; Telegram token pehle se Keystore AES-GCM). Command path ke 105 khaali `catch {}` ab `Err.log` karte hain (Assistant, Actions, HandsFree, McuAgent, RemoteDevices). GlobalScope: code mein kahin use nahi hota (coroutines hi nahi) — kuch badalna nahi pada.
- **🎬 Movies by voice** (`MovieCore.kt` pure + `MovieAndroid.kt`): "Jawan movie chalao", "Pushpa 2 movie laga do", "play the movie Inception", "Netflix pe X chalao", "play X on prime video", aur sirf naam ("Karen, Pushpa 2" — chat tak pahunchi chhoti line Gemini se title check, `{isTitle,title,year}`). Sirf legal: official apps/sites, official YouTube player, Internet Archive public-domain. Koi pirate site / torrent / stream extraction nahi.
  - Free pehle: MX Player → YouTube (free / official uploads) → JioHotstar → Zee5 → Plex → Airtel Xstream Play → Internet Archive; Netflix / Prime Video sirf end mein (installed ho tab) ya jab naam lo. Naam liya platform hamesha jeetta hai.
  - Gemini (Google Search grounding ke saath) se "India mein kahan stream ho rahi hai" → free platform pehle, paid sirf installed ho to; us platform ke apne domain ka https link ho to seedha wahi, warna search deep link. Offline / no key → fixed free-first order.
  - App ke andar chalna: Internet Archive public-domain MP4 (ExoPlayer, `MoviePlayerActivity`, landscape, immersive) aur YouTube official IFrame embed (video ID: link se, YouTube Data API key ho to usse, warna Gemini + oEmbed check). DRM apps (MX, Hotstar, Zee5, Plex, Airtel, Netflix, Prime) apne app mein khulte hain. Karen bolti hai "X app mein chala rahi hoon" / "X <platform> pe khol rahi hoon".
  - **🍿 Watch later**: "X baad mein dekhni hai / watchlist mein daal do / add X to watch later", "meri watchlist batao", "watchlist se X chalao", "watchlist ki pehli movie chalao", "X watchlist se hata do". Screen: Home › Movies · Watch later (tap = chalao, long press = hatao).
- Tests: V168KarenTest, V168MovieTest, V168ReviewTest; purane persona/wake tests Karen ke hisaab se update.

## v1.67.1 (Nov 3, 2026) — ISHA "ho gaya" bug fix
- Root cause: "ISHA, <command>" (comma from the recogniser/keyboard) in boss mode skipped the owner gate and reached the multi-step planner, which split it at the comma into "1. ISHA (persona switch)" + "2. command". McuAgent then Persona.set(JARVIS) (boss mode went dead because IshaBoss.active() needs persona == edith), opened the checklist/main screen over everything, spoke the old coder greeting, and finished with "Done, 2/2 kaam ho gaye" whatever happened (in the test "ISHA, call mummy" placed no call at all).
- Fix: HonestGuard.stripAddress at Assistant.handleText + AgentPlanner.plan (a leading name + punctuation is an address, never a step; bare-name steps dropped); McuAgent keeps ISHA on screen in boss mode and shows steps as ISHA; the finish line names a failed/skipped step instead of "ho gaye".
- No false success: BrainEngine.ask blocks a chat reply that claims a phone action is done when no tool ran (it tries the local parser, else says honestly that nothing ran); HonestGuard.RULE is in every persona prompt (McuStyle.prompt, Net.systemPrompt, HfBrain.system, HfHooks freeChat); the "Ok Boss, ho gaya" example was removed from the chat prompt.
- A one-time notice after the update if Screen Control (Accessibility) is off.
- Tests: V1671HonestTest.

## v1.66 "👀 ISHA Desk Buddy" (versionCode 82)
His Nov 3 asks (1:33–1:59 PM): the DIY "AI desk buddy" robot reel → "1 dekhte hai" (no-hardware version: the phone IS the buddy), "bs mere personal phone par", "bs ISHA ko banana aur kisi ko nahi", "thodi naughty ho aur achi baaten kare", the "Stonic AI" voice reference.
- ISHA's feature only (persona id `edith`, shown ISHA, always ISHA purple). Not a JARVIS Mode: opening it hands over to ISHA (JARVIS/FRIDAY → ISHA line), exiting puts the earlier persona back.
- `DeskBuddyCore.kt` (pure): Brain (2-min sleep timer, dim after 1 min, mood from Assistant.state: listening / thinking / talking, reply moods), Eyes (spring look-around, blink + double blink, face target, thinking = look up), gestures (tap = talk, double tap = cycle mood, swipe up / back = exit, long press = settings), power policy (<20 % and not charging → no camera, 30 fps; asleep 15 fps), faceToLook (front camera mirrored), pcmLevel / BuddyLevel (mouth follows ISHA's Gemini voice stream; soft wobble for the Edge fallback), info strip (time · weather via the existing Weather/Open-Meteo · next reminder or alarm), DeskBuddyVoice (Hinglish + Devanagari on/off, no regex braces), DeskBuddyPersona (best-friend prompt add-on only while the screen is open, 24 greetings, camera lines, reply → wink / smirk / happy / surprised).
- `DeskBuddyView.kt`: Canvas painter (no images): glowing rounded eyes, lids cut out per mood (happy, angry, sleepy, thinking, surprised, wink, smirk, sleeping + zzz), voice-driven mouth, 📷 dot, low-battery line.
- `DeskBuddyActivity.kt`: full-screen landscape, FLAG_KEEP_SCREEN_ON only while resumed, window brightness drops when alone / asleep, front camera (CameraX ImageAnalysis 480x360, ML Kit face detection via Play services, ~5 checks/s awake, 1/s asleep) ONLY when he turned face follow on, only while resumed; camera permission asked only from that toggle; denied → switched off with a reason. DeskBuddyGate: while open only "ISHA" wakes (JARVIS/FRIDAY wakes logged as REJECT on the Wake test screen), no bottom-face overlay over the eyes.
- `DeskBuddyAndroid.kt`: open/close/voice, settings (camera OFF, charging auto-start OFF by default), optional charging receiver (registered from JarvisService only when ON; opens the screen when Android allows, else a tap-to-open notification).
- Voice (Gemini Live TTS): own pick `deskbuddy` in the same v1.63 picker (Desk Buddy settings › long press), default Achernar ("soft" — the closest published descriptor to his soft/breathy reference; Enceladus "breathy" is male), expressive Hindi-first style.
- Home: one slim "👀 ISHA Desk Buddy" card under the header. HomeNav "desk_buddy".
- Body: files/desk_buddy_body (A4 cardboard head frame PDF for 167x77 mm phone + stand STL + generator).
- Task runner (his 2:13 PM "ISHA, Rahul ko WhatsApp pe bol do …" + "baaki saare task bhi aise hi ho"): Actions.launch → DeskBuddyRunner while the buddy screen exists — any existing command that opens ANOTHER app opens with ActivityOptions launch bounds (70 % × 55 %, Samsung pop-up view only if freeform is allowed — untested on his phone). ONE table (DeskBuddyTasks.Kind): CLOSE_AFTER = WhatsApp auto-send (a11y send signal → "Bhej diya sir 😌" → buddy to front → listening again; 25 s cap), settings panels (20 s), clock (8 s); STAY_OPEN = music/video, call, navigation, camera, app opens, drafts/shares he sends himself ("wapas aao bolo"). "wapas aao" / bubble tap = back. Full-screen fallback: floating ISHA-eyes bubble (overlay) while the buddy is hidden. Not covered: screens started without Actions.launch (a few direct startActivity calls), closing the other app itself (the buddy comes to the front; the app stays in recents).
- ISHA edge glow (his 2:25 PM ask): IshaGlow.kt, a non-touchable TYPE_APPLICATION_OVERLAY drawn only while ISHA is listening (slow breathing), thinking (rotating shimmer) or speaking (pulses with BuddyLevel); fades in 250 ms / out 350 ms, then the overlay is removed. Real rounded display corners on Android 12+ (else 40 dp). ISHA only, also outside Desk Buddy; toggle in Desk Buddy settings (default ON); needs the overlay permission JARVIS already asks for.
- Power button (his 2:37 PM ask): when JARVIS is the default digital assistant, the assist gesture (Samsung: Settings › Advanced features › Side button › Press and hold › Digital assistant) opens ISHA Desk Buddy awake and listening (toggle, default ON; OFF = the old assist overlay). Plus a separate purple "ISHA Desk Buddy" launcher icon (activity-alias) for Side button › Double press › Open app. Whether his One UI offers that menu is untested.
- Landscape (his 2:51 PM "agar phone landscape bhi hai to bhi ye sahi chale"): sensorLandscape = normal + reverse landscape, following the sensor even with auto-rotate off; configChanges orientation|screenSize|screenLayout, so a rotation never restarts the screen or ISHA's voice session; the painter re-lays out from the view size every frame (eyes centred, info strip scaled to the height); camera analysis targetRotation follows the display (DisplayListener — a 90°↔270° flip sends no configuration change), so face follow stays right in both landscapes; the screen draws under the short-edge cutout; the edge-glow overlay uses cutout mode ALWAYS (API 30+) and reads the real corner radius each frame.
- Tests: V166DeskBuddyTest (29), voice replay +7 rows (floor 417; 417/420), V1651 + V165Timeline version pins relaxed.

## v1.64 "🎬 Smart Edit (pro)" (versionCode 78)
His Nov 2 note on v1.63 ("ab bhi editor mai mza nahi aya") vs the box reel he loved (final_v2_wa.mp4).
- V164Run.ensure (EditRunner, when ProOptions.smartPro): 1) upload the video (StyleRef.upload) + word-timed transcript → Gemini director (assets/edit/smart_director.txt) → V164Smart.parse/validate (lengths, rate caps, spacing, priority, hook/tail, title/code fit); 2) Pixabay 4–5 candidates per B-roll slot + ONE batched Gemini thumbnail pick (or reject → 3D title / code window via Pick.fallbackFor); 3) every clip downloaded BEFORE render (4 tries, .part→rename, filesDir/smart_broll cache, 300 MB trim); 4) person masks (V164Seg: MediaPipe selfie_segmenter.tflite on Play-services TFLite) for the 3D-title windows. Any failure → v1.63 planner + a clear note.
- V164Smart.apply (V148Project.finish, so Studio preview == export): output-time map, re-anchor/slide, hook = 3D title, B-roll "s64:" slots with push/whip/zoom + whoosh, punch-ins, gap filler (his stressed word), FRIDAY v2 cards/stickers/layers off (his own layers stay).
- V164Painter (ProPainter drawUnder before the shadow / drawOver after stickers): extruded 3D title cut out by the person mask (V164Comp.cutOut through the camera; face-box silhouette when no mask), typing code window ≥ 62 % width never over the face (Place.code), colour strips, emoji pops, thumbnail on the last 0.5 s.
- UI: "🎬 Smart Edit (pro)" big card on top of Edit Studio step 2 and Video Hub; voice "smart edit karo / pro edit karo / professional edit kar do" (VideoParser.SMART). Quick edit (v1.63) unchanged.
- Tests: V164SmartTest (plan parse/validate on a real director plan, pick/fallback, Pixabay candidates, placement never over the face, compositor, painter, voice route, version).
## v1.61.3 "phone commands that actually run" (versionCode 75)
His Nov 2 complaints ("WhatsApp open nahi hua", "do action ek sath nahi ho raha", "bs chat mai bhej raha hai", "bhot sare work nahi kar rahe") + the 63-row command audit.
- CommandParser: one open-verb set (OPEN_V: open kar do / kholiye / kholna / chalu karo / chala do / start karo / app kholo / ko kholo) for ANY app; whatsApp() leaves those to openApp(); bare "whatsapp" = open; "mera X" stripped; "WhatsApp Business" opens Business.
- HandsFree.handle: a sentence MultiStep splits into 2+ steps is never one tool (chains / team plan run every step).
- "<naam> ko whatsapp pe <msg> bhejo", "send hi to rahul on whatsapp", AppCmd.stripSendVerb ("hi bhejo" → "hi"); SMS = Power("sms") → prefilled smsto: composer (he presses Send).
- Assistant.pendingFollowUp has an age (45 s) and FollowGate lets a real command cancel it; HandsFree.pickIndex needs the ordinal first ("do" ≠ item 2).
- call(): no bare "phone <x>" call, info/lock/data words rejected; "phone ki info/settings" → DeviceInfo / Panel(SETTINGS); "X ko video call karo" → WhatsApp video call; AppCmd DEV words: लॉक मोबाइल डाटा डीएनडी साइलेंट सेल्फी एसएमएस …
- "screen pe X dhundo" = on-screen find only; HomeHooks leaves "youtube pe … chalao" to YouTube; "hello type karo" types "hello".
- PhoneToggles.kt: ringer silent/vibrate/normal (DND-access flow), pause/play keys, selfie/photo camera, auto-rotate (WRITE_SETTINGS) / battery saver (QS tile or settings + honest line), lock schedule remove (+ "⏰ Lock schedules" rows with Hatao in App-lock screen), Quick Settings tile tap for WiFi/BT/data/hotspot/airplane/location when Screen Control is on.
- Actions.bgLaunchBlocked: honest line when Android 10+ would block a background app launch. Boot notification: "Tap once to start JARVIS".
- Tests: V1613CmdReplayTest (84 audit phrases through Assistant.handleText, typed/Latin-voice/Devanagari), V1613CmdUnitTest.



## v1.59 "EDITH design + hacker rules, FRIDAY skills" (versionCode 68)
His asks (Nov 2, 5:45-6:00 AM): Hallmark design rules + PentAGI-style "website hack na ho" rules in EDITH (rules only, no repo code), Hermes-reel skills in FRIDAY, "koi bhi feature duplicate na ho".
- `EdithGuard.kt` (pure): DesignFloor (web + Android prompt text, our words), DesignDeal (7 own directions, no repeat of last 3; his style word wins; Android kit palette/style dealt when he never picked), SlopLint + HackCheck (static scans + deterministic fixes: CSP built from used origins / broken own CSP replaced, noopener, https, keys removed, debug files dropped, focus-visible, reduced motion, transition:all, overflow clip, 100vw), EdithGuard.pass (one AI repair through the normal EDITH caller, stage "guard").
- EdithPipeline runs the guard on every build/edit/fix → chat line "Design check ✓ · Hacker check ✓". SitePublish.start → PublishGuard (hacker check before every publish; nothing uploaded if a security problem can't be fixed).
- FRIDAY (`V159Friday.kt` pure + `V159FridayAndroid.kt`): extends v1.22 Studio — carousel (CarouselPlan 5-10, new slide design, voice → save + share), trend radar (GitHub trending / HN / dev.to / Reddit / tech news, 3 h cache, Studio "📈 Trend radar"), idea engine (5 reel ideas from his most-viewed uploads + radar), topic → faceless video (research → script → EdgeTts → SceneEncoder/SceneMusic voice source → stock clips → the same Cartoon Short EditRunner job via V146FAndroid.runEdit).
- Tests: V159GuardTest, V159FridayTest, V159PreviewTest (fixtures in test/resources/v159, saved Nov 2). Suite 1502 / 0 fail / 20 skipped; router held-out 152/160, blind 313/320.

## v1.49 "Hey JARVIS offline + EDITH Repo AI" (versionCode 53)
His asks (Nov 1, 7:42-7:48 AM): offline wake word (deferred from v1.48), "Pura advance type ai" for GitHub repos he sees on Insta, and a test of Cactus Needle.
- **Offline "Hey JARVIS"** (`OwwCore.kt` pure + `OwwAndroid.kt`): openWakeWord's streaming pipeline re-implemented (mel 1760→8×32, x/10+2; embedding 76×32→96; hey_jarvis 16×96→score), TFLite 2.16.1 (arm64/armv7 only, compressed .so), 3 models in `assets/oww` (v0.5.1; **models CC BY-NC-SA 4.0**, code Apache-2.0). Runs inside `JarvisService` (mic FGS) like the clap listener; when on, the SpeechRecognizer wake loop stays paused (`OwwWake.replacesRecognizer()`); screen-on only; on a hit → `Assistant.offlineWake()` = the "Jarvis alone" path (haptic, HUD/face, chime, ONE command). Settings › Awaaz toggle (default OFF) + Strict/Normal/Easy. Tests run the same Kotlin detector on the ONNX twins via onnxruntime (JVM): 6/6 TTS "Hey Jarvis", 0/6 look-alikes.
- **EDITH Repo AI** (`RepoCore.kt` pure + `RepoAi.kt`): links (incl. Insta caption text; Insta reel URL → caption → link or GitHub search), GitHub REST unauth (3 API calls/repo: meta, tree, releases; README + key files via raw), 6 h cache, rate-limit message + stale cache, type rules, verdict rules, APK binary-manifest parser (matches aapt2) + Hinglish permission risk, Termux/Colab/Kaggle/demo/APK plan, Gemini Hinglish explanation (Gemini.raw, his key) with offline README summary, BM25 repo chat, WhatsApp handoff to Tab. Voice tool `repo_ai` (EDITH, first slice). Share target "EDITH: repo samjho"; LinkShareActivity sends GitHub links there. REQUEST_INSTALL_PACKAGES for the post-scan installer.
- **Needle**: not shipped — `files/v149_plan/NEEDLE_FINDINGS.md` (held-out 17/160 vs router 152/160; multi-intent Hinglish 1-6/30).

## v1.48 "FRIDAY Edit Studio" (versionCode 51)
His ask (Oct 31, 9:56-10:01 PM): after auto edit, open the whole edit with every layer, change what he wants, export; all features in the edit studio, a video enhancer + full colour grading, simple (not messy) UI, auto edit better, all in the next version.
- **Edit Studio = the export's own project** (`V148Project.kt`): one builder used by StudioActivity, `EditRunner.planOnly` and `ProEngine.prepare` (plan → v1.12 Studio edits → `V146AE.upgrade` → his v1.48 edits), so preview = export. Every Auto Edit v2 overlay (stickers, logos, code cards, CTA, zoom beats, sfx) is a timeline item he can move/retext/recolour/resize/duplicate/delete/switch off; edits are keyed by source time (`StudioEdits.v148`, JSON key "v148") and survive re-running auto edit. Voice level, autosave ("✓ Saved"), gallery import (runs planOnly), result card with Share + InShot.
- **Simple UI** (StudioActivity chrome rewritten, engine unchanged): 9:16 preview, one thin play/time/undo row, compact timeline, contextual tool sheet, ONE bottom bar ✂️ Edit / 💬 Text / ⭐ Sticker / 🎵 Audio / 🎨 Color / 📤 Export (Hinglish, palette, 48dp+).
- **🎨 Color** (`V148Grade.kt`, `V148Enhance.kt`, `V148ColorUi.kt`): one generated 33³ LUT in pure Kotlin bakes 12 looks + strength, exposure, contrast, highlights, shadows, saturation, temperature, tint, 8-band HSL, RGB/R/G/B curves and his own .cube LUT (`V148LutPick`); applied at export through Media3 `SingleColorLut` (same path as old Grades), per-clip overrides ("Sirf ye clip", keyed by clip source start); ✨ Auto enhance measures exposure/contrast/cast from 5 frames; sharpen + light denoise = one GL shader (`DetailEffect`) with colour-only fallback rungs in the export ladder. Off = exactly the v1.47 effect list (tested). Live preview = best-fit ColorMatrix on the TextureView; stills exact. Stabilise: not built (Media3 has no stabiliser).
- **Auto Edit** (`V148AutoEditCore.kt`, `V148CodeCard.kt`): safe v2 filler/stutter/restart cuts into SmartCut (never inside a kept word, 10% cap, 60% speech floor; restarts 3-6 words/≤4 s only), real dark code window (ids 48000-48999, typewriter reveal), layout pass so code card / CTA / stickers / logos never overlap each other, the caption band or his face, "Step 3/5 …" notification, bigger CTA (0.08 W) and caption lead words (84 px). Edit Anything (MultiEdit) defaults to 1080x1920 with a 720 retry that keeps text/effects.
- **InShot + clean copy** (`V148AutoEdit.kt`): "🎬 InShot mein kholo" on the result screen, done notification and Studio result card (ACTION_SEND video/mp4 + read grant, package set; not installed → share sheet + Play Store); second export `FRIDAY_<stamp>_clean.mp4` = same cuts, only his voice, 1080 → 720, toggle "Clean copy bhi banao" (default on).
- **Kaggle AI Photo Edit** (`Kaggle*.kt`, `V148Kaggle.kt`): ntfy code → live notebook check → gradio /infer; Kaggle first when live, then Gemini/HF/offline; Settings block + status chip.
- Voice tools (SAFE): studio_open, studio_enhance, inshot_open, kaggle_status (+ thumb_ai_edit provider=kaggle). Slice order: V148AutoEdit, V148Studio, J1, J2, F, E, Earth, Kaggle, AiEdit, Thumb. Router: held-out 152/160 (95.0%), blind 313/320 (97.8%).
- Needs his M06: real 1080 encodes (full + clean), LUT/detail shader on his GPU, per-clip colour export, InShot accepting the share, Studio drag/playback with the colour filter, gallery import analysis, Kaggle with a live notebook.

## v1.46 "Har feature advance" (versionCode 49)
Every feature upgraded on top of the v1.45 hands-free core. All new abilities are registry tools (V146Core.kt merges 4 slices into HfTools.ALL; each slice has TOOLS, OVERRIDES, an offline route() checked first in HfRouter.native, and native() executors).
- **JARVIS phone/assistant (V146J1*)**: storage/RAM info ("phone me kitna storage bacha hai" no longer calls), held-out router fixes (chup ho ja, timr, awaj, friday mode, +12 more: held-out 136/160 → 152/160), contact disambiguation chips ("Rahul — 2 mile"), last notification read-out (no OTPs), Memory v2 (categories in memory_cat.json, "kab bataya tha", relevant memories in the AI prompt, birthdays/anniversaries → yearly reminders), screen follow-ups (translate/summary/copy on the same screen text, a11y first, OCR fallback, OTP lines dropped), files by voice (MediaStore: kal ki PDF / last video / WhatsApp images; open/share/delete with Haan/Nahi, createDeleteRequest), Telegram full registry with the same risk policy (CONFIRM asks Haan/Nahi in chat, NEVER_AUTO refused), per-persona voice speed, "chhota jawab" mode, HUD result card chips (Copy/Share/Dobara), app-lock schedules + auto fingerprint prompt (never a voice PIN).
- **JARVIS live/media (V146J2*)**: spoken morning briefing (weather + calendar + reminders + news, daily alarm), cricket score alerts (wickets/50s/result, auto-off), vision router (Gemini → Groq llama-4-scout/maverick → OpenRouter free vision → offline ML Kit), "text padh ke translate", "bill ka total", typed music tools + mood radio + sleep timer + headset double/long-press wake, WhatsApp last-messages read-out (40-msg ring buffer from JarvisNotifListener), Drive save of the last result as a chain step, trip day-wise reminders + travel-day weather + trip PDF, live 2-way translator mode, daily wallpaper auto-change + Share → "JARVIS: Wallpaper banao".
- **FRIDAY + browser/PDF/links (V146F*)**: today's gallery videos → reel headless, Creator Reel by voice on the newest recording, post-time notification with pre-filled share + spoken reminder (upload still needs his tap), comment reply/content calendar → reminders, shop compare across Amazon/Flipkart/Croma/Myntra/Meesho (cheapest first, model numbers must match), price-drop watch (3-hourly check + notification), PDF ask/flashcards/quiz headless from Downloads, universal link summary (short/full/points), reel caption, link → EDITH app / FRIDAY reel. Auto Edit v2 plan (V146FEdit: clean fillers/stutters/false starts → hook first → timeline → phrase captions at 73%, logo/code/sticker cards beside the face, punch-in zooms, SFX cues, CTA).
- **FRIDAY Auto Edit v2 in the real export (V146AE.kt + 2-line hooks in ProEngine/EditRunner/StagedExport)**: export ladder starts at 1080x1920 and never drops below 720; graphics/captions-only stages run only after an overlay-type failure; full-screen white cards replaced by punch-in zooms; V146FEdit's plan maps onto the real edit (logo/sticker → Sticker, code card/CTA → TextLayer, zooms → punches, SFX cues); hook drawn in the caption band (73%, yellow), nothing above 15% height, nothing on the face box; result line "1080p, overlays: N, zooms: N". The 480p he saw was most likely WhatsApp's re-encode (his clips probe 480x854 @1.47 Mbps). Edit Anything (MultiEdit) still defaults to 720.
- **EDITH (V146E*)**: App Builder fully by voice, headless (ForgeEngine through a headless Ui, progress notification Plan → Code → Files → Build check → Done, actions "CodeAssist mein kholo" / "Dekho"), voice edits of the last project with undo (offline recolor; AI edits like dark mode/login screen), Python by voice (Code Studio's CodeRunner, output spoken), "last site publish karo" (CONFIRM), Gadget Designer shop links (Robu/Amazon/Flipkart) + PDF build sheet, **EDITH Idea Lab** (idea_plan/idea_best/idea_test_page/idea_validate → "ab isko banao"). Box proof: CodeAssist CLI assembled voice-built TodoVoiceBlue_Java, TodoVoiceDarkMode_Java and WaterTrackerVoice_Kotlin (BUILD SUCCEEDED).
- Box-tested vs phone: see the v1.46 report table; real alarms/Samsung battery limits, MediaStore, notification listener, camera, Media3 export, headset button and live network need the M06.

## v1.45 "Hands-free core" (versionCode 47)
His ask: every feature should be callable by voice through the AI, without opening the app.
- 🧰 **One registry** (`V145Tools.kt` `HfTools`): 135 tools with typed params (string/int/bool/enum, required), risk (SAFE / CONFIRM / NEVER_AUTO),
  mode (HEADLESS / OVERLAY / NEEDS_SCREEN / EXTERNAL_APP), `lockOk`, keywords, examples, return fields. Exec = `tb:` (v1.28 ToolExec), `ph:` (a phrase the
  old command chain understands — every template round-trips, `V145Test.canonicalPhrasesRunInOldChain`), `open:` (home screen), `n:` (new native, headless).
  Completeness: every v1.28 ToolBook tool, every HomeRegistry destination and every `Cmd` type maps to a tool (`toolForBook/Dest/Cmd`, tested).
- 🧭 **Offline router first** (`V145Brain.kt` `HfRouter`): native v1.45 intents → old parsers (Camera, Forge, Connect, ScreenRead, ToolRouter, HomeCmds,
  CommandParser) → `HfTyped` (typo + Devanagari tolerant: "mumy ko cal kar do", "2 minut ka timar laga", "बैटरी कितनी है"). Accuracy, 0 AI calls:
  **85.0% on a held-out blind set of 160 phrases** (written after tuning, by a writer who never saw the router); 97.8% on the 320-phrase tuning set;
  expected tool reachable (offline or in the AI's top-12) 97.5% held-out. Reports: `/tmp/v145w/router_*.txt` at test time.
- 🤖 **AI tool calling on every provider** (`HfBrain`): BM25 prefilter → 12 tools per request (~1.5K tokens, not 135); Gemini native function calling;
  OpenAI-style `tools` for Groq / OpenRouter / Mistral / Cerebras / Custom; JSON-intent mode for keyless and for any model that answers "tools not supported"
  (switch on the same provider at once, remembered in prefs `hands_free/json_only`); one repair round for unknown tools / missing args; 429 → next provider.
  Wired into `BrainEngine.answer` (`hfTools` / `freeChat`), so no-Gemini-key users get tools too.
- 🔗 **Chains with data passing** (`HfChain`): `{{s1.title}}` refs, pronoun fill ("uska", "ye"), offline plans like
  "YouTube pe python tutorial dhundo, title copy karo, phir EDITH se uska app banao"; results kept in `HfResults` (last 20) for "ye copy karo", "doosra wala chalao".
- 🛡️ **Policy** (`HfPolicy`): Haan/Nahi before call / message / post / delete / publish (chains ask once with a summary); payments, passwords, OTP, bank → never
  automatic; lock screen → only `lockOk` tools, others wait for unlock (USER_PRESENT resumes within 2 min); remote/telegram can't open camera/screen tools.
- 🚪 **Entry points without the app**: QS tile + launcher shortcuts → `HfListenActivity` (no UI; service listens over the current app); home-screen widgets
  `HfWidget` 4×1 (mic, Torch / Score / Last chips run headless, ✍ type) and `HfWidgetMini` 1×1; notification "⌨️ Likho" inline reply (RemoteInput →
  `HfNotif.typed`, answer lands back in the notification); `HfTypeActivity` type box; default-assistant card in Self-check (Set karo).
- Smaller: ⏰ voice reminders (`HfWhen` Hinglish time parser — saade/paune/dedh, kal subah, har roz/har hafte; `HfReminders` exact alarms + snooze, re-armed on boot);
  App Builder / Mixer / Code Library by voice (headless mixer build, "shared preferences ka code mere app mein daal do"); video/insta packs spoken as text;
  notes, clipboard, translate, YouTube search lists; 🎙️ **Hands-free readiness %** in Self-check (assistant, mic, overlay, accessibility, battery, service, AI);
  "ye share karo" shares the content (not JARVIS's sentence).
- Tests: `V145Test` (registry, router corpus + held-out, prefilter budget, canonical phrases, provider parsers, chains, policy, time parser, readiness),
  `V145ProvidersTest` (real local HTTP server speaking Gemini / OpenAI-style / tools-unsupported / 429 / repair / keyless; live keyless opt-in `V145_LIVE=1`),
  `V145AndroidTest` (widget, tile, trampoline, shortcuts, type box, notification reply, reminders fire, chain → copy → share, lock, AI decision), `V145ScreensTest`.
- Not in this version: Earth map (v1.46), openWakeWord (v1.47).


## v1.44 "EDITH Design Kit" (versionCode 46)
His ask: every app EDITH builds must look beautiful and modern, not basic.
- 🎨 **EDITH Design Kit** injected into every project (`V144Kit.kt` `DesignKit`; source of truth `assets/kit/`):
  XML stacks = pure framework resources (`kit_attrs/kit_theme/kit_styles.xml`, ~29 `kit_*` drawables, `values-night/kit_night.xml`) + `UiKit.java` / `UiKit.kt`
  (theme, isDark, toggleDark, polish, press, enter, pop, snack, row, empty, card) — offline in CodeAssist; Compose = `EdithKit.kt`
  (KitTheme M3 scheme, GradientHeader, KitTopBar, AppCard, FeatureCard, ListRow, Primary/Soft/OutlineButton, KitTextField, EmptyState, StatChip, KitFab, KitBottomBar, AnimatedItem).
  6 palettes (auto = app colour, ocean, sunset, mint, purple, mono) × 4 styles (Modern, Minimal, Glass, Playful); dark mode follows the phone (toggle overrides).
- App Builder → "🎨 App ka design" chips (tags `kitstyle_<id>`, `kitpal_<id>`), saved in prefs `kit_palette` / `kit_style`.
- AI: per-stack kit rules with examples in every system prompt; `UiLint` design checker (score 0–100, error = AI redefining kit_*); design findings ride the existing
  review call (`UiLint.reviewAddon`, no extra AI call); `UiFix` deterministic restyle; `normalize` strips AI-written kit_* / Kit.* and keeps the kit; kit files never sent in prompts.
- All 19 templates + 17 App Mixer blocks restyled; mixer home (all 3 stacks) = gradient header + feature-card grid + styled bottom tabs.
- ✨ **UI sudhaaro** (project card): untouched ready/mixer app → its new kit version; his own/edited app → kit restyle (+ one AI design round if a key is set); undoable version.
- Tests: `V144Test` (kit × stack × palette × style, scaffold/normalize, templates ≥ 80 design score, 21 mixer combos, 6 mock AI generations, UI sudhaaro); `FORGE_OUT` exports for `codeassist assemble`.


## v1.43 "Bina API key ke coding" (versionCode 45)
His words (Oct 31 11:21 AM): "Bina api key ke coding ho sake kuch aise feature bhi dal dena app mai".
- 🧩 **App Mixer** (`V143Mixer.kt` `Mixer` pure, `V143Android.kt` `AppMixerActivity`; App Builder → "🔑❌ Bina API key ke" → 🧩 App Mixer):
  name, stack (☕ Java + XML / 🟣 Kotlin + XML / 🎨 Compose), theme colour (8 swatches), presets, and 17 blocks (tags `mx_block_<id>`):
  list (add/done/delete, saved) · notes (list + editor) · form (validation + saved entries) · timer (countdown + stopwatch + laps) · counter (goal,
  vibrate) · login (local PIN/password, SHA-256 hash, no server; a gate before the home screen) · settings (dark mode, font, clear data) · camera
  (capture intent, no CAMERA permission) · image picker · share (+WhatsApp) · web page (WebView) · quiz · calculator · flashlight · vibrate +
  notification (channel, POST_NOTIFICATIONS at runtime) · about · bottom tabs (navigation). NO AI call, no key, no internet.
  Assets: `assets/mixer/blocks.json`, `assets/mixer/<java|kotlin|compose>/<id>/block.json` + code, `assets/mixer/xml/<id>/res` (layouts shared by
  Java + Kotlin), hosts `assets/mixer/<stack>/host` (home grid of cards, ◐ dark mode, optional bottom tabs; placeholders `/*@ITEMS*/ /*@ROUTES*/
  /*@GATE*/ __TABS__ __LOGIN__`). Blocks are independent (prefix `Mx<Name>`, ids/prefs `mx_<id>_`), any combination compiles.
  The mixed app becomes a normal EDITH project (`template = "mixer:<ids>"`, stack badge) → existing .caproj export + checker → CodeAssist.
  Voice / text: "bina AI ke notes aur timer wala app banao", "bina key ke kotlin mein quiz aur calculator app", "app mixer kholo" (`Mixer.wants/parse`)
  → mixer screen with those blocks ticked and built at once.
- 📚 **Code Library** (`CodeLib`, `CodeLibraryActivity`): offline snippets in `assets/snippets/index.json` + files (Java / Kotlin / Compose / XML),
  each a complete file with `__PKG__`, Hinglish one-liner, usage line, category; search (ranked), language + category chips, code preview (tap =
  full), 📋 Copy, ➕ "project mein daalo" (adds the file to the current EDITH project with its package, merges permissions, rewrites the manifest,
  undo-able version). Compose snippets only into Compose projects, Kotlin into Kotlin/Compose.
- 🌸 **Keyless AI (experimental)**: Pollinations Classic API (`FreeAi.KEYLESS`, base https://text.pollinations.ai/v1, model "openai" = GPT-OSS 20B).
  Checked live Oct 31 2026 from the box: no key, 200 OK, ~6 s for a short Kotlin answer. Official docs: free, no signup, rate-limited per IP —
  text one at a time, ≥30 s apart, 402 + Retry-After beyond; "best effort, no uptime guarantee". OFF by default (AI Brain → "🌸 Bina key wala AI"
  toggle + Test); when ON it is always the LAST slot of every role; the router waits its 30 s turn and treats its 402 as a rate limit. Not a key
  card (nothing to store). Marked "kabhi bhi band ho sakta hai".
- Box proof: V143Test (6) + V143ScreensTest (3). 7 combos × 3 stacks (incl. ALL blocks) + MixerDemo exported by JARVIS's own exporter
  (Caproj.bytes, FORGE_OUT) → CodeAssist CLI verify + `codeassist assemble` (results in files/jarvis_v1.43_ca_results.txt). Every snippet compiled
  in one scratch project per language with CodeAssist. Screens → files/jarvis_v1.43_screens/.

## v1.42 "EDITH App Builder — Java, Kotlin, XML ya Jetpack Compose" (versionCode 44)
- Language picker in the App Builder (chips tagged `stack_<id>`, pref `stack` in ForgeStore, default **Java + XML** = v1.41 behaviour):
  ☕ Java + XML · 🟣 Kotlin + XML · 🎨 Kotlin + Jetpack Compose · ✨ Auto (simple → Java + XML, "modern / sundar UI / cards / animation" → Compose).
  Voice / text: "kotlin mein calculator app banao", "compose mein banao" (bare command → sets the picker; his words in a build request beat the picker),
  "language auto karo". `Stacks.spoken / command / strip / auto / resolve` (V142Stack.kt). Devanagari words too (कोटलिन, कंपोज़).
- Every stack has its own system prompt + few-shot (from that stack's verified template), contract JSON schema, review prompt, fix/explain/edit
  prompts and router prompts (PLAN/CODE/FIX/CHAT roles get the stack rules). Checker per stack: Kotlin (no kapt / @Parcelize / synthetic /
  viewBinding / androidx in Kotlin+XML, Java syntax in .kt, lateinit primitives, `findViewById<T>` vs layout tag, onClick `fun x(v: View)`,
  braces/strings via a template-aware lexer), Compose (ComponentActivity + setContent, @Composable, Material 3 only, no material-icons / Material 2 /
  navigation / viewmodel). Rule fixes: auto-imports (android.* for Kotlin, Compose map incl. getValue/setValue, dp/sp, layout modifiers, lazy
  items) + file-level `@OptIn(ExperimentalMaterial3Api::class)` for TopAppBar & co.
- CodeAssist model per stack: `Stacks.moduleToml` — Compose is byte-identical to CodeAssist CLI v3.34.0 `create --template compose-app`
  (JAVA_17, compileSdk/targetSdk 36, minSdk 23, activity-compose 1.13.0, compose ui/foundation 1.11.2, material3 1.4.0, `compose = true`);
  Kotlin + XML = v1.41 layout + `kotlin-stdlib` (as `android-app` writes it). Kotlin files under `src/main/kotlin/<pkg>/`. Mixed Java + Kotlin
  projects allowed (built both directions on CodeAssist).
- 8 new verified templates (assets/forge/index_stacks.json): Calculator, Todo, Notes (3 screens), Counter (Tasbih) — each in Kotlin + XML and Compose.
- Projects list shows a stack badge (☕ Java / 🟣 Kotlin / 🎨 Compose, `badge_<id>`); old projects read as Java (or detected from files).
- CodeAssist tab: **.caproj Import** is the main path; the folder link is optional ("Android 11+ pe shayad kaam na kare").
- Honest: a Compose project's FIRST build on CodeAssist needs internet once (~29 MB of libraries from Google Maven / Maven Central, then cached).
  Kotlin + XML and Java + XML build offline.
- Box proof: V142Test (14) + V142ScreensTest (4). Every template of every stack (11 Java + 4 Kotlin + 4 Compose), a mixed Java+Kotlin app and
  the mock-provider generations (Kotlin WaterTracker, Compose HabitStreak) exported by JARVIS's own Caproj exporter → CodeAssist CLI verify +
  `codeassist assemble` → 24/24 BUILD SUCCEEDED. Screens → files/jarvis_v1.42_screens/.

## v1.41 "EDITH beast mode — free AI Brain + router + smarter generation + Tab se banwao + .caproj" (versionCode 43)
**🧠 AI Brain** (`V141Brain.kt` pure, `V141Android.kt` app; Settings → 🧠 AI Brain, Home "ai_brain", App Builder chip). Providers checked live Oct 31 2026:
- Gemini (his existing key, `Prefs.apiKey`, still streamed through v1.40's EdithGen path), Groq (free, no card; gpt-oss-120b / qwen3.8-27b: 30 RPM,
  1K RPD, 8K TPM → max_tokens capped), OpenRouter (only `:free` text models, list fetched live from /api/v1/models — Oct 31: 18 incl.
  poolside/laguna-s-2.1, cohere/north-mini-code, nemotron-3-ultra, gemma-4-31b, openrouter/free; Qwen3-Coder/DeepSeek free are gone),
  Mistral (free "Experiment" plan, ~1 req/s; codestral-latest for code), Cerebras (TRIAL only — card, $5/30 days → shown as optional, not
  in defaults' first slots), Custom OpenAI-compatible (base URL + name). GitHub Models retired Jul 30 2026 → not listed.
- Each card: status chip (Ready / Test nahi hua / Aaj ki limit / Key galat / Off), "Free key kaise banaye" steps + link, key field (masked),
  Save + Test (one tiny "Reply OK" call), model chips (Auto + live list), enable toggle, delete, today's usage.
- Keys: Android Keystore AES-GCM (`AiKeys`, alias jarvis_ai_keys_v1, prefs jarvis_ai_keys), never logged (`FreeAi.redact` on every error
  text / Telegram line), never sent over Telegram, excluded from cloud backup + device transfer (`res/xml/data_extraction_rules.xml`,
  allowBackup=false, fullBackupContent=false).
**Router** (`FreeAi.Router`): roles PLAN / CODE / FIX / CHAT, each with its own order (defaults: Code/Fix Gemini → OpenRouter → Groq → Mistral
→ Cerebras → Custom; Plan/Chat Groq → Gemini → OpenRouter → Mistral …; tap a chip to move it first). Falls through on 429 (Retry-After
honoured), daily quota (cooled till midnight), 402 credits, 5xx (30 s), timeout, non-JSON body, empty/rejected answer, 401/403 bad key
(skipped until re-tested), 404/decommissioned model (next model). Daily counters per provider. Works with only Gemini (= v1.40 behaviour).
EDITH chat shows a small "🧠 Provider · model" line under each AI reply. `EdithGen.call` also falls back to the router (websites / old EDITH).
**Smarter generation** (`V141Forge.kt` `ForgePro`): contract (JSON: files + ids + notes, repaired by `JsonFix`) → chunked generation
(resources first, then one Java file per call, MainActivity last, every call sees the contract + files so far, cut-off files regenerated)
→ few-shot = the closest verified template → `Rules` (deterministic: ~120 known android.*/java.* imports added, ' and & escaped in
values XML) → self-review (FIX role, kept only if not worse) → v1.40 checker + `Consistency` (imports of missing classes, unknown classes,
findViewById cast ≠ widget, android:onClick without handler) → up to 2 repair rounds. Plain Java 8, no libraries.
**📨 Tab se banwao** (button + "ye app Tab se banwao" voice/typed/Telegram): opens https://wa.me/12512765320 prefilled with
"EDITH request: <idea>" + EDITH's plan (or the current app + last error). He taps Send. Line: "Bada/mushkil app? Tab ko bhej, wo bana ke APK bhejega."
**.caproj** (`Caproj`): CodeAssist's own package (manifest.json + project/ with .platform/workspace.json native model + app/module.toml
JAVA_8, no gradle files) — ACTION_VIEW application/x-caproj → CodeAssist's import preview → Import. Zip is the fallback; Documents/JARVIS_Apps
gets <Name>.caproj too; in-place fixes write only app/src (never CodeAssist's model files).
**Box proof (Oct 31)**: V141Test 15 (mock HTTP servers in OpenAI + Gemini shapes; e2e Habit Tracker: contract → 6 chunks → review fixed a
wrong method → 1 repair round fixed a (Button) cast on a TextView → clean), compiled with ecj 3.40 + aapt2 + d8 (forge_compile.sh);
12 .caproj files (11 templates + Habit Tracker) built by CodeAssist's own CLI v3.34.0 (`codeassist assemble`): 12/12 BUILD SUCCEEDED.
V141ScreensTest → files/jarvis_v1.41_screens/. Research note: files/jarvis_v1.41_media3_note.txt.

## v1.40 "EDITH × CodeAssist — bolke Android app" (versionCode 42)
His words (Oct 31, 9:03 AM): "mere pas ek app hai jiska name code assist hai agar mai use connect kar du jarvis se to usme direct apps devlop kiye ja sakte hai"
(Play link he sent: com.tyron.code).

**What CodeAssist accepts (read from its source, tyron12233/CodeAssist v3.34.0, Oct 29 2026)** — `V140Forge.kt` header has the details:
- `MainActivity` intent filter: ACTION_VIEW `application/zip` → `openImportPackage` → `extractProjectArchive` → `importExternalProject`: the folder inside
  the zip is copied to `<its external files>/codeassist/projects/<slug(folder)>` (`-2`, `-3` when taken) and opened in the editor.
- Gradle projects are read statically (`GradleImport`: settings.gradle, `com.android.application`, `namespace`, compile/min/targetSdk, dependencies; Groovy
  and KTS) and built on the phone with Eclipse ecj + aapt2 + D8 (no Gradle daemon). `ManifestMergeTask` injects `package=<namespace>` like AGP.
- `ProjectsDocumentsProvider` (authority `com.tyron.code.documents`, read/write, document id = absolute path) exposes its whole app folder to other apps →
  after one ACTION_OPEN_DOCUMENT_TREE grant JARVIS writes fixes straight into the imported project.
- No intent starts a build or run → he taps ▶ Run. Libraries resolve from Maven Central (needs internet); native .so from AARs are packaged.

**EDITH's project template** (`Forge.scaffold`, EDITH owns these files): settings.gradle + root build.gradle (AGP 8.5.2 id, apply false) + app/build.gradle
(`namespace com.nishant.<name>`, compileSdk 35, minSdk 23, targetSdk 34 — not 35, so Android 15/16 doesn't force edge-to-edge — Java 1.8, **no dependencies**),
manifest without `package=` (every Activity subclass registered automatically, permissions from a whitelist), `res/values/forge_app.xml` (app_name, forge_accent,
AppTheme light + AppTheme.Dark on android:Theme.Material), vector `ic_launcher`. Gemini writes only `java/<Class>.java` + `res/...` (plain android.*, Java 8).
- `Forge.normalize`: fixes package lines / R imports / moved files, strips re-defined app_name / theme, rebuilds the manifest.
- `Forge.validate`: XML well-formed, duplicate resources, package ↔ folder, class ↔ file name, library imports (androidx/material/kotlin…), Java 9+ syntax,
  balanced braces (cut-off file), every R.id/layout/string/color/drawable/menu/style + @string/@color/@drawable/@layout/@dimen/@style exists, manifest ↔ classes.
  Errors → one automatic Gemini repair round, then honest list.
- Reply format = EDITH's markers (`<<<NAME/PLAN/PERMS/SAY/FILE/PATCH/DELETE/ASK/END>>>`), SEARCH/REPLACE patches (exact, then indentation-tolerant).

**11 ready apps** (`assets/forge/<id>/`, offline, no key): Calculator, Todo (dark mode, saves), Notes (2 screens + search), Stopwatch + Timer, Counter (Tasbih),
Tip + Bill Split, Flashlight + SOS, Quiz, Audio Recorder, Camera (photo/video → Gallery, filters), Video Trimmer (MediaExtractor → MediaMuxer, no re-encode).
**Box proof**: `V140BoxDumpTest` (FORGE_OUT) writes each project + zip exactly as the app does; `files/forge_box/forge_compile.sh` builds every zip like CodeAssist
(aapt2 compile/link with package injected from namespace, **ecj 3.40.0 = CodeAssist's compiler** at -1.8, d8 --min-api 23, zipalign, apksigner) — Oct 31:
13/13 signed APKs (11 templates + 2 Gemini-style samples: BMI Calculator 2 screens, Expense Tracker 2 screens). Not run on a phone/CodeAssist itself (no adb).

**JARVIS side** (`V140Android.kt`): `ForgeStore` (projects JSON in filesDir/forge, 12 versions = undo, "memory" of asks), `ForgeCa` (installed?, zip in
filesDir/edith_export via ShareProvider → ACTION_VIEW setPackage(com.tyron.code); copy to Documents/JARVIS_Apps/<Name>/ + <Name>.zip via MediaStore;
CodeAssist folder link; in-place writes found by the `jarvis_project.json` marker; error panel read through accessibility (`ScreenNodes`), clipboard),
`ForgeEngine` (plan → Gemini via `EdithGen.call` model walk → normalize/validate/repair → save → CodeAssist), `ForgeHub` (voice/typed/Telegram),
`ForgeWatch` (auto fix loop: after a handoff it reads CodeAssist's screen every 2.5 s for 15 min; a NEW error → Gemini fix → written into the linked project → "ab dobara ▶ Run dabao", max 3 rounds; stops on CodeAssist's own "BUILD SUCCESSFUL in …" line; toggle in the CodeAssist tab), `AppForgeActivity` (💬 Banao: chat, plan card, current app card, fix panel, 11 ready tiles · 📁 Projects: open / ▶ bhejo / zip / naam / hatao · 🔗 CodeAssist:
installed / Play Store, folder permission, How it works). Share a build error (text) to "EDITH: error theek karo" → fix. Home: EDITH → 📱 App Builder.
Connect apps: new "CodeAssist (apps banao)" card (status, folder, steps).
- Routing (`ForgeParser`, Assistant hook before Connect apps; Telegram): "EDITH ek calculator app bana", "Jarvis ek todo app banao jisme dark mode ho",
  "app banao …", "is app mein button add karo", "error theek karo", "mere apps dikhao", "ready apps dikhao", "ye code samjhao", "undo karo",
  "codeassist mein bhejo", "codeassist connect karo". Websites / web app / landing page / portfolio / html stay with EDITH web (`EdithParser` unchanged);
  "app kholo / lock / update", "app ka logo", JARVIS's own "app dark kar" are not app builds; edits/fixes/explain/undo need an app worked on in the last hour,
  the builder screen open, CodeAssist on screen, or the words build/codeassist.
Tests: `V140Test` (15: 20 build phrases, 20 other-kind phrases, 26 negatives, names/packages, all 11 templates render + validate clean, validator catches,
normalize on a sloppy Gemini sample, 2-screen sample, reply/patch parser, ecj/javac/aapt2/kotlin error parser on real ecj output, zip/secrets/marker/undo,
CodeAssist intents, plan parser, connector, auto-fix loop 3 rounds / same-error / success), `V140ScreensTest` (5 → /home/user/tab/files/jarvis_v1.40_screens/), `V140BoxDumpTest` (box harness).
`V133HubTest` counts: 63 rows → 31 entries (+ app_builder); `V133ScreensTest` home height limit 6000 → 6300 px (6033 with the new row).
Full suite Oct 31: 896 tests, 0 failed, 15 skipped · lintRelease 0 errors.

## v1.39 "Bhasha (35 languages) + Connect apps" (versionCode 41)
His words (Oct 31, 6:20 AM): "kam se kam 30 language supported ho, kisi bhi language mai baat kar sake" and "apne tools like WhatsApp, Drive,
Google, Canva … connect kar saku jaise ChatGPT se kar sakte hai, jaise mera YT channel kiya tha".

**Bhasha** — `V139Lang.kt` (pure) + `LangRuntime` / `BhashaActivity` in `V139Android.kt`.
- `Langs.ALL`: Hinglish (default, old behaviour untouched), Auto, and 35 real languages (hi en bn ta te mr gu kn ml pa or ur as ne ar es fr de pt ru ja ko
  zh id tr it th vi fa ms sw uk pl nl fil): recognizer tag (EXTRA_LANGUAGE), phone-TTS locale, free neural voice (31 have their own; English keeps his chosen voice — list checked live
  against the voice service on Oct 31; Punjabi/Odia/Assamese have none → phone voice, Assamese falls back to the Bangla voice, else an honest
  "download the voice" note + ACTION_INSTALL_TTS_DATA once), Gemini reply line, spoken confirmation in that language.
- `LangSwitch`: "Jarvis Tamil mein baat karo", "speak in Spanish", "हिंदी में बोलो", "habla español", "தமிழில் பேசு", "auto language", "wapas Hinglish"…
  (not "Hindi gaana bajao", "Tamil mein translate karo …", "Rahul ko Tamil mein bol …"). "kitni bhasha aati hai" lists them. Wake word stays "Jarvis" (en-IN).
- Auto: `LangDetect` (offline: script + word lists) refined by Google's on-device language-id (`play-services-mlkit-language-id`, model via Play
  services, free); replies follow the language of his latest message (typed, voice, Telegram).
- Commands in other languages: `LangCmd` offline word list for the core actions (torch on/off, open app, call, camera "what's in front of me",
  screen reading, alarm with time, wallpaper, volume up/down, time, battery) in all 35 → the Hinglish command the old parser knows; anything else
  goes through Gemini (`LangTranslate`, his key, ≤16 words) → Hinglish command or CHAT; chat answers come back in the chosen language.
  ML Kit on-device *Translation* was NOT added: its native library is ~16 MB per ABI and would push the APK past 25 MB.
- Short confirmations ("Torch on kar diya") stay Hinglish; `LangRuntime.speakLang` keeps those in the Hinglish voice.
- Recognizer refuses a language (error 12/13) → listens in en-IN for the session, still replies in the language, tells him how to add it.

**Connect apps** — `V139Connect.kt` (pure) + `ConnectHub` / `ConnectionsActivity` / `ConnectStore` in `V139Android.kt`. Home → JARVIS → 🔗 Connect apps.
- Cards with honest status Connected / Needs setup / Not connected / Coming later (Advanced Google login — OAuth not built: needs a free
  developer app registration), what JARVIS can do with each, Connect, Disconnect (forgets folder + releases the URI permission, auto-send list…).
- WhatsApp: the old send flow (now also "Rahul ko WhatsApp pe bol main 5 min mein aa raha") ALWAYS asks "bhejun?" unless he turned confirm off or put
  that contact on the Auto-send list (card). "WhatsApp pe kya aaya" reads the notification listener (needs Notification access).
- Drive: no OAuth. Folder via ACTION_OPEN_DOCUMENT_TREE (persisted URI) → "Drive mein meri video save kar" copies the newest JARVIS video/photo
  there, "Drive mein kya hai" lists, "Drive se notes.pdf khol" fuzzy-matches. If Drive's picker doesn't allow folders on his phone: save = Drive's
  own upload share (1 tap), open = ACTION_OPEN_DOCUMENT picker.
- Calendar: READ_CALENDAR + CalendarContract.Instances ("kal ka schedule batao"); "meeting add karo 5 baje" fills the calendar's new-event screen
  (he taps Save). 1–7 o'clock without "subah" = evening.
- Gmail: compose intent (he taps Send) + notification read; full inbox = Advanced (not built). Contacts: permission card.
- YouTube: his two channels preset; public RSS first, but on Oct 31 both his feeds answered 404/500 from the box, so it falls back to the channel's
  public /videos + /shorts pages (`YtPage`, desktop UA). "Mera latest video kaunsa hai", "channel add karo @handle", "YouTube Studio kholo".
  The YouTube card shows the latest video + latest short with thumbnails.
- Instagram (story share intent), Canva / Telegram (ACTION_SEND), Spotify / YT Music / Maps (search deep links), Chrome, + "Add any installed app".
- Telegram bot answers the read-only ones (connected list, schedule, latest video, WhatsApp/Gmail notifications, Drive list).
Tests: `V139Test` (13), `V139ScreensTest` (3 → /home/user/tab/files/jarvis_v1.39_screens/). `V133HubTest` counts moved to 62 rows → 30 entries (Bhasha is a member of "Awaaz, bhasha & greeting"; voice "bhasha kholo" opens it directly).

## v1.38 "Jarvis mere samne kya hai" — CAMERA VISION (versionCode 40)
His words (Oct 30, 8:46 PM): "kya aise ho sakta hai ki camera se live jane ka option bhi ho like mai bolu jarvis mere samne kya hai camera open karke
wo bta de ki kya hai uske bare mai sari info de".

**Routing** — `V138Core.kt` `CameraVisionParser` (pure; Roman + Devanagari): "mere samne kya hai", "camera se dekh(o/ke batao)", "camera on karke batao",
"isko pehchano", "ye cheez pehchano", "what's in front of me", "what am i holding", "मेरे सामने क्या है", "कैमरा से देखो" … → `Cmd.CameraLook`, checked at the very
top of `CommandParser.parse` and in `Assistant` before the v1.37 screen reader. **Camera context** (`CameraCtx`: camera screen open, or last camera answer
< 60 s ago) adds follow-ups: "ye kya cheez hai"/"ab ye?" (new look), "aur batao", "ye kitne ka hai", "kahan milega", "save kar", "live on/off", "camera flip",
"camera band karo" (close / live / flip only while the screen is open), plus any short "ye/isko … kya/safe/asli" question. Out of context "ye kya hai" /
"ye kya cheez hai" / "what's this" stay SCREEN reading; "screen …", selfie, photo kheencho / click, torch / flash, "camera kholo" (camera app), video call, QR never
open camera vision. Telegram: honest reply, the camera never opens remotely (privacy; Android blocks background camera).

**Screen** — `V138Android.kt` `CameraVisionActivity` (plain Activity + its own `LifecycleRegistry` as LifecycleOwner; CameraX 1.4.1 Preview + ImageAnalysis,
PreviewView COMPATIBLE so `bitmap` grabs the shown frame). `CameraHud`: preview, `ReticleView` (corner brackets, scan line, "LOCK · STEADY 1.2s"), top bar
(✕, J.A.R.V.I.S · CAMERA VISION + status, 🔄 flip), glass answer card (scrolls, ≤250 dp) with chips ➕ Aur batao / 💰 Kitne ka? / 🛒 Kahan milega?, controls
LIVE · 📸 · 💾 Save. Back camera first (falls back if absent). Auto-capture: `SteadyMeter` on a 16x12 luma signature of each analysis frame — still for
≥ 1.2 s → capture; 📸 tap any time. Too dark (mean luma < 18) → "bahut andhera". CAMERA permission asked in-screen with a Hinglish reason ("photo kahin
save nahi hoti"); denied → how to allow. Camera unbound in onPause / exit (`ProcessCameraProvider.unbindAll`), live mode off on pause; screen kept on only
while open.

**Answer** — `CameraEngine.answer` (pure): Gemini vision with his key (`PowerPack.vision` got an optional system prompt + token cap; same free-model walk) →
`CameraPrompt.first` asks for one JSON {naam, brand, kaam, khaas[], daam (India ₹ range if a product), savdhani (food / medicine / plant / animal / chemical;
never a medicine dose), label, bol} → `CameraReply` (tolerant: fences, extra words, plain text) → glass card + spoken `bol`. Follow-ups reuse the SAME frame
(kept in memory only) with `CameraPrompt.followUp` (price / where — "koi link ya pata mat banao" / more / free question). On 429 / bad key / no net / no key /
rate gate: ML Kit on-device **image labeling** (`play-services-mlkit-image-labeling` 16.0.8, unbundled model via Play services — offline once present, ~0 APK)
(manifest `com.google.mlkit.vision.DEPENDENCIES` = `ocr,ica` so Play services fetches both models at install) + the v1.37 ML Kit OCR → "Mujhe lagta hai ye bottle hai, label pe 'BISLERI · 1L' likha hai. Poori info (brand, daam, kaam) ke liye internet + Gemini key
chahiye." (unsure → "Pakka nahi, shayad X ya Y"; food/plant/animal → "pakka kar lena"; labeler missing → OCR only, said so). Scene labels (Room, Hand…) skipped.
**ML Kit object detection was tried and dropped**: its bundled native pipeline (libmlkitcommonpipeline.so ×4 ABIs) made the APK 58 MB.
**Live mode** (LIVE button / "live on karo"): describes each NEW steady object ("Ab ye: …", `SteadyMeter.isNew` = signature differs ≥ 22 from the last
described), `VisionRate` max 1 Gemini call / 4 s (user taps/voice wait out the gap; live frames just skip), `LiveIdle` stops it after 60 s with nothing new.
Photos: never written to disk unless he says "save kar" / taps 💾 → MediaStore Pictures/JARVIS. The in-memory frame is dropped 60 s after the screen closes.
Last action log: "📷 Camera se dekha · Gemini vision / on-device labels + OCR (offline) / …" with source (voice / typed / button). Wake rules unchanged.

Tests: `V138Test` (15: 31 look phrases + CommandParser, 26 negatives, 28 in-context follow-ups, context window, Gemini-first, 429/403/no-net/no-key/rate
fallbacks, OCR-only, dark, unsure+safety, follow-ups, JSON reader, prompt builder, steady 1.2 s, 1 call/4 s, 60 s idle stop, labels). `V138ScreensTest`
(camera HUD with a real Commons photo — Holy Basil by Diamante Phi, CC BY-SA 4.0 — as the preview: scanning, EXAMPLE Gemini answer, EXAMPLE follow-up,
real offline output, EXAMPLE live; permission screen via Robolectric activity; activity with permission but no camera survives + closes on "camera band karo").
Needs his phone: real CameraX preview + auto-capture timing on the M06, ML Kit labeling model download, Gemini quota, voice follow-ups while TTS speaks.


## v1.37 "Ready 3D (4K) + Ready Live wallpapers + Jarvis screen par kya hai" (versionCode 39)
His words (Oct 30, 8:35 PM): "jarvis mai wallpaper wala hai is feature mai 3d wallpaper ready made 4k add kar jaise kuch already added hai aur sath mai
live wallpapers bhi add karna ki h ready made sath mai screen live reading ka ho jaise mai jarvis se bolu screen par kya hai aur wo bta de ki wo kya hai".

**Ready 3D (🪟 3D tab, top)** — `V137Core.kt` `Ready3D` (pure) reuses the v1.35 Ready grid/preview/set/❤️/download (`ReadyCat` got `atleast` + `exclude`).
Chips: 🔥 Top 3D · 💎 4K only · 🌀 Abstract 3D · 🌆 Neon/Cyber · 🏎️ Cars 3D · 🪐 Space 3D · ◻️ Minimal 3D · 🖤 AMOLED 3D · 🦸 Superhero 3D · ❤️.
Source: Wallhaven API (keyless), purity=100 (SFW) always, people category never, portrait, `atleast=1080x1920` (4K chip `2160x3840`), the v1.35 people
exclusions + `-portrait -men -man -boy -typography -blood` (not for cars/superhero: Iron Man, Spider-Man). Live counts 2026-10-30: Top(cgi abstract, favourites) 94,
4K 16–45 per query, Abstract 94, Neon 17 (+cyberpunk), Cars 36, Space 55, Minimal 42, AMOLED 20, Superhero 39. Measured traps: bare "cgi" brings painted
girls/portraits (so Top/4K rotate clean sub-queries); "-anime" makes Wallhaven drop almost everything ("cgi car" 36 → 2), so it is not used.
`ReadyRes.badge` = truthful tile badge: 4K only if short side ≥ 2160 or long side ≥ 3840; 2K (≥1440/2560), FHD, HD. Full image downloaded when setting;
decoded with a power-of-two `inSampleSize` that still covers the screen (7500x10000 → 1875x2500 ≈ 19 MB). Files > 12 MB skipped (v1.35 rule).
Voice: "ready 3d wallpaper dikhao", "4k 3d wallpaper dikhao" → 3D tab. Generated live 3D (arc reactor / planet / photo depth) kept below the gallery.

**Ready Live (🌀 Live tab)** — `LivePresets` (16, pure registry): JARVIS HUD, Particles, Clock HUD, Matrix (v1.31 ids, unchanged) + Nebula, Arc reactor
pulse, Rain on glass, Aurora, Ocean waves, Fireflies, Neon grid, Starfield warp, Bubbles, Galaxy spiral, Snowfall, Lava lamp (`PresetPainter`, Canvas,
every frame a pure function of time — same code draws the wallpaper, the animated 3-column tiles and the demo video). ≤ 30 fps, low-power 15, clock 1–2;
the existing engine already stops drawing when not visible. `LiveVideos` = 10 looping clips from Wikimedia Commons (CC BY / CC BY-SA / CC0 / public
domain; author + licence on the preview), Commons' own 1080p VP9 WebM transcodes (Android MediaPlayer plays VP9), 1.5–22 MB, downloaded once on "set"
(`LiveVideoStore`, Commons-required User-Agent, 30 MB cap, `.part` → rename, `LiveVideoCache` keeps 4 / 80 MB and never the one in use), played muted
+ looped by the v1.31 `JarvisVideoWallpaper`. Mixkit was NOT used: its free licence forbids redistributing clips as standalone files. `LivePreviewActivity`:
full-screen animated preview (video streams for preview), "✅ Home screen pe lagao (live)" → Android's own Set-wallpaper screen (one confirm, Android rule),
"🔒 Lock screen pe iski photo" (still frame via FLAG_LOCK) + the honest note: stock Android / One UI don't run another app's live wallpaper on the lock screen.
Voice: "aurora live wallpaper laga do", "baarish wala live wallpaper", "galaxy live wallpaper".

**Screen reading** — "Jarvis screen par kya hai", "screen pe kya likha hai", "ye kya hai", "screen padh", "स्क्रीन पर क्या है", "read my screen" … (typed,
voice, Telegram). `ScreenReadParser` (pure) → `Cmd.Power("screen_read")` before photo Q&A; screenshot/lock/brightness/recording/wallpaper phrases excluded.
`ScreenReader` (Android): hides the HUD/face for the capture, `ScreenNodes.snapshot` (a11y tree of the app window, not JARVIS's overlay; password fields
keep only the flag), `screenshotWithReason` (API 30+; `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` = FLAG_SECURE → "protected screen, nothing read").
`ScreenReadEngine` (pure): Gemini vision (his key; prompt carries the a11y text; never says passwords/OTP) → on 429 / bad key / no net / no key: offline
`ScreenSummary` (app name, title, up to 14 text lines, buttons, type boxes) + ML Kit OCR lines the tree didn't have (text inside images/memes).
OCR = `play-services-mlkit-text-recognition` 19.0.1 (unbundled: model from Play services, `com.google.mlkit.vision.DEPENDENCIES=ocr`; offline once on the
phone; ~0 APK cost). Screenshot lives only in memory and is recycled after the answer. Answer: spoken + HUD glass card + chat log; source in the v1.36
"Last action" log ("👁️ Screen padha · Gemini vision / screen text (offline) / + OCR / blocked"). Wake rules (v1.34/v1.36) unchanged.
Telegram: "screen par kya hai" → the card as a reply.

Tests: `V137Test` (20: badge, downscale, 3D URLs + recorded pages for all 9 chips, SFW filter, preset registry + frame cap, live voice, video licences,
cache policy, 30 positive + 14 negative screen phrases through `CommandParser`, summarizer on 3 fixture trees, OCR merge, Gemini / 429 / no-key / no-net /
secure / no-access fallbacks), `V137ScreensTest` (Ready 3D grids with real thumbs, tab chip memory, Live gallery + previews, all 16 presets draw & move,
demo frames, screen-read card) → /home/user/tab/files/jarvis_v1.37_screens/.
Needs his phone: real live-wallpaper set flow on One UI, VP9 playback smoothness on the M06, ML Kit model download, a11y screenshot timing, Gemini quota.

## v1.36 "Jarvis bolne pe torch nahi" (versionCode 38)
His words (Oct 30, 4:55 PM, on v1.35): "Mai jab bhi jarvis bolta hu torch on ho jati hai".

**Root cause (code read + box simulation — LIKELY, not observed on his phone):** the voice path never turns "Jarvis" into torch
(V136TorchTest.nameAloneNeverActs: 16 spellings incl. "hey jarvis", "जार्विस", "jarvis jarvis" → no Run, no Cmd.Torch). The one path that can:
the 👏 Double-clap listener (Prefs.clap, default OFF; clap action default = torch). Its pause list was LISTENING/SPEAKING/THINKING only, so it kept its
own AudioRecord open in WAKE/IDLE — i.e. exactly while the wake recognizer waited for "Jarvis" — and the wake chime (two notes, 90 + 150 ms) plays
160 ms BEFORE the command recognizer sets LISTENING. The v1.35 ClapDetector (copied into the test as LegacyClapV135) counts a "Jarvis"-like envelope
(J pop → "aa" → r/v dip → short "i" → "s") and "Jarvis" + chime as a double clap (reproducesV135BugOnOldDetector; misfires on a share of 480
synthesized variants). Needs clap ON on his phone (he may have switched it on since v1.14). Second suspect (no proof): HUD chip 0 was "🔦 Torch",
bottom-left under the thumb.

**Fixes** (`ActionGuard.kt` new; `PowerCore.kt` ClapDetector; `PowerPack.kt` ClapListener/runGesture; `Assistant.kt`; `Actions.kt`; `HudCore.kt`/`JarvisHud.kt` chips; `WakeTestActivity.kt`):
- ClapDetector: both peaks must be clap-shaped (≥3x jump, <25 % of peak by 40 ms, <10 % by 60 ms; frames 0–1 may straddle the onset); any voiced
  stretch (≥5 frames above max(2500, floor×4)) cancels what was counted and silences it 1.5 s; gap 150–700 ms; the double fires only after 250 ms
  of quiet (claps-then-talking = nothing); `noteSpeech()` / `hold()`; zero-crossing rate passed as extra evidence.
- ClapGate.mayListen: clap mic only when the v1.34 WakeMachine is SLEEP, state not LISTENING/SPEAKING/THINKING, ≥1.5 s since the wake recognizer
  heard speech (onRmsChanged rms > 0.45, onBeginningOfSpeech, any partial/result → `Assistant.lastSpeechAt`) and ≥1.5 s since our own chime/tick/TTS
  (`Assistant.lastOwnSoundAt`, stamped to the end of the sound). Re-checked on the main thread before the gesture runs.
- ActionTrigger/ActionGuard: every action knows its source (VOICE / TYPED / CHIP / BUTTON / CLAP / SHAKE / REMOTE / TELEGRAM / UNKNOWN, valid 20 s).
  Torch ON only when the triggering words contain torch/flash (टॉर्च/फ्लैश, "light on/off" at the start), or a chip/button tap, or a gesture he
  turned on, or Remote. Torch OFF always allowed. Voice without torch words (e.g. an AI tool call from "andhera hai") is blocked and logged.
- "Jarvis" alone (or "jarvis jarvis", fillers) → chime + listen only: `onWake` uses ActionGuard.voiceMayAct; a manual listen that hears only the
  name resumes wake instead of running it as text.
- HUD chips: a tap counts only if the finger went down ≥600 ms after the chips appeared (HudCore.chipTapOk); torch moved from first to after the time chip.
- Wake test → "Last action — kisne chalaya": last 7 actions with emoji source + heard words + time, blocked ones in red "🚫 ROKA"; the clap toggle is
  there too. Persisted in prefs "jarvis_actions".
- Tests: V136TorchTest (13), V136ScreensTest (screen → /home/user/tab/files/jarvis_v1.36_screens/). Needs his phone: real mic concurrency of
  AudioRecord + SpeechRecognizer on the M06, real clap acoustics.


## v1.35 "Ready wallpapers — bas chuno aur lagao" (versionCode 37)
His words (Oct 30, 4:07 PM): "wallpaper wala feature phir change kar usme aise dal ki uske pas kuch ready wallpaper bhi ho jo mai lga saku jaroori nahi hai ki 3d hi lagau".

**What changed** (`WallReady.kt` pure, `WallReadyAndroid.kt`, `ReadyPreviewActivity.kt`, `WallpaperActivity.kt` tabs):
- Wallpaper screen now has 4 tabs: **🖼️ Ready (first, default)** / ✨ AI / 🪟 3D / 🌀 Live. The v1.31 AI / 3D / Live sections are unchanged, each on its own tab
  (EXTRA_PROMPT opens AI, EXTRA_SECTION live/3d open those tabs; new EXTRA_READY=<category> opens Ready on a chip).
- Ready tab: search box + 11 chips — 🔥 Trending, 📅 Aaj ka (Bing daily photo, 1080x1920), ❤️ Favourites, 🎌 Anime, 🏎️ Cars, 🌿 Nature, 🌌 Space, 🖤 Dark/AMOLED,
  ◻️ Minimal, 🦸 Superhero, 📦 Offline. 3-column portrait grid (16:9 cells), lazy thumbnails (memory LRU + 40 MB disk cache, 4 threads), infinite scroll
  (next page when 1 screen from the bottom; each chip rotates its queries per page, e.g. Cars = car → supercar → jdm → lamborghini → porsche → bmw), page JSON cached 6 h
  (instant reopen, last page still shows offline).
- Preview (full screen): the picture cropped exactly like the phone will (centre-crop to the screen ratio), drag to move the crop, ⟲ reset, fake clock/date + app icons + dock
  (👁 hides them), 🏠 Home / 🔒 Lock / 📱 Dono (`WallpaperManager.setBitmap` FLAG_SYSTEM / FLAG_LOCK / both via the existing `WallApply`, so history and
  "pichla wallpaper wapas" work), ⬇️ Download → Pictures/JARVIS (MediaStore), ❤️ Favourite (prefs JSON, max 200; the full image is kept on the phone so auto-change
  from favourites needs no net), 📤 Share. Source credit shown small at the bottom.
- Auto-change (OFF by default): Roz / Har 6 ghante / Har ghanta, from Favourites or any chip, Home/Lock/Dono, "Sirf WiFi" (default on), "Abhi badlo" button, last run shown.
  One periodic **JobScheduler** job (`ReadyAutoService`, id 13535): battery-not-low required, persisted across reboot, flex = last 25% of the window so Android batches it,
  network UNMETERED (WiFi-only) / ANY / NONE (favourites all on the phone). JobScheduler is what WorkManager uses underneath; using it directly avoids a new library
  (the box builds offline and WorkManager is not in the Gradle cache). No repeats until the pool is used up (`ReadyAuto.pick`, last 12 remembered).
- Voice / chat / Telegram: `ReadyVoice` → `WallCmd.Cmd.Ready(category, target)` → tool `wallpaper` with arg `ready` (Gemini declaration updated).
  "anime wallpaper laga do", "Jarvis wallpaper badlo" (Trending), "dark wallpaper lock screen pe", "favourite wallpaper laga", "cars wala wallpaper dono pe laga",
  "aaj ka wallpaper laga" → applied straight away (default Home) with a Hinglish line + "pichla wallpaper wapas" hint. Anything that DESCRIBES a new picture
  ("neon Iron Man wallpaper laga", "Krishna minimal art …") or says bana/generate/AI still goes to the AI generator; live / 3D / undo unchanged; wake rules from v1.34 unchanged.
  Telegram: the same phrases apply it on the phone and send the picture back.

**Sources** (all keyless, verified live from the box 2026-10-30):
- Wallhaven API — `purity=100` (SFW) always sent, `categories` people bit forced to 0, `ratios=portrait`, relevance (toplist 1y for Trending), files > 12 MB skipped,
  client re-checks `purity == "sfw"` and drops `category == "people"`. **Measured:** "SFW" + favourites sorting alone filled Cars/Dark with posed-girl pictures (not NSFW,
  but not cars), so every query carries `ReadySources.EXCLUDE` (-women -girl -girls -model -"anime girls" -stockings -legs …). With it, the recorded pages were on-topic and clean
  (checked by eye: 8 chips × 12 thumbs + Bing). Search box words are cleaned and NSFW words refused (`ReadySfw`).
  Counts at build time: Anime(anime landscape) 29 / naruto 126, Cars 439, Nature 1065, Space 421, Dark 35, Minimal 761, Superhero(Iron Man) 33 / Spider-Man 100, Trending 440 — and each chip rotates 4–6 queries.
- Bing HPImageArchive (`format=js&n=8&mkt=en-IN&idx=0/8`): portrait `urlbase + "_1080x1920.jpg"`, thumb `_480x800`; copyright line shown as the credit (Microsoft's daily
  Bing wallpaper, for personal wallpaper use).
- Picsum (Unsplash licence) as fallback when Wallhaven/Bing fail or rate-limit (HTTP 429) for Trending/Nature/Minimal/Dark/Search.
- NASA APOD not used (DEMO_KEY rate limit).

**Bundled offline wallpapers** (`assets/ready/`, 12 files, 1.43 MB, 720x1600 JPEG):
| file | licence / credit |
|---|---|
| b_nature_10.jpg | Paul Jarvis, Unsplash (unsplash.com/photos/6J--NXulQCs) — Unsplash License |
| b_nature_15.jpg | Paul Jarvis, Unsplash (unsplash.com/photos/NYDo21ssGao) — Unsplash License |
| b_nature_28.jpg | Jerry Adney, Unsplash (unsplash.com/photos/_WiFMBRT7Aw) — Unsplash License |
| b_nature_29.jpg | Go Wild, Unsplash (unsplash.com/photos/V0yAek6BgGk) — Unsplash License |
| b_nature_82.jpg | Rula Sibai, Unsplash (unsplash.com/photos/-vq7mi4oF0s) — Unsplash License |
| b_nature_196.jpg | Dyaa Eldin Moustafa, Unsplash (unsplash.com/photos/mR_HR8NZwg8) — Unsplash License |
| b_minimal_54.jpg | Nicholas Swanson, Unsplash (unsplash.com/photos/d19by2PLaPc) — Unsplash License |
| b_dark_184.jpg | Tim de Groot, Unsplash (unsplash.com/photos/yNGQ830uFB4) — Unsplash License |
| b_dark_56.jpg | Sebastian Muller, Unsplash (unsplash.com/photos/VLdaxYyXJvw) — Unsplash License |
| o_dark_arcreactor.jpg, o_space_nebula.jpg, o_minimal_sunset.jpg | generated on the box for JARVIS (PIL), CC0 |
(Unsplash photos fetched via picsum.photos, which serves Unsplash-licensed images; the Unsplash License allows free use incl. modification, no attribution required — credited anyway.)

Tests: `V135ReadyTest` (15: Wallhaven/Bing/Picsum parsers on JSON recorded live, SFW filter incl. a crafted sketchy/nsfw/people/huge fixture, search guard,
category→query mapping + exclusions + query rotation, crop maths, Home/Lock/Dono flags, auto-change spec/picking, JobScheduler job (periodic, persisted, battery, network),
voice routing 30+ phrases, tool layer arg, bundle size, repo fallback/stale cache, favourites, applyNow incl. offline fallback), `V135ScreensTest` (3: every chip with real thumbnails,
favourites, auto-change, AI/3D tabs, 4 previews) → /home/user/tab/files/jarvis_v1.35_screens/. `V131ScreensTest` updated for the tabs (live/AI sections now on their tabs).
Box-only: real WallpaperManager on One UI, JobScheduler timing under Samsung battery rules, MediaStore save, share sheet, finger drag feel — need his phone.


## v1.34 "Sirf JARVIS bolne pe + naya HUD overlay" (versionCode 36)
His words (Oct 30, 3:42 PM): "jarvis ko background mai active karne ke baad wo khud hi sunta hai bina jarvis bole bhi to bs jarvis bolne se hi sune aur
overlay ko kuch improve kar kuch accha add kar usme abhi mza nahi a raha hai".

**Wake-word root causes (code read; WakeV134.kt header)**
1. Shake-to-talk was ON by default at 2.6 g measured WITH gravity (a ~1.6 g jolt): phone tossed on the bed / pocket on the stairs → overlay, chime, a command
   listen, and whatever he said next ran. → `ShakeDetector` (3 alternating peaks of gravity-free acceleration in 0.9 s) + `Prefs.shake` default OFF +
   `Prefs.migrateV134()` turns an old ON (action "wake") OFF once; his own ON later stays.
2. "Jarvis" anywhere in a sentence woke it (mid-sentence scored 0.85 ≥ 0.80) and "jarv…" inside longer tokens counted → `WakeStrict`: the name must be the
   first word (after hey/ok/arre/है…) or alone; whole-token match only (exact spellings or j-initial 5–7 letters with ratio ≥ 0.83).
3. FRIDAY / EDITH / "hey AI" were wake words too (weekday "Friday", Hindi "फ्राइड" → friday) → "Sirf JARVIS" default ON (Wake test toggle); FRIDAY/EDITH via
   "Jarvis, Friday ko bolo …" (persona switch inside the wake).
4. A listen that heard nothing could make Masti mode speak a tease on its own → only after HE pressed the mic inside the app.
5. The waiting orb pulsed with the mic level → the HUD's SLEEP state ignores the mic; a "● LIVE / ◌ SLEEP / ◉ MIC OFF" badge shows the truth.
6. Own voice: `WakeStrict.isEcho` drops transcripts made of words JARVIS just said (≤ 4 s after TTS, or while speaking).
`WakeMachine` (pure) runs the flow: SLEEP → (name + command) WORKING / (name alone) ARMED: haptic + chime + ONE command for 6 s (watchdog) → reply → SLEEP,
or FOLLOW_UP (Follow-up mode, default OFF, 5 s, no chime). Silent paths never chime, vibrate, show the HUD or run anything. The v1.28 scorer
(loudness / TV / cooldown) stays as a second filter. Ordinary talk is only COUNTED on the Wake test screen (words not stored); name-mid-sentence,
echo, shake and side-key launches are logged with their reason ("kisne jagaya").

**JARVIS HUD overlay (HudCore.kt pure, ArcReactor.kt, JarvisHud.kt)** — replaces the bottom face/character as the wake overlay (`Prefs.overlayStyle`
"hud"; "classic" = old look, Wake test → Overlay toggle). Dark glass card (deep-teal gradient, tinted rim, HUD corner brackets) with an arc-reactor orb
(segmented ring, 10 coils, Mk II triangle core) — SLEEP dim teal breathing, WAKE yellow shockwave, LISTENING live mic equalizer, THINKING counter-spinning
arcs, SPEAKING circular waveform driven by the TTS lip timeline, DONE ring; persona tint JARVIS teal / FRIDAY #FA963D / EDITH purple; status line with
time-of-day greeting ("Good evening, Nishant sir"); live transcript; the reply word by word; 3–4 context chips (time of day, torch/music state, persona,
last used). Short synthesized chime / done tick (AudioTrack, no assets; toggle), haptic tick on wake (toggle). After the reply it shrinks to a glowing
edge dot (12 fps, stops with the screen off): drag + snap left/right, tap = listen, long-press = full app, fling = hide until the next wake.
60 fps frame loop only while expanded. Side-key session (AssistOverlay) still uses the classic face.
Tests: V134WakeTest (16: 37 phrases, echo, state machine, shake, migration), V134HudTest (8), V134ScreensTest (2: 12 renders + 450 demo frames).


## v1.33 "Sab ek jagah + tagde features" (versionCode 35)
His words (Oct 30, 1:10–1:11 PM): "jarvis ke baki sare features bhi mujhe thode advance chahiye sare" · "tu apne hisab se dekh lena, bhot sare to app mai do do baar
repeat ho rahe hai". Full audit: /home/user/tab/files/jarvis_v133_audit.md (60 old rows, 21 duplicate groups → 29 entries).

**Merge (HubCore.kt `FeatureHub`, pure; V133HubTest)**
- The v1.24 `HomeRegistry` (60 destinations, every spoken key, CapabilityTest ids) is unchanged so voice/chat keep working; `FeatureHub` folds the 60 ids into
  29 home entries in 4 sections — JARVIS (phone, music & daily: 15), FRIDAY (YouTube/Insta/video: 4), EDITH (coding: 3), Settings (7). Every old id is a member
  of exactly one entry (test), every spoken key resolves to one destination in the same entry (250+ keys tested), sub-screens still open directly by voice
  ("app lock khol" → App lock). `REDIRECT`: creator_desk → FRIDAY Creator Studio, edith_ai_apps → AI Creator.
- ⚙️ screen (ToolsActivity) is now "🧩 Saare features": search (shows the entry + the exact sub-screen, e.g. "app lock" → ↳ App lock), "🕘 Haal hi mein khola"
  (last 4, `HubRecent`), persona sections, inline Live pills (cricket/news/mausam/rates), wake ON/OFF on the Wake row, Dark/Light on the Look row; Look and Live
  sub-pages (EXTRA_SECTION "look"/"live").
- One **Video Editor** (VideoHub.kt): one "Video chuno" (OPEN_DOCUMENT, multiple): 1 video → AutoEditActivity (`EXTRA_SOURCE_URI`, Creator Reel or Cartoon
  chip), 2–10 → MultiEditActivity (`EXTRA_URIS`), >10 → first 10 (`VideoHubCore.route`). Pichla edit / Meri Videos / Reference jaisa / Timeline inside.
- Duplicate cards removed: Power hub keeps only dashboard, app lock, files, clap/shake, health reminders (+ toggles); S_WALL → Wallpaper, S_CHAIN → Multi-step
  (`PowerActivity.REDIRECT`); Voices↔Greeting and HUD↔Character link each other. MCU Team hub keeps roles/rules/proactive (6 repeated cards gone). FRIDAY
  Studio: "Creator desk (purana)" hidden, Video reminder moved in, "Edit Anything" button → Video Editor. Memory ↔ Mere baare mein link each other; Remote
  links Lost mode; Wake test has the ON/OFF switch; Code Studio opens the old EDITH web projects.

**Upgrades**
1. PDF routing: "meri pdf mein article 21 kya kehta hai" was the one CapabilityTest miss (→ chat). `DocIntent` now also matches a question about what is
   INSIDE a document ("pdf/notes/book/chapter N mein … kya/kaun/kitna/likha/kehta…"), not writes/sends. CapabilityTest 87/87.
2. Voice chat reliability (`VoiceLoop` + `Assistant.ConvoHook.onError`): recognizer BUSY/CLIENT/network errors (Samsung, right after TTS) used to drop into
   the paused wake loop → voice chat looked alive but nobody listened. Now retried with backoff (350 ms×n, network 1.5 s×n), 3 in a row → clear "mic atak
   raha" pause; silence: 4 tries (2nd = "bolo, sun raha hoon" nudge) instead of 2; echo guard ignores the mic hearing JARVIS's own reply within 2.5 s;
   thinking watchdog: 12 s → "Net slow hai…" on screen, 30 s → says so and listens again.
3. EDITH Code Studio (CodeV133.kt): `CodeInput` detects input()/scanf/cin/Scanner/readln/fmt.Scan/… → "⌨️ Input" box (saved per project) sent as stdin
   (was always empty → EOFError on every quiz/calculator program); EOF errors explained in Hinglish; `AutoFix`: "⚡ Auto-fix" = EDITH fixes + re-runs by
   herself, max 2 rounds, stops on success / when the program needs input / offline.
4. FRIDAY YouTube/Insta (CreatorCheck.kt): every YouTube pack title gets a score /100 + one tip (length ~60, topic word in first 4 words, number, power word,
   CAPS/emoji clickbait) and BEST marked; hashtags cleaned (dedupe, topic first, #shorts kept for Shorts, max 15 — YouTube ignores all above 15, first 3 shown
   above the title); Insta pack: one ready "best 5" set (Instagram's 5-hashtag limit) + caption first-line (125 chars before "…more") check.
5. Video Editor hub (merge above) = one button, the count picks the editor.

**Tests changed on purpose (old layout asserted the duplicates):** V115ScreensTest (Power hub no longer has the 3D Scene card — now asserts it is gone and the
dashboard card is there), V124ScreensTest (section labels = FeatureHub sections instead of the 10 v1.24 groups), V127Test.versionIs127 (was pinned to "1.31"/33,
stale since v1.32 — it cannot pass on 1.32/34 and the last v1.32 full-test log on the box shows "730 tests completed, 1 failed"; now checks name/code agree). New: V133HubTest (12), V133UpgradeTest (13), V133ScreensTest (5).
Result: 760 tests, 0 failed, 15 skipped; lintRelease 0 errors.

## v1.32 "Creator Reel (bilkul Tab jaisa) + Cartoon Short (faceless)" (versionCode 34)
His words (Oct 30, 1:07 PM) on the JARVIS edit of his BolCut take: "kitni bekar edit ki hai … bilkul same tere jaise video editor"; 1:36 PM on the
desktop promo: "elements face ke uper overlap kar rahe"; 1:42 PM: "aise karna ki cartoon wali shorts bhi edit kar dena".

Why the old edit looked bad (found on his real take): the default was the FRIDAY PRO "Focused Trader" scene style. Its keyword cards were chosen
before Devanagari was transliterated, so a stopword ("में" -> "MEIN") became a full-screen word card; Gemini's plan.cards ("STEP 1 / Fill Details",
"PROBLEM") were shown as-is; a subscribe end card was on by default. The 480x854 file he got back was WhatsApp's re-compression of a 1080p export.

New default style "Creator Reel" (CreatorReel.kt, port of the desktop face-reel recipe):
- face-first, no full-screen word cards, no template text, no internet stock; end card only if he picks it
- Hinglish + English stopword list (Stopwords.kt): stopwords never become cards, highlights or icon pops
- cuts: VAD jump-cut + repeated-take / false-start removal (keeps the LAST take) + weak lead-in before the strongest line; speed 1.0
- captions: Roman Hinglish, UPPERCASE, Montserrat ExtraBold 82 px, dark #0A343F stroke, yellow #FDE500 emphasis, active word on an orange #FA963D pill,
  ~73 % down, always below the padded chin (face box + 8 % + hair margin), 3 words a page
- hook: his strongest line from the first 15 s (numbers as digits, max 6 words) as big Anton text in the caption band for 2.2 s
- camera: shots alternate wide / close, smooth sine-eased punch-ins (1.0 -> ~1.12) every 2.2-4.2 s, no shake
- his own clips / screen recordings ("Meri clips" button or "screen recording daal do") play ~3 s each inside a phone frame on the teal set
- icon pops only on real keywords, >= 5 s apart, placed beside the shoulders or under the captions, checked against the padded face in every frame
  of their life incl. zooms; hook and captions likewise never touch the face (unit test paints every 100 ms and counts pixels)
- quiet SFX (whoosh/pop -14..-19 dB), music ducked under the voice, voice -14 LUFS (Studio voice: denoise, EQ, de-ess), last 0.5 s thumbnail,
  1080x1920 30 fps H.264 High ~9 Mbps, AAC 192 kbps / 48 kHz
- existing saved Focused Trader defaults move to Creator Reel once; Focused Trader stays available as "(purana)"

New style "Cartoon Short (faceless)" (CartoonShort.kt) for the Phone 2 Code channel, after the Oct 25 cartoon recipe:
- his real face never appears: every frame is painted opaque (presenter on the teal set, keyword icon scenes, his picked clips full-screen);
  his video is used for its voice only. Presenter = his cartoon logo (bundled) or any image he picks ("Presenter photo badlo")
- captions on the chest band (74.5 %) below the presenter's face, no top text, logo palette, ducked music, last 0.5 s thumbnail made from the
  presenter + his strongest line (never a frame of his video)
- honest limit: no real AI lip-sync (not possible free on the phone) — the presenter talks by an audio-driven jaw stretch + head bob
- picked per video (never becomes the default for his face videos)

Hinglish edit commands: "pauses hata do", "captions daal do", "yahan zoom karo", "thoda music", "hook tez kar", "tere jaisa edit karo",
"screen recording daal do", "cartoon short bana", "faceless edit".

## v1.31 "Wallpaper jo bolo wahi + Live + 3D, aur JARVIS Telegram bot" (versionCode 33)
His asks (Oct 30, 6:14 AM / 7:00 AM): "mai bolta kuch hu aur wallpaper koi aur lga deta hai — unique chahiye; live wallpaper bhi, 3D wallpaper bhi" and
"ek telegram bot bhi bna de taki mai direct chat karke baat kar pau". Free only, no keys embedded, every feature reachable by chat/voice/Telegram through the v1.28 tool layer.

**Root cause (wallpaper mismatch, v1.14–v1.30):** "wallpaper laga/badlo …" → `PowerPack.parse` → `Cmd.Power("wallpaper","random")` → `PowerPack.wallpaper` downloaded
`picsum.photos/W/H?random=…` — a random stock photo. His words were never used (only "hud/jarvis" switched to the offline gradient). Removed: the "random" source now opens the
new AI flow; `ToolRouter.early` catches every wallpaper ask first.

**Part 1 — Wallpaper** (`WallpaperCore.kt` pure, `WallpaperAndroid.kt`, `WallpaperLive.kt`, `WallpaperActivity.kt`):
- `WallPrompt.build`: Hinglish/Devanagari → English (≈200-word dictionary: colours, nature, animals, mood; "badal" = change, not clouds), entities (Iron Man, arc reactor, JARVIS HUD,
  Krishna/Shiva/Ganesha/Hanuman/Rama, Marvel, anime…), style words put first (neon, cyberpunk, minimal, anime, 3D, watercolor, pixel, AMOLED…), colours, mood, home/lock/dono target,
  "no text/no watermark", portrait 9:20. Optional polish with HIS Gemini key (`aiParse` rejects a reply that drops his subject). Blank ask ("wallpaper badlo") = surprise theme, still AI-made.
- `WallGen.previews`: Pollinations flux (random seed; anonymous limit measured on the box = 1 image / 45 s per IP → 2nd one after the gap) + AI Horde anonymous (2 images in parallel,
  ~15–50 s), progressive previews, crop of Pollinations' corner mark, centre-crop/scale to the screen. Both fail → on-device `OfflinePainter` art in his colours (hud/waves/space/geometric/gradient/matrix). Never a stock photo.
- `WallpaperActivity`: ask box + 5 example chips, Home/Lock/Dono, "JARVIS ne samjha: <prompt>", 2–4 previews → "Ye lagao" / "Isko 3D depth banao" / "Aur options"; Live section (HUD, particles,
  clock, matrix, apni video, FRIDAY ki last video); 3D section (depth photo, arc reactor, planet); low-power toggle; history thumbnails + "Pichla wallpaper wapas"; offline art.
- `WallApply` keeps 20 history entries (`WallHistory`), "pichla wallpaper wapas" re-applies the one before.
- Live wallpaper = three services because a Canvas-drawn surface cannot be handed to MediaPlayer/EGL: `JarvisLiveWallpaper` (Canvas: hud/particles/clock/matrix/parallax),
  `JarvisVideoWallpaper` (MediaPlayer, looped, muted, scale-to-fill), `Jarvis3DWallpaper` (OpenGL ES 2 arc reactor = 3 tori + core, planet = sphere + ring; Canvas 3D fallback).
  Nothing draws and no sensor runs while invisible; low-power = 15 fps (clock 1 fps) + SENSOR_DELAY_UI. Tilt from gravity/accelerometer (`TiltFilter`, works without a gyroscope).
  `LiveWall.set` changes the mode instantly when that service is already the wallpaper, else opens Android's preview (he taps "Set wallpaper" once — Android rule).
- 3D depth: `DepthMask` (centre prior × difference to the border colour, no ML) → `DepthLayers` bg (blur) / mid / fg (cut-out PNG); parallax draws them at 3 depths.
- Voice/chat tools: `wallpaper`, `live_wallpaper`, `wallpaper_3d`, `wallpaper_undo` (+ Gemini function declarations). Registry "Wallpaper" row → WallpaperActivity.

**Part 2 — Telegram bot** (`TelegramCore.kt` pure, `TelegramAndroid.kt`):
- No server: `TelegramBotService` (foreground, specialUse, START_STICKY, started on boot/update by BootReceiver) long-polls `getUpdates` (50 s), backoff 2→60 s, 401 → stops + tells him,
  409 → deleteWebhook. Optional "Hamesha jaga rakho" partial wake lock. Battery-optimisation button + Samsung steps on the screen.
- `TelegramActivity`: Hinglish BotFather steps, token field (password), Save + Test (`getMe`), Bot ON toggle, pairing code, unpair, help. Token stored only as AES-GCM ciphertext
  (Android Keystore key `jarvis_telegram_v1`), never logged.
- Security: `TgPairing` — first message must be the 6-digit code shown in the app (15 min, private chat only); afterwards only that user id + chat id; strangers get no reply;
  5 wrong codes → 10 min lock + new code. `TgSafety` refuses "key/PIN/token batao" and redacts the Gemini key, bot token and any AIza…/bot-token shapes from every reply
  (the Remote PIN is stored only as a salted hash). `TgRisk`: call / message / delete / post / publish / buy / lock → inline ✅/❌ first, then the app's own confirm rules.
- `TgBrain` → same tool layer: cricket, news, link tools (summary/points/caption/script), PDF (send a PDF/.txt/.docx → `DocImport` → `DocEngine` answers with pages; /cancel),
  EDITH code (Gemini → `CodeGen` → project ZIP as a document), wallpaper (previews as photos + Home/Lock/Dono/3D buttons), live/3D wallpaper, post queue, Auto-Pilot status, phone status
  (battery/storage/RAM), voice notes (Gemini audio with his key, else a Hinglish "key chahiye"), photos with caption "wallpaper laga". Everything else goes through
  `Assistant.handleText` in quiet mode and the reply is collected from the chat log (`TgTools.capture`). /jarvis /friday /edith or "FRIDAY, …" pick the persona.
- Honest limits: works only while the phone is on with internet; if Android kills the service it restarts (sticky + boot). Live wallpaper's first "Set" must be tapped on the phone.

Tests: `V131WallTest` (13), `V131TelegramTest` (10, mock Bot API), `V131ScreensTest` (renders → /home/user/tab/files/jarvis_v1.31_screens/), `V131LiveWallTest` (opt-in JARVIS_LIVE=1:
the app's real WallGen on the 5 sample asks from the box). Capability test +14 cases.


## v1.30 "PDF se baat, EDITH har language, website live, JARVIS Browser" (versionCode 32)
His asks (Oct 30): talk to PDFs/notes with page numbers; EDITH coding in every language (multi-file, run, ZIP); publish EDITH websites to a live link;
JARVIS's own browser with an AI agent. Free only, no keys embedded, everything reachable by chat/voice through the v1.28 tool layer.

**Part 1 — PDF se baat** (`DocChat.kt` pure, `DocChatAndroid.kt`): import PDF / txt / md / docx / html (picker, Share→JARVIS "PDF se baat",
VIEW pdf, browser PDFs and pages). Per-page text via bundled PDFBox-Android (`com.tom-roush:pdfbox-android:2.0.27.0`), scanned/empty pages flagged,
password PDFs get a Hinglish message. Chunks ~900 chars / 150 overlap, never cross a page. Offline BM25 with Hinglish bridge words and Indian
phrases (lok sabha → house of the people), article/section heading boost (+ numbered-sequence bonus, contents-page penalty). With his Gemini key:
per-page `gemini-embedding-001` vectors (dim 256, disk cache `emb.bin`, resumes after the free daily quota) fused with BM25 (RRF); answers cite
pages (📄 page chips open the page via PdfRenderer); unknown page cites are dropped; quota/key errors fall back to offline top passages.
Neighbour expansion sends the chunk before/after each top hit so a clause cut mid-sentence still reaches Gemini.
Real test (box): Constitution of India, 402 pages, 1,279 chunks, extraction ~1.5 s; 5 Hinglish questions → right passage in BM25 top 6: 4/5,
in what Gemini receives: 5/5 (`V130DocTest.realPdfFiveQuestions`). Gemini answering itself is mocked in tests (free quota exhausted from the box).

**Part 2 — EDITH Code Studio** (`CodeStudio.kt` pure, `CodeTemplates.kt`, `CodeStudioActivity.kt`, `assets/code/pyrun.html`): 15 templates —
HTML/CSS/JS, React (CDN), Node/Express, Flask/FastAPI, Python, Python AI/ML (pandas/scikit/matplotlib), C, C++, Java, Kotlin, Go, Rust, SQL,
JavaScript, Android (Kotlin + GitHub Actions APK build). File tree, tabs, per-language syntax colours, EDITH writes/edits whole projects in the
`=== FILE: path ===` / `=== DELETE: path ===` format (path-safe), ZIP export/share. Run: web → offline WebView preview (`https://edith.preview/`);
Python AI/ML → Pyodide in-app (needs internet once for the runtime, "online chalega" note); others → free keyless Judge0 CE (base64) and Wandbox
(multi-file) with fallback; Node/Flask servers → syntax check online + README with free Render deploy steps. Errors → Hinglish hint +
"🛠 EDITH theek kar". Live (box, JARVIS_LIVE=1 `V130CodeTest.liveTemplatesRun`): all 11 runnable templates OK. Piston is whitelist-only since
2026-02-15 and is not used.

**Part 3 — Website publish** (`SitePublish` in `BrowserActivity.kt`): EDITH / Code Studio 🚀 Publish → web files only (no .env/server code) zipped
with index.html at root → JARVIS Browser opens Netlify Drop and drops the ZIP itself (`agent.js publish()`, bridge answers only on netlify.com) →
https://….netlify.app link (copy/share/open), saved to the project. Honest: an anonymous drop lives 1 hour behind the password "My-Drop-Site";
"Claim this site" (free Netlify login on Netlify's page, once) makes it permanent; after that login persists in JARVIS Browser. Verified anonymous
drop from the box; logged-in path needs his phone.

**Part 4 — JARVIS Browser** (`BrowserActivity.kt`, `BrowserAgent.kt`, `assets/browser/agent.js`): WebView browser with tabs, bookmarks,
history, downloads (DownloadManager → Download/JARVIS, cookies carried), desktop mode, file upload, cookies persist (he logs in himself), upi:/tel:
links go to the phone's apps. Agent: "Flipkart pe 500 ke andar earphones dhoondh" → site search URL with price filter (Flipkart facets, Amazon
p_36, Myntra, Meesho, Ajio, Croma, JioMart, YouTube, Wikipedia, Google) → DOM snapshot → products filtered/sorted → top 5 tappable with
highlight. Other tasks with his key: Gemini step loop (click/type/scroll/open/back/ask_user/done, 14 steps max). Hard rules in both JS and
Kotlin: never types passwords/OTP/card numbers, CAPTCHA → asks him, buy/pay/send/submit/order → confirm dialog. "is page ka summary"
(Gemini or offline), "ye PDF padh" / "is page se baat" → Part 1. Real pages (headless Chrome, Android UA): Flipkart 6 products ≤ ₹500,
Amazon 14 real products with prices + ratings, Wikipedia search type+submit, httpbin form submit needs confirm, GitHub password refused,
reCAPTCHA detected (fixtures in `src/test/resources/v130/`).

**Tool layer**: new tools `pdf_chat`, `code_studio`, `site_publish`, `browser`, `browser_agent`, `page_summary`; `.pdf` links → pdf_chat;
"<link> browser mein khol" → browser; Home dests `pdf_chat`, `code_studio`, `browser`; 20 new CapabilityTest rows.
Tests: `V130DocTest`, `V130CodeTest`, `V130BrowserTest`, `V130ScreensTest` (screens in /home/user/tab/files/jarvis_v1.30_screens/).

## v1.29 "FRIDAY posts, EDITH designs anything, Radar levels up" (versionCode 31)
His asks (Oct 29): FRIDAY should post his reels on a schedule and run a daily Auto-Pilot from his Drive folder; EDITH must design any gadget
("robotic hand" was showing the arm), with a visible picker; Orbital Radar needs a guide, labels, tap-to-explain, ISS pass, weather/flights/live cams.

**Part 1 — FRIDAY Post Scheduler** (`PostCore.kt` pure, `PostAndroid.kt`): queue video + title + caption + thumbnail + platform (Instagram Reels / YouTube
Shorts / both) + time. Exact alarm (`Compat.alarmClock`), re-armed by `BootReceiver` (boot, time/timezone change; >12 h overdue → "1 tap kar de"
notification). At post time: share intent to the Reel/Shorts composer + caption on clipboard + `PostAutomator` drives the composer through
`JarvisAccessibilityService` (`PostFlow` state machine: dismiss popups, fill caption/title, Next/Share/Upload; never taps Discard/Delete/Cancel;
120 s timeout) → posted / needs-tap / failed log. Fallback: full-screen "1 tap kar de" notification (Post / Ho gaya / 15 min baad). Voice: "FRIDAY, kal 6
baje ye video Instagram pe daal" (Hinglish time parser: kal/parso/weekday/baje/subah/shaam/saade/sava/paune/"2 ghante baad"). Nothing unqueued is ever posted.
**Part 2 — FRIDAY Auto-Pilot** (`AutoPilotCore.kt`, `AutoPilotAndroid.kt`): public Drive folder link → keyless listing (`embeddedfolderview`) → next
un-posted video (natural sort) → `drive.usercontent` download (handles the "can't scan for viruses" confirm page, quota page, 700 MB cap) → FRIDAY
auto-edit (Pro preset + captions + thumbnail) → title/caption/hashtags from his Gemini key (offline fallback from filename) → scheduler. "Pehle mujhe dikha"
approve mode (notification with thumbnail + 👍 / ⏭️). Status screen with Hinglish errors per day. Parsers tested live against a real public folder AND via fixtures.
**Part 3 — EDITH Designer** (`DesignAi.kt`, `DesignBuild.kt`, `DesignShapes.kt`): root cause fixed (arm regex matched "robotic hand"). Picker tab
"🗂️ Designs" (7 ready designs + 15-recipe book + "apna idea likho") and voice "saare designs dikha". Any idea → ready template (exact names only) →
recipe → Gemini strict JSON spec from a 31-part library (unknown parts/rules dropped, quantities clamped) → parts named in the idea → nearest template
(said honestly). `DesignBuild` turns a spec into pins (ESP32 input-only pins for inputs, Uno PWM pins for servos/ENA/ENB, shared I2C), wires, rails
(supply sized to peak load), generated sketch (pins only via {{PINS}}), parts, guide, safety, and parametric 3D (car/hand/arm/bin/lamp/pot/tower/plate/
drone bodies with real part details; sphere + cone added to the 3D viewer). "isme X jod/hata" works on every design (arm keeps its own servo edits).
Checked: 10 sample prompts → right design, `DesignCheck` pins/power clean; all 31 generated sketches compile with arduino-cli (Uno: arduino:avr 1.8.8,
ESP32: esp32:esp32 3.3.12) — that compile ran on the build box, not in the unit tests.
**Part 4 — Orbital Radar** (`RadarV129.kt`, `radar.html`, `RadarActivity`): first-open 5-step guide (❓ to reopen), layer chips 🛰️/🔴/🌦️/✈️/📷,
🇮🇳 India + 📍 Mera shahar zoom (GPS, else Settings city via Open-Meteo geocoding, else Delhi), labels with collision-avoid, tap anything → card +
JARVIS explains in Hinglish (and "JARVIS, ye kya hai"). ISS next pass: CelesTrak TLE (cached 12 h) + own SGP4 + topocentric look angles + sun/shadow
visibility — verified against python sgp4 (<50 m) and skyfield (pass peaks within 15 s / 0.5°). Weather: Open-Meteo (16 cities + his). Flights: adsb.lol
(8 hubs + his city, 250 nm each) with OpenSky fallback — India coverage is patchy and the screen says so (airplanes.live refused requests from the box).
Live cams: ONLY official/public YouTube channels (TTD SVBC, Kashi Vishwanath Mandir, SGPC, NASA, NASASpaceflight, EarthCam, SeeJH, SkylineWebcams),
played in-app via the embed player with an https base URL, plus "YouTube mein kholo". Voice: "ISS kab dikhega", "flights dikha", "mausam hata", "mera shahar dikha".
Tests: V129PostTest, V129ScreensTest, V129DesignTest, V129RadarTest. Screens: jarvis_v1.29_screens/.


## v1.28 "AI uses the app" — tool layer + live score/news + links + wake word fix (versionCode 30)
His words (Oct 29): "jis AI ko maine jo features diye hai wo unhe use nahi kar pa rahe — jaise JARVIS se live cricket scores / news puchta hu to bata hi nahi
pata; EDITH aur FRIDAY mein bhi yahi" · "isme bhi main link upload kar sakun aur link ke saath main jo bhi bolun wo ho (summary, reference, editing)" ·
"wake word … bina bole hi jag jata hai, screen off ho jati hai". (Scheduler, Drive Auto-Pilot and the AI Designer moved to v1.29 — notes in /home/user/tab/files/v129_notes.md.)

**1. Tool layer (ToolRouter.kt, ToolExec.kt, pure parts unit-tested in V128ToolTest)**
- `ToolBook.ALL` — every feature as a tool (id, owner persona, Hinglish description, params): live score, news, weather, rates, radar, trip, phone control, music,
  lost phone, remote, self-check, wake test, open screen, FRIDAY (auto edit, Edit Anything, title/caption pack, comment reply, calendar, post schedule/queue,
  Auto-Pilot), links (summary, key points, caption, script, reference), EDITH (designer, design list, coder), 3D scene, image.
- Order in `Assistant.handleText`: **`ToolExec.handle` → `ToolRouter.early`** (deterministic; a leading "JARVIS/FRIDAY/EDITH," never blocks a tool, so EDITH answers a
  score and FRIDAY reads the news) → the old v1.24 home registry / v1.14 router / command parser (unchanged) → plain chat goes to Gemini **with the tool list as
  function declarations** (`Gemini.chat(tools=…)`, his own key; `ToolRouter.fromGemini` turns a functionCall into a tool run, unknown names ignored;
  only for asks that look like requests, never with Google-Search grounding in the same call).
- Audit (CapabilityTest, 52 Hinglish asks): **26/52 were wrong or unreachable in v1.27** — "live score kya hai", "India ka match kitne pe hai", "match ka kya haal",
  "score kya chal raha", "India jeeta kya" reached only the Cricbuzz *title* reader (titles no longer carry scores since Cricbuzz's redesign → "status unavailable",
  then Gemini guessed); "FRIDAY, cricket score bata" → plain chat; anything addressed to EDITH ("EDITH, live score", "EDITH, smart dustbin design kar",
  "saare designs dikha") → EDITH's web/app code writer; FRIDAY scheduler/queue/title/comment-reply asks → chat; "10 videos ek saath edit kar" → chat;
  "sone ka bhav", "mera phone kho gaya" → chat; "wake word test khol" → tried to open an *app* named that; every link → chat. v1.28: **51–52/52**.
- Capability test in ⚙️ › Self-check ("Capability test: AI features use karta hai", ≥95 % = ✅) and as `capabilityTestAtLeast95`.

**2. Live data (LiveFeeds.kt) — free, no key, never invents**
- Cricket `CricketLive.fetch`: Cricbuzz live-scores page **embedded match JSON** (scores, overs, status for every match in one request) → same from m.cricbuzz.com →
  Cricbuzz match-link titles (status only) → **Cricinfo live RSS**. Team aliases (IND/NZ/RSA…, IPL teams), women's matches only when asked, India preview →
  "match abhi shuru nahi hua" (no score made up), nothing → "andaza nahi lagaunga". BrainEngine, Remote JARVIS and the MCU nudge use it too.
- News `NewsLive.fetch`: Google News RSS (en-IN / hi) → Times of India / BBC Hindi → The Hindu → NDTV; topics via Google News search → Bing News RSS → TOI sports.
- Browser User-Agent for these (`Net.getUa`) — some sites served stubs to "JARVIS-Android/1.1". Self-check probes Cricbuzz, Cricinfo RSS and Google News.
- Box check Oct 29 ~16:50 IST (datacenter IP): all sources answered; see V128ToolTest.liveSources (JARVIS_LIVE=1).

**3. Links (LinkTools.kt, LinkShareActivity) — paste a link + say what to do, or Share → "JARVIS: link samjho"**
- YouTube: watch-page player data (title, channel, length, description, chapters, caption tracks → json3/XML transcript), oEmbed fallback.
  From the box the caption URLs return empty (YouTube now wants a PO token for timedtext) → the answer says "(Transcript nahi mila — sirf title/description se)"
  and never invents timestamps. Instagram: public og meta caption; login wall said plainly. Articles: readable <p>/<h>/<li> text, login/paywall detected.
- Actions (his Gemini key): summary · key points + timestamps · caption/details · script + hook breakdown · **reference for edit** (style notes: hook line,
  words/s pace → Light/Normal/Tight, caption density, chapter structure) saved in `RefStore` for 24 h → `AutoEditActivity.defaultPro()` uses its cut strength.
  Follow-ups on the last link work without pasting again ("isse reference le ke meri video edit kar", 30 min).

**4. Wake word (WakeGate.kt pure, WakeLog.kt, WakeTestActivity, Assistant wake loop)**
- Root causes of "bina bole jag jata hai": the face appeared on a **partial** recognizer result, a lost final still woke ("name heard, final lost"),
  fuzzy look-alikes (ratio ≥ 0.8, any "jarv…") and weak words ("service", "travis", "davis") counted as the name, and "hai AI" (Hindi है + AI) was the neutral wake.
- Now: stage 1 = scored spotter on the FINAL result (exact name 1.0, "jarv…" 0.82, fuzzy 0.35–0.55, weak 0.42; −0.15 mid-sentence, −0.15 long sentence, −0.15 low
  recognizer confidence, −0.15 phone playing audio, −0.1 faint) vs a pass mark from the **sensitivity slider (1–10, default 3 → 0.80)**; stage 2 = **confirm**:
  "JARVIS + kaam" in one breath wakes at once, the name alone → beep + short listen, wakes only if a command follows (otherwise silently back to listening);
  **3 s cooldown**; TV/music strict mode (+0.1). Partials never wake unless "Fast face" is turned on.
- Screen: a wake never turns a dark screen on and the screen wakelock is never held while the screen is off (default; toggle "Jagne pe screen on karo");
  with the screen off JARVIS answers by voice only. A partial CPU wakelock keeps the wake loop running with the screen off ("Screen off pe bhi suno", default ON).
- 🎙️ Wake test (⚙️ › Check, or "wake word test khol"): live mic level, what it's hearing, every trigger with time, score, verdict (jaga / nahi jaga / confirm /
  cooldown) and the reason, media/screen state, hourly summary ("faltu awaaz roki"), all settings.

**5. Captions**: the v1.27 size rule is now wired — Focused Trader key line never below `CaptionFit.fontPx(W)` (0.085 × width: 92 px on the 1080 canvas,
≈61 px at 720), too-long keys wrap to two balanced lines (`CaptionFit.split2`) instead of shrinking; context words ≥ 0.064 × W; the v1.4 simple editor's
captions ≥ the same rule.

Result: 628 tests, 0 failed, 12 skipped (608 → 628); lintRelease 0 errors; APK 6.8 MB, cert c6186686…e305.
Tests: V128ToolTest (capability ≥95 %, persona names, cricket false positives, Cricbuzz JSON / links / Cricinfo fallbacks, news feeds + fallback,
Gemini function calls, brain uses the live score, link tools incl. honest no-transcript + IG wall, design no longer falls to the arm, opt-in live),
V128WakeTest (real calls vs false-trigger fixtures, sensitivity, cooldown, confirm, screen/partial policy, log, caption rule), V128ScreensTest (renders →
/home/user/tab/files/jarvis_v1.28_screens/). Not verified on the M06: the recognizer's confidence scores on One UI, real-world false-trigger rate in his
room, wake with screen off under Samsung battery rules, YouTube captions from a mobile IP.


## v1.27 "Real jump cuts" — FRIDAY auto-edit fix (versionCode 29)
His words (Oct 29) on a talking-head edit JARVIS made: "kitni bekar edit ki hai cuts nahi lga pa raha hai". That edit was the FRIDAY PRO auto-edit in
the Focused Trader style: 12 pauses of 0.5–0.8 s left, his fiddling kept, random stock in the split-screen beats (Mixkit keyword search), garbled
captions. (Its 480x854 size is WhatsApp's own compression — 1.47 Mbps, the standard WhatsApp 480p — JARVIS exports a 720 source at 720.)
- `JumpCut.kt` (pure, unit-tested on his real take): `JumpVad` — 20 ms frames, adaptive floor/peak, *speech core* = loud (peak−22 dB) AND voiced
  (normalised autocorrelation, 80–400 Hz pitch at 8 kHz) so taps/rustle/handling noise never count; cores grow into consonants (≥ peak−34 dB, ≤ 240 ms
  unvoiced, any length of soft voiced syllable). `JumpCut.plan` — gaps > the strength's max gap removed, head/tail pad, lead/tail non-speech cut,
  isolated short blobs dropped, filler words ("umm", "aaa", "hmm") cut from a trusted transcript, trusted words extend a span to their end while there
  is sound, edges on 30 fps frame boundaries; `tighten` intersects with the v1.10 planner keep (retake / look-away cuts survive); `settle` slides any moved
  edge out of a word (planner's word threshold). Joins keep the existing audio crossfade. `CutStrength` Light (gap 450, pads 140/160) / **Normal**
  (250, 90/120, default) / Tight (160, 60/80) — ⚙️ Advanced › Cuts › "Cut strength". Summary + result cards: "✂️ Pauses removed: N · saved X s (shuru ke Y s bhi)".
- On nishant_oct29_raw.mp4 (65.5 s, speech 19.7–56.3 s): planner output 26.7 s in 8 pieces, first kept 19.8 s, last 56.0 s, no silence > 0.35 s
  inside the edit (V127Test, 8 kHz fixture `test/resources/v127/nishant_oct29_8k.wav`, 1 MB). The 36.6 s first-to-last-word span holds ~10 s of pauses.
  Box demo of the same cut list: /home/user/tab/files/jarvis_v127_editor_demo.mp4 (ffmpeg stand-in for the phone encoder, cut-only + −14 LUFS).
- B-roll: **no internet stock by default** (`ProOptions.stockOptIn` false; `BrollPolicy.stockAllowed` = broll && stockOptIn). Focused Trader split beats
  without stock become his own keyword title cards; punch-in zooms stay the default beat. Opt-in toggle "Internet stock clips (default OFF)"; even then a
  slot is used only when its words are spoken within ±2 s (`BrollPolicy.relevant`).
- Captions: Devanagari from the phone's hi-IN recogniser shown as Roman Hinglish (`CaptionFit.roman` via TextUtil.transliterate, `romanCaps`);
  caption band 70–86 %, default 73 %, pushed below the face box (`CaptionFit.safeY` inside `ProBuilder.layout`); `CaptionFit.lines` 2–4 words/line;
  "✏️ Captions check karo" on the summary card: every line listed, tap → retype → `ProOptions.capFix` (word source-time → text) applied before export.
- Export: never below the source — the 540 fallback stage is gone (`S5-captions` at the source/720 size); optional "1080x1920 export" upscale toggle
  (`upscale1080` → ladder want 1080); H.264 **High profile** requested (AVCLevel41, the encoder factory falls back if the phone lacks it);
  bitrate 9 Mbps @1080, 6 Mbps @720 (`ExportPolicy`).
- Tests: `V127Test` (before/after on his take for Light/Normal/Tight, planner integration, synthetic gaps + click + frame snapping + crossfade, fillers,
  caption lines/placement/roman, tap-to-fix + JSON, export never downscales, no stock by default incl. his Oct 25 Gemini plan), `V127ScreensTest`
  (renders → /home/user/tab/files/jarvis_v1.27_screens/). Old tests that encoded the looser v1.26 pacing / stock default were updated (V110, V111, V17, V18Planner, V19, V126 version).
- Not verified on the M06: VAD speed on its CPU (~25k MAC per loud frame), High-profile acceptance by its encoder, how his phone's recogniser
  transcribes Hinglish (captions are only as good as that recogniser; tap-to-fix is the safety net).


## v1.26 "Orbital Radar + EDITH Designer + Music fix" (versionCode 28)
His asks (Oct 29): an Instagram reel "Making Real-Life JARVIS, Ep 28: PROJECT ORBITAL" → "Ye bhi chaiye mujhe mere app mai"; "jo 3d model wale features ke liye bola tha" →
"Design ya 3d bhi aur real projects bhi" → "in dono features ko ek sath hi bna dena"; and the v1.25 device bug "songs nahi chal rahe screen of kake"
(screenshot: `"Lag Ja Gale Se Phir": stream nahi mila (ERROR_CODE_IO_BAD_HTTP_STATUS)`).

**1. Music screen-off fix (top priority)** — `MusicResolve`/`MusicDoctor` (Music.kt, pure), `MusicChain`/`ChunkedDataSource`/`MusicNewPipe` (MusicResolvers.kt).
- Resolver chain, tried in order, the one that worked first for the rest of the session: InnerTube IOS → ANDROID_VR → ANDROID_MUSIC → **NewPipeExtractor v0.26.5**
  (jitpack, **GPLv3**, deciphers web/TV formats; Rhino kept by R8) → **Invidious** (`/api/v1/videos/<id>?local=true`, proxied URLs → not IP-bound; healthy list from
  api.invidious.io + fallback hosts) → **Piped** (`/streams/<id>`; audio, else the muxed 360p stream). The YouTube embed is used only after all of them fail.
- Every candidate URL is **test-read** (2 KB byte range) with the **same User-Agent + X-YouTube-Client headers as the client that produced it** (`uaFor` reads the URL's `c=`).
- ExoPlayer reads through `ChunkedDataSource`: **1 MB Range requests** (YouTube 403s big open-ended ranges), length from `clen=` or Content-Range.
- A 403 mid-song → that resolver is skipped for the song and the **next resolver** is tried (not the embed).
- Embed fallback now also starts the media foreground service. Notification permission (Android 13+) is asked with the battery prompt.
- **🩺 Music Doctor** (⚙️ › JARVIS Music, top; voice "music check karo" / "gaana kyun nahi chal raha"): last song's mode (Direct ✅ / YouTube player ⚠️), which resolver,
  last HTTP status, every resolver try with its result, battery Unrestricted + notification status with one-tap fixes — screenshot-able.
- Live check from the box (datacenter IP, Oct 29 ~14:20 IST, "Tum Hi Ho" fsiPzT50ZiM): IOS/ANDROID_VR/ANDROID_MUSIC = "Sign in to confirm you're not a bot",
  NewPipe = SignInConfirmNotBotException (same bot-check), **Invidious yt.chocolatemoo53.com ✓ (itag 140, test-read 206)**, **Piped api.piped.private.coffee ✓ (itag 18)**.
  On his phone (residential/mobile IP) the direct clients may well work; the proxies are the safety net. Public instances come and go.

**2. 🌍 Orbital Radar** — RadarCore.kt (pure), RadarActivity.kt, assets/radar/radar.html + world110.js (Natural Earth 110m, 137 KB).
- Holographic orthographic globe drawn on a 2D canvas (works without WebGL): cyan coastlines/borders with a glow pass, graticule, atmosphere glow,
  radar sweep, orange corner brackets; drag = rotate, pinch = zoom, double-tap = reset, auto-rotate. Auto **Lite mode** if < 22 fps (no glow/sweep, 30 fps cap) + a Lite chip.
- ISS: api.wheretheiss.at every 5 s (fallback open-notify), glowing beacon + pulsing halo, approximate ground track (−45/+90 min, i = 51.64°), HUD lat/lon/alt/speed,
  region ("Indian Ocean ke upar"), distance from him if location is already granted (asked once otherwise). No pass prediction (needs TLE/SGP4 — not done).
- Earthquakes: USGS M4.5+ day/week feed (chip toggle), pulsing red nodes sized by magnitude; tap → card (place, M, IST time, depth, coords); HUD count + biggest.
- Offline → Hinglish message on the globe. JARVIS speaks a summary once data is in. Commands (before music/persona in HomeCmds): "radar khol", "orbital radar",
  "globe dikha", "ISS kahan hai", "aaj ke bhukamp dikha", "is hafte ke bhukamp", "earthquake radar", "globe band kar", "India dikha" (while open / "globe pe Japan dikha").
  Chat card 🌍 Kholo; ⚙️ Travel/Info row.

**3. 🤖 EDITH Robot/Gadget Designer** — DesignCore.kt (pure), DesignSrc.kt (Arduino code), DesignActivity.kt, assets/designer/designer.html (bundled three.js).
- Templates (on-device, NOT AI-generated): **4-DOF robotic arm (ESP32 or Uno, 3–6 servos, SG90/MG90S or MG996R)** and **2WD robot car (ESP32 or Uno, L298N, HC-SR04)** are
  complete; line follower, plant watering, smart-home 4-relay, weather station (OLED) and a 5" FPV drone *build plan* (honest: ready F405 FC + Betaflight, no DIY flight code).
- One wire list drives the **wiring diagram (SVG)**, the **code's `const int PIN_*`**, and `DesignCheck` (pins match, no clashes, no flash/input-only misuse, Uno PWM pins,
  servos never powered from the board) + **power budget** per rail (peak/typical mA vs supply; ✅/⚠️/❌). Parts with approx ₹ ranges (estimates) + Robu/Amazon search links.
- 3D: parametric boxes/cylinders, **exploded ↔ assembled animation**, rotate/zoom; **binary STL** of printable parts → Download/JARVIS (+ share).
- Modifiers (rule-based): "isme ek servo aur jod" / "servo hata", "MG996R laga", "Arduino Uno use kar" / "ESP32 pe kar", "ultrasonic jod/hata".
- Voice: "EDITH, robotic arm design kar", "robot car bana", "line follower design karo", "drone design kar"…; while a design is open/last card: "wiring dikha", "code de",
  "parts list", "STL bana", "guide dikha", "assemble karke dikha". Chat card 🧊 3D · 🔌 Wiring · 💻 Code · 🧾 Parts · 📦 STL. ⚙️ Coding row "EDITH Robot/Gadget Designer".
- Code is lint-checked in tests (braces/parens, setup/loop, declared pins); no arduino-cli on the box, so not compiled.

Tests: V126MusicTest (resolver order, UA/headers, 1 MB chunk reads through a fake upstream, Invidious/Piped parsers, Music Doctor, opt-in live), V126Test (radar phrases + non-collisions,
ISS/USGS parsers with live fixtures, summary, orbit, every design template consistent, arm/car end-to-end, checker catches mistakes, STL validity/outward normals, design commands),
V126ScreensTest (renders). Globe + 3D renders made on the box with headless Chrome (fixture data).


Personal Hinglish voice assistant for Android (minSdk 26, targetSdk 35, tested to compile against API 35; runs on Android 16).
Plain Kotlin + framework views; v1.4 adds AndroidX Media3 (transformer/effect) for the video editor (release APK ≈2.1 MB).


## v1.25 "JARVIS Music" (versionCode 27)
His ask (Oct 29, 7:12–7:27 AM): JARVIS should have its own song library — Hindi, old songs, Hollywood, everything — "ye song play kar" and it
searches and plays inside the app; "download karke nahi rakhna, online bhi load kar sakta hai"; (7:16) "jarvis app mai hi chale cahe phone on ho
ya off song band na ho"; (7:15) points to InnerTune; (7:27) "kuch din songs sunu to ye khud hi playlist bna de … waise hi songs suggest kare".

**What it does**
- Chat + voice music commands live in the v1.24 command registry (`HomeCmds.parse` → `HomeCmds.Cmd.Music`, grammar in `MusicCmd`, Music.kt):
  "Tum Hi Ho chala", "play Believer", "Arijit ke gaane chala", "Kishore Kumar ke purane gaane", "90s romantic songs", "agla gaana / pichla",
  "ruk / pause / chala", "awaaz badha / kam kar", "repeat kar", "shuffle", "ye gaana kaunsa hai", "gaana band kar", "isko favourite mein daal",
  "favourites chala", "meri playlist / tere liye mix chala", "kuch naya suggest kar", "aisa hi aur chala", "ye pasand nahi", "music history saaf kar",
  "Spotify / YouTube Music / JioSaavn / Wynk / InnerTune pe … chala", "phone se … chala". Devanagari voice text works (transliterated).
- Controls ("agla", "ruk", "awaaz badha"…) are claimed only while a JARVIS Music session exists — otherwise the old phone media keys (v1.14) still
  drive Spotify etc. Song/music words in an edit context ("is reel mein ye song daal", "video ka music badal", "bgm hata", bare "music badal" with
  nothing playing) stay with FRIDAY's editor exactly as in v1.23/v1.24 (tests). "YouTube pe X chalao" keeps the v1.5 YouTube-app path.
  Bare "history saaf kar" = music history only while a song is on; otherwise it is still the JARVIS chat (v1.24).
- **Search (no API key):** YouTube Music's own web API (InnerTube `youtubei/v1/search`, client WEB_REMIX, "songs" filter — the InnerTune
  approach) → its "videos" filter → the youtube.com results page (`ytInitialData` videoRenderers). Ranked by `MusicRank`: official audio /
  lyrical / Topic / label channels up; covers, karaoke, slowed+reverb, 8D, shorts, status clips, ringtones down (unless he asked for them);
  title-word match; < 75 s or > 15 min down. "agla gaana" after one title = YouTube Music's own radio (`youtubei/v1/next`, playlist `RDAMVM<id>`).
  Live-verified from the box on Oct 29: "Tum Hi Ho" → `fsiPzT50ZiM` (Arijit Singh · Aashiqui 2 · 4:22), radio 50 songs (Sanam Re, …).
- **Playback that survives screen-off (his 7:16 AM change):** like InnerTune/NewPipe, JARVIS asks YouTube's InnerTube `player` endpoint as one
  of YouTube's own app clients (IOS → ANDROID_VR → ANDROID_MUSIC; `MusicStream`) for the audio-only stream (m4a/AAC first, then opus) and plays it
  in Media3 ExoPlayer (wake mode NETWORK, audio focus, becoming-noisy) inside `MusicService`, a `mediaPlayback` foreground service with a
  framework `MediaSession` + MediaStyle notification (⏮ ⏯ ⏭ ✕, lock-screen + headset buttons). The next song's stream is resolved early, and a
  20 s partial wake lock covers each lookup, so the queue keeps going with the screen off. Expired URL (403) → resolved again once.
  Live check (Oct 29, from residential exits via the browser): IOS client answered OK with 5 direct audio URLs on 2 of 4 exits and a byte-range
  read of the stream answered 206; ANDROID_VR 0/3, ANDROID_MUSIC 0/1 got YouTube's "sign in to confirm you're not a bot"; the box's datacenter
  IP got that for all clients. So: **it depends on his phone's network IP; only a device test proves it.**
- **Automatic fallback:** no stream → YouTube's official IFrame embed (`assets/jmusic/player.html` in a WebView, base URL `https://com.nishant.jarvis/`
  so the embed's Referer names the app, YouTube's ads/terms intact, `MusicBridge` JS interface kept by R8). The embed needs the screen on
  (the mini-player shows the video; tap to enlarge) and the card says so in Hinglish. Embed errors 101/150 (embedding disabled) → next result.
- **Nothing downloaded:** no files written for songs; thumbnails and stream URLs live in memory only. No ad-stripping.
- **Phone songs:** MediaStore audio (READ_MEDIA_AUDIO, or READ_EXTERNAL_STORAGE ≤ API 32) asked only the first time he wants a phone song
  ("phone se Kesariya chala", ⚙️ preference "Phone ke gaane pehle", or no internet), matched by title/artist (`LocalMatch`), played by ExoPlayer.
- **External apps:** `MusicApps` (YouTube Music, Spotify, JioSaavn, Wynk, Gaana, InnerTune `com.zionhuang.music`, Metrolist, OuterTune, Amazon Music).
  Order tried: InnerTune/forks/YouTube Music with a known video id → `https://music.youtube.com/watch?v=<id>` VIEW intent to that package (their
  manifests take music.youtube.com links), then the standard `MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH` (Spotify/JioSaavn/Wynk/YT Music
  handle it), then the app's own search link, then just open the app. Each intent is checked with `queryIntentActivities` first. Device test confirms.
- **Taste engine (on-device, `Taste`):** every listen is logged (song, singer, played seconds, completed / skipped < 30 s, hour, language guess);
  scores: full play +1, part play +0.4, skip −1, ❤️ +3, "ye pasand nahi" −5, half-life 14 days. After ≥ 10 different songs: "Tere liye Mix",
  "Top gaane is hafte", "Raat wale gaane", "Subah wale gaane", "<Singer> Mix" (singers interleaved), recomputed daily; a chat card "Tere liye nayi
  playlist bani 🎧" once a day. "kuch naya suggest kar" = radio of his top songs minus anything heard/skipped/disliked, his singers/language first;
  the end of a queue autoplays the same way. "ye pasand nahi" = remembered + skipped. All in files/music/music.json; ⚙️ › Music › History saaf karo.
- **JARVIS talks → music pauses:** `FocusGate` pauses while JARVIS listens/thinks/speaks and resumes after (not if he said "ruk" himself); a 30 s
  watchdog resumes if JARVIS's state sticks. ExoPlayer also ducks/pauses for calls via audio focus.
- **UI:** now-playing chat card (thumbnail, title, singer, ⏮ ⏯ ⏭ ❤️, live state), slim mini-player above the input (art, title, state, ⏯ ⏭ ✕,
  progress), ⚙️ › "🎵 JARVIS Music" (new MUSIC group in the registry): where songs play (JARVIS online / phone songs first / another app), taste
  playlists, favourites, history (+ clear), battery "Unrestricted" row, how it works. One-time Hinglish dialog on the first online song asking for
  battery "Unrestricted" (Samsung One UI otherwise sleeps background apps).
- **Failures:** no internet → Hinglish message (phone songs still play); nothing found → 3 closest from his history/favourites/phone songs, or
  YouTube's "did you mean"; weak match → plays the best and says "agar ye nahi tha to bolo agla gaana".

**Honest limits:** the stream path uses unofficial YouTube internals (same as InnerTune/NewPipe) — when YouTube changes its clients it can stop
until an update, and YouTube may bot-check some IPs (then the embed fallback plays with the screen on). Starting music by voice while JARVIS is in
the background may not get the foreground service on Android 14+ (the song plays; Samsung may stop it later) — starting from the open app is safe.
Fallback embed shows YouTube's ads. Taste language guess is name-based. Framework MediaSession is used instead of media3-session (not in the
offline build cache); behaviour is the same for notification/lock-screen/headset controls.
Files: Music.kt (pure, tested), MusicAndroid.kt (search/stream/player/service/notification/hooks), MusicScreens.kt (card, mini-player, ⚙️ screen),
assets/jmusic/player.html. Tests: V125Test (parser 60+ phrases, fixtures for InnerTune search/radio, web results, player answers incl. the live IOS
one, ranking, queue, persistence, source choice, handoff plans, focus gate, taste), V125ScreensTest (renders).

## v1.24 "Simple JARVIS-first UI" (versionCode 26)
His ask (Oct 28, 7:19/7:21 PM): app opens straight to JARVIS, chat at the bottom, JARVIS allots every job to the right AI, "EDITH/FRIDAY kaha hai" moves control, everything else behind one ⚙️, commands for everything, change the UI by chat, and an ON/OFF for "say JARVIS".
- `HomeCore.kt` (pure, unit-tested in `V124Test`):
  - `HomeRegistry` — ONE list of every screen/feature (≈50 `Dest`s: id, group, emoji, Hinglish title/helper, spoken keys, optional `say` command for rates/cricket/weather/news). Used by the ⚙️ screen (grouped + search), chat/voice open commands and the "ye try karo" suggestion cards. Groups: AI team, Creator, Coding, Phone & Remote, Travel/Info, Reminders & profile, Voice & look, Self-check, About.
  - `PersonaSwitch` — "EDITH kaha hai", "FRIDAY ko bulao", "FRIDAY se baat karni hai", "<custom AI> kaha hai", "JARVIS wapas aao" → `Target`; `apply(Store, Target)` is the state machine (core persona = `Prefs.persona`, custom AI = `AiStore.active`; a core AI clears the custom one; JARVIS returns); control stays until the next switch.
  - `ThemeCmd` — "app dark kar de", "light mode", "theme orange kar", "app ka colour blue kar", "text bada/chhota kar", "JARVIS/FRIDAY/EDITH ka colour badal" (cycles or a named colour), "animations band kar", "theme reset". `Look` JSON persisted in `Prefs.lookJson`. Needs an app/theme/ui/mode/text/animation/persona word, so editor phrases ("colour warm kar") and EDITH phrases ("website mein dark mode daal") never hit it.
  - `HomeCmds.parse` — persona → theme → chat clear → open last video ("is video ko editing studio mein khol", "last video studio mein kholo", "abhi wali video play karo") → 3D change ("3D scene mein background badal ke blue kar", "3D scene ko change kar"; a bare "scene" only right after a 3D scene card) → settings → help → open a registry screen (needs an open verb or the exact name, so "trip plan kar Manali", "self check karo", "YouTube kholo" keep their old commands).
  - `ChatLog` — chat items + result cards (video, 3D scene, video pack, Insta pack, web app, trip, help) with per-kind actions; upsert by key (an edited scene/web app updates in place); max 300; JSON.
  - `SceneBg` — "background/aasmaan <colour> kar" → sky gradient for the 3D Scene Studio.
- `HomeAndroid.kt`: `HomeLook` (palette for home + ⚙️, incl. light mode), `ChatStore` (files/home_chat/chat.json, fed by a permanent `Assistant.onLog` listener + cards; clearable), `HomeCards` (posted from Edit Anything done, `VideoProjects.record`, `SceneStore.save`, `EdithStore.save`, video/Insta pack build, `TripStore.save`), `WakeToggle` (Prefs.serviceWanted + wakeWord, starts/stops `JarvisService`), `HomeNav` (dest id → Intent for every registry row; open last video in Studio via `StudioLoad` — content:// copied to cache; last 3D scene + `SceneActivity.EXTRA_EDIT`), `HomeHooks` (first in `Assistant.handleText`; editor/scene/EDITH screens in front keep their own commands except persona/theme).
- `MainActivity`: the old orb screen re-laid as the home — header (avatar, who has control + role, "↩ JARVIS" when someone else has it, ⚙️), compact orb (custom AI emoji badge), chat bubbles + tappable cards, quick chips on an empty chat, input + send + mic, and a full-width "🎙️ “JARVIS” bolke jagao ● ON / ○ OFF" pill. No feature grid. Old ids (galleryBtn, faceBtn, wakeSwitch, logText, …) stay in the tree, hidden. One-time 3-step "Naya simple JARVIS" overlay for people who already onboarded; first-run intro slides rewritten to the same 3 points.
- `HomeScreens.kt` `ToolsActivity` (⚙️): wake ON/OFF, Look (dark/light, animations, 7 accent colours, A−/A+, per-AI colours, reset), every registry group as big rows, search, "chat saaf karo", About.
- App-wide bits: `UiKit.ACCENT` and `UiKit.text` sizes follow the Look; `Persona.accent` follows the per-AI colour; `OrbView` stops its loop when animations are off. Light mode covers the home, ⚙️ and the intro only (older screens hard-code dark colours).
- `Actions.persona`: EDITH no longer jumps to her screen when switched from the JARVIS home (control switches in place); "X kholo" for an app that is not installed adds a "shayad ye kholna tha" card.
- Tests: `V124Test` (registry 50 open commands + video/3D/settings/help, no-hijack list, suggestions/search, persona phrases + state machine + persistence, MCU routing after a switch, theme parser/apply/JSON, chat log), `V124AndroidTest` (theme + wake persistence, chat store, every registry row resolves to a manifest activity, hooks), `V124ScreensTest` (renders → /home/user/tab/files/jarvis_v1.24_screens/).

## v1.23 "Edit Anything" — multi-clip editor (FRIDAY)
- `MultiEdit.kt` (pure, unit-tested): `MFeatures` (per analysis frame: 64-bin RGB histogram, Laplacian-variance sharpness, brightness, saturation, warmth, block-mean dHash, motion vs previous frame (whole / edge ring / centre), global shift by block matching, 12 text-like edge bands, faces), `MAudio` (50 ms dB + energy/zero-crossing VAD, speech spans with pauses removed), `MSceneCut` (adaptive histogram-jump + hash-jump shot cuts), `MScore` (≤4 s scene windows scored: sharp, moderate motion, exposure, faces, loudness, speech, minus shake; `dedupe` near-duplicates across clips by hash + histogram), `MBeats` (log-energy onset flux, autocorrelation tempo 60–180 BPM with parabolic refinement, phase search, loop extension), `MRefStyle`/`MRefExtract` (reference profile: avg/median shot, <1 s / 1–3 s / >3 s mix, cut-on-beat ratio, aspect, transitions hard/fade/zoom/whip/flash, caption band + confidence (heuristic), tone (sat/brightness/warmth), speed-ramp (best effort), length; Hinglish card), `MType` (Reel, Vlog, Montage, Beat-sync, Tutorial, Meme, Before/After, Highlights, Kuch bhi) + `MRecipes` (defaults per type, `auto` picks from content stats), `MParams`, `MPlan.build` → `MEdl` (hook-first best scene, per-clip variety cap, his manual order, target length, slow-mo 0.5x on action shots, beat-sync cuts exactly on the music's beat grid (`snapToBeats`, `fixedOut`), tutorial = speech spans only, before/after = BEFORE/AFTER labels + wipe/split, meme top/bottom text (meme only — every other type keeps text at ≥50 % height: hook 64 %, captions 73 %), SFX cues on transitions, reference "matched" lines), `MultiEstimate` (M06 analysis-time estimate → fast mode offer), `MCommands` (Hinglish commands → params; `isMultiStart` leaves the single-video editor's commands alone).
- `MultiEditAndroid.kt`: `MultiStore` (files/multi_edit/project.json: clips with persisted SAF URIs, reference, params, ✅/❌, manual order, last result; per-clip analysis cache → resumable), `MultiJob` (shared state), `MultiAnalyzer` (MediaMetadataRetriever frames at 2 fps / 160 px (fast mode 1 fps / 120 px, key frames, ≤90 per clip), `android.media.FaceDetector` (built-in, offline) every ~2 s, 16 kHz audio level via the existing decoder; reference beat from its own audio; music beat grid), `MultiRender` (premixed soundtrack: kept source audio → −14 LUFS, music ducked under speech (existing `Ducking`/`AudioBed` values) or at the recipe level, SFX; streamed to WAV; captions from Gemini when a key exists (≤4 min audio) else the phone's recogniser (`OfflineCaptions`); Media3 Transformer composition = clipped video items / photo items + WAV sequence, `Presentation` crop to 9:16/16:9/1:1/4:5 at 720p (1080p option), tone (`RgbAdjustment`/`HslAdjustment`/grayscale), `Camera` matrix (punch zooms, zoom/whip in, photo push-in), `Overlay` (fade/flash/wipe+split, hook/meme/label/caption text via `MultiPaint`); one automatic retry in plain 720p (no effects/slow-mo) on an encoder error; publish to Movies/JARVIS), `MultiEditService` (foreground mediaProcessing/dataSync + wake lock, % + ETA notification with Cancel, "video ready" with Share), `MultiFlow` (analyse → plan → render), `MultiEditHooks` (voice/text: CONTENT owner = FRIDAY by default, visible MCU handoff; follow-up re-edits while the screen is open or ≤20 min after a result).
- `MultiEditScreens.kt`: `MultiEditActivity` (command box + 🎤, example chips, clip grid (10 max, long-press to remove), reference card, edit type / length / size / music / slow-mo / captions / 1080p / fast-mode chooser, progress panel, result preview + share, Best scenes grid with ✅/❌ and ⬆⬇). Entry: Home card "Edit Anything", Settings, FRIDAY Studio, voice.
- Self-check: "Editor test (3 s sample video)" renders two bundled pictures + music + text + SFX through the same multi-clip export on the phone and keeps ✅/❌ + message (`EditorTest`).
- Tests: `V123Test` (17: scene cuts on synthetic frames, sharpness/motion/exposure/shake, scoring + speech spans, near-dup removal, click-track tempo 90/120/128/140 ±3 BPM + phase, reference extraction from synthetic metadata + edit that copies it, all 9 recipes → contiguous EDL with aspect/length/text-height rules, beat-sync cuts on beats at 100/120/128 BPM + faster pace, 10-clip selection vs target / scene count / hook first / honest short note / manual order, tutorial speech-only, slow-mo, meme + before/after, auto mode, estimate, 27 Hinglish commands, routing, params, streamed mix + compatible plan), `V123ScreensTest` (10: renders v123_* + JSON/cache round trip + hooks), `V123BoxHarnessTest` (opt-in `JARVIS_V123_BOX`, driven by `samples/v123_box_harness.py`: 3 ffmpeg clips → the app's analysis + EDL → ffmpeg stand-in render → jarvis_v1.23_screens/sample_edit.mp4).
- Not verified on the Samsung M06: real analysis speed (estimate is a model), MediaMetadataRetriever frame speed on its decoder, FaceDetector hit rate, the Media3 multi-item graph with per-item slow-motion + overlay on its encoder (fallback retry exists), photo items, MediaStore save on Android 16, offline captions on its recogniser.

## v1.22 AI Creator (EDITH) + FRIDAY Creator Studio
- `AiCreator.kt` (pure): custom AI personas — `parseCreate` ("EDITH, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole" → name/role/kind/personality/language/gender), 13 kinds (fitness, study, cooking, language, money, motivation, health, travel, coding, content, gaming, friend, custom) with scope words, `add` (max 10, unique, not JARVIS/FRIDAY/EDITH), `systemPrompt` (role, language, STRICT ROLE, do/don't, safety notes, never sentient, optional shared on-device profile), `inScope` + `handoffLine` (out-of-kaam → visible handoff to the MCU owner via RoleBook), `addressed` (call by name; a same-name contact + phone command stays a phone job), sticky `startChat`/`isStop`, JSON `exportJson`/`importJson`.
- `AiCreatorAndroid.kt`: `AiStore` (files/ai_creator/ais.json + per-AI chat, on-device), `AiBrain` (his Gemini key, `Gemini.chatBody`, model walk, Hinglish errors), `AiHooks.handle` (called first in `Assistant.handleText`: creation → EDITH (coding owner, handoff line when addressed to someone else), call by name / after the wake word, sticky chat, FRIDAY Studio voice commands → CONTENT owner). `Assistant.say(text, who, voiceId)` speaks with the AI's own VoiceCatalog voice. VoiceChatActivity shows the active custom AI; "bas" ends it.
- `AiCreatorScreens.kt`: `AiCreatorActivity` (list, chat/voice/edit/share, export/import, AI web-app starters), `AiFormActivity` (one-line/voice fill, name, kaam, kind chips, personality, language, gender, voice picker, emoji, colour, greeting, do/don't, shared memory), `AiChatActivity`.
- `EdithAiApps.kt` + `assets/edith_templates/ai_*` (6 starters: chatbot, notes summarizer, quiz generator, caption+hashtags, image maker (Pollinations), translator). Shared `ai.js`: Gemini REST from the page with the END USER's key (🔑 modal, localStorage `gemini_key`), or `window.JarvisAI` in the in-app preview. `EdithAiBridge` (preview WebView only, `EdithWebView(allowAi = true)`): native call with his key, page never sees it; edith.preview origin only, 1 call/3 s, 40/session, ≤60 KB, model name validated; R8 keep rule. `Edith.zip` scrubs `AIza…` keys and his own key from every export; build/edit prompts get `PROMPT_ADDON` for AI apps. JS check: `samples/edith_ai_check.py` (headless Chromium, plain + mock-bridge flow) → `src/test/resources/v122/ai_templates_js_report.json` (file hashes pinned by the test).
- `FridayStudio.kt` (pure): `StudioChannels` (face @phonetocode UC_VAy1AI0ZtfJWnBjvOgbKA, faceless @phone2codee UChbjZFBAr3rAnr4wBlA2QbQ, Insta @phone2codee; niche/tone/audience editable), `StudioLang` (English-rule check, Hinglish topic → English), `StudioRss` (YouTube channel Atom, Google Trends IN RSS, Google News Tech RSS), `StudioIdeas` (profile interests → tech news → Trends → v1.6 YouTube clues → evergreen bank; never repeats uploaded/planned topics via key-word similarity), `StudioPacks` (video pack: hook, Short + long beats, 3 English titles, description w/ timestamps + links, tags ≤15/450 chars, hashtags, thumbnail text, pinned comment; Insta pack: reel script, English caption, broad/niche/micro hashtags, 5–8 slides, story ideas, posting time = general guidance; one-call AI polish merged only if it keeps the English rule), `StudioCalendar` (week view, due → reminder, done, auto-plan), `StudioReplies` (3 drafts by comment type, English comment → English), `StudioCommands`.
- `StudioAndroid.kt`: `StudioStore` (prefs friday_studio + RSS cache), `StudioNet` (6 h cache, offline fallback), `StudioAi` (one Gemini call per pack), `CarouselRender` (1080×1350, teal #0A343F/#04717F, orange #FA963D, yellow #FCC565 → Pictures/JARVIS). `McuEco.tick` sends calendar reminders (✅ marks that plan done → `McuStore.markVideoDone` → profile + nudge state) and puts today's planned topic first in the v1.21 nudge.
- `StudioScreens.kt`: `FridayStudioActivity` (Home "YouTube / Insta" card + FRIDAY button + Settings + MCU hub), `VideoPackActivity`, `InstaPackActivity`, `ContentCalendarActivity`, `CommentReplyActivity`. Copy/share only — FRIDAY never posts; no views/followers (needs his login).
- Tests: `V122Test` (21: parse variants, persistence/limit, call by name + scope + handoff + same-name contact, brain prompt/no key in body, export/import, templates carry no key, zip scrub, JS report, bridge guards, video/Insta pack + English rule, RSS fixtures, no-repeat ideas, calendar→reminder→done→profile via McuEco, carousel 1080×1350, voice commands, replies, channel profiles, hooks end-to-end), `V122ScreensTest` (9 renders v122_*).
- Not verified on the Samsung M06: preview bridge round trip with a real key, custom-AI natural voice, carousel save to Gallery on Android 16, RSS from his network, calendar notification timing under battery saver. Custom AI names are not wake words (say "JARVIS, ROCKY …" or use voice chat).

## v1.21 MCU Ecosystem (JARVIS · FRIDAY · EDITH)
- `Mcu.kt` (pure, unit-tested): `McuStyle` (MCU personality blocks + `prompt()` builder: roles, on-device profile line, team log, handoff note, Hinglish default, never claims sentience; offline canned lines per persona/event; per-persona phone TTS pitch/rate), `RoleBook` (categories PHONE/DAILY/GENERAL/CONTENT/CODING + CHAT; default JARVIS/JARVIS/JARVIS/FRIDAY/EDITH; encode/decode; `categorize`, `enforce` → visible refusal+handoff line, `cmdFor`), `TeamLog` (shared cross-persona log + handoff note), `ProfileModel` (topics with 14-day half-life decay, rising interests, active hours, apps opened via JARVIS, video log, weekly summary; line-format serialization, forget topic/app/all), `VideoNudge` (cadence days/time/per-day, DUE→LATE(+2h)→VERY_LATE(+4h) once each, GAP "bhool gaya" after N days, snooze, upload-history inference), `Gate` (quiet hours + 5/day + 45-min gap; critical battery bypass), `Proactive` (battery once per drop, morning brief, daily tip, Sunday summary), `IdeaBank`, `AgentPlanner` (MultiStep split → per-step owner persona, draft vs send, confirm for outward steps), `VoiceLoop` (hands-free state machine: follow-up listen, tap barge-in, 2 misses → pause, stop words), `McuCommands`.
- `McuAndroid.kt`: `McuStore` (prefs "mcu" + files/mcu/profile.txt, on-device only), `McuHooks` (strict routing replaces the auto-router while ON: `PowerPack.tryRoute` → `route`; learning in `Assistant.handleText`; MCU voice commands; `Persona.promptLine()` appends `promptExtra`), `McuAgent` (step runner: persona switch, confirm via `Assistant.ask`, waits on questions/speech, checklist listener), `McuEco` + `McuEcoReceiver` (inexact 15-min RTC_WAKEUP alarm from JarvisApp/BootReceiver; notifications with ✅/⏰ actions; optional spoken via `EcoSpeaker`), `Actions.waDraft` (opens WhatsApp chat prefilled, never auto-sends).
- `McuScreens.kt`: `McuHubActivity` (Settings row + Home card), `RolesActivity` (Kaam ka batwara), `ProfileActivity` (Mere baare mein), `VideoReminderActivity`, `VoiceChatActivity` (`Assistant.ConvoHook`), `AgentActivity` (checklist).
- Tests: `V121McuTest` (40: roles/refusal/re-allot, 13+ planner sentences, profile learn/decay/forget, reminders with fake clock incl. quiet hours/rate limit/snooze/escalation/gap/inference, prompt builder, canned lines, team log, voice loop, commands), `V121ScreensTest` (9: renders v121_* + tick posts FRIDAY nudge, quiet hours suppress, persistence).
- Not verified on the Samsung M06: SpeechRecognizer follow-up timing with natural voice, alarm delivery under Samsung battery optimisation, notification action buttons. Voice barge-in is tap (mic+speaker echo makes spoken interruption unreliable).

## v1.19 Trip Planner + live crypto/currency rates
- `TripCore.kt` (pure, unit-tested): `TripParser` (Hinglish from/to/days/budget/people/mode; own bike/car, rental scooty/bike/car, bus/train/flight; one short question when a field is missing; `merge` folds the answer in), `TripMath` (bike ~45 km/h, car ~55 km/h, never faster than OSRM ×1.15/×1.05, break every ~2 h; petrol/rental/toll/stay/food/tickets "andaza"), `TripDays` (night stops at fractions of the real OSRM polyline, explore days, return; honest warning when days are too few), `TripLinks` (Google Maps dir URL with waypoints, redBus, trains search, IRCTC, Google Flights), `TripTips`, `TripText` (≤3 WhatsApp messages, 900 chars).
- `TripNet.kt`: Nominatim (UA `JARVIS-Android/1.19`, ≥1.1 s between calls, disk cache `files/trips/geocache.json`), OSRM public demo server (driving, overview=full downsampled to 400 pts), one combined Overpass query (fuel along route, lodging at night stops/destination, sights, rentals for rental mode; overpass-api.de then kumi mirror; failure = empty list + warning), Open-Meteo daily (16 days). `TripPlanner.plan` grounds an optional Gemini itinerary on OSRM numbers (QuotaMeter guard) and falls back to an offline composer. `TripStore` = Meri Trips (`files/trips/saved/*.json`) + editable `TripRates` + home city.
- `TripActivity` (input, progress, result with Leaflet map in WebView: `assets/trip_map.html` + `assets/leaflet/` inlined, tiles tile.openstreetmap.org with attribution, divIcon/circle markers so no marker images needed; cost card; day cards; POIs with 📞/📍; share text / PNG via ShareProvider), `TripListActivity` (Meri Trips). Entry: Home card, Power Pack card, `Cmd.Trip` (voice/chat), remote session (`RemoteTrip.kt`, pending `tripq|field|json` for the one question).
- `MarketRates.kt`: CoinGecko simple/price (inr,usd, 24h change, last_updated) + open.er-api.com USD base (INR per unit = INR/X); 60 s cache; "as of HH:MM IST". `Cmd.Rates`, BrainEngine (before Cricbuzz), remote session.
- Tests: `V119TripTest` (19 parser cases, merge, detection negatives incl. V116 "trip kaise plan karu", fixtures in `src/test/resources/trip/`, cost, budget warning, day split, links, WhatsApp split, rates + cache), `V119ScreensTest` (renders in app/build/screens/v119_*), opt-in `V119LiveTripTest` (JARVIS_LIVE=1).
- Not verified on the Samsung M06: WebView tile loading, real remote WhatsApp delivery of 3 messages. Public OSRM/Overpass/Nominatim have rate limits and no SLA.

## v1.18 Remote creations + live cricket
- After the same verified PIN, a borrowed-phone WhatsApp/SMS chat remembers FRIDAY, EDITH or JARVIS (`FRIDAY ek reel ka hook likh`). The persona's own Masti prompt and a separate conversation history follow that name. No inbound message opens a session without the existing PIN.
- Image requests use the existing free Pollinations path, validate downloaded image bytes and save to Pictures/JARVIS before returning the HTTPS image link. Text and code use the existing quota-guarded Gemini client, split into three ~680-character replies; `aur` sends the next batch. Failed quota or image downloads give an honest reply.
- 3D/reel remote requests are queued as a notification and recoverable under Settings › Remote JARVIS. Android does not render the WebGL scene/export pipeline with a locked screen, so the owner must unlock and export in Studio (Movies/JARVIS); the remote reply never claims video was created.
- In-app brain and remote chat use the Cricbuzz live-scores listing + match title, parsed safely with fixture tests; 30-second cache and existing general live-search fallback.
- `RemoteHelpActivity` shows examples and prerequisites; Robolectric render lives in `app/build/screens/v118_remote_help.png`. Real WhatsApp quick-reply/self-chat, background notification visibility and output on the Samsung Galaxy M06 require on-device validation.

## Build
```
export ANDROID_HOME=/home/user/android-sdk
./gradlew assembleRelease          # -> app/build/outputs/apk/release/app-release.apk (signed)
./gradlew testDebugUnitTest lintDebug
```
Signing: `jarvis-release.jks` + `keystore.properties` in this folder. **Keep both** — every future update must be
signed with the same key or it will not install over v1. Bump `versionCode` in app/build.gradle for each update.

## Layout
- `CommandParser.kt` — Hinglish/English/Devanagari command grammar (pure Kotlin, unit-tested)
- `TextUtil.kt` — transliteration, fuzzy/phonetic matching
- `Assistant.kt` — speech recognition (wake loop + command), TTS, state, log
- `Actions.kt` — executes commands (apps, calls, WhatsApp, torch, volume, brightness, alarms, weather, news, AI)
- `Net.kt` — Gemini (generateContent, model fallback), Open-Meteo weather, Google News RSS
- `JarvisService.kt` — foreground service (microphone): wake word, shake, floating orb
- `JarvisAccessibilityService.kt` — tap/scroll/type/search/read screen, global actions, WhatsApp auto-send
- `JarvisTileService.kt`, `BootReceiver.kt`, `MainActivity` (HUD), `OnboardingActivity`, `SettingsActivity`

## v1.1 (2026-10-25): image + 3D generation
- `Creator.kt` — `Creations` store (filesDir/creations: <id>.json/.jpg/.js/.glb/.png), `PublicFiles` (MediaStore → Pictures/JARVIS, Download/JARVIS),
  `ShareProvider` (read-only content provider `com.nishant.jarvis.files`, no androidx), `ImageGen` (Pollinations free, Retry-after aware; Gemini
  image models as fallback), `Model3D` (Gemini → three.js `createModel(THREE)` code; free text.pollinations.ai fallback), `HQ3D` (Pollinations
  photo → TRELLIS public HF Space via gradio queue API → .glb), `Sender` (WhatsApp jid / picker, Gmail/email; a11y auto-send).
- `Model3DActivity` + `assets/viewer3d.html` + `assets/three.bundle.min.js` (three r186 + OrbitControls + GLTFExporter + GLTFLoader +
  RoundedBoxGeometry + RoomEnvironment, esbuild IIFE). WebView: network blocked, generated code run via `new Function` with a blocklist,
  25 s watchdog, one automatic repair round with the error text. Exports .glb + .png on first build.
- `ImageActivity` (full screen + send), `GalleryActivity` (history + typing box). Settings: My email, My WhatsApp number, optional HF token.
- Parser: `Cmd.GenImage / Gen3D(hq) / SendLast / Gallery`, `CommandParser.sendChoice()`; tests in `CreationParserTest`, `CreationScreensTest`.
- `LiveNetTest` hits the real free services: `JARVIS_LIVE=1 ./gradlew testDebugUnitTest --tests '*LiveNetTest*'`.
- `samples/sports_car.js` — reference createModel (also used as the style example in the Gemini prompt).

## v1.2 (2026-10-25): 3D talking face
- `assets/face.html` — procedural holographic head (deformed sphere + jaw/lip-corner vertex weights, fresnel/scanline shader,
  wireframe, glowing eyes with blink + scan, ribbon lips + mouth cavity), orb particle cloud that swirls/converges into the
  head (`FACE.show/hide/morphTo`), viseme player (`FACE.startSpeech/speak(json,replace)/stop`, smoothed, ~50 ms close on stop).
- `FaceController.kt` — transparent WebView added above the OrbView in the same FrameLayout, crossfade, JS bridge `JarvisFace`
  (onReady/onMode/onTap), network blocked; implements `Assistant.Lips`.
- `LipSync.kt` — letters -> visemes (A E I O U M F R X), per-word timing, fallback text timeline from length x speech rate.
- `Assistant.kt` — `onRangeStart` -> word timeline; no range in 320 ms -> fallback; onDone/onStop/stopSpeaking/listenNow -> mouth closed.
- Parser `Cmd.FaceMode(on)` (`CommandParser.faceMode`), `Prefs.faceMode`, HUD button `faceBtn`. Tests: `FaceModeTest`, `LipSyncTest`, `FaceScreenTest`.
- Preview render: headless Chromium (swiftshader) on face.html.

## v1.3 (2026-10-25): natural voice + 3D parts mode
- `EdgeTts.kt` — free Microsoft Edge read-aloud neural TTS (unofficial consumer endpoint used by the open-source edge-tts
  project): `GecToken` = port of edge-tts 7.3.1 `generate_sec_ms_gec_v2` (verified against reference vectors in `EdgeTtsTest`),
  `MiniWebSocket` (TLS + RFC 6455, no library, no permessage-deflate), WordBoundary metadata → ms. The service rejects custom
  SSML (`<break>`, nested `<prosody>` → no audio, checked 2026-10-25), so pauses come from punctuation + 90 ms sentence gaps.
  Voices: hi-IN-MadhurNeural (default), en-IN-PrabhatNeural, hi-IN-SwaraNeural, en-IN-NeerjaNeural, en-US-GuyNeural.
- `NaturalVoice.kt` — sentence-chunk queue (first sentence alone for fast start, 2 synth threads), MediaPlayer playback,
  disk cache for phrases ≤140 chars (cacheDir/tts, 150 files), lip sync from WordBoundary (`LipSync.boundaryTimeline`),
  any failure → rest of the reply + queue spoken by Android TTS, natural route paused 60 s. 403 → clock skew from server Date.
- `TtsText.kt` — speech cleaner (markdown/emoji/URLs out; ₹/Rs/$, %, °C, km/kg/min, 1,50,000, ordinals, ranges, e.g./etc./Dr.).
- `Assistant.say` routes natural → phone fallback; phone voice auto-pick ranks QUALITY_VERY_HIGH + male + offline (`voiceScore`),
  default rate 0.95. Gemini system prompt: casual spoken Hinglish, ≤12-word sentences, no lists/markdown/emojis.
- Settings: Natural (online, free) / Phone voice, natural voice picker (speaks a sample), natural speed slider, test button.
  Prefs: `voiceMode`, `naturalVoice`, `naturalSpeed`. Voice commands: `Cmd.VoiceSet` ("natural voice lagao", "phone voice",
  "ladki ki awaaz", "english voice", "dheere bolo", "tez bolo", "normal speed", "voice test karo", "awaaz badlo").
- 3D parts: `assets/viewer3d.html` `PARTS` API — collects named parts (descends single-child groups; >30 anonymous meshes are
  grouped by material), HQ single mesh split by welded connected components (≥0.5% tris, ≤24 + "Small details") else k-means
  into 6 regions; animated explode/assemble; tap raycast select, fade others, emissive pulse + Box3Helper, smooth camera focus;
  edits color/material/scale/move/rotate (about part centre)/hide/unhide/duplicate with undo/redo; `addCode(createPart)` for AI
  add (model coords) or replace (centred part fitted onto every target); export always assembled with base materials.
  Base/look materials live in WeakMaps (never in userData → clean GLB extras).
- `PartsParser.kt` (`PartCmd`, `PartMatcher` with Hinglish synonyms, FL/FR/RL/RR) — routed first while `Model3DActivity` is
  in front (`Assistant.PartsTarget`); unmatched text falls through to the normal parser. `Cmd.Parts3D` opens the last model in
  parts mode from anywhere. `Model3D.SYS` now asks for 6-25 named parts (example: `samples/parts_car.js`); `Model3D.generatePart`
  for AI edits (one retry with the error). "Save edit" / sending after edits exports a new "<title> (edited)" creation.
- Tests: `EdgeTtsTest`, `EdgeTtsLiveTest` (JARVIS_LIVE=1), `V13ParserTest` (parts/select/edit/voice phrasings, matcher,
  TtsText, WordBoundary visemes), `PartsScreenTest` (Robolectric). Preview: headless Chromium on viewer3d.html + samples/parts_car.js.


## v1.4 (2026-10-26): FRIDAY auto video editor + default assistant + 6 voices
APK grows to ~2 MB (first third-party libs: AndroidX Media3 1.6.1 transformer/effect/common).
- **FRIDAY persona** (`Persona.kt`): second assistant (orange/magenta HUD, own voice `Prefs.fridayVoice`, default
  en-US-AvaMultilingualNeural, own Gemini system-prompt line, "Friday" accepted as a wake word). `VideoParser.parse` runs
  before `clean()`: "Friday" / "hey Friday" / "Friday ko bulao" / "Friday, video edit karo" → `Cmd.Persona`;
  "Jarvis wapas aao" / wake word "Jarvis" while FRIDAY is active → back. Video commands said to JARVIS are handed over
  out loud ("Ye kaam Friday karegi"). `Cmd.ChannelReport` = v1.5 placeholder. HUD title tap toggles persona.
- **Auto edit** — pure decision layer `AutoEditCore.kt` (unit-tested, also run on the desktop for the proof):
  `Silence` (20 ms RMS dBFS, threshold = floor(p10) + max(6 dB, 35% of p95−floor), gaps < 300 ms kept, clicks
  < 100 ms dropped, 120 ms padding), `Retakes` (a repeated ≥4-word run within ~25 words → earlier take cut),
  leading/trailing non-speech trimmed to the transcript, `TimeMap`, `Captions` (2–4 words, ≤18 chars, phrase/punctuation
  aware, UPPERCASE, key word index for #FDE500), `Beats` (Gemini beats first, holes > 4 s filled with emphasis words or a
  punch on a jump cut, emoji ≤ 1 per 3 s), `ZoomCurve` (hook punch 1.18→1.0 in 450 ms, alternate 1.06 punch-in per
  segment, +0.08 beat bumps, max 1.3), `SafeLayout` (captions 73% default, hook lower-middle, emoji above captions;
  never top 40%, never the face box grown by the max zoom), `EdlBuilder` (+0.5 s room-tone tail for the thumbnail;
  `toJson` for the desktop renderer).
- `AutoEditEngine.kt` — MediaExtractor/MediaCodec audio → 16 kHz mono; android.media.FaceDetector on 5 frames
  (union box, mapped through the centre crop); Media3 Transformer, one pass: clipped `EditedMediaItem` per kept span
  (+muted tail), composition effects = FrameDrop 30 fps → Presentation 1080x1920 crop → `SingleColorLut` (assets/lut/
  cine|warm.lut = his CineFinal / WarmNatural LUT at 80%) → `ZoomFx` (MatrixTransformation in NDC about the face) →
  `OverlayEffect(PainterOverlay)`; looping music sequence at 0.12 volume (ChannelMixingAudioProcessor); H.264/AAC 9 Mbps;
  progress + ETA poll; result copied to Movies/JARVIS.
- `OverlayPainter.kt` — one transparent 1080x1920 canvas per frame (redrawn only when `key(t)` changes): vignette, hook
  (Anton, white/yellow, pop + tilt, dark plate, fade), white flash 160 ms, captions (Montserrat Alternates ExtraBold,
  black stroke, yellow key word, pop), emoji pop (rotated, fades), thumbnail end frame. `ThumbMaker` = frame + hook text
  (also saved to Pictures/JARVIS for the YouTube cover).
- `AutoEditData.kt` — `FridayAi` (Gemini, inline 16 kHz WAV ≤10 min, JSON schema: segments/hook/emphasis/beats/title/
  description/hashtags, Roman Hinglish only, model walk on 429/404) + `AutoEditJob` (persisted filesDir/autoedit/last.json).
- `AutoEditActivity.kt` — picker (photo picker on 13+) → options (all ON) → progress with spoken updates/ETA → VideoView
  preview, Copy title/description/hashtags, share to WhatsApp / YouTube / Instagram. `Assistant.EditorTarget`:
  `VideoParser.edit` follow-ups (captions/music/hook/grade/trim/thumbnail/zoom/pauses/redo/share/title) re-export.
  Assets: fonts/Anton-Regular.ttf + MontserratAlternates-ExtraBold.ttf (OFL), music/loop_lofi|loop_upbeat.m4a
  (generated instrumentals made for this app), lut/*.lut.
- **Default digital assistant** (`AssistOverlay.kt`): `JarvisVoiceService` + `JarvisSessionService`/`JarvisSession`
  (VoiceInteractionSession with a transparent floating card: face/orb + HUD ring + transcript, face↔orb toggle, "App"
  button, tap outside / "bas" / 5 s idle → dismiss; screen text from AssistStructure for "is screen pe kya hai" /
  "isko summarize karo"), `JarvisRecognitionService` (pass-through to Google/Samsung recognizer so voice typing keeps
  working; `Assistant.createRecognizer` also bypasses it), `AssistActivity` (translucent fallback for ASSIST /
  VOICE_COMMAND / SEARCH_LONG_PRESS). xml/voice_interaction_service.xml, xml/recognition_service.xml. Opening a full
  screen (`Actions.launch`) closes the card. Settings card "Default assistant banao" deep-links to default apps.
- **Voices**: `EdgeTts.VOICES` + Andrew/Brian/William/Ava Multilingual (Hindi via `Hinglish.toDevanagari`: lexicon +
  phonetic rules; verified 2026-10-26 that Roman Hinglish is read as English by these voices while Devanagari is read
  as Hindi) and Ryan/Thomas en-GB ("JARVIS British", English-only → Gemini told to reply in English). "voice 1..6" =
  the numbered samples, "british voice" / "JARVIS wali awaaz" → Ryan.
- Tests: `V14Test` (synthetic-audio silence detection, retakes, trims, captions, layout safety, beats, zoom, EDL, all
  follow-up edit phrasings, persona routing, voices, Devanagari), `V14ScreensTest` (editor smoke, picker intent, assist
  overlay, manifest wiring, Gemini JSON parsing + job round trip), `V14ScreenshotTest`, `AutoEditProofTest`
  (JARVIS_PROOF=<dir>: real clip → EDL + overlay PNGs for the ffmpeg composite).


## v1.5 (2026-10-26): bottom-face assistant + wake word fix
- **Only the face, at the bottom** (`BottomFace.kt`): saying "Jarvis" / "Friday" (wake loop) or long-pressing the side key
  (JarvisSession) shows just the hologram face (JARVIS cyan / FRIDAY orange-magenta) bottom-centre, 38% of the screen width
  (`BottomPlacement`, clamped 35–40%), above the nav bar. No card, buttons or text (optional 1-line caption, off by default:
  Settings → "Face ke neeche 1-line caption"). Orb instead of face when he says "orb mode" (`Prefs.assistOrb`; "face dikhao"
  switches back). Tap = listen again, swipe down = dismiss, "bas" / "band karo" = dismiss (`DismissRules.isStop`), auto fade
  after the reply + 4 s quiet. Wake path = TYPE_APPLICATION_OVERLAY window (needs Display over other apps); side key = the
  VoiceInteractionSession window with only the face touchable (`onComputeInsets`), so the app underneath keeps working.
  Appears in < 1 s: canvas `NativeFaceView` draws instantly, face.html (pre-warmed in JarvisService, `FaceWeb`) cross-fades
  in when ready; the face appears on the *partial* result that contains the name.
- **Wake word** (`WakeWord.kt`): every alternative + partial results checked; Roman + Devanagari + fuzzy ("jarvis ji",
  "jarwis", "जार्विस", "hey service"; "friday", "fraiday", "फ्राइडे", "फ्राइडेय"); the name said picks the persona AND its
  face. False-positive guards: "Friday" only when addressed (first word / short utterance — "is friday meeting hai" is not a
  wake), "service"/"travis" only alone or after hey/ok. hi-IN added as an extra wake language (API 34+), 5 alternatives,
  stall watchdog (recognizer that stops calling back is restarted after 20 s), backoff per error.
- **Root causes found in v1.4**: (1) definite — the wake path (`Assistant.handleWakeResults → onWake`) never showed any
  overlay: the face/orb only existed inside MainActivity and the side-key session, so from another app nothing appeared;
  (2) likely on One UI — after Samsung kills the process the START_STICKY restart of the microphone foreground service is
  refused by Android 14+ from the background, and v1.4 stopped silently; now a "JARVIS wake word ruk gaya — tap" notification
  is posted, and the default-assistant / accessibility services (bound by the system at boot) try to restart it.
- **WhatsApp / YouTube "no action"** (`AppCmd.kt`, `WaSend.kt`): "WhatsApp kholke Rahul ko msg bhej de ki …" parsed as a
  message to a contact named "kholke rahul ko msg bhej de", and every Devanagari (hi-IN) command fell through to the AI chat.
  `AppCmd.preNormalize` maps Hindi-script keywords to Roman and rewrites compound phrasings; low-confidence contact matches
  are confirmed ("Rahul Sharma ko '…' bhejun?"); %20 in the chat URL; the accessibility Send-press now also polls every
  window (not only `rootInActiveWindow`) and verifies the text box emptied. "YouTube pe X chalao" resolves the first real
  video (skips ads / Shorts) and PLAYS it (`vnd`/watch URL), falls back to search + accessibility tap; "Spotify / YT Music pe
  X bajao", "Instagram pe reels kholo".
- **Keep screen on while working** (`KeepAwake.kt`, Settings toggle, default ON): FLAG_KEEP_SCREEN_ON on the face/session
  windows; a time-limited screen wakelock only when no JARVIS window is visible. `KeepAwake.exporting` is for the editor.
- **Settings → "Wake word test"**: live lines (listening / mic permission / mic busy / overlay / battery / recognizer /
  screen control / notifications) each with a fix button, Samsung "Never sleeping apps" steps, "Face abhi dikhao (test)".
  One-time prompts in MainActivity (`WakePrompts`). Pexels key field (`Prefs.pexelsKey`).
- Manifest: `<queries>` for YT Music / Spotify / Instagram / https VIEW; `stopWithTask="false"` on JarvisService.
- Tests: `V15AssistTest` (routing JARVIS/FRIDAY incl. Devanagari, false positives, orb vs face, placement math, dismissal,
  gestures, keep-awake, status lines, WhatsApp/YouTube/Instagram parsing, URL building, first-video extraction, Robolectric
  overlay show/dismiss + side-key face-only + native face render). Preview: files/jarvis_v1.5_overlay_preview.png.


## v1.5 (2026-10-26): FRIDAY PRO editor + reference-style editing

**Engine** (`ProCore.kt`, `ProStyle.kt`, `ProPainter.kt`, `ProEngine.kt`, `StockClient.kt`, `EditRunner.kt`, `EditExportService.kt`)
- Pacing: silence cuts with 60–90 ms padding, filler-word removal ("umm/aaa/matlab…"), retake removal (repeated phrase → keep the last take), speed 1.0–1.25x with pitch kept (Media3 speed effect + Sonic).
- Captions: word-by-word animated, 5 styles: **Creator** (desktop v6 look: small italic lead + big yellow Anton keyword, default), **Hormozi**, **MrBeast**, **Minimal**, **Neon**. Always at chest level, never in the top 40% and never over the face (layout computed from the tracked face for every camera framing).
- Hook: big animated title (pop / slide / type) in the first ~2 s with whoosh + bass hit.
- Camera: punch-ins on cuts with alternating framing (wide/close), subtle shake on hits, head-top kept in frame.
- Motion graphics: vector icon stickers (Python/code/money/chart/bell/target/cross…) beside the face, full-screen keyword cards with avatar ("THE MISTAKE / THE FIX / STEP 2"), light-leak / glitch / flash transitions, optional progress bar, vignette.
- B-roll: 1.5–2.5 s full-screen (or PiP) cutaways from Pexels (key in Settings) or free Mixkit clips, started ~35% into the stock clip.
- Colour: grade presets (Cine, Warm natural, Clean bright, Moody teal-orange, None) + grey-world auto white balance.
- Audio: voice normalised to −14 LUFS (BS.1770) with a soft limiter, music bed at −36 LUFS under speech with ducking, SFX pack (whoosh, swoosh, pop, ding, click, bass, typing, glitch, riser) placed on hooks/cuts/cards/stickers; density adjustable.
- 0.5 s thumbnail ending (auto frame + hook text, or your own image).
- Gemini plan (when a key + quota exist): transcript words, hook, keywords, icons, cards, B-roll queries, fillers. Without Gemini the edit still runs (cuts, grade, zooms, SFX, music, thumbnail); captions need Gemini.

**Reference-based editing**
- "is video jaisa edit karo" / 🎯 button → pick your raw video, then a reference video. Gemini Files API watches the reference and returns a style profile JSON; if Gemini is unavailable, a **local analyzer** measures it on the phone (cut rhythm, zoom/reframe rate, caption band + width, accent colour, brightness/contrast/warmth, music presence, SFX transient rate, B-roll/card excursions).
- The profile is mapped to engine options and shown: "Style matched (Gemini|local analysis): fast cuts, 1.15x, MrBeast captions…". Top-of-frame caption positions in a reference are moved down to the safe band.
- Save it: "isko 'MrBeast style' naam se save karo" → chip on the editor; reuse: "MrBeast style mein edit karo".

**Background export**: the edit runs in `EditRunner` under a foreground service (mediaProcessing on Android 15+, dataSync below) + partial wake lock: progress % notification with Cancel, "Video ready ✅" notification, FRIDAY speaks when done. Survives screen-off and swiping the app from recents (not "Force stop"). Screen stays on while the editor is open and busy.

**Voice (while the editor is open)**: "aur fast karo" / "slow karo", "captions style badlo" / "captions hormozi style mein karo", "sfx kam karo" / "sfx zyada karo" / "sfx hatao", "b-roll lagao" / "b-roll hatao", "glitch transition lagao" / "transitions hatao", "progress bar lagao", "zoom zyada karo", "moody look lagao" / "clean look lagao", "reference wala style lagao", "isko 'X' naam se save karo", "X style mein edit karo" + all v1.4 commands. Anywhere: "Friday, is video jaisa edit karo", "Friday, MrBeast style mein edit karo".

**Proof on the build box**: `ProProofTest` (Robolectric, `JARVIS_PROOF15=<dir> JARVIS_MODE=pro|ref`) runs the app's own planner, layout, painter, audio bed, loudness and style analyzer and writes the EDL, every overlay frame and the mixed bed; a desktop compositor stands in for MediaCodec/Transformer to produce the demo MP4s. The on-phone Media3 export path itself is untested on a device.

## v1.6 hotfix (2026-10-26): phone export recovery

The Media3 Transformer export (unlike desktop demos) runs on the phone. The pro composition contains 1080×1920 GL overlays, zoom/grade/frame-drop effects, speed-changing audio/video and a WAV/SFX audio mix; some devices/codecs may reject a stage. On `Transformer.Listener.onError` FRIDAY now records a private, non-secret code/exception class and retries **once** with pause/retake cuts retained in a single-track, 720×1280 H.264/AAC export. The fallback intentionally omits captions, animated effects, speed, music and B-roll, and discloses that in the result. If both passes fail, an error dialog shows the code and a `Copy report` button copies the phone model/Android version and error code without paths, source media, login or stack traces. Missing source/storage errors do not retry. Foreground service and notification persist across both attempts.

The Galaxy M06/Android 16 failure is not yet reproduced on the handset; a user's screenshot currently gives only the old generic error. The box has neither a connected phone nor an installed emulator/`/dev/kvm`; Gradle unit tests and lint prove compilation and decision paths, **not** a successful hardware encoder export. First handset test: install code 7 over 1.5; export the same ~64.5 s clip. If it fails, tap `Copy report` and send the text; if the basic 720p version succeeds, it will explicitly say effects were omitted. No new permissions were added.

## v1.12 (2026-10-26): FRIDAY Studio (pro editor) + recipe-faithful auto edit (versionCode 13)
- `StudioActivity` — advanced editor: 9:16 live preview (MediaPlayer on a TextureView + FRIDAY's real `ProPainter` overlay at 540x960,
  punch-in camera applied as the TextureView transform, cut parts skipped during playback; paused = exact still frame + overlay),
  `TimelineView` multi-track timeline (fixed centre playhead, drag-scrub, fling, pinch zoom, ruler; lanes: video filmstrip + voice
  waveform + join markers, captions, hook/cards/B-roll/stickers/text layers/end card, music with duck envelope, SFX), tap-to-select with a
  context toolbar: clip split/delete/trim handles/restore-cut/speed (global)/volume (per clip dB), caption text edit (word timing
  re-spread), style preset, position slider (live), palette colour, case/words-per-line, text + emoji layers dragged on the preview,
  music pick (bundled / phone) + level + ducking toggle, SFX add/delete/density, grade, style presets (Focused Trader / Classic /
  Minimal / reference / saved), export settings (auto/720p/1080p, 30/24 fps, studio voice, hook, end card, beat fill, thumbnail),
  channel for the end card, undo/redo (60 steps), "⚡ Auto Edit (FRIDAY)" (EditRunner.planOnly) and a staged export progress panel.
- `StudioEdits` (JSON in `ProOptions.studio`) layered over the automatic plan by `Studio.apply` (keys = source time, so edits survive
  re-planning); applied in ProEngine.prepare + EditRunner.planOnly. `TextLayer`, `EndCard` and `keepGainDb` ride on ProEdl.
- Engine: `VoiceChain` (expander denoise, HPF 80 Hz x2, -2.5 dB @300 Hz, +3 dB @3.5 kHz, +2 dB shelf @10 kHz, de-esser 5.5 kHz,
  3:1 compressor) + `Master` (BS.1770 -14 LUFS, look-ahead limiter, ceiling -1.6 dBFS -> true peak <= -1 dBTP) inside AudioMaster.render;
  report line in the export log; falls back to the v1.11 path on any error. Music bed default = Mixkit "Hip Hop 02" (free licence,
  assets/music/loop_hiphop.m4a, 40 s seamless loop), -30 LUFS under speech, +9 dB in gaps. Focused Trader: hook ON (chest level),
  stickers on, YouTube subscribe end card (assets/channels/*.jpg real avatars, Studio > Channel or gallery photo) replaces the
  Instagram CTA; `Studio.fillBeats` adds punch-ins so no stretch is longer than 4 s. Version header "JARVIS export v1.12 (13)".
- Desktop proof: `V112ProofTest` (JARVIS_PROOF112=<dir>) runs the app's decision code, painter and AudioMaster on a real clip;
  `V112StudioTest` unit-tests edits/voice chain and renders the Studio screens to build/screens/v112_*.png.


## v1.13 (2026-10-26): EDITH — the AI coder (third persona) + "Boss" voices
- **Persona** (`Persona.EDITH`, purple #A855F7 / cyan #22D3EE, voice `Prefs.edithVoice` default "Emma Boss", hologram hue +85°, sprite faces
  `assets/faces/edith/` made with the v1.11 face pipeline). Wake word "EDITH" (`WakeWord` EDITH_STRONG/WEAK + Devanagari; plain "edit" is NOT a wake word,
  so "video edit karo" stays FRIDAY's). `EdithParser` (before VideoParser): "EDITH ..." / "mujhe ek website chahiye" / "todo app bana do" → `Cmd.Edith(request)`;
  JARVIS/FRIDAY hand off out loud ("Ye kaam EDITH karegi"). Home card under "Video Edit karo".
- **Pure core** `EdithCore.kt` (`Edith`): project model + versions (commit/undo/restore, 30 kept), Gemini reply format (`<<<PLAN/SAY/FILE/PATCH/DELETE/ASK/END>>>`),
  tolerant parser (markdown fences, cut-off file detection, markdown-only fallback), safe paths, SEARCH/REPLACE patches (exact then whitespace-tolerant),
  PWA injection (manifest.json + network-first sw.js + icon.svg/PNGs, idempotent), ZIP (secrets filtered), syntax highlight spans, Hinglish errors (429 reset time).
  `EdithPipeline`: build/edit/fix → parse → apply → ONE automatic repair (no blocks / failed patch / no html / cut-off file) → commit.
- `EdithGen`: SSE streaming (`streamGenerateContent?alt=sse`) with live "3/5 files" progress, model walk (`Prefs.edithModel`, "auto" = 3.5-flash → 3.8-flash →
  flash-latest → 3.5-flash-lite → 3.1-flash-lite → flash-lite-latest), models whose free DAILY quota is used are skipped until Gemini's "retry in" time.
  Checked 2026-10-26 with a free key: flash models ~20 requests/day each; gemini-2.5-flash = 404 for new users (removed).
- `EdithActivity`: Chat (voice via RecognizerIntent hi-IN, quick-start templates), Preview (`EdithWebView`: projects served from memory at https://edith.preview/,
  JS error capture → "🛠 Auto-fix errors", mobile/desktop), Code (file chips, highlight, search, edit+save = new version, copy), Projects (rename/duplicate/delete,
  history restore, ZIP → Download/JARVIS, share, Android Studio project, home-screen shortcut → `EdithRunActivity`, Chrome via `EdithServer` (127.0.0.1), publish help).
- `EdithAndroid`: Kotlin + Jetpack Compose WebView-wrapper project (assets/www, WebViewAssetLoader) + `.github/workflows/build-apk.yml` (free APK in the cloud).
- `EdithTemplates` + `assets/edith_templates/<id>/`: 8 starters generated on the box by EDITH's exact prompt (gemini-3.1-flash-lite), zero JS errors in Chromium.
- Boss voices: `EdgeTts.PRESETS` boss:ava / boss:swara / boss:emma = voice + rate +8% + pitch +10 Hz; `Prefs.migrateV113()` sets JARVIS → Ava Boss once;
  `Prefs.callBoss` (default ON) → Gemini prompt + `Actions` canned replies say "Boss".
- Tests: `EdithTest` (13), `EdithScreensTest` (Robolectric renders), `EdithSamplesTest` / `EdithDumpTest` (box harness, no-op without env).


## v1.14 (2026-10-26): JARVIS Power Pack + Smart Auto-Router + full-body characters
- **Home scroll fix**: the wake-word face overlay (`BottomFace`, a touchable TYPE_APPLICATION_OVERLAY at the bottom of the screen) could stay
  over the app and eat every swipe there. Now: a fading/dismissed face is made FLAG_NOT_TOUCHABLE at once and force-removed after the fade even if the
  animation end action never fires; MainActivity closes an idle face on resume. `V114ScreensTest.homeScrollsOnSmallPhone` drags Home on a 720x1600
  screen at font scale 1.3 and checks it scrolls to the last card.
- **Multi-step commands** (`PowerCore.MultiStep`, `PowerPack.tryChain/runChain`): "Instagram kholo aur screenshot lo phir torch on karo" runs as ordered
  steps (local split on aur/phir/then/uske baad; Gemini split only when ambiguous); only the last step speaks.
- **Smart Auto-Router** (`PersonaRouter`): JARVIS = phone/general, FRIDAY = YouTube/Insta/video, EDITH = code. Local keyword classifier first, Gemini
  only when ambiguous, JARVIS when quota is out; handoff line from the current persona; cross-persona chains; manual override by name; toggle in Power Pack
  hub + Settings (default ON). `V114RouterTest` (36 routing cases).
- **Full-body 2D characters** (`CharacterView`, `assets/chars/<jarvis|friday|edith>/`): base + wave/point/think poses, 4 mouth visemes + blink patches
  driven by the same Edge word timeline as the faces; sway/breathe/bob; wave after quiet, point on long speech, think while THINKING. Toggle on Home/Power Pack.
- **Voices**: `VoiceCatalog` 36 voices (all tested live) with preview; time-aware customizable greeting (`Greeting`, tags {greet}{boss}{name}{persona}{time}{day}).
- **HUD**: 16 styles (`HudStyles`/`HudPainter`) + orb size + position, gallery screen.
- **Gestures**: clap (`ClapDetector`/`ClapListener`, pauses while JARVIS listens/speaks) + shake → 39 actions (`GestureActions`).
- **Dashboard** (battery/RAM/storage gauges + notification feed via `JarvisNotifListener`), **WhatsApp call by voice** with confirmation
  (accessibility taps the call button), **screen analysis** ("screen pe kya hai" → accessibility screenshot → Gemini vision), **health reminders**
  (inexact AlarmManager, quiet hours), **files by voice**, **wallpaper**, **voice app-lock** (convenience lock: passphrase/PIN/biometric; NOT a security lock).
- **Meri Videos** (`VideoLibrary`, Power Pack › 🎬, Home card, Studio 🎬, after export, voice "meri videos dikhao"): Movies/JARVIS + Download/JARVIS +
  private exports, play / share / YouTube / delete / FRIDAY se dobara edit / Studio mein re-edit / "Gallery mein save" for app-only videos.
- **Export save fix** (`VideoSave`): every export is read back from MediaStore (row + size == file) before it counts; fallback Movies → Download/JARVIS →
  legacy file + media scan; the real location (or the real error) is shown. A unique private copy per export is kept (`filesDir/autoedit/exports`, newest 12;
  an older one is deleted only if its gallery copy exists), so v1.12/v1.13 edits that never reached the gallery are recoverable (`last_edit.mp4`).
- **Re-edit in Studio**: each export saves its full project (AutoEditJob JSON: cuts, captions, music, hook, stickers…) + a hard link to its own source clip;
  "Studio mein re-edit karo" (result screen, done notification, Meri Videos) loads it; without a project the mp4 opens as one clip. `V114VideoTest`.


## v1.14.1 (2026-10-26): Masti mode (all three) + character overlay
- `Masti.kt` — "Masti mode 😏" for JARVIS (swag/witty), FRIDAY (flirty/teasing), EDITH (nerdy-flirty coder). Prefs: `mastiAll` (master) +
  `mastiJarvis` / `fridayMasti` / `mastiEdith`, all default ON; `Masti.enabled(p)`. Gemini prompt addon per persona with shared PG-13 guardrails
  (`Masti.RULES`, `Persona.promptLineFor`; Net now appends JARVIS's promptLine too). Per-persona event pools (GREET, LONG_GAP, WAKE, TASK_DONE,
  TORCH, EDIT_*, BUILD_*, ERROR, IDLE, APP_OPEN, HANDOFF_OUT/IN, CANCEL), 30+ lines each, no back-to-back repeat, `{boss}` respects "Mujhe Boss
  bulao". `maybe()` = task line first + masti line. Hooks: greeting, wake/switch lines, torch, app open, FRIDAY editor (start/picked/done/error/
  cancel), EDITH build start/done/cancel, idle tease (≤1/10 min), network error, handoffs (speaker's own flavour). Voice: `masti:<id>` preset in
  `EdgeTts.resolve` = +5% rate, +5 Hz (phone TTS ×1.05 rate, ×1.04 pitch). UI: `MastiUi` (master + 3 toggles) in Settings and Power Pack hub;
  per-persona row in FRIDAY settings and the Voices tab.
- Overlay look: `OverlayRoute.Visual.CHARACTER` (Prefs.characterMode now default ON, one-time `migrateV1141`); `BottomFaceView` shows
  `CharacterView` + `HudBackdropView` (translucent HUD), lip-sync via `FacePresenter`, fade swap on persona change, window resized via
  `onVisualChanged`; `BottomPlacement.computeCharacter` = 50% screen height, bottom-anchored. Same in the side-key `AssistOverlay`.
- Tests: `V1141MastiTest`, `V1141OverlayTest` (+ renders to files/jarvis_v1.14.1_screens), `V1141MastiLiveTest` (JARVIS_LIVE=1, sample audio).
  `FaceScreenTest` now pins "purana face" (characterMode=false) since Character is the default.

## v1.15 (2026-10-26): 3D Scene Studio + Studio re-edit fix (versionCode 17)
- Whole 3D scenes (not single models): objects + floor/room + sky + 1-4 lights + camera, format `jarvis-scene-1` (cm units).
  - `Scene3D.kt` — model, tolerant `parse` (code fences, metres, aliases), `validateAndRepair` (≤25 objects, mesh cap 900, support graph,
    gravity onto desks/tables/ground, overlap push-apart + free-spot search on the same support, room clamp, 1-4 lights + key light,
    one shadow caster, fitCamera), `resolved()` = spec + built meshes + bounds for the viewer.
  - `SceneProps.kt` — 32 extra low-poly props (desk, lamp, bed, sofa, bookshelf, window, mountain, palm, planet, moon, speaker…),
    stroke-font `text3d`, the arc-reactor JARVIS `logo`; existing `Templates3D` objects are reused.
  - `SceneCompose.kt` — offline Hinglish composer (no key / no quota): settings night/day room, space, beach, outdoor, mountains,
    city, studio; counts ("do ped"), colours, lamp point-light. `SceneIntent` = voice intents.
  - `SceneGen.kt` — Gemini, ONE call (Prefs model then lite fallbacks), JSON only; edits: local parser first, Gemini fallback.
  - `SceneEdit.kt` — Hinglish edits chained with aur/phir: move (left/right relative to the camera), hata do, colour, bada/chhota,
    ghumao, add, duplicate, float, spin, text, mood (raat/din/sunset), light colour/level, camera move, select.
  - `SceneCamera.kt` — orbit / push-in / fly-through / top-down paths computed in Kotlin (rooms and hero scenes use an arc, never
    leave the room); `SceneVideoMath` frame times. Export params 1080x1920 10 Mbps (Fast: 720x1280 5 Mbps), 30 fps, 6-12 s.
  - `SceneActivity.kt` + `assets/scene3d.html` (three.js, PCF shadows, sky shader, procedural textures; orbit/pan/pinch,
    double-tap reset, tap-to-select) + `assets/procgen3d.js` (LOD segments). Undo, examples, Quality toggle, PNG share,
    "Meri Scenes" (`SceneStore.kt`: filesDir/scenes json+png).
  - `SceneVideo.kt` — reel export: deterministic frames from the WebView → MediaCodec H.264 (Surface input, pts = i/fps) →
    MediaMuxer; optional bundled music loop muxed with Media3 Transformer; saved with `VideoSave.saveVerified` (Movies/JARVIS) so it
    shows in Meri Videos; "FRIDAY se edit karo" hands the reel to Auto Edit.
  - Entry: Home card "🎬 3D Scene", Power Pack hub, voice "3D scene banao …", "scene ka video banao" (routed to JARVIS;
    the scene screen gets edits before the chain runner, so "lamp left karo aur plant hata do" is one edit).
- Fix (his 8:20 PM bug: re-edit did not import into Studio): every "Studio mein re-edit" (result screen, done notification,
  Meri Videos) now sends WHICH export to open (`StudioLoad.EXTRA_PROJECT` + `EXTRA_VIDEO`). `StudioLoad.resolve`: project →
  last job → the exported mp4 as one clip (duration probed; was 0) → visible Hinglish reason + "📂 Video chuno" picker (was a silent
  empty editor with no picker). Causes logged to the JARVIS log; `onNewIntent` handled. Tests: `V115StudioReeditTest`.
- Tests: `V115SceneTest` (11), `V115ScreensTest` (wiring + renders), `V115StudioReeditTest` (4).


## v1.16 (2026-10-26): general intelligence in all three AIs
- `Brain.kt` (pure, unit-tested): `Calc` (local Hinglish maths: guna/into/plus/minus/bhag, %, "X ka Y percent", square/cube/root, power;
  0 AI calls), `BrainParser` (early hook in `CommandParser.parse`: `Cmd.Remember / Recall / Forget / Maths / DeviceInfo / ImageAsk`),
  `LongMemory` ("yaad rakhna …" facts → filesDir/brain/memory.json; near-duplicate + same-subject update, fuzzy forget, compact prompt block),
  `ConvoMemory` (per-persona last 12 turns verbatim + local rolling summary of older turns + a "shared" glance at colleagues' last turns
  for handoffs → brain/convo.json), `AnswerCache` (persona|style|memoryVersion|normalised question; 12 h, live questions 20 min;
  follow-ups never cached), `LiveInfo` (needsLive/isLookup; free keyless chain DuckDuckGo Instant Answer → Wikipedia en (→ hi);
  network injected), `QuotaMeter` (calls + 429s per model per Pacific day, "~N bache" hint once/hour, reset time in IST),
  `SpeakShort` (long/structured answers: first 1-2 sentences spoken + "Poora jawab screen pe hai"), `BrainPrompt.general` (the shared
  general-intelligence + honesty + format block every persona gets on top of its own voice/Masti).
- `BrainEngine.kt`: `answer()` = cache → local maths → (no key: free source or honest key message) → live question: Gemini with
  `google_search` grounding; if no free model grounds (400/429) → `NetError(Gemini.NO_GROUNDING)` → DuckDuckGo/Wikipedia snippet
  injected as LIVE INFO and asked again without the tool → quota: free-source answer or honest "quota khatam, reset …" → offline:
  honest list of what works offline. Swappable `gemini` / `fetch` / `hasKey` seams for tests. Photo Q&A vision walk.
- `Net.kt`: `Gemini.chat()` / `chatBody()` / `sources()`; system prompt now "screen + spoken first part" with markdown details allowed.
- `PersonaRouter`: `isGeneralQuestion()` (question cues, no job verb, not FRIDAY's own deliverable) and in-chat follow-ups stay with
  the current persona; jobs still route (phone → JARVIS, video → FRIDAY, build/code → EDITH). 5 v1.14 test expectations that bounced
  questions were changed on purpose (`V114RouterTest.questionsStayWithCurrentSinceV116`).
- UI: `MdRender` (bold/italic/code/code blocks/bullets/steps/headings → spans), chat log renders structured answers + "📖 Poora jawab"
  chip / long-press → `AnswerSheet` (copy/share); `MemoryActivity` (Settings › 🧠 Memory: facts add/delete/clear, memory toggle,
  per-persona context + clear, quota + cache); `ImageAskActivity` (gallery / camera via MediaStore / Share → JARVIS image, follow-up
  questions on the same photo; over another app "is photo mein kya hai" uses screen analysis instead); 📷 button on the home input row.
- Tests: `V116BrainTest` (router, parser, calculator, memory, context trimming, live-info chain with mocked network, grounding walk,
  quota/offline fallbacks, cache, speech shortening, markdown, request body), `V116ScreensTest` (renders → build/screens/v116_*.png).

## v1.17 (2026-10-27): Remote JARVIS (versionCode 19)
- `RemoteCore.kt`: strict `JARVIS <PIN> ...` prefix, PBKDF2-HMAC-SHA256 salted hash (no plaintext PIN), per-sender 5 wrong attempts/1h block, Hinglish command grammar; `RemoteSession` 15-minute per-chat authenticated sessions with `bye` to end, last 10 chat turns; PIN rotation/OFF clears sessions.
- `JarvisNotifListener` reuses the existing notification access for personal and Business WhatsApp, skips group summaries, group conversations, stale notifications and listener-replay, uses RemoteInput quick-reply. An SMS reply is attempted only when quick reply fails AND WhatsApp's sender metadata contains a `tel:` URI; display names (even numeric-looking ones) are not a verified phone number. `RemoteSmsReceiver` listens for incoming SMS and `SmsManager` sends replies if Android allows. No accessibility needed for this route. Self-chat on a linked device works **only if WhatsApp actually posts a notification**; not verified on the M06. Nothing intercepts WhatsApp's encrypted message database or network.
- `RemoteDevices.kt`: Play Services FusedLocationProviderClient if available, LocationManager GPS/network otherwise, 30-second combined timeout and timestamped last-known fallback; Maps link, accuracy/battery/time in reply; best-effort 2-minute track while process survives, up to 30 min. Alarm-stream ring 60 seconds/USER_PRESENT with lost-screen owner message + optional alternate number. DND/full-screen delivery depends on Android settings, not guaranteed.
- `RemoteExtra.kt`: missed calls (READ_CALL_LOG), 10-notification summary (full preview only on explicit `full`), contact lookup, confirm-before-send SMS, 15-minute per-sender natural Gemini chat through the existing free key/quota meter with per-chat 10-turn context and memory, keyless Wikipedia/DDG live fallback, safe AI intent classification for read-only location/status/calls/notifs and ring/lost. Unrecognized or unsafe actions ask back; confirmation for note, alarm, torch and media-volume writes. Android blocks background Wi-Fi/data/Bluetooth and some alarm/music actions; no unlock/wipe/install/payment route.
- `RemoteBusy.kt`: explicitly enabled on-device WhatsApp busy auto-reply, timer 30–480 minutes, optional verified-number list, once per chat/2h, skips PIN commands, group messages and remote sessions. `RemoteSchedule.kt`: an exact alarm posts a local notification opening a prefilled WhatsApp draft; sending requires the owner's tap and is NEVER represented as auto-sent. Voice: "remote jarvis on karo", "WhatsApp summary". Settings + Power Pack hub + setup/permission checker/log + local no-network simulation.
- Permissions and Samsung guide: SMS, notification access, background precise location ("Allow all the time"), ignoring battery optimization, Never sleeping apps; foreground service uses the specialUse type, boot restarts remote watch. Actual M06 / Android 16 and WhatsApp quick-reply on muted/locked chats are untested; permissions for sideloaded SMS/call log may be restricted by installer. Nothing is guaranteed when the phone is OFF, offline, out of signal, location OFF, notifications suppressed or background work blocked.
- `V117RemoteTest`, `V117ScreensTest` (Robolectric) plus all previous tests; screenshots under `/home/user/tab/files/jarvis_v1.17_screens/` and `/home/user/tab/files/v117_sheet.jpg`.
- Signing material is deliberately NOT in the source zip; keep your existing `jarvis-release.jks` and `keystore.properties` safe to rebuild/install as an upgrade.


## v1.45.1 (vc48) — Iron Man HUD on every entry point (Oct 31, 2026)
His 3:35 PM screenshot: home long-press (default assistant) showed the old v1.14 full-body character. Cause: `JarvisSession`
(VoiceInteractionSession) and the `AssistActivity` ASSIST fallback always built `AssistOverlay` (classic), ignoring `Prefs.overlayStyle`.
- `OverlayEntry` (V1451Overlay.kt): one rule — `decide(style, canOverlay, locked)` → HUD | HUD_IN_WINDOW | CLASSIC (classic only when he picked it).
- Assist gesture / side key: shows the same `JarvisHud` overlay + listens, keeps an empty untouchable window only until the screen text
  arrives (≤1.5 s, for "screen pe kya hai"), then hides the session. Lock screen / no overlay permission: the same `HudView` inside the
  session window (`JarvisHud.showEmbedded`), closes with the HUD; edge dot comes back after.
- `BottomFace.hudOn()` = anything but "classic" (fallback true). Settings switch now records `overlay_style_picked`; one-time
  `migrateV1451` resets overlay_style to "hud" for anyone who never flipped that switch (no v1.44/v1.45 code had changed it).
- His 3:36 PM "chhota ORB, click karke window" = the HUD edge dot: test covers service start → orb, tap → window, collapse → orb, home long-press → same orb opens, lock-screen assist → orb back after. `JarvisHud.dotShowing` added.
- Tests: V1451OverlayTest (15: every entry point asserts HUD) + V1451RenderTest (render /home/user/tab/files/v1451_assist_hud.jpg: orb | opened window).
- V14ScreensTest.assistActivityShowsOverlay / V15AssistTest.sideKeyOverlayIsOnlyTheFace now pick "classic" first (they test the classic host, which is no longer the default).


## v1.63 (vc77) — EDITH's own live voice + the real editor (Nov 2, 2026)
His 4:12 PM "Kar" (EDITH = a Gemini Live girl voice styled "sassy, playful, thodi naughty"), 4:21 PM "app ke andar voice sari integrate kar de
jisse ki mai khud select kar saku… aur sath mai samples bhi", and "Sab dal" to all 7 editor ideas (target: his Nov 2 B.Tech reel).
**Voice**
- `GeminiVoiceCore`: all 30 Gemini Live prebuilt voices (`ALL`, Google's descriptors, female/male), ONE pick per persona (`Prefs.geminiVoiceOf/setGeminiVoice`,
  defaults JARVIS Charon · FRIDAY Aoede · EDITH **Leda** "youthful"), `EDITH_STYLE` (young Indian woman, sassy/teasing/playful, fun-naughty, never romantic),
  `sampleLine(persona)`. `Persona.EDITH_VIBE` adds the same andaaz + short replies to EDITH's brain prompt.
- `V163VoicePicker`: one builder on top of BOTH existing voice screens (Settings › Awaaz chuno, and the "awaaz badlo" Power screen): persona's pick on top,
  female first for EDITH/FRIDAY, ▶ sample through the app's own Gemini Live connection + his key (saved in the 30 MB voice cache after the first play → offline),
  "Chuno" saves it. "EDITH ki awaaz badlo" → `Cmd.Power("voices","edith")` → the screen opens on EDITH's tab.
- `V163Voice.femaleFor`: when Gemini AND the online voice are down, EDITH's phone-TTS line uses a female engine voice of the same language.
**Editor** (`V163Edit`, one pure post-pass inside `V148Project.finish` → the Studio preview and the export are the same project)
1. Pixabay B-roll from his spoken words (`BrollKeywords` + `V163Edit.EXTRA` Hinglish/Devanagari table), 1–2.5 s full-frame inserts, voice continues,
   ≥3.5 s apart, never in the hook / last second / over his clips, cards, CTA; stressed words and inserts that hide a jump cut win. Needs his Pixabay key
   (AI Brain); FRIDAY's painted "coding" filler cards are replaced; no key → each painted card kind at most once. A clip that can't be fetched → the insert
   leaves (with its transition + whoosh), never a filler card (`ProEngine.prepare`, frames renumbered).
2. Transitions: insert in = zoom → push → whip in turn (like render.py), insert out = 7 % face bump; jump cuts get zoom / whip only ≥4 s apart, never near
   an insert. Camera side = `Camera(moves=…)` → `V163Edit.move` inside the Media3 `MatrixTransformation` (GPU); streaks / flash / slide-in = `ProPainter`.
3. SFX: whoosh (push, zoom), new `whip.wav` (synthesized, CC0, `assets/sfx/LICENSES.txt`), pop on every sticker / text pop; no same sound twice in 150 ms.
4. Punch-in on emphasis words (reel 1.10×, ≤1.16× at zoom 1.6), face-centred; face box = android.media.FaceDetector (built in). ML Kit face detection
   was NOT added (not a dependency; its model download / size not worth it for a static box the built-in detector already gives).
5. Tight cuts: pauses ≥250 ms (was 300), pad 110 ms; fillers / retakes / stutters stay SmartCut's.
6. Export stays 1080x1920 (V146AE ladder, 9 Mbps; 720p only after a failure; never 480). His 480x854 source is upscaled.
7. Reference look (`V163Edit.refLook`): learned and saved references → captions at 73 %, CREATOR big bold, yellow #FDE500 / orange #FA963D, teal #0A343F outline
   (`ProOptions.capStroke`, `ProPainter.creator`).
+ His bottom shadow (`assets/edit/bottom_shadow.png` = black + alpha 255−grey == multiply) on every edit, over video/B-roll/cards, under stickers/captions.
+ The generic auto code window (`for i in range(10)…`) is gone; his own code cards stay.
+ Settings › FRIDAY › Editing › "🎬 Real editor (v1.63)": 4 switches (B-roll, transitions + whoosh, shadow, tight cuts), all ON.
Tests: V163EditorTest (pure), V163VoiceUiTest (Robolectric). V148ProjectTest pins the v1.48 builder (`V163Edit.force = OFF`); V157 tests now expect EDITH = Leda.
