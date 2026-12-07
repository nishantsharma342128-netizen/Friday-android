# v1.21 worker progress (READ THIS FIRST, don't re-explore)
Known APIs: Persona.kt (promptLine/basePromptLine keep), PersonaRouter (decide/explicit/classify/score/EDITH_KW/FRIDAY_KW/handoffLine),
PowerPack (tryChain->MultiStep.split, step(), tryRoute, handoff, chainListener), PowerCore MultiStep (split/actionable/endsChain),
Assistant (handleText central entry line ~661, say(text,log,then), finishUtterance, phoneSpeak setSpeechRate/setPitch, listenNow, handleCommandError, onState/offState, JState),
UiKit (screen, appBar, helper, section, toggleRow, valueRow, primary, secondary, chip, box, field, text), SelfCheckActivity pattern, Prefs s/b/f helpers.
Plan new files: Mcu.kt (personas+roles+profile+nudge+planner+voiceloop pure), McuAndroid.kt (store, receiver, activities).
DONE:
- 15:17 Mcu.kt WRITTEN (McuStyle, RoleBook, TeamLog, ProfileModel(line format serialize), VideoNudge, Gate, Proactive, IdeaBank, AgentPlanner, VoiceLoop, McuCommands). PersonaRouter EDITH_KW/FRIDAY_KW made public.
- Facts: Weather.geocode(city)/Weather.fetch(lat,lon,place)->Report(temp,code,max,min,rainChance), Weather.describe(code,false); CricbuzzLive.fetch(q)->Match?, format(m); Rx.register(ctx,r,filter); Prefs.quietStart/quietEnd (hours), PowerPack.inQuietHours; FridayAlerts pattern AlarmManager setInexactRepeating; R.drawable.ic_stat_jarvis; Actions.launch(intent); Actions.waMessage private (line ~303) sendWa private; PowerPack.runChain(steps) at ~94; Assistant.ask(q){ans}; Assistant.pendingFollowUp; MainActivityVisible.visible; Net.kt:84-86 uses Persona.promptLine(); Settings row line 116 SelfCheck; build.gradle versionCode line 18; testOptions returnDefaultValues=true (org.json stubbed in plain JVM tests!).
NEXT: McuAndroid.kt (McuStore, McuHooks, EcoReceiver+scheduler, McuAgent runner, activities: McuHubActivity, RolesActivity, ProfileActivity, VideoReminderActivity, VoiceChatActivity, AgentActivity), then wire Assistant/PowerPack/Persona/Settings/Manifest/BootReceiver.
- 15:24 McuAndroid.kt WRITTEN (McuStore, McuHooks.route/handle/onHeard/tryAgent/promptExtra/voiceFor, McuAgent, McuEco tick/notify/schedule, McuEcoReceiver, EcoSpeaker). Needs: Actions.waDraft(name,msg) (not yet), activities in McuScreens.kt (not yet).
- 15:27 DONE: Actions.waDraft; McuScreens.kt (McuHubActivity, RolesActivity, ProfileActivity, VideoReminderActivity, VoiceChatActivity(implements Assistant.ConvoHook), AgentActivity; each has public render()); Assistant wired (ConvoHook iface + convoHook var, results/miss hooks, handleText: McuHooks.onHeard/handle/tryAgent, phoneSpeak voiceFor).
  NEXT: JarvisApp McuStore.init+McuEco.schedule, PowerPack.tryRoute strict -> McuHooks.route, Persona.promptLine append McuHooks.promptExtra, Settings row, MainActivity card, Manifest, BootReceiver, versionCode 23, AppVersion, compile.
- 15:28 DONE wiring: JarvisApp(McuStore.init+McuEco.schedule), PowerPack.tryRoute strict->McuHooks.route, Persona.promptLine+promptExtra, BootReceiver, Settings row 'MCU Team'. NEXT: MainActivity card (line ~357 Trip card pattern), Manifest, versionCode 23 + AppVersion 1.21/23, compile.
- 15:29 DONE: MainActivity card, Manifest (6 activities + McuEcoReceiver), versionCode 23/1.21, AppVersion. NEXT: compile (compileDebugKotlin) -> fix errors.
- 15:31 compileDebugKotlin rc=0 (clean). NEXT: tests V121McuTest.kt (pure) + V121ScreensTest.kt (Robolectric renders -> build/screens/v121_*), run full tests.
- 15:33 Probe test ran OK (planner splits 14/15 sentences correctly; 'Rahul ko whatsapp pe hello bhejo aur torch on karo' = NULL by old MultiStep design, skip). Fixing: cricket score -> DAILY. NEXT: write V121McuTest.kt real tests, delete V121ProbeTest.
- 15:34 DONE cricket->DAILY fix (CricbuzzLive.query), V121ProbeTest deleted. NOW writing V121McuTest.kt.
- 15:37 V121McuTest.kt written (~35 tests) and first run done (see v121_t1.log).
- 15:41 V121McuTest 40/40 GREEN (veryLateMin default 240; summary skips rising==video topic). NEXT: V121ScreensTest (Robolectric renders 5 screens -> build/screens/v121_*.png + copy to /home/user/tab/files/jarvis_v1.21_screens/ + v121_sheet.jpg), then full test suite, lint, release.
- 15:46 V121ScreensTest.kt written + run (v121_t2.log); McuStore.reinit(ctx) added for tests.
- (real 15:39) fixed ScreensTest cancelAll -> nm.cancelAll(); rerunning.
- (real 15:40) V121ScreensTest 9/9 GREEN, 6 PNGs in app/build/screens/v121_*. NEXT: view PNGs, make sheet, full suite, lint, release.
- (real 15:42) screens reviewed OK; fixed FRIDAY/EDITH 'rahi' in voice status. NOW: full testDebugUnitTest (v121_test_all.log).
- (real 15:45) full suite: 451 tests, 1 fail = V120Test version string 'JARVIS v1.20' -> now AppVersion.NAME. NEXT: lintRelease, assembleRelease.
- (real 15:49) lintRelease 0 errors (202 warnings). NOW assembleRelease.
- (real 15:47) assembleRelease OK app/build/outputs/apk/release/app-release.apk. NEXT: verify cert/aapt/keep rules, copy outputs, whats_new, zip, screens dir + sheet, README, kill daemons.
- (real 15:49) VERIFIED: cert c6186686..e305, vc23/1.21, no newer src, 7 new classes in dex, JS-bridge keep test green. NEXT: copy APK, screens+sheet, whats_new, README, zip.
- (real 15:53) ALL OUTPUTS DONE: JARVIS_v1.21.apk, jarvis_v1.21_whats_new.txt, JARVIS_v1.21_source.zip (no secrets; build.gradle refs only), jarvis_v1.21_screens/ (6 png), v121_sheet.jpg, README. NEXT: kill daemons, final report only.
