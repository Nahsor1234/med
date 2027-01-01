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
6. Subtitles come from the providers and are passed to the player unchanged (no filtering or sorting).
   CloudStream's own online subtitle search is separate.

## Features
- Source language: Hindi, English, Tamil, Telugu, Japanese ("only" / "first") or none. Default "Hindi only".
  "Only" hides other languages if Hindi is found. See "Known issues".
- Provider on/off. Providers at once: 5/10/15/20 (default 10). Backup search wait: 3/5/8/15 s (default 5).
- Season names such as "High School DxD New".
- AI search: Gemini, OpenAI, Claude, OpenRouter, Groq, custom (https only). Streamed reply and thinking,
  thinking level (Default/Off/Low/Medium/High) per model, "your taste" text. Key stored only on the phone.
  The system prompt is the owner's text (AiText.kt); it is shown in detailed logs. `[]` means no match.
- Video filters: locked presets, sliders for your own, saved filters (max 20). Gamma, shadows, highlights, sharpness need
  Android 13+ (shader). While on, the player moves from SurfaceView to TextureView (unofficial).
- Sound filters (v20): Android audio effects, presets, own sliders, saved (max 20). Not real Dolby. Settings have an equaliser graph and a 20 s test loop
  ("Play sample"), with "Hold for original".
- Ask AI for either filter: uses the set-up AI and saves the result; also copy prompt and paste reply.
- "Filter" button in the player (Colour / Sound). Preview picture: `preview.jpg` from the repo, or a
  random anime picture until "Default" is tapped.
- Backup/restore of settings. API keys are never in a backup.
- Watch history for "Recommended for you": off by default; only up to 15 titles.
- Source names on two lines with language flags. Next episode prefers the same source.
- Source filters: language, minimum quality, hide camera copies, hide torrents, links per provider.
- Blood pinned on top of grouped search results (on/off). Thinking level separate for search and Home.
- Live logs: filters, find, detailed mode, copy, save to Downloads (Android 10+), previous run kept.
- Settings: four tabs (Search, Home, Playback, More), grey with red accent. "Only Blood" makes it the
  only selected search provider.

## Files
Code is in `Blood/src/main/kotlin/com/example/`.

| File | What it does |
|---|---|
| Blood.kt | Plugin entry, home page, search, AI search, title page, episode merge, source loading |
| Ui.kt | Tabs, other settings pages and logs. Holds `VERSION` |
| FilterUi.kt | Video filter screen |
| HomeUi.kt | Home tab |
| Extensions.kt | Find and install extensions from added repositories |
| SoundMath.kt, SoundFilter.kt, SoundUi.kt | Sound presets, audio effects, sound filter page |
| Backup.kt | Backup and restore |
| SampleLoop.kt | Test loop and voice decoding; `voice.mp3` in the repo root |
| Sliders.kt, SoundPreview.kt | Adjust page cards; sound sample and curve |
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
`.github/workflows/build.yml` (CI), `README.md`, `preview.jpg` (filter preview, downloaded by the app).
`gradlew.bat` was removed (Windows only).

## Build, test, release
- CI (GitHub Actions) runs `./gradlew make makePluginsJson` with Java 17.
- A pull request to main only builds. A push to main builds and publishes `Blood-<sha>.cs3` and
  `plugins.json` to the `builds` branch. CI force-pushes `builds`; AIs never touch that branch.
  It keeps the last 10 `.cs3` files (`builds.txt`), so a stale list on a phone does not get a 404.
- A push that changes only root `*.md` or `*.zip` files does not build.
- Release: raise `version` in `Blood/build.gradle.kts` AND `VERSION` in `Ui.kt` (must match).
- Install URL: https://raw.githubusercontent.com/Nahsor1234/med/main/repo.json
- CI also runs unit tests (`Blood/src/test/`, pure logic only). The rest needs a manual test on the phone.

## Current status (2026-12-29)
- Version **23** is merged and published (build `70c0c31`).
- The owner reports that **all features and functions work perfectly** on the phone.
- Nothing is in progress. Wait for the owner's next request.

## Known limits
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
- CI failed (old Android tools): request only platform-tools, upgrade Gradle/AGP/Kotlin.
- Digest error on update: a stale list asked for a deleted .cs3 (404). CI keeps 10 builds; reopening
  CloudStream reloads the list.
- To change the preview picture, also change its saved file name in `FilterUi.kt`, or phones keep the old one.

## Open tasks
- v27 UI redesign (branch `ui-redesign` → `builds-test`, not merged): dark navy-slate glassmorphic / aurora-gradient UI keeping Blood's red accents (`#D32F3C` / `#FF7B84`). Updated `Widgets.kt` (`AuroraPanelDrawable`, `glassPanel`, `pillBadge`, `outlined`, `ripple`, optional API 31+ blur behind), `Ui.kt` (brand/version header pills, hero split headline + outlined status badges + inset summary box + rounded health bar, floating bottom tab dock, polished provider/log screens, `VERSION = 27`), `SoundUi.kt`, `FilterUi.kt`, `Sliders.kt`, `SoundPreview.kt`, `HomeUi.kt`, `Extensions.kt`, `PlayerButton.kt`, `SearchHint.kt`, and `Blood/build.gradle.kts` (`version = 27`). CI test channel configured in `.github/workflows/build.yml` + `repo-test.json`. Phone test pending.
- v26 (branch `v26`, approved, PR #20; CI build passed, phone test pending, not merged): faster work inside a provider (Finder.kt, Blood.kt),
  old fallback search stops on a new query, start numbers and "No broken" (Ui.kt, Store.kt, Order.kt),
  Working/Failed also updates on play. "Fastest" button left out for now (owner).
- v24 merged (PR #18): delete/restore built-in presets, Find extensions redesign. Owner saw that the MegaRepo
  help opened off screen.
- v25 (PR #19; CI tests and build passed; owner phone test pending): "Blood is searching" label and scroll to top
  after Blood's search unless the user scrolled (`SearchHint.kt`, uses CloudStream id `search_master_recycler`);
  help in a popup; new description. `language` stays "en": CloudStream filters extensions by that field.

Ideas offered, **not approved** (explain and wait first): strict "Hindi only", remember source after
restart, sleep timer, filter per title. The owner said more features would not make a large difference.

Facts from CloudStream v4.9.1 source:
- The player uses a SurfaceView (`texture_view` in the layouts is on the wrong tag). Why the old filter failed.
- Home waits for ALL rows of a provider before showing any.
- Grouped search view puts pinned providers on top (last entry of `pinnedProviders` first).
- Next-episode links are preloaded by the app at 80%. The owner dropped the early-search idea.
- Owner decision: the system prompt is the owner's text. The safety rule stays; adult titles are allowed.

## Change log
| Date | Ver | Change |
|---|---|---|
| 2026-12-26 | 1-10 | First build to Blood: database search, merged cards, AI search, logs, colour filter, Home |
| 2026-12-26/27 | 11-17 | Custom filters, Ask AI, player button, Home rows, same source, source labels, preview picture, CI keeps 10 builds |
| 2026-12-27 | 18 | Speed and cleanup, first unit tests |
| 2026-12-27 | 19 | UI and navigation redesign |
| 2026-12-27 | 20 | Sound filter, backup/restore, filter page changes, random preview |
| 2026-12-27 | 21 | Find extensions (installs from added repos, asks first), model search, five equaliser bands, echo type, volume evening, more presets, bigger preview, Sources header |
| 2026-12-27 | 21 | Cleanup: removed `gradlew.bat`, wrote README. Project closed |
| 2026-12-28 | 22 | Owner asked: stronger sound presets, clearer Adjust pages, sound preview in settings, no "Make a new one" button |
| 2026-12-28 | 23 | Sound preview plays the owner-approved 20 s test loop; spoken line is `voice.mp3` (neural voice, LJSpeech model, public domain) |
