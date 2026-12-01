# Ben Browser

A Zen-style browser for Android, built as a fork of Firefox for Android
(Fenix). Ben adds Zen's way of organizing tabs to Firefox's engine, add-ons
and sync.

## Get the app

Every push to `main` builds Ben in the cloud (GitHub Actions), tests that it
opens on an Android emulator, and publishes it as a new
[release](../../releases/latest) named after its version (for example
`149.0a1-ben.12`). The 5 newest builds are kept.

**With Obtainium (recommended):** in Obtainium, tap **Add App**, paste
`https://github.com/benjbacia/Ben`, and tap **Add**. Obtainium installs Ben
and offers each new build as an update.

**By hand:** open the [latest release](../../releases/latest) on your phone,
download `Ben-arm64.apk` and install it.

Updates install over the previous build only when builds are signed with
Ben's fixed key (the `BEN_KEYSTORE_B64` and `BEN_KEYSTORE_PASSWORD`
repository secrets). Without them, uninstall the old build first.

**Current milestone (2):** Ben runs inside Firefox for Android. The app is
called Ben; the tab button opens Ben's drawer (spaces, Essentials, pinned tabs,
folders); long-press a link for Glance; type `>` in the address bar for
commands; ad blocking, Boosts and subscription-banner hiding are on. Ben
Settings is in the space menu (the ⋮ next to the space name in the drawer).
Not wired yet: split view on the page, compact mode, Little Ben's tile setup
guide, and favicons in the drawer.

## How the build works

`fenix-integration/apply.py` adds Ben to a checkout of Firefox's source and
`.github/workflows/build.yml` builds it with Mozilla's prebuilt engine.

## What's here

| Folder | What it is | State |
| --- | --- | --- |
| `ben-core/` | Plain Kotlin: data model, state engine, Zen importer, ad blocking rules, themes, Boosts, live folders, command palette, shortcuts | Compiles; 42 tests pass |
| `ben-android/` | Android: Fenix hooks, saving to disk, Compose screens, Boosts extension, background refresh, Little Ben | Written, not yet compiled against Android |

## Features

| Zen feature | Ben | Where |
| --- | --- | --- |
| Spaces (swipe, icon, gradient theme, own cookie jar) | Yes | `BenReducer`, `TabDrawer`, `SpaceEditorDialog` |
| Essentials (12 max, per space or shared) | Yes | `BenReducer`, `TabDrawer` |
| Pinned tabs (unload on close, back to pinned page) | Yes | `BenReducer` |
| Tab renaming | Yes | `BenAction.RenameTab` |
| Folders (nested, up to 5 levels) | Yes | `BenReducer`, `Selectors.pinnedTree` |
| Clear unpinned tabs, with Undo | Yes | `BenAction.ClearSpace` / `UndoClear` |
| Glance (link preview, expand, split) | Yes | `GlanceSheet`, `GlanceContextMenu` |
| Split view (2 panes on phones, up to 4 on tablets) | Yes | `SplitViewLayout` |
| Command palette (">" in the address bar), learns your picks | Yes | `CommandPalette`, `PaletteSuggestionProvider` |
| Space routing (links from a site open in a chosen space) | Yes | `SpaceRouter`, `BenMiddleware` |
| Compact mode | Yes, via Fenix's hide-on-scroll toolbar | `CompactModeController` |
| Ad blocking (Firefox's ad list + uBlock Origin, on by default) | Yes, new in Ben | `AdBlock.kt`, `AdBlockFeature` |
| Hide subscription banners (nag bars, article counters, newsletter pop-ups; not full paywalls) | Yes, new in Ben | `banners.js` |
| Boosts (colors, dark mode, fonts, Zap, custom CSS, export) | Yes | `Boosts.kt`, `BoostsFeature`, `content.js` |
| Mods | As theme packs (gradient, radius, density, page CSS) | `ThemePacks.kt` |
| Live folders (RSS/Atom, GitHub PRs and issues) | Yes | `LiveFolders.kt`, `LiveFolderWorker` |
| Little Zen | Little Ben: floating window, Quick Settings tile, share target | `LittleBenActivity` |
| Keyboard shortcuts | Yes, for physical keyboards | `Shortcuts.kt` |
| Import from Zen desktop | Yes, from `zen-sessions.jsonlz4` | `ZenImporter`, `ImportFromZenScreen` |
| Settings | Yes | `BenSettingsScreen` |
| Share links, Library, media cards, onboarding | Not yet | |
| Sync with Zen desktop | Not planned (one-time import instead) | |

## How it fits into Fenix

Fenix's `BrowserStore` stays in charge of tabs. Ben keeps its own state next to
it: which space each tab is in, pinned or Essential, folder, pinned URL, custom
title. `BenMiddleware` watches Fenix's store and keeps the two in step.
`BenReducer` is a pure function (state + action → new state + effects), and
`FenixEffectHandler` carries out the effects in Fenix (open, close, unload,
select tabs).

Ben saves its state to `files/ben/ben-session.json` with a rolling backup, the
way Zen saves `zen-sessions.jsonlz4`.

## Running the core tests

```
cd ben-core
gradle test
```

The cloud build also runs them.

## License

MPL-2.0, like Firefox and Zen. Ben is not affiliated with Zen or Mozilla.
