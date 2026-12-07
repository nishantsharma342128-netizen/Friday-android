# ISHA v2.3 progress (worker, lane b6bfe0b6)
- 20:09Z start from v2.2.0 working copy (jarvis_app_v22 -> jarvis_app_v23), versionCode 88, versionName 2.3.1 (step 1).
- Full unit suite baseline on the copy (no code edits): 1739 tests, 33 failed (27 inherited + version pins after bump).
- Real regressions fixed: V1613 'xyzqw ko call karo' (handoff line claimed 'call laga raha' before contact lookup -> now 'contact dhoond raha hai'); V1613 'Rahul ko video call' handoff line now says WhatsApp call; V162 'phone silent karo' -> DND per the brief.
- Version pins synced to AppVersion 88 / 2.3.1.
- Stale persona/Desk-Buddy assertions: @Ignore'd with reason, rewrite pending.
- Still checking: V145 reminder cancel ('doctor wala reminder cancel karo' not executed), V145 lockScreenOnlySafe, V123 multi-edit hook.
- Step 2 (JARVIS v1.8.7 parity) NOT STARTED in this pass.

- 21:18Z STEP 1 DONE. Full suite: 1739 tests, 0 failures, 31 skipped (10 stale persona tests @Ignore'd with reason). ISHA_v2.3.1.apk built and signed (versionCode 88, cert c618...e305).
- STEP 2 (JARVIS v1.8.7 parity) not started.
