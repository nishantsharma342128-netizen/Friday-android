# Karen Business OS — Phase 0 Audit

Branch audited: `karen-os` (created from `karen` @ `14c1c89`, v1.68.0 / versionCode 83).
Audit date: 2026-12-08. Source of truth: the code itself (380 Kotlin files, ~99.6k lines in `app/src/main/java/com/nishant/jarvis/`, one flat package), plus 229 test files.
A per-file index (file, lines, top classes, first doc line) is in `docs/phase0_file_index.tsv`.

> Short version (Hinglish): app already bahut bada hai — AI brain (Gemini + free providers ka router), tool registry (~135 tools),
> approval/risk policy, video editor (Media3, FFmpeg nahi), thumbnails, captions, YouTube/Instagram official-API posting,
> AutoCut Studio ke liye ek "Auto Manage" core (reviews, downloads, proposals, backup + rollback, GitHub push) — sab already hai.
> Jo nahi hai: ek proper database (sab SharedPreferences + JSON files), WorkManager, searchable memory (sirf keyword match),
> multi-workspace/business model, finance, CRM, competitor intel, client mode, ek central audit log, aur backend.
> Plan: naya code `com.nishant.jarvis.os` mein, purane features ko wrap karke — rewrite nahi.

---

## 1. Build & test baseline

| Item | Value |
|---|---|
| Build | GitHub Actions `.github/workflows/build-debug-apk.yml` (assembleDebug → testDebugUnitTest → publish debug release). Sandbox is aarch64, so CI is the only build. |
| Toolchain | AGP 8.7.3, Kotlin 2.0.21, JDK 17, compileSdk/targetSdk 35, minSdk 26 |
| Test stack | JUnit 4.13.2 + Robolectric 4.14.1 (sdk 35). No instrumented tests run in CI. |
| Pre-Karen baseline | 1767 tests, 179 failing (pre-existing, `baseline_fail.txt`) |
| `karen` @ 14c1c89 (run 47802724378) | 1788 tests, 192 failing = 38 new vs baseline + 154 baseline still failing |
| `karen-os` @ 801c18a (run 48035793026, #9) | **green**; 1787 tests, **152 failing** — 0 new vs baseline, all 38 Karen-rename failures fixed, 27 baseline failures also pass now. V168KarenTest 5/5, V168MovieTest 11/11, V168ReviewTest 5/5. Release `karen-v1.68.0-9`. |

The 154 long-standing failures are mostly version-pin tests (`*.version*`), old multi-persona expectations (JARVIS/FRIDAY/ISHA), screen-text tests and tests needing real network/devices. They are not touched in Phase 0; cleaning them is a Phase 1 task (one honest suite is a prerequisite for "every feature has tests").

---

## 2. What exists today, by area

### 2.1 AI integration (the brief's "AiRepository.ask()")
There is **no `AiRepository` class**. The equivalent is spread over:

| Piece | Where | What it does |
|---|---|---|
| `Gemini` object | `Net.kt:81` | `ask()`, `chat()` (history + Google Search grounding + function tools + `QuotaMeter`), `raw(system,user,models,…)`, `image()`. Key from `Prefs.apiKey` (now in `SecretPrefs`, EncryptedSharedPreferences). |
| `BrainEngine` | `BrainEngine.kt` | General Q&A pipeline: AnswerCache → live/grounded → Gemini with persona prompt + `LongMemory` → honest offline/quota fallbacks. Test seams (`gemini`, `fetch`, `hasKey` vars). |
| `FreeAi` / `AiBrainRuntime` | `V141Brain.kt`, `V141Android.kt:103` | Multi-provider router with the user's own keys (Gemini, Groq, OpenRouter, HF, Cerebras…), automatic fallback on 429/5xx/timeout/bad JSON, usage counters, JSON repair, key redaction. |
| `HfBrain` / `HfRouter` / `HfPrefilter` | `V145Brain.kt` | Tool-calling agent over the registry: offline router first (0 AI calls), BM25 top-k tool prefilter (≤2.6k schema tokens), provider function calling, chains with data passing. |
| `GroqBrain` / `GroqRoute` | `GroqBrain.kt`, `GroqRoute.kt` | Groq-first chat when a Groq key exists. |
| Direct REST calls | 21 files (`AiCreatorAndroid`, `AutoEditData`, `AutoPilotCore`, `DesignAi`, `EdithAiApps`, `ProEngine`, `SelfCheck`, …) | Each builds its own `generateContent` request. **Duplication / risk**: inconsistent timeouts, error handling and quota accounting. |

Call-site counts: `Gemini.raw` 23 calls in 16 files, `Gemini.chat` 11 in 8, `Gemini.ask` 1, direct URL 28 in 21 files.
**Decision for the OS:** add a thin `KarenAi` facade (Phase 1) that wraps `Gemini.raw/chat` + `AiBrainRuntime` routing, with one structured-JSON helper, per-workspace quota accounting and audit logging. New modules use only the facade; old call sites are migrated opportunistically, never in bulk.

### 2.2 Command routing / orchestration
`Assistant.handleText()` (`Assistant.kt:1180`) is the single entry: address strip (`IshaAlias.toEdith` → `KarenName.stripAddress`, `HonestGuard.stripAddress`) → undo window → modes → **owner gate** (`PersonaGate.check` / `PersonaOwner`) → hands-free tools (`HandsFree`/`HfRouter`) → `ToolExec` (v1.28 live tools) → `HomeHooks` → multi-edit → `CommandParser.parse()` (sealed `Cmd`, ~50+ types) → `Actions.execute`.
Multi-step: `MultiStep.split` (`PowerCore.kt`), `AgentPlanner` (`Mcu.kt:504`) + `McuAgent` runner (checklist screen), `HfChain`.
Background jobs: `TaskHub` + `TaskHubService` (foreground service), `EditExportService` for renders.
Tool registry: `HfTools` (`V145Tools.kt`) — ~135 typed tools, each with risk (SAFE/CONFIRM/NEVER_AUTO), run mode, lock-screen rule, Hinglish keys/examples, Gemini schema. **This is the natural backbone for Karen Core "tool orchestration".**
Leftovers from the multi-persona era: internal owner ids `jarvis/friday/edith` still drive routing (all shown/spoken as Karen since v1.68); `RoleBook` "kaam ka batwara"; Telegram `/jarvis /friday /isha` commands. Harmless now, but they are complexity to retire in Phase 1.

### 2.3 Memory
| Store | Where | Kind |
|---|---|---|
| `LongMemory` | `Brain.kt:156`, file `filesDir/brain/memory.json` | "yaad rakhna" facts, Jaccard-token match, subject-clash update, forget by query |
| `MemoryAuto` | `MemoryAuto.kt` | Pattern-based auto-capture (names, numbers, likes, dates); never stores OTP/PIN/card/Aadhaar/UPI |
| `ConvoMemory` | `Brain.kt:244`, `convo.json` | Rolling 12-turn window per persona + summaries |
| `AnswerCache`, `QuotaMeter` | `BrainEngine` | answer cache, per-model quota |
| `TeamLog`, `ProfileModel`, `McuStore` | `Mcu.kt`, `McuAndroid.kt` | shared hand-off notes, learned interests, MCU state |
| `DocVec` / `Bm25` / `DocSearch` | `DocChat.kt` | **Real retrieval** (BM25 offline + Gemini embeddings with his key) — but only for PDFs |
| `J1MemStore` | `V146J1.kt` | memory tool slice |
| `ChatStore`, `ActionLog` | `HomeAndroid.kt`, `ActionGuard.kt` | chat history, last 15 actions |

**Gap:** no single searchable memory across business entities; no embeddings index for facts/decisions; no workspace scoping. Reuse `Bm25` + `DocVec` for the Phase 1 `MemoryService`.

### 2.4 Storage
- `getSharedPreferences` in **59 files / 100 call sites** (many separate prefs files), JSON files under `filesDir` (`brain/`, `forge/`, `auto_manage/`, post queue…).
- **No app database.** `SQLiteOpenHelper` appears only in `V141Forge.kt` and Room only in `V142Stack.kt` — both are *templates for apps the builder generates*, not used by Karen itself.
- **Decision:** one `SQLiteOpenHelper` database `karen_os.db` (framework SQLite, no new dependency, Robolectric-testable) for all OS entities. Room would add KSP + compile time for little gain at this size.

### 2.5 Background work / scheduling
- AlarmManager in 14 files (reminders, post scheduler, autopilot, MCU nudges, reports); JobScheduler in 2 (wallpaper, YT autopilot); foreground services for edits/TaskHub/autopilot.
- **WorkManager is not a dependency** (one comment mention). The brief asks for it. **Decision:** add `androidx.work:work-runtime-ktx` in Phase 1 (one dependency) for periodic syncs/workflows that need constraints + retry/backoff; keep existing alarms untouched.

### 2.6 Video / content pipeline (Content Factory foundations)
- Rendering: **Media3 Transformer + MediaCodec/MediaMuxer** (`ProEngine`, `AutoEditEngine`, `EditRunner`, `StagedExport`, `SceneVideo`, `V165Run`, `ExportSupport`). Foreground `EditExportService`, staged fallback ladder, post-export checks (`V151Export`: loudness, caption count).
- **FFmpeg: not present** (one string in `StockClient.kt`). Note: ffmpeg-kit (the usual Android FFmpeg wrapper) was retired in 2025 and its prebuilt binaries are no longer published, so "FFmpeg on the phone" now means building/bundling our own binary (+ ~20–40 MB APK and GPL/LGPL licence care). **Recommendation:** keep Media3 as the on-device render engine (it is production-proven here) and put real FFmpeg in the optional backend (Phase 3/backend) for jobs Media3 can't do. Needs the user's decision.
- Edit intelligence: `JumpCut` (VAD jump cuts), `Stutter`, `SpeechAlign` (caption sync), `OfflineCaptions` (on-device ASR), `CreatorReel`/`ProCore`/`ProPainter` (caption styles), B-roll (`StockClient`: Pexels key or Mixkit), `V164Run` (Gemini Files API "Smart Edit"), timeline (`V165Run`, `TimelineView`).
- Voice: `EdgeTts` (free neural TTS), `GeminiVoice` (Gemini Live voice, cache, quota fallback), `NaturalVoice`.
- Thumbnails: `ThumbCore`/`ThumbPainter`/`ThumbStudio`, `GptThumb`, AI photo edit (`AiEditCore`: Gemini / HF Space / Kaggle FLUX).
- Ideas/SEO/research: `FridayCore` (YouTube autocomplete clues), `FridaySeo`, `FridayDiscovery`, `FridayStudio` (channels, RSS, packs, content calendar), `V159Friday` (TrendRadar, ReelIdeas, CarouselPlan), `LinkTools` (YouTube transcript/Instagram/page extraction).
- Gap: no single job model tying Research→Idea→Script→Voice→Media→Edit→Subtitles→Thumbnail→SEO→Preview→Approval→Publish→Analytics; each step exists as a separate feature.

### 2.7 Publishing & analytics
- `PostCore`/`PostAndroid` (v1.29 post queue + scheduler; share-intent + accessibility fallback).
- `V160Autopilot`/`V160AutopilotAndroid`: **official YouTube Data API v3** (OAuth via play-services-auth `YtAuth`, resumable upload) and **Instagram Graph** (`graph.instagram.com`, Unified login via `graph.facebook.com` in `V1601Unified`); Instagram tokens encrypted (`AiKeys.codec`).
- `AutoPilotCore`/`AutoPilotAndroid`: public Drive folder → daily auto-edit → post queue with "pehle mujhe dikha" approval.
- Analytics: `FridayReports` (local report alert), `channel_report` tool, YouTube public data. **Gap:** no YouTube Analytics API, no stored time-series metrics.

### 2.8 App dev / build / repo (App Dev Engine foundations)
- `AutoManageCore` + `AutoManageActivity` (v0.9.5, 917+753 lines): **already an AutoCut Studio manager** — immutable `original/` copy, timestamped backups + rollback, `ApprovalGate` (no apply/sync/CI/publish without recorded approval), live site monitor (`fetchLiveMonitor` → `MonitorSnapshot` from the site's admin stats), reviews/downloads parsing, AI update proposals (`buildAnalysisPrompt`/`parseProposalFromAi`), source validation, GitHub push via contents API, GitHub Actions workflow generator. Assets: `projects/autocut_v080_source.zip`, `autocut_site_v080.zip`. Default site `https://autocutstudio.sites.tab.bot`, package `com.nishant.bolcut`.
- `RepoAi`/`RepoCore`: GitHub repo reader (unauthenticated REST + raw), repo chat, APK manifest scan.
- `V140*/V141Forge/V142Stack/V143Mixer/V146EBuilder` ("Forge"): Android app generation by voice → CodeAssist (on-device builder app), contracts, chunked generation, self-review, repair rounds.
- `CodeStudio`, `EdithCore`/`EdithWeb`: web projects with live preview, JS error capture, ZIP export; `SitePublish` (Netlify Drop via the in-app browser), `V146EPublish`.
- **Gaps:** GitHub PAT + site admin key stored in **plain** SharedPreferences (`friday_auto_manage_v095`); no Actions run polling / artifact verification inside the app; AutoManage is single-project (hard-coded `PROJECT_ID`).

### 2.9 Finance / business / CRM / competitor
- Finance-ish: `MarketRates` (crypto/currency, keyless), `bill_total`, `price_watch` tools, `shop_compare`. **No revenue/expense ledger.**
- Business: nothing beyond AutoManage's monitor + reviews. **No workspace/goal/KPI model.**
- CRM/support: reviews + manual feedback in AutoManage; Telegram bot (`TelegramCore/Android`) with pairing, risk confirm and secret redaction. **No contacts/tickets model.**
- Competitor intel: none (only `RepoAi` "hype" verdict and YouTube autocomplete clues).

### 2.10 Security & safety
| Exists | Where |
|---|---|
| Encrypted API keys (Gemini, HF, Pexels, YouTube, Pixabay) w/ migration + fallback | `SecretPrefs.kt` (EncryptedSharedPreferences, Keystore master key) |
| Keystore codecs for Telegram + Instagram tokens | `TelegramAndroid.kt`, `V141Android.kt` (`AiKeys.codec`) |
| Risk tiers for every tool/action + Haan/Nahi | `RiskPolicy.kt` (SAFE/CONFIRM/NEVER_AUTO, undo windows), `RiskAndroid.ask`, `HfPolicy` |
| No false "done" claims | `HonestGuard.kt` |
| Who-triggered-it trail (last 15) | `ActionLog` / `ActionTrigger` (`ActionGuard.kt`) |
| Exported-intent validation | `IntentGuard.kt` (9 files) |
| Approval gate for code/site changes | `AutoManageCore.ApprovalGate` |
| `allowBackup=false` | manifest |

Gaps: plain-text GitHub PAT/admin key (above); **915 empty `catch {}` blocks in 167 files** (errors silently swallowed — `Err.log` used in only 6 files); 42 `uses-permission`, 25 exported components; no persistent audit log; no rate limiting outside AI quota; no encrypted backup/export of user data.

---

## 3. Brief module → what exists vs what is missing

| Brief module | Reuse (exists) | Missing (to build) |
|---|---|---|
| Karen Core (NLU, context, planning, tools, memory, workflows, recovery, progress) | `Assistant.handleText`, `CommandParser`, `HfTools` registry, `HfRouter`/`HfBrain`, `AgentPlanner`/`McuAgent`, `TaskHub`, `LongMemory`/`MemoryAuto`/`ConvoMemory`, `Bm25`/`DocVec`, `RiskPolicy`, `HonestGuard` | `KarenAi` facade, `KarenCore` task model (persisted, resumable, progress), unified searchable `MemoryService` (BM25 + optional embeddings, workspace-scoped), DB, WorkManager, central `AuditLog`, error-recovery policy |
| Business Brain (workspaces, goals, revenue/expense, reports, prioritisation, health) | AutoManage monitor/reviews/downloads, `ProfileModel` | Workspace/Goal/KPI/Metric tables, health score, daily/weekly report, priority queue, AutoCut workspace seeded |
| Content Factory | Media3 render stack, captions, TTS, thumbnails, ideas/SEO, LinkTools research | `ContentJob` pipeline state machine over existing steps, script step, artifact store, preview + approval step; FFmpeg decision |
| Publishing + analytics | `V160Autopilot` YouTube/Instagram official APIs, `PostCore` queue | Approval-gated publish via `ApprovalService`, YouTube Analytics API pull, metrics time-series |
| App Dev Engine | `AutoManageCore` (backups, proposals, ApprovalGate, GitHub push), `RepoAi`, Forge | Multi-project, isolated branch per change, authenticated GitHub API, plan/code/test loop, rollback via git |
| Build/Release | Actions workflow generator, this repo's CI | Trigger + poll runs, verify artifact exists before claiming an APK, release notes, rollback (re-point release) |
| Website mgmt | `EdithCore`/`EdithWeb`/`CodeStudio`, `SitePublish` (Netlify Drop), AutoManage site update + monitor | Site registry per workspace, uptime/latency checks history, deploy via API with approval |
| CRM/Support | AutoManage reviews/feedback, Telegram bot | Contacts, conversations/tickets, reply drafts with approval |
| Analytics & Finance | `MarketRates`, `bill_total`, monitor snapshots | Ledger (revenue/expense), imports, reports; "unavailable" markers where no source |
| Competitor intel | `Net.get`, `LinkTools`, YouTube autocomplete | Competitor registry, public-page snapshots + diffs, YouTube public stats |
| Client Business Mode | — | Workspace isolation (workspace_id everywhere), read-only dashboard export with revocable token (needs host) |
| Hybrid Autonomy / approvals | `RiskPolicy`, `ApprovalGate`, `RiskAndroid.ask` | Persistent `ApprovalRequest` (details/reason/resources/outcome/risks/rollback), Approve/Reject/Modify UI, never-on-timeout rule, inbox |
| Security | `SecretPrefs`, keystore codecs, `IntentGuard`, `HonestGuard` | Move AutoManage secrets to SecretPrefs, audit log, encrypted backups, per-integration rate limiter, empty-catch cleanup in touched code |

---

## 4. Phase 0 changes made on `karen-os`

Real fixes (found while fixing the 38 test failures — each was a side-effect of the v1.68 Karen rename):
1. **"Karen → Karen" hand-off** — with strict roles on, Karen said *"Negative Sir, ye mere scope mein nahi. Karen ko transfer kar rahi hoon"* to herself. `McuAndroid.route`, `PersonaGate.handoff` and `AiCreatorAndroid` now skip the hand-off when both internal owners display as Karen. Multi-step "Team: Karen, Karen" de-duplicated.
2. **Chat tag colour** — `MainActivity` compared `uppercase()` tags against `"Karen"`, so Karen's lines were tagged/coloured as SYS. Now `"KAREN"`.
3. **Custom-AI reserved names** — the rename turned the reserved set into `"Karen","Karen","Karen"` (and the uppercase compare never matched), so a custom AI could be named Karen/JARVIS. Restored `KAREN, JARVIS, FRIDAY, EDITH`.
4. **"Karen ki awaaz badlo"** went to *Volume up*; now opens the voice picker. `PersonaRouter.parseGemini` / `RemotePersona` regexes de-duplicated.
5. **"Karen kaha hai / Karen wapas aao"** — no way left to bring control back from a custom AI by name; added (`PersonaSwitch.karenBack`, custom-AI stop words), while "Karen ko call karo" / "call Karen" stay contact calls.
6. **Watch later** (v1.68 movies) had no registry tool → added `watch_later` tool (Creator group owner).
7. AI-template JS-check hashes re-pinned (only the footer text changed: "Made with Karen").
8. Small copy fix: "Karen bata degi" (female verb).

Tests: rewritten for one name / one wake word ("Karen") / one voice (Achernar); one obsolete test removed (`V114RouterTest.crossPersonaChain` — hand-offs between assistants no longer exist); two old-persona planner cases dropped from `V121McuTest`.
