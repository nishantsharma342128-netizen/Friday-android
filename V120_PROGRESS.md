# v1.20 worker progress (READ THIS, don't re-explore)

FIXED so far:
1. Net.kt/V120.kt GeminiErr: Gemini bad key came back as 400 'API key not valid' → callers showed 'jawab nahi aaya (400)'; now mapped to 401 everywhere + Hinglish 'key galat' with where-to-add
2. Net.kt postJson: empty Gemini key requests went out and failed as 403; now short-circuit to 'no key' message
3. Net.kt Gemini.chat + BrainEngine.vision: per-minute 429 (15 req/min burst) was treated as 'aaj ka quota khatam' and marked the model exhausted for the day; now says 'busy, 1 min ruko' and doesn't burn the day counter
4. BrainEngine.kt: with NO key set, chat said 'key galat lag rahi hai' (wrong); now 'key abhi nahi daali, Settings › Gemini API key, aistudio.google.com/apikey'
5. FridaySeo.kt: fallback model gemini-2.5-flash-lite answers 404 'no longer available to new users' (verified live); replaced with gemini-flash-lite-latest + gemini-3.1-flash-lite
6. ImageAskActivity.kt: errors other than network (JSON parse) were shown as 'Internet nahi mil raha'; now honest message; Gemini errors via GeminiErr
7. Actions.kt Gemini.ask: error messages unified via GeminiErr (per-minute vs per-day, no-key vs bad-key)
8. AndroidManifest.xml: ACCESS_FINE_LOCATION was never declared → Remote JARVIS 'location' (needs precise) was silently denied by Android and ALWAYS failed; Precise-location row in Remote permission checker could never turn green. Declared now
9. RemoteDevices.kt: 'phone bajao' was supposed to stop on unlock and 'battery/status' reports last unlock time, but USER_PRESENT is never delivered to manifest receivers on Android 8+; now registered at runtime inside RemoteWatchService (always running while Remote is ON)
10. MainActivity.kt/RemoteDevices.kt: runtime receivers registered without RECEIVER_NOT_EXPORTED flag (Android 13+ lint error / crash risk for non-system broadcasts); now via Rx.register
11. ImageAskActivity.kt: 📸 Camera button crashed into 'Camera nahi khula: SecurityException' — Android blocks ACTION_IMAGE_CAPTURE when the app declares CAMERA but it isn't granted yet; now asks Camera permission first, then opens camera; deny → honest Hinglish hint
12. RemoteAlarm.kt/RemoteSchedule.kt + manifest: setAlarmClock needs exact-alarm permission on Android 12+; none was declared → remote 'alarm laga' and scheduled WhatsApp draft threw SecurityException. Added USE_EXACT_ALARM (+SCHEDULE_EXACT_ALARM ≤API32) and Compat.alarmClock fallback to inexact alarm instead of crashing
13. Lint NewApi (6 errors): LocationManager.isLocationEnabled (API28), setShowWhenLocked/TurnScreenOn (API27), Bundle.getParcelable(cls) (API33, guarded only by 28 → crash on Android 9–12) in RemoteActivity/RemoteDevices/RemoteJarvis; guarded via Compat
14. Lint WrongConstant RemoteDevices.kt lost-mode screen orientation=1 → LinearLayout.VERTICAL
15. NEW SelfCheck.kt: 🩺 Self-check screen (Settings › 🩺 Self-check): 20 on-device checks + Gemini key ping (models list, no quota used) + 8 free-API probes, ✅/❌/➖ with fix button each, 'Report copy' → WhatsApp
16. AppVersion.kt: export-log/report header version constant bumped to 1.20 (22); Self-check report uses it
17. CommandParser.kt/Actions.kt: new voice/chat command 'self check karo' → opens 🩺 Self-check (collision-tested against trip/rates/score)
18. V120Test.releaseKeepsJsBridgeMethods: regression test that all 15 @JavascriptInterface methods (3D viewer, Scene Studio, EDITH preview, face/overlay) survive R8 in the release dex — verified in v1.20 APK

NEXT:
- ALL OUTPUTS DONE (apk, zip, audit, whats_new, screens, sheet). NEXT: kill daemons, final report only.
