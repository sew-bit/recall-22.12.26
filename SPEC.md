# SPEC.md — Recall (Android 13, single-user)

## Product rules
- Offline-only, single user, no account/cloud. Local Room DB.
- Ladder: first read day 0; cumulative review days 0 → 1 → 5 → 14 → 32 → 67 → 102…; 5 stages; Stage 5 (+35d) repeats forever intentionally.
- Terminology: UI displays `Stage` (`Stage 1/5`–`Stage 5/5`, `Reset to Stage 1`). Internal DB column/code identifiers remain `rung` (1..5); no schema change.
- `Ladder.kt` is the sole authority: `intervals = [1, 4, 9, 18, 35]`. Whenever a row's rung is set, `next_due = today + intervals[rung - 1]`. Single formula covers all transitions:
  - Create: rung=1 → next_due=today+1 (Stage 1)
  - DONE at R1 → rung=2 → +4 (Stage 2)
  - DONE at R2 → rung=3 → +9 (Stage 3)
  - DONE at R3 → rung=4 → +18 (Stage 4)
  - DONE at R4 → rung=5 → +35 (Stage 5)
  - DONE at R5 → rung=5 (clamped) → +35
  - RESET (any rung): record from_rung, rung=1 → +1
  - Snooze 1d/3d: rung unchanged, next_due=today+1/+3, no review row
- `settings.ladder_days` (`"1,4,9,18,35"`) is metadata/config only (export/import, future editor). Scheduler never reads it; it reads `Ladder.kt` constants. A future ladder editor (Phase 13) rewrites `Ladder.kt` constants and `settings.ladder_days` together only if it keeps this invariant.
- Not-done items are never discarded: next_due unchanged; stay overdue; reappear daily until done.
- Due caps: max 5 TOPIC+SUBTOPIC/day; max 5 QUICK/day; both show “Show all (N)” expander. `planned` counts all due incl. hidden.
- Parent TOPIC is schedulable only when it has no active subtopics. Schedule preserved while hidden; resumes when all subtopics are archived or deleted.
- `kind` fixed at creation (TOPIC/SUBTOPIC/QUICK). No split-topic. REREAD dropped. Duration cut. Note single-line optional.
- Measurement rule: analytics/rates/charts/streaks/goals/timers/red-green/warning icons exist only in Stats, never on Today or in notifications. Today header counts (due, overdue, done) are operational queues, not metrics.
- Confirm/undo: Done/Reset/Archive/Snooze = 5s Undo snackbar; Delete = confirm dialog. Archive reversible.
- Undo (5s): DONE deletes inserted review row and restores rung + next_due; RESET deletes RESET row and restores rung + next_due; Snooze restores next_due; Archive clears archived_at. `daily_stats.done` recomputed/decremented on undo; `new_started` always derived from reviews — zero orphan history.
- Tap: circular checkbox on the **right** marks Done (row dims 40%, sorts to bottom, stays in list, 5s Undo); tap title opens detail; long-press menu: Snooze 1d / Snooze 3d / Reset to Stage 1 / Archive.
- Review actions: `reviews.action` holds only `DONE` and `RESET`. Snooze changes `next_due` only; archive sets `archived_at` only.
- Foreign keys & delete guards: `topics.system_id` ON DELETE RESTRICT; `topics.parent_id` ON DELETE RESTRICT. Application guard matches FK: deleting a system blocked while **any** topic row references it (active or archived); deleting a parent blocked while **any** child row exists with `parent_id` = target (SUBTOPIC or QUICK, active or archived) — user deletes archived children first. Deleting a leaf cascades its `reviews` (ON DELETE CASCADE) after confirm. QUICK may set `parent_id` to a TOPIC (optional); never hidden by parent subtopic rules. Active/overdue queries filter `archived_at IS NULL`.

## Tech stack
- Kotlin + Jetpack Compose Material3; Room; WorkManager; Navigation Compose; ViewModel + StateFlow; no DI.
- minSdk 33, target/compileSdk 34, JDK 17. Debug APK only; auto-signed; no release keystore.
- Charts: hand-rolled Compose Canvas.
- CI: `.github/workflows/build.yml` on push/PR → JDK17 + Android SDK + `gradle/actions/setup-gradle@v4` → `gradle test` → `gradle assembleDebug` → upload artifact `recall-debug.apk`. No committed wrapper jar; invoke `gradle`, not `./gradlew`.
- App name: Recall. Package: `com.recall.app`. Icon: 3 stacked bars. Follow device rotation.
- Theme: Light / Dark / AMOLED; accent Material You dynamic. Material Symbols outlined.
- Navigation: bottom tabs Today · Library · Stats + top-bar gear → Settings.

## Folder structure
```text
recall/
├─ settings.gradle.kts
├─ build.gradle.kts
├─ gradle.properties
├─ .github/workflows/build.yml
└─ app/
   ├─ build.gradle.kts
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml
      │  └─ java/com/recall/app/
      │     ├─ RecallApp.kt
      │     ├─ MainActivity.kt
      │     ├─ data/{Entities.kt, Dao.kt, AppDatabase.kt, Repository.kt}
      │     ├─ scheduler/{Ladder.kt, Scheduler.kt}
      │     ├─ work/{DigestWorker.kt, ExportReminderWorker.kt}
      │     ├─ export/ExportImport.kt
      │     └─ ui/
      │        ├─ theme/Theme.kt
      │        ├─ Nav.kt
      │        ├─ components/{DueRow.kt, Charts.kt, ConfirmDialogs.kt, UndoSnackbar.kt}
      │        ├─ today/{TodayScreen.kt, TodayViewModel.kt}
      │        ├─ library/{LibraryScreen.kt, TopicDetailScreen.kt, TopicDetailViewModel.kt, AddEditScreen.kt, LibraryViewModel.kt}
      │        ├─ stats/{StatsScreen.kt, StatsViewModel.kt}
      │        └─ settings/{SettingsScreen.kt, SettingsViewModel.kt}
      └─ test/java/com/recall/app/scheduler/SchedulerTest.kt
```
`SchedulerTest.kt` is pure JVM (JUnit only; zero Android/Room/Robolectric imports) so Phase 2 passes before Phase 3 exists. `TopicDetailViewModel.kt` is separate from `LibraryViewModel.kt`.

## Data schema
```sql
systems(id TEXT PK, name TEXT UNIQUE, sort_order INT)
topics(
  id TEXT PK,
  kind TEXT CHECK(kind IN ('TOPIC','SUBTOPIC','QUICK')),
  title TEXT NOT NULL,
  system_id TEXT NULL REFERENCES systems(id) ON DELETE RESTRICT,
  parent_id TEXT NULL REFERENCES topics(id) ON DELETE RESTRICT,
  note TEXT NULL,
  rung INT NOT NULL DEFAULT 1 CHECK(rung BETWEEN 1 AND 5),
  next_due TEXT NOT NULL,          -- local ISO yyyy-MM-dd
  archived_at INTEGER NULL,
  created_at INTEGER NOT NULL
)
reviews(
  id TEXT PK,
  topic_id TEXT NOT NULL REFERENCES topics(id) ON DELETE CASCADE,
  action TEXT CHECK(action IN ('DONE','RESET')),
  from_rung INT NULL,              -- set for RESET
  due_date TEXT NOT NULL,          -- snapshot of next_due at action
  done_at INTEGER NOT NULL         -- epoch millis
)
daily_stats(date TEXT PK, planned INT, done INT, overdue_end INT, new_started INT)
settings(key TEXT PK, value TEXT)  -- schema_version=1, ladder_days="1,4,9,18,35" (metadata only; Ladder.kt owns transitions)
```
Indices: `topics(next_due)`, `topics(parent_id)`, `topics(system_id)`, `reviews(topic_id)`, `reviews(done_at)`.

Derived rules:
- repetitions = count of DONE rows for topic.
- new started = topic whose first review row (DONE or RESET) was written today.
- on-time = DONE with local done date <= due_date.
- avg lateness = mean days late across late DONE.
- reset rate per stage = RESET grouped by from_rung (internal) / displayed per Stage.
- planned counts all due incl. hidden quick items.
- active topics exclude archived rows and parents with active subtopics.
- ViewModels expose immutable StateFlow; Repository is sole DB writer; Scheduler is pure.

## Screens
- **Today:** header `3 due today · 1 overdue · 2 done`; flat, unboxed, high-contrast AMOLED-friendly tree layout (no heavy cards/chrome, no extra warning badges): System header (small uppercase grey) with subtle vertical connector guides and indentation for TOPIC rows and further indented SUBTOPIC rows; Quick items in a separate flat section below. Row = title, hierarchy shown by indent/connector, overdue badge when late, circular checkbox on the right. Sort overdue first, then due date, quick last. Completed rows dim 40% and sort to bottom without deletion (remain reachable, including under expanders). Caps/expanders (`Show all (N)`) active; `planned` counts all due incl. hidden. Empty state = “Add a topic” button + overdue secondary text if any.
- **Library:** Systems list root with search bar; counts `System · X topics · Y subtopics · Z quick` (omit zero terms); Quick items top-level entry; Archived row at bottom; drill-down Systems→Topics→Subtopics; search global across active+archived, tap opens detail; archived result badge; FAB context-prefilled. Parent hidden while active subtopics exist; parent searchable.
- **Add/Edit:** single screen: Title → System dropdown + inline “New system” → Kind → Parent (auto for SUBTOPIC; optional for QUICK) → Note → Save. `+ Add subtopic` button inside Topic detail pre-fills parent. Kind immutable. Delete guards per FK rules above (blocked while any referencing/child row exists, archived included; blocked message states counts).
- **Topic detail:** title, path, `Stage X/5`, `next in Nd`, repetitions, note, Linked quick items section (if any), last 10 history rows + total, checkbox top-right for Done, overflow-only: Snooze 1d / Snooze 3d / Reset to Stage 1 / Archive / Delete. Archived detail read-only + Unarchive. History rows absolute date (`Jan 12 · Stage 3 · Done|Reset`).
- **Stats (Tier C):** segmented Today / This Week / This Month (default Week); summary planned/done/% + bar; on-time %, avg lateness, overdue now, new started; Stage distribution S1–S5 with bars labeled `S1 +1d`, `S2 +4d`, `S3 +9d`, `S4 +18d`, `S5 +35d`; Per-system completion; Details expanded by default: 12-week heatmap, 7-day forecast (numeric total above each bar + `T+S / Q` breakdown in subtitle/tooltip), coverage 30d, 8-week trend, reset rate per stage with helper caption `% of reviews at that stage reset back to Stage 1 instead of advancing`; bottom “Export CSV”. No time invested.
- **Settings:** theme; export JSON + CSV (`systems.csv`, `topics.csv`, `reviews.csv`) via picker + share; import JSON replace with confirm (malformed → no change); notification permission status + red banner if denied; ColorOS battery guidance; Archived access; Clear all data (type DELETE); About. JSON includes daily_stats + settings.

## Notifications
- One silent digest daily at 06:00 (low importance, no sound). First launch: one-time skippable screen requesting POST_NOTIFICATIONS + ColorOS battery-optimization guidance.
- Digest: `3 topics due today · 1 overdue`; if 0 due but overdue>0: `2 overdue · nothing due today`; if 0 due 0 overdue: `Nothing due — read something new`, suppressed after 3 consecutive 0-due days until due/overdue exists. Never per-topic.
- Weekly export reminder Sunday 18:00 only if >=1 DONE row that week; deep-links to export sheet. No reminder on zero-progress weeks.
- `daily_stats`: on first open after midnight set planned/overdue_end/new_started; update done/new_started on actions and overdue_end on next open; undo reconciles per Product rules.
- ColorOS guidance: concise in-app steps + try OEM battery-settings intents with fallback to `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`; never assume a guaranteed Android 13 OEM API or exact alarm timing.

## Build phases (one per AI handoff)
1. **Scaffold + CI:** Gradle files, manifest, MainActivity, Theme.kt, `build.yml`; push produces `recall-debug.apk` artifact.
2. **Scheduler + tests:** `Ladder.kt` (constants + formula), `Scheduler.kt`, pure-JVM `SchedulerTest.kt`, grouped tests: (a) parameterized full progression R1→R2 +4, R2→R3 +9, R3→R4 +18, R4→R5 +35, R5→R5 +35; (b) create + RESET → rung 1, +1; (c) snooze 1d/3d → today+1/+3, rung unchanged; (d) overdue cap 5; (e) planned counts all incl. hidden quick; (f) archive hides from due; (g) parent hidden/resumes by active subtopics; (h) new-started first-row rule; (i) day boundary via LocalDate.
3. **Data layer:** `Entities.kt`, `Dao.kt`, `AppDatabase.kt`, `Repository.kt`; FKs RESTRICT/CASCADE, indices, transactions.
4. **App shell:** `Nav.kt`; 3 tabs + gear Settings; theme switching; rotation.
5. **Today screen:** `TodayScreen.kt`, `TodayViewModel.kt`, `DueRow.kt`, `UndoSnackbar.kt`; header, unboxed tree layout with system headers + connector guides/indent, separate Quick section, caps/expanders, right-side circular checkbox + dim/sort-to-bottom + undo, long-press menu (`Reset to Stage 1`), empty state.
6. **Library:** `LibraryScreen.kt`, `LibraryViewModel.kt`; counts, drill-down, search, archived, Quick entry, FAB.
7. **Add/Edit:** `AddEditScreen.kt`; inline new system, kind/parent rules, note, delete guards (archived children included).
8. **Topic detail:** `TopicDetailScreen.kt`, `TopicDetailViewModel.kt`; metadata (`Stage X/5`), linked quick, history (`Stage` label), add subtopic, overflow actions (`Reset to Stage 1`), archive/unarchive, delete.
9. **Notifications:** `DigestWorker.kt`; permission + ColorOS screen; silent channel; silence rule; settings banner.
10. **Export/Import + Settings:** `ExportImport.kt`, `SettingsScreen.kt`, `SettingsViewModel.kt`; JSON+CSV, picker/share, replace import, clear data; `ExportReminderWorker.kt`.
11. **Stats data:** daily_stats snapshot writer on open/actions; overdue_end update; query helpers; undo reconciliation.
12. **Stats UI:** `StatsScreen.kt`, `StatsViewModel.kt`, `Charts.kt`; all Tier C cards/charts with Stage labels (`S1 +1d`…), forecast totals + `T+S / Q` breakdown, reset-rate caption, segmented ranges, CSV button.
13. **Optional deferred:** global ladder editor in Settings (validated 2–10 strictly increasing rungs; updates `Ladder.kt` constants and `settings.ladder_days` together; non-retroactive; clamp rung; import/export; tests). Not v1.

Each phase must compile and be independently verifiable; do not add features not listed above.