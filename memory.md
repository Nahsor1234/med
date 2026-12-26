# memory.md: shared memory for all AIs working on this repo

## Rules (for every AI)
- Before work: git pull, then read memory.md.
- Before editing: write your task and files under "Open tasks". Don't edit files another AI has claimed; ask me.
- Update memory.md as you work, not only at the end: after each change, decision, error or test result.
- Commit memory.md together with the related code. Before pushing, pull with rebase. Never force push. Keep other AIs' notes when fixing conflicts.
- Keep it short. Condense old log entries.
- The repo is public: never put API keys, tokens or personal details in it.
- Say clearly what was tested and what was not.
- Use simple English with me. For new features, first tell me what you understood and wait for my approval.

("me" / "I" = the repo owner.)

## Goal and requirements
- CloudStream (Android, app v4.9.1) search returned loosely matching titles.
- Wanted: strict results, one card per title, with sources from the other installed extensions.
- Prefer Hindi audio.
- The extension is now named **Blood** (before v9: "Strict Search").

## How it works
1. Search: titles come from Cinemeta and Kitsu (title data only, no video). Only whole-word matches are kept.
2. If the databases find nothing, installed providers are searched directly and results are merged by title and year.
3. Home page (v9): 7 rows from Cinemeta and Kitsu.
4. Play: installed providers are searched for that title/episode. Preferred language sources go out first.
5. `ai: ...` search: the AI suggests titles; only titles found in the databases are shown.

## Features
- Source language: Hindi, English, Tamil, Telugu, Japanese ("only" / "first") or none. Default "Hindi only".
  "Only" hides other languages if Hindi is found. See "Known issues".
- Provider on/off. Providers at once: 5/10/15/20 (default 10). Backup search wait: 3/5/8/15 s (default 5).
- Season names such as "High School DxD New".
- AI search: Gemini, OpenAI, Claude, OpenRouter, Groq, custom (https only). Streamed reply and thinking,
  thinking level (Default/Off/Low/Medium/High) per model, "your taste" text. Key stored only on the phone.
  The system prompt is built in (AiText.kt); it is shown in detailed logs.
- Video colour filters with sliders and before/after sample (unofficial: paints the player's TextureView).
- Live logs: filters, find, detailed mode, copy, save to Downloads (Android 10+), previous run kept.
- Crimson theme. "Search screen" button makes Blood the only selected search provider (and restores).

## Files
Code is in `Blood/src/main/kotlin/com/example/`.

| File | What it does |
|---|---|
| Blood.kt | Plugin entry, home page, search, AI search, title page, episode merge, source loading |
| Ui.kt | All settings and log screens. Holds `VERSION` |
| Database.kt | Cinemeta and Kitsu: search, home rows, details, AI title lookup |
| Finder.kt | Finds a database title/episode on one provider (10 min page cache) |
| Titles.kt | Pure logic: normalize, clean titles, detect language, merge episodes, season names |
| Collector.kt | Which sources reach the player and when (max 15 per provider) |
| Store.kt | Saved settings, saved provider pages per card, one-time copy of old Strict Search settings |
| Ai.kt | AI network calls: models list, streaming, thinking levels |
| AiText.kt | AI provider list, system prompt, reply parsing |
| VideoFilter.kt | Applies the colour filter to video views |
| ColorMath.kt | Filter presets and colour matrix |
| Preview.kt | Sample picture and compare slider |
| BloodLog.kt | Log storage (memory + file), hides API keys |
| LogText.kt | Log levels and filters |

Other: `Blood/build.gradle.kts` (version, description), `build.gradle.kts` + `settings.gradle.kts`
(shared build setup; every folder with a build.gradle.kts is a module), `repo.json` (repo entry point),
`.github/workflows/build.yml` (CI), `README.md`.

## Build, test, release
- CI (GitHub Actions) runs `./gradlew make makePluginsJson` with Java 17.
- A pull request to main only builds. A push to main builds and publishes `Blood-<sha>.cs3` and
  `plugins.json` to the `builds` branch. CI force-pushes `builds`; AIs never touch that branch.
- A push that changes only root `*.md` or `*.zip` files does not build.
- Release: raise `version` in `Blood/build.gradle.kts` AND `VERSION` in `Ui.kt` (must match).
- Install URL: https://raw.githubusercontent.com/Nahsor1234/med/main/repo.json
- There are no automated tests. Testing = CI build + manual test on the phone.

## Current status (checked 2026-12-26)
- Version **9**. main = `c35b8c8`. CI passed. Published: `Blood-c35b8c8.cs3`.
- Owner confirmed **v5** works on the phone.
- **v6 to v9: build only, except: owner reports the video colour filter does not work** (version not stated).
- No real AI provider call has been tested.

## Known issues / to check on the phone (from reading code, not tested)
- "Hindi only" is not fully strict: if no Hindi source arrives in the first 8 s, other languages are
  shown, and Hindi found later is added too (`Collector.kt`, timer in `Blood.kt`).
- v9 has a new plugin name, so an old "Strict Search" install may stay next to Blood. Blood ignores it
  as a provider. Old bookmarks and watch history may not carry over (name and URL changed).

## Decisions and why
- Titles from databases: clean, strict list with one card per title; videos still come from providers.
- Exact name match per season: so "DxD New" is not taken for "DxD".
- New .cs3 file name per build: a cached old file must not meet a new checksum.
- AI titles are checked against the databases: made-up titles are not shown.
- API key only in request headers, no redirects, hidden in logs: the key must not leak.
- Video filter is unofficial: errors are caught so it cannot crash the app.

## Problems and fixes
- CI failed (old Android tools package): request only platform-tools, upgrade Gradle/AGP/Kotlin (`b71c3dd`).
- Some providers missed: use the paged search API (`b71c3dd`).
- Stale cached builds: unique file name per build (`9e5023e`).
- v5 build failed (Collector type argument): fixed in `861d516`.

## Open tasks
| Task | AI | Files | Status |
|---|---|---|---|
| Create memory.md | Claude (Sonnet 5.6) | memory.md | Done |
| Phone test of v9 (includes v6 to v8 changes) | owner | none | Open |

Next: **v10** (Claude, Sonnet 5.6). Plan sent 2026-12-26, **owner said start coding (2026-12-26). IN PROGRESS on branch `v10`.**
Claimed by Claude: all files in `Blood/`. Also: remove leftover "Strict Search" entry. No code files claimed yet.
1. Settings: one card per section, rows split by lines (owner sent a mockup).
2. More useful top box.  3. Grey theme with red only as accent.
4. "Source language" becomes "Filters" (language, quality, more).
5. Fix video colour filter (owner: still not working; need the log).
6. Thinking level per AI use (search, home).
7. CHANGED: do not rewrite the system prompt. Let users add their own prompt text (added to the built-in one;
   reply format and the minors safety rule stay).
8. User-made home topics filled by AI; other rows must not wait for AI.
9. AI requests in parallel.  10. Loading placeholder for AI rows.  11. Blood on top of search.

Test 2026-12-26 (v9, owner's log, filter Black & white): no "VIDEO filter on/applied" line and no filter error,
so no video view was logged as painted. Cause not proven (the log ends during source loading).
Also: `LogText.kt` "Video" tab matches "VIDEO" only, so "Video filter ERROR" lines are hidden there.
The old "Strict Search" plugin is still installed next to Blood.

App facts (CloudStream v4.9.1 source):
- Home waits for ALL rows of a provider before showing any; one AI row would delay the whole page.
- Grouped search view puts pinned providers on top (`DataStoreHelper.pinnedProviders`).
- Player layouts use `texture_view`, so the filter targets the right view type.

## Change log
| Date | AI | Ver | Commit | Change |
|---|---|---|---|---|
| 2026-12-26 | Claude | 1-5 | `4894133`..`861d516` | First build, logs, merged cards, language preference, settings, database search |
| 2026-12-26 | Claude | 6 | `ddd551b` | AI search, colour filters, season names, providers at once, new settings |
| 2026-12-26 | Claude | 7 | `bd849ba` | Live logs, streamed AI reply, filter preview, teal theme |
| 2026-12-26 | not recorded | 8 | `a256610` (PR #1) | Bigger and detailed logs, raw AI stream, filter previews, indigo theme |
| 2026-12-26 | not recorded | 9 | `e3a60d9` (PR #2) | Renamed to Blood, home page, thinking levels, readable AI stream, filter recheck, crimson theme, PR build check |
| 2026-12-26 | Claude (Sonnet 5.6) | 9 | this commit | Added memory.md (no code change) |
