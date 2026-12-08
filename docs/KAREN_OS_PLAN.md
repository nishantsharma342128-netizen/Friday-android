# Karen Business OS — Implementation Plan (Phases 1–11)

Grounded in `docs/PHASE0_AUDIT.md`. One AI identity: **Karen**. Work happens on `karen-os` (or a short-lived branch per phase cut from it, merged back after a green CI run); `main` is never touched. Every build is verified by `.github/workflows/build-debug-apk.yml` (assembleDebug + unit tests + debug release); no APK is claimed without a release asset produced by a green run.

> Hinglish summary: har phase purane features ko wrap karega (rewrite nahi). Naya code `com.nishant.jarvis.os` package mein, ek SQLite DB (`karen_os.db`),
> ek approval inbox, ek audit log. Jis feature ko bahar ka account/API chahiye (YouTube Analytics, GitHub token, Play Console, payments, hosting)
> uska interface banega aur screen pe **"awaiting connection"** dikhega — fake data ya fake success kabhi nahi.

## 0. Ground rules that apply to every phase
- **No rewrites.** New code lives in `app/src/main/java/com/nishant/jarvis/os/` (package `com.nishant.jarvis.os`); existing classes get small, named hooks only.
- **Services are plain Kotlin objects/classes, not agents:** `KarenCore` (was FridayCore in the brief), `MemoryService`, `ApprovalService`, `SecurityService`, `BusinessService`, `ContentService`, `ProjectService`, `BuildService`, `WebsiteService`, `AnalyticsService`, `CustomerService`, `FinanceService`. Pure logic in `*Core.kt` (JVM-testable), Android glue in `*Android.kt` — the pattern the app already uses.
- **One AI entry:** `KarenAi` facade over `Gemini.raw/chat` + `AiBrainRuntime` (multi-provider fallback). Structured JSON helper with `JsonFix`, quota/usage per workspace, every call audit-logged (no prompt bodies containing secrets).
- **Storage:** framework `SQLiteOpenHelper` (`KarenDb`, versioned migrations, Robolectric-tested). No Room/KSP. Files (renders, exports) under `filesDir/os/<workspace>/…` with the path stored in the DB.
- **Integrations:** each external API gets an interface + a `Connection` row (`status = connected | awaiting_connection | error`, `last_ok_at`, `last_error`). With no credentials the UI shows *Awaiting connection* and the data cell shows *Unavailable* — never invented numbers.
- **Approvals:** anything in {publish, production release, deploy, payment, destructive, credentials, client-data sharing} goes through `ApprovalService` and **never executes on timeout**.
- **Each feature ships with:** UI screen, DB persistence, error handling (no new empty `catch {}`; errors go to `Err.log` + audit), permission check, unit tests, and a line in the phase's verification report.
- **Estimates** below are realistic for this codebase: lines of new Kotlin (main + test), CI runs (≈15 min each), and working sessions (one session ≈ one long Hark run). Phases 1–4 are the critical path; 5–11 can be reordered.

---

## Database schema (created in Phase 1, extended per phase)
All tables have `id INTEGER PRIMARY KEY`, `workspace_id INTEGER NOT NULL` (except `workspace`), `created_at`, `updated_at` (epoch ms).

| Table | Key columns | Phase |
|---|---|---|
| `workspace` | name, kind (`own`/`client`), status, owner_note, color, archived | 1 |
| `memory_item` | kind (fact/decision/preference/note/event), text, source, entity_type, entity_id, tokens (BM25), embedding BLOB NULL, pinned, deleted | 1 |
| `task` | title, kind, status (queued/running/waiting_approval/failed/done/cancelled), progress 0–100, step, input_json, output_json, error, retries, parent_id, started_at, finished_at | 1 |
| `task_step` | task_id, idx, title, status, tool_id, args_json, result_json, error | 1 |
| `workflow` | name, trigger (manual/schedule/event), cron_or_interval, steps_json, enabled, last_run_at | 1 (engine), 11 (autonomy) |
| `approval_request` | action_type, title, details, reason, resources_json, expected_outcome, risks, rollback_plan, status (pending/approved/rejected/modified/expired_unanswered), decided_at, decision_note, modified_json, task_id | 1 |
| `audit_log` | actor (karen/user/system), action, target, result (ok/blocked/error), detail (redacted), approval_id | 1 |
| `connection` | provider, account_label, status, scopes, last_ok_at, last_error, secret_ref (key name in SecretPrefs — never the secret) | 1 |
| `goal` | title, metric, target_value, due_at, status | 2 |
| `metric_point` | source, metric, value REAL, unit, at, raw_ref; UNIQUE(workspace_id, source, metric, at) | 2 |
| `product` | name, kind (app/site/channel), package_or_url, repo | 2 |
| `review` / `feedback` | product_id, rating, text, author, platform, at, sentiment, handled | 2 (AutoCut), 8 |
| `content_job` | title, stage (research…analytics), status, script, assets_json, render_path, thumb_path, seo_json, platform_targets, approval_id | 3–4 |
| `publication` | content_job_id, platform, remote_id, url, status, published_at | 4 |
| `project` / `change_request` | repo, branch, base_sha, plan, diff_summary, status, ci_run_id, artifact_url | 5–6 |
| `release` | project_id, tag, version, notes, apk_url, ci_run_id, verified, rolled_back_from | 6 |
| `site` / `site_check` | url, host, deploy_kind; check: http_status, latency_ms, version, at | 7 |
| `contact` / `conversation` / `ticket` | name, channel, handle; subject, status, priority, last_msg_at | 8 |
| `ledger_entry` | type (revenue/expense), amount_minor, currency, category, counterparty, at, source (manual/csv/api), ref | 9 |
| `competitor` / `competitor_snapshot` | name, urls; snapshot url, hash, extracted_json, at | 9 |
| `share_link` | workspace_id, scope (read-only dashboard), token_hash, expires_at, revoked_at | 10 |

---

## Phase 1 — Karen Core, memory, orchestration
**Goal:** the spine every later module plugs into.
- New: `os/KarenDb.kt` (helper + migrations v1), `os/KarenAi.kt` (facade over `Gemini.raw/chat` + `AiBrainRuntime`; `askJson(schemaHint)`; per-workspace usage), `os/KarenCore.kt` (task lifecycle, step runner using `HfTools` tools via `HandsFree`, retry with backoff for transient errors, resumable after process death, progress events), `os/MemoryService.kt` (import existing `LongMemory` facts; BM25 index reusing `Bm25` from `DocChat.kt`; optional `DocVec` embeddings when a Gemini key exists; `remember/search/forget`, workspace-scoped), `os/ApprovalService.kt` + `ApprovalInboxActivity` (Approve / Reject / Modify; shows details, reason, resources, expected outcome, risks, rollback; **no auto-approve on timeout** — unanswered stays pending, the task waits), `os/AuditLog.kt` (+ viewer), `os/SecurityService.kt` (secret refs via `SecretPrefs`, redaction reuse from `FreeAi`, simple token-bucket rate limiter per provider), `os/WorkspaceService.kt` (CRUD + current workspace), `os/OsHomeActivity` (workspace switcher, tasks, approvals badge).
- Extend: `RiskPolicy` → maps tool risk to `ApprovalService` for the brief's categories; `Assistant.handleText` gets one hook for OS intents ("aaj ka business report", "approvals dikhao", "kya chal raha hai"); `HfTools` gets OS tools (`os_tasks`, `os_approvals`, `os_memory_search`, `os_workspace_switch`); move AutoManage GitHub PAT + admin key into `SecretPrefs` with migration.
- Add dependency: `androidx.work:work-runtime-ktx` (periodic/constraint jobs for `KarenCore` workflows). Retire dead multi-persona bits only where they block (e.g. Telegram `/friday` help text) — not a bulk cleanup.
- Also in Phase 1: triage the 154 pre-existing failing tests (fix, or delete when they test removed behaviour) so the suite is a real signal.
- Tests: DB migrations (Robolectric), memory search ranking, approval state machine (incl. "timeout ≠ approve"), task retry/resume, audit redaction, rate limiter.
- Connections: Gemini key (already in app). Nothing new.
- **Estimate:** ~3.0–3.8k main + ~1.2k test lines; 8–12 CI runs; 3–4 sessions.

## Phase 2 — Business Brain + AutoCut AI workspace
- New: `os/BusinessService.kt` (goals, KPIs, `metric_point` ingestion, health score = weighted signals with explicit "unavailable" weights, prioritised action list, daily/weekly report text + screen), `os/AutoCutWorkspace.kt` (seed workspace + product rows for app `com.nishant.bolcut` and the site).
- Reuse/extend `AutoManageCore`: `fetchLiveMonitor` → metric points (downloads, rating, live version, latency); `parsePublicReviewsJson` → `review` rows; manual feedback → `feedback`; make it workspace-aware instead of the hard-coded `PROJECT_ID`.
- Data sources (each an adapter + `connection` row): AutoCut site admin stats (**awaiting connection**: site admin key), Google Play downloads/ratings/crashes via Play Developer Reporting/Console APIs (**awaiting connection**: service-account JSON), web traffic (site stats endpoint, or Plausible/GA4 Data API — **awaiting connection**), marketing/content engagement (comes online in Phase 4).
- UI: Business dashboard (KPIs with source + "as of" time, health, top 5 priorities), goals editor, report screen + voice ("AutoCut ka haal batao").
- Tests: health score with missing sources, report rendering, review ingestion idempotency, adapters with mocked HTTP.
- **Estimate:** ~2.2–2.8k main + ~0.9k test; 6–8 CI runs; 2–3 sessions.

## Phase 3 — Content Factory + rendering
- New: `os/ContentService.kt` — `content_job` state machine: Research (`LinkTools`, `FridayCore`, `V159Friday.TrendRadar`) → Idea → Script (`KarenAi.askJson`) → Voice (`EdgeTts`/`GeminiVoice` to file) → Media (B-roll `StockClient`, user clips, stills) → Edit/render (**Media3** via `EditRunner`/`ProEngine`, `JumpCut`, `CreatorReel`) → Subtitles (`SpeechAlign`/`OfflineCaptions`, SRT export) → Thumbnail (`ThumbCore`/`ThumbPainter`) → SEO (`FridaySeo`) → Preview (`VideoPlayerActivity`) → Approval. Each stage writes real artifacts (files) and is resumable.
- FFmpeg decision (user): (a) Media3 only on phone [default, no new deps]; (b) add FFmpeg on the optional backend (FastAPI worker) for formats/filters Media3 lacks; (c) bundle a self-built FFmpeg binary (+20–40 MB, licence work). Plan assumes (a) now, (b) in Phase 10's backend if needed.
- UI: Content board (jobs by stage), job detail with artifacts, approve-to-publish button (Phase 4).
- Tests: stage transitions, artifact presence checks (a stage can't be "done" without its file), script JSON parsing, SRT generation; render itself verified by existing export tests.
- Connections: Gemini key (exists); Pexels key (optional, exists).
- **Estimate:** ~2.5–3.2k main + ~1k test; 8–10 CI runs; 3 sessions.

## Phase 4 — Publishing + analytics
- Extend `V160Autopilot`/`SocialPost`: publish from a `content_job` only through `ApprovalService` (action `publish`); write `publication` rows with remote id/url; keep the share-intent fallback.
- New: `os/AnalyticsService.kt` — YouTube Analytics API (`yt-analytics.readonly` scope added to `YtAuth`) + Data API stats; Instagram Graph insights (`/{media-id}/insights`); periodic WorkManager pull → `metric_point`; per-video and per-channel views.
- Connections: YouTube OAuth (exists for upload; **awaiting** the analytics scope consent), Instagram token (exists in app if user connected; insights need `instagram_manage_insights` — **awaiting**).
- Tests: approval-gated publish (blocked without approval), insights parsing, metrics dedup.
- **Estimate:** ~1.6–2.0k main + ~0.7k test; 5–7 CI runs; 2 sessions.

## Phase 5 — App Dev Engine
- New: `os/ProjectService.kt` — project registry (repo, default branch, stack); scan (GitHub tree via authenticated API, reuse `RepoCore` parsing), plan (`KarenAi`), code changes as SEARCH/REPLACE patches (reuse `EdithCore` patch apply), **isolated branch per change request** via GitHub REST (create ref, commit via Git Data API), validation (`AutoManageCore.validateWorkingSource`), PR draft; rollback = revert commit / delete branch.
- Extend `AutoManageCore`: multi-project, `pushDirectoryToGithub` → branch-based commits instead of direct contents writes to `main`.
- Connections: **GitHub fine-grained token** (contents + pull requests + actions: read/write on chosen repos) — **awaiting connection**.
- Tests: patch apply/rollback on fixtures, branch naming, API calls with a mock server, "never targets default branch" guard.
- **Estimate:** ~2.0–2.6k main + ~0.9k test; 6–8 CI runs; 2–3 sessions.

## Phase 6 — Build / Release
- New: `os/BuildService.kt` — trigger `workflow_dispatch`, poll run + jobs, fetch logs on failure (summarise), list artifacts/releases; **"APK ready" only when a release asset exists for the run's commit**; release notes from commits + change requests; production release = `ApprovalService` action; rollback = mark previous release latest / re-publish.
- Connections: same GitHub token (+ `actions:write`). Play Console publishing is out of scope unless the user connects a service account (**awaiting**).
- Tests: run-state parsing, artifact verification rule, notes generation.
- **Estimate:** ~1.2–1.6k main + ~0.6k test; 4–6 CI runs; 1–2 sessions.

## Phase 7 — Website management
- New: `os/WebsiteService.kt` — `site` registry per workspace, scheduled checks (status, latency, version via `AutoManageCore.extractVersionFromHtml`) → `site_check`; content edits through `EdithCore` projects; deploy adapters: Netlify API (token, **awaiting**), GitHub Pages (via Phase 5 token), existing Netlify Drop browser flow as manual fallback; every deploy approval-gated with backup + rollback (reuse AutoManage backups).
- Tests: check history, deploy adapter contracts with mocks, rollback.
- **Estimate:** ~1.3–1.7k main + ~0.6k test; 4–6 CI runs; 1–2 sessions.

## Phase 8 — CRM / Support
- New: `os/CustomerService.kt` — contacts, conversations, tickets (from reviews, site feedback, Telegram bot messages, manual entry); AI triage (sentiment, priority, suggested reply via `KarenAi`); replies are drafts → send only after approval (outbound message rule).
- Connections: email (Gmail API OAuth — **awaiting**), store review replies (Play Developer API — **awaiting**), Telegram (exists), site contact form endpoint (**awaiting** site admin key).
- **Estimate:** ~1.5–2.0k main + ~0.7k test; 5–6 CI runs; 2 sessions.

## Phase 9 — Finance + Competitor intel
- New: `os/FinanceService.kt` — `ledger_entry` (manual, CSV import, later APIs), monthly P&L, runway-style summary, categories; values with no source shown as *Unavailable*. Payment providers (Razorpay / Play earnings / Stripe) — **awaiting connection**; payments themselves only via `ApprovalService`.
- New: `os/CompetitorService.kt` — public data only: competitor pages snapshot + hash diff (`Net.get`), YouTube public channel stats (Data API key — exists as optional `youtube_key`), Play Store public listing (best-effort, may break), weekly digest; respects robots/ToS, no logins.
- **Estimate:** ~1.6–2.1k main + ~0.7k test; 5–6 CI runs; 2 sessions.

## Phase 10 — Client Business Mode
- Workspaces of kind `client`: strict `workspace_id` scoping in every query (DB tests that cross-workspace reads return nothing), per-client connections and secrets namespaces, export/delete of one client's data.
- Read-only dashboards with revocable links: needs a host. Option A (recommended): optional **FastAPI backend** (`backend/` folder in repo: FastAPI + SQLite/Postgres, token-hash links, expiry, revoke; Docker + deploy doc) — hosting **awaiting connection** (Render/Fly/VPS of the user's choice). Option B: static snapshot pages on GitHub Pages with unguessable paths (revocation = delete) — weaker.
- Sharing client data with anyone = approval action.
- **Estimate:** ~1.5–2.0k app + ~0.8–1.2k backend (Python) + tests; 5–7 CI runs (+ backend CI job); 2–3 sessions.

## Phase 11 — Autonomous workflows (hybrid autonomy)
- `workflow` engine on WorkManager: triggers (schedule, metric threshold, new review, CI result), steps = registry tools / service calls, each step's risk decides auto vs approval; daily "Karen ne kya kiya" digest; kill switch; per-workflow rate limits.
- Built-in workflows: AutoCut daily health check + report; new 1–2★ review → ticket + draft reply (approval to send); content job weekly plan; CI failure → log summary + fix proposal on a branch (approval to merge).
- **Estimate:** ~1.5–2.0k main + ~0.8k test; 5–7 CI runs; 2 sessions.

---

## Totals and final deliverables
Roughly **20–26k new lines** (main + tests, + ~1k backend), **60–80 CI runs**, **22–28 sessions** for Phases 1–11, assuming connections arrive when each phase needs them. Final deliverables per the brief: source zip of the branch, repo, verified debug APK (release from a green run), backend (Phase 10), DB schema (this file → `docs/DB_SCHEMA.md` kept in sync with migrations), setup + integration docs (`docs/INTEGRATIONS.md` listing every connection and its status), build/test reports per phase, completion checklist, limitations.

## Connections needed (all start as "awaiting connection")
| Connection | Needed from | Used by |
|---|---|---|
| Gemini API key | already in app | all AI |
| AutoCut site admin key | Phase 2 | stats, reviews, feedback, site checks |
| Google Play Console service account (Reporting + Developer API) | Phase 2 / 8 | downloads, crashes/ANRs, ratings, review replies |
| Web analytics (site stats endpoint / Plausible / GA4) | Phase 2 | traffic |
| YouTube OAuth + `yt-analytics.readonly` | Phase 4 | publish (exists) + analytics |
| Instagram token with insights permission | Phase 4 | publish (exists) + insights |
| GitHub fine-grained token (contents, PRs, actions) | Phase 5–7 | app dev, builds, Pages deploy |
| Netlify token (optional) | Phase 7 | API deploys |
| Gmail OAuth (optional) | Phase 8 | support email |
| Payment provider (Razorpay/Stripe/Play earnings) | Phase 9 | revenue |
| Backend hosting (Render/Fly/VPS) | Phase 10 | client dashboards, optional FFmpeg worker |

## Decisions waiting on Nishant
1. FFmpeg: Media3-only on phone (default) vs backend FFmpeg vs bundled binary.
2. WorkManager dependency (recommended yes).
3. Backend hosting choice for Phase 10 (can wait).
4. Whether old multi-persona tests/features (Telegram `/friday`, roles screen) can be deleted outright in Phase 1.

---

## Status (end of Phase 0, 2026-12-08)
- Branch `karen-os` (from `karen` @ 14c1c89). Workflow now also runs on pushes to `karen-os`.
- Green CI run **48035793026** (#9) on commit `801c18a`: build OK, 1787 tests, 152 failures (baseline 179; 0 new failures), 34 skipped.
- Debug release `karen-v1.68.0-9`: https://github.com/nishantsharma342128-netizen/Friday-android/releases/tag/karen-v1.68.0-9 — APK https://github.com/nishantsharma342128-netizen/Friday-android/releases/download/karen-v1.68.0-9/app-debug.apk (31,644,122 bytes).
- These docs were committed after that run with `[skip ci]` (docs only, no code change).
