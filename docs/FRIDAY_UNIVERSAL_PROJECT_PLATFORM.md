# FRIDAY Universal Project Platform — Build Blueprint

Status: Phase 0 architecture baseline  
Target: extend the existing FRIDAY Android application; preserve existing features and keep `main` stable.

## Product goal

FRIDAY should turn a short natural-language instruction (for example, "build an automatic video editor") into a structured, reviewable software project. It should plan the product, create the implementation tasks, generate/edit code, run available checks, prepare deployments, and operate project analytics. The same project system must support multiple independent apps and websites.

The first reference project is AutoCut AI, but the platform must not be hard-coded to AutoCut.

## Operating rules

1. **Approval-first autonomy:** FRIDAY may inspect, plan, draft, code, and test within a project workspace. Publishing production changes, deleting user data, changing billing, exposing private data, or granting access requires explicit owner approval.
2. **Truthful analytics:** never invent download counts, locations, reviews, or traffic sources. Every metric records its source, collection time, scope, and limitations.
3. **Project isolation:** each project has its own identifiers, configuration, secrets, data, reports, deployment targets, and access-control list.
4. **Least privilege:** client dashboards are read-only by default; share links are scoped, revocable, optionally expiring, and never expose secrets or raw personal data.
5. **Phone-first constraints:** the Android app is the control plane. Heavy builds, media processing, and deployments should run on a remote worker/backend when available; do not assume the phone can compile large projects reliably.
6. **Incremental compatibility:** reuse existing FRIDAY capabilities and preserve existing app behavior. New features should be modular and testable.

## Existing code areas identified in v0.9.5

These are candidate integration points, not proof that every workflow is production-ready:

- `V160Autopilot.kt` / `V160AutopilotAndroid.kt`: social publishing/autopilot.
- `RepoCore.kt`, `RepoAi.kt`, `ToolExec.kt`, `ToolRouter.kt`: repository and tool execution capabilities.
- `V148Project.kt`, `V148Project*`: project/edit pipeline foundations.
- `AiCreator.kt`, `FridayStudio.kt`, `CodeStudioActivity.kt`: creation and coding UI candidates.
- `FridayReports.kt`: report generation candidate.
- `FridayManagerActivity.kt`, `AutoManageActivity.kt`: management UI candidates.
- `AutoEditCore.kt`, `AiEditCore.kt`, `V164Smart.kt`, `V165Compile.kt`: video editing/compilation pipeline candidates.

Before wiring these together, inspect their public APIs, persistence model, permissions, and tests. Avoid parallel duplicate systems.

## Target architecture

### 1. Project Registry
Stores project ID, name, type (Android app / website / API / other), source repository, environment, owner, status, created time, and enabled capabilities.

### 2. Product Planner
Converts the user's prompt into:
- clarified assumptions and questions;
- user stories and acceptance criteria;
- feature and screen map;
- architecture and data model;
- third-party API requirements and cost estimates;
- milestones, risks, and test plan.

The planner must label assumptions and ask only for information that blocks safe implementation.

### 3. Task Orchestrator
Maintains a dependency-aware task graph with states: planned, ready, running, blocked, awaiting approval, passed, failed, and deployed. Each task records inputs, outputs, logs, changed files, tests, and rollback reference.

### 4. Build / Code Worker
Works against an isolated branch/workspace, reads project instructions, applies small changes, runs lint/tests/builds, and returns a patch plus evidence. Production branch merges remain approval-gated. Android builds and large media jobs should use a remote CI worker rather than relying on phone RAM.

### 5. Media Engine
For AutoCut-style apps, coordinates media import, metadata inspection, scene/shot detection, transcript or beat analysis where available, edit decision list generation, trim/cut planning, transitions, overlays, sound effects/music, preview, and export. Editing must remain non-destructive until the user exports. Respect media permissions, licenses, and user-selected assets.

### 6. Website & Deployment Manager
Creates/updates website source, previews changes, runs checks, and deploys to a configured hosting provider. Keep staging and production separate. Production deployment requires owner approval and a successful verification/rollback plan.

### 7. Analytics Ingestion
Use provider-backed integrations and first-party events:
- website visits/page views/referrers/campaign tags via an analytics provider;
- download button clicks and file delivery events from the website/server;
- app first-open/activation events from an opt-in app SDK or first-party endpoint;
- Play Store downloads/ratings/reviews only through authorized Play Console/developer data access;
- location only at the granularity actually collected and disclosed.

Important: a download link click is not the same as an installed app. Website analytics cannot reliably identify a person's exact location. Do not claim per-user install attribution unless a supported attribution integration provides it.

### 8. Reports & Client Sharing
Generate date-range reports with metric definitions, source, comparison period, caveats, and export timestamp. Client access is read-only by default with per-project permissions, revocation, expiry, and audit logs.

### 9. Approval & Audit Layer
Every high-impact action creates a change proposal showing: what will change, why, files/services affected, tests, risk, cost, and rollback. Record the user's approval decision and the resulting deployment/commit.

## Suggested delivery sequence

### Phase 1 — Foundation (first implementation)
- Add project registry data model and local persistence.
- Add project list/detail UI.
- Add prompt-to-project-plan data contract.
- Add approval proposal and audit record models.
- Add tests for project isolation and approval state transitions.

### Phase 2 — Planner and task graph
- Connect planner to existing AI provider abstraction.
- Validate structured plan output.
- Create task dependencies, progress state, retries, and failure summaries.
- Show plan preview and require confirmation before code changes.

### Phase 3 — Safe code workflow
- Integrate repository operations behind a project-scoped interface.
- Create feature branches and patches.
- Run CI/lint/tests and show results.
- Require approval before merge/release.

### Phase 4 — Website builder and deployment
- Generate a small static website first.
- Add staging preview and provider integration.
- Add verified deploy and rollback.
- Add analytics events and campaign attribution.

### Phase 5 — Live dashboard and reports
- Add server-side event ingestion and metric aggregation.
- Add downloads, visits, referrers, app activations, reviews (where authorized), and date filters.
- Add PDF/CSV report generation and read-only client sharing.

### Phase 6 — AutoCut intelligent editing workflow
- Audit existing import, timeline, audio, effects, and export modules.
- Define an edit-decision-list contract.
- Connect planner → edit plan → preview → user edits → export.
- Add regression tests ensuring preview and final export use the same edit plan.

## First milestone acceptance criteria

- Existing FRIDAY features continue to compile and behave as before.
- A user can create a named project from a prompt and see a structured plan.
- Plan assumptions and missing inputs are visible.
- No production deployment occurs without a recorded approval.
- Project A cannot read Project B's analytics or files.
- Reports show source and timestamp; unavailable metrics are marked unavailable, never fabricated.
- Client sharing is read-only, scoped, revocable, and auditable.

## Explicit non-goals for the first milestone

- Unrestricted autonomous production publishing.
- Claiming exact download/install counts from website clicks.
- Scraping private reviews or platform data without authorized APIs.
- Running large Android builds or video renders on a low-memory phone.
- Replacing existing FRIDAY modules before their behavior and tests are understood.
