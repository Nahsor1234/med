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
3. Home page: ready-made rows from Cinemeta and Kitsu, plus up to 8 AI rows. All rows can be added, removed
   and reordered. Home never waits
   for the AI: saved picks show, new ones are fetched in the background, at most once a day.
4. Play: installed providers are searched for that title/episode. Preferred language sources go out first.
5. `ai: ...` search: the AI suggests titles; only titles found in the databases are shown.

## Features
- Source language: Hindi, English, Tamil, Telugu, Japanese ("only" / "first") or none. Default "Hindi only".
  "Only" hides other languages if Hindi is found. See "Known issues".
- Provider on/off. Providers at once: 5/10/15/20 (default 10). Backup search wait: 3/5/8/15 s (default 5).
- Season names such as "High School DxD New".
- AI search: Gemini, OpenAI, Claude, OpenRouter, Groq, custom (https only). Streamed reply and thinking,
  thinking level (Default/Off/Low/Medium/High) per model, "your taste" text. Key stored only on the phone.
  The system prompt is the owner's text (AiText.kt); it is shown in detailed logs. `[]` means no match.
- Video filters: presets, sliders, saved filters (max 20). Gamma, shadows, highlights, sharpness need
  Android 13+ (shader). While on, the player moves from SurfaceView to TextureView (unofficial).
- Ask AI for a filter: uses the set-up AI and saves the result; else copy prompt and paste reply.
- "Filter" button in the player. Preview picture: `preview.jpg` in the repo, downloaded once.
- Watch history for "Recommended for you": off by default; only up to 15 titles.
- Source names on two lines with language flags. Next episode prefers the same source.
- Source filters: language, minimum quality, hide camera copies, hide torrents, links per provider.
- Blood pinned on top of grouped search results (on/off). Thinking level separate for search and Home.
- Live logs: filters, find, detailed mode, copy, save to Downloads (Android 10+), previous run kept.
- Grey theme with red accent, grouped settings. "Search screen" button makes Blood the only selected search provider (and restores).

## Files
Code is in `Blood/src/main/kotlin/com/example/`.

| File | What it does |
|---|---|
| Blood.kt | Plugin entry, home page, search, AI search, title page, episode merge, source loading |
| Ui.kt | Main menu, other settings and log screens. Holds `VERSION` |
| FilterUi.kt | Video filter screen |
| HomeUi.kt | Home rows screen |
| HomeRows.kt | Ready-made rows, watch history for AI |
| Looks.kt | Saved filters, shader, Ask AI prompt and reply reading |
| SameSource.kt | Keeps the next episode on the same source |
| PlayerButton.kt | Filter button and panel in the player |
| Database.kt | Cinemeta and Kitsu: search, home rows, details, AI title lookup |
| Finder.kt | Finds a database title/episode on one provider (10 min page cache) |
| Titles.kt | Pure logic: normalize, clean titles, detect language, merge episodes, season names, removing doubles |
| Json.kt | Small JSON helper |
| Collector.kt | Which sources reach the player and when (max 15 per provider) |
| Store.kt | Saved settings, saved provider pages per card, one-time copy of old Strict Search settings |
| Ai.kt | AI network calls: models list, streaming, thinking levels |
| AiText.kt | AI provider list, system prompt, reply parsing |
| VideoFilter.kt | Applies the colour filter to the player |
| Recommend.kt | AI suggestions for search and Home topics |
| Widgets.kt | Theme colours, cards, rows, icons |
| ColorMath.kt | Filter presets and colour matrix |
| Preview.kt | Preview picture and compare slider |
| BloodLog.kt | Log storage (memory + file), hides API keys |
| LogText.kt | Log levels and filters |

Other: `Blood/build.gradle.kts` (version, description), `build.gradle.kts` + `settings.gradle.kts`
(shared build setup; every folder with a build.gradle.kts is a module), `repo.json` (repo entry point),
`.github/workflows/build.yml` (CI), `README.md`.

## Build, test, release
- CI (GitHub Actions) runs `./gradlew make makePluginsJson` with Java 17.
- A pull request to main only builds. A push to main builds and publishes `Blood-<sha>.cs3` and
  `plugins.json` to the `builds` branch. CI force-pushes `builds`; AIs never touch that branch.
  It keeps the last 10 `.cs3` files (`builds.txt`), so a stale list on a phone does not get a 404.
- A push that changes only root `*.md` or `*.zip` files does not build.
- Release: raise `version` in `Blood/build.gradle.kts` AND `VERSION` in `Ui.kt` (must match).
- Install URL: https://raw.githubusercontent.com/Nahsor1234/med/main/repo.json
- CI also runs unit tests (`Blood/src/test/`, pure logic only). The rest needs a manual test on the phone.

## Current status (checked 2026-12-27)
- Version **17** is merged and published. PR #11 (keep old builds) is merged.
- Owner's phone reports: v5 works; colour filter works; player Filter button seen; updating works again
  after the digest error.
- **No test report for:** same source, gamma/shadows/highlights/sharpness, Ask AI, watch history,
  two-line source names, v17 preview picture.
- No successful real AI call is confirmed. One failed with no titles (Nemotron); v12 added a retry.

## Known issues / to check on the phone (from reading code, not tested)
- "Hindi only" is not fully strict: if no Hindi source arrives in the first 8 s, other languages are
  shown, and Hindi found later is added too (`Collector.kt`, timer in `Blood.kt`).
- Old "Strict Search" bookmarks and watch history may not carry over to Blood (name and URL changed).
- v10 filter: HDR video may look different while a filter is on (TextureView).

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
- v14 publish build failed on `main` once; rerun passed. Cause not confirmed.
- Digest error on update: a stale list asked for a deleted .cs3 (404). CI now keeps 10 builds (PR #11).
  Reopen CloudStream to reload the list.
- To change the preview picture, also change its saved file name in `FilterUi.kt`, or phones keep the old one.

## Open tasks
| Task | AI | Files | Status |
|---|---|---|---|
| Phone test of the untested items above | owner | none | Open |
| v18 (owner approved audit items: tests, 1-9, 11; not 10) | Claude (Sonnet 5.6) | `Blood/`, `build.gradle.kts`, `.github/workflows/build.yml` | PR #12 open, not merged. Not tested on a phone |

Ideas offered to the owner, **not approved** (explain and wait first): strict "Hindi only"; backup/restore
settings; remember source after restart; automatic tests; skip failing providers for a while; save Home rows;
"not interested" list; backup AI model; "What's new" popup; better README.

Facts from CloudStream v4.9.1 source:
- The player uses a SurfaceView (`texture_view` in the layouts is on the wrong tag). Why the old filter failed.
- Home waits for ALL rows of a provider before showing any.
- Grouped search view puts pinned providers on top (last entry of `pinnedProviders` first).
- Next-episode links are preloaded by the app at 80%. The owner dropped the early-search idea.
- Owner decision: the system prompt is the owner's text. The safety rule stays; adult titles are allowed.

## Change log
| Date | AI | Ver | Commit | Change |
|---|---|---|---|---|
| 2026-12-26 | Claude | 1-5 | `4894133`..`861d516` | First build, logs, merged cards, language preference, settings, database search |
| 2026-12-26 | Claude | 6 | `ddd551b` | AI search, colour filters, season names, providers at once, new settings |
| 2026-12-26 | Claude | 7 | `bd849ba` | Live logs, streamed AI reply, filter preview, teal theme |
| 2026-12-26 | not recorded | 8 | `a256610` (PR #1) | Bigger and detailed logs, raw AI stream, filter previews, indigo theme |
| 2026-12-26 | not recorded | 9 | `e3a60d9` (PR #2) | Renamed to Blood, home page, thinking levels, readable AI stream, filter recheck, crimson theme, PR build check |
| 2026-12-26 | Claude (Sonnet 5.6) | 9 | this commit | Added memory.md (no code change) |
| 2026-12-26 | Claude (Sonnet 5.6) | 10 | this commit | Video filter fix, grey grouped UI, filters, AI Home topics, per-use thinking, pin, old name removed |
| 2026-12-26 | Claude (Sonnet 5.6) | 11 | PR #4 | Filters, saved filters, Ask AI, player button, preview, Home rows, watch history option |
| 2026-12-26 | Claude (Sonnet 5.6) | 12-14 | PR #5-#7 | AI retry; new prompt, same source; source labels, Ask AI, popups, gamma/shadows |
| 2026-12-26/27 | Claude (Sonnet 5.6) | 15-17 | PR #8-#10 | AI filters auto-save; preview picture now from the repo |
| 2026-12-27 | Claude (Sonnet 5.6) | 17 | PR #11 | CI keeps the last 10 builds (fixes repeated digest error) |
| 2026-12-27 | Claude (Sonnet 5.6) | 18 | `v18` | Speed and cleanup, same behaviour: regexes built once, lighter filter scans, one title write per search, expired pages dropped, log fixes, first tests. jsoup/jackson lines removed |
| 2026-12-27 | Claude (Sonnet 5.6) | 19 | `v19` | UI and navigation redesign (owner approved): four tabs, back arrow pages, switches, video filter sections. Same colours. Not tested on a phone |
| 2026-12-27 | Claude (Sonnet 5.6) | 20 | `v20` | Source rules inline on Playback, filter sections reworked, sound filter (Colour/Sound in player), backup/restore without API keys, random preview picture. Not tested on a phone |
