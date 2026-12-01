# Wiring Ben Browser into your Fenix fork

This guide adds the two Ben folders to a fork of Firefox for Android (Fenix)
and connects them. Fenix moves around between releases, so each step says
what to look for, with a `grep` to find it, rather than a line number.

Work through it with Claude Code on your own computer, with Android Studio
installed, so it can build and run the app after each step.

## 0. Get Fenix building first

1. Fork and clone Firefox (Fenix lives in it):
   `git clone https://github.com/<you>/firefox.git` (fork of `mozilla-firefox/firefox`).
2. Follow Mozilla's "Build Firefox for Android" guide and use an
   **artifact build** (`ac_add_options --enable-artifact-builds`), so Gecko
   is downloaded prebuilt instead of compiled.
3. Open `mobile/android/fenix` in Android Studio and run the `debug` build
   on a phone or emulator. Don't change anything until this works.

## 1. Add the Ben folders

Copy `ben-core/` and `ben-android/` into `mobile/android/fenix/`, next to `app/`.

In `mobile/android/fenix/settings.gradle`, under `include ':app'`:

```groovy
include ':ben-android'
```

In `mobile/android/fenix/app/build.gradle`, in `dependencies { }`:

```groovy
implementation project(':ben-android')
```

Sync Gradle and build. Fix any compile errors first (see "Known gaps" at the end).

## 2. Create Ben at startup

File: `FenixApplication.kt` (`grep -rn "class FenixApplication" app/src/main`).
In `onCreate`, before anything uses the BrowserStore:

```kotlin
val ben = BenComponents.init(this) { components.core.store }
```

## 3. Put Ben's middleware in the BrowserStore

File: `Core.kt` (`grep -rn "BrowserStore(" app/src/main/java/org/mozilla/fenix/components/Core.kt`).
Find the `middleware = listOf(...)` passed to `BrowserStore` and add:

```kotlin
BenComponents.get().middleware,
```

Then, right after the store is created, call `BenComponents.get().onBrowserStoreReady()`.
The middleware keeps every tab's space, pin state and folder in step with
Fenix, and gives tabs in a container space the right cookie jar.

## 4. Replace the tab tray with Ben's drawer

Fenix's tab tray: `grep -rln "TabsTrayFragment\|TabManagerFragment" app/src/main`.
Keep the fragment, but make its view a `ComposeView` showing:

```kotlin
BenTabDrawerHost(
    store = BenComponents.get().store,
    onOpenTab = { id -> requireComponents.useCases.tabsUseCases.selectTab(id); dismiss() },
    onNewTab = { /* open Fenix's address bar, as the tray's "+" did */ },
    onShareTab = { tab -> /* Fenix's share sheet for tab.url */ },
)
```

Point the toolbar's tab-counter button at this fragment, as before.

## 5. Show Glance and split view over the page

File: `BrowserFragment.kt` / `BaseBrowserFragment.kt`.

- **Glance:** add a `ComposeView` on top of the engine view (same parent,
  full size) showing `BenBrowserOverlay(ben.store, store, engine)`. It shows
  nothing unless a Glance is open.
- **Split view:** observe `ben.store`. When the selected tab is in a split
  (`state.splitFor(selectedTabId)`), hide Fenix's engine view and show
  `SplitViewLayout(split, selectedTabId, store, engine, ben.store::dispatch, onFocus = { selectTab(it) })`
  in its place. Show the normal engine view again when the split ends.
  A page can be attached to only one engine view at a time, so call
  `engineView.release()` on Fenix's view before showing the split, and let
  Fenix render the selected tab again afterwards.
- **Empty spaces:** when you switch to a space with no tabs, Ben's
  `selectedTabId` becomes null but Fenix still shows the last tab. In that
  case show Fenix's home screen (or open the address bar) instead of the old page.

## 6. Add "Glance" to the long-press link menu

In `BaseBrowserFragment`, find where `ContextMenuCandidate` lists are built
(`grep -rn "ContextMenuCandidate" app/src/main`) and put this first:

```kotlin
GlanceContextMenu.candidate(BenComponents.get().store, getString(R.string.ben_glance))
```

## 7. Add the command palette to the address bar

Find the awesome bar's provider list (`grep -rn "SuggestionProvider" app/src/main/java/org/mozilla/fenix/search`)
and add:

```kotlin
PaletteSuggestionProvider(BenComponents.get(), onUiCommand = { cmd -> /* map UiCommand to Fenix actions */ })
```

Type `>` in the address bar to see the actions. Map each `UiCommand` to the
Fenix feature that already does it (reload, find in page, settings, share,
private tab, and so on).

## 8. Messages and Undo

Collect `BenComponents.get().effects.uiEvents` in the browser fragment:

- `BenUiEvent.Message` → a Fenix snackbar with `message.text(context)`. When
  `message.hasUndo`, add an Undo action that dispatches `BenAction.UndoClear`.
- `BenUiEvent.OpenAddressBar` → open Fenix's address bar (this is how a new
  tab opens the address bar, as in Zen).

## 9. Boosts, live folders, Little Ben, compact mode

In `FenixApplication.onCreate`, once the engine exists:

```kotlin
BoostsFeature(components.core.engine, components.core.store, ben.boosts) { ben.store.state.settings.hideSubscriptionBanners }.install()
LiveFolderWorker.schedule(this)
LittleBen.configure(
    engine = components.core.engine,
    openInMainBrowser = { ctx, url -> /* start HomeActivity with ACTION_VIEW url */ },
    searchUrl = { q -> /* Fenix's default search engine URL for q */ },
)
```

Compact mode: create `CompactModeController(ben.store) { on -> /* set Fenix's dynamic (hide-on-scroll) toolbar setting and re-apply the toolbar behavior */ }`
and call `start()`. Search Fenix's settings for the dynamic toolbar option
(`grep -rn "dynamic_toolbar\|DynamicToolbar" app/src/main`).

## 10. Ad blocking

Ben blocks ads in two layers, on by default (Settings, Ad Blocking: Standard).

1. **Firefox's ad list.** Fenix's tracking protection blocks trackers but not
   ads. Find Fenix's policy factory (`grep -rn "class TrackingProtectionPolicyFactory" app/src/main`)
   and, unless the user picked Fenix's "Custom" protection, return
   `AdBlockFeature.policyFor(ben.store.state.settings.adBlocking)`. If they did
   pick Custom, keep their choices and add `TrackingCategory.AD` when Ben's ad
   blocking is on.
2. **uBlock Origin.** In `FenixApplication.onCreate`, after the add-on manager exists:

   ```kotlin
   AdBlockFeature(this, components.core.engine, components.addonManager, ben.store) {
       components.useCases.settingsUseCases.updateTrackingProtection(
           components.core.trackingProtectionPolicyFactory.createTrackingProtectionPolicy(),
       )
   }.start()
   ```

   On first launch it installs uBlock Origin from addons.mozilla.org. Because
   it goes through Fenix's AddonManager, it shows in the Add-ons screen and
   Fenix keeps it updated. If the install fails (offline), it retries at the next
   launch, up to 5 times. If the user removes or disables uBlock Origin, Ben
   leaves it alone until they turn ad blocking off and on again in Ben's settings.

Check `settingsUseCases.updateTrackingProtection` and the factory method names
in your Fenix version; they are the usual way Fenix re-applies protection.

**Test it on a phone:** open a few ad-heavy news sites and an ad-block test
page with Standard on, then with Off, and compare. uBlock Origin's toolbar
menu shows how many requests it blocked on each page.

**Subscription banners:** pass the setting to Boosts so its page script can
hide nag bars and newsletter pop-ups:
`BoostsFeature(engine, store, ben.boosts) { ben.store.state.settings.hideSubscriptionBanners }.install()`,
and call `boostsFeature.refresh()` when the setting changes. It never hides
full-page paywalls, unblurs text or unlocks scrolling.

**License note:** uBlock Origin is GPL-3.0. Ben downloads it from Mozilla's add-on
site at runtime instead of bundling it, so the app itself stays MPL-2.0.

## 11. Settings and import

Add a "Ben" entry to Fenix's settings screen that opens a Compose screen with
`BenSettingsScreen(...)`, and an "Import from Zen" entry showing
`ImportFromZenScreen(ben.store::dispatch, onClose)`.

## 12. Save on exit

In `HomeActivity.onStop()`, call `BenComponents.get().flush()`.

## 13. Branding

- Change `applicationId` and the app name to Ben Browser
  (`grep -rn "applicationId\|app_name" app/build.gradle app/src/main/res/values/strings.xml`).
- Replace the launcher icons.
- Rename the `com.benbrowser` package if you pick a package ID based on a domain you own.
- Turn off Mozilla's telemetry upload in your build.

## Known gaps

- **Not compiled yet:** `ben-android` was written against Android Components'
  current source but not compiled here (no Android SDK). Expect small fixes on
  the first build: imports, Compose API names, a changed signature.
- **ben-core is tested:** 42 tests pass (`cd ben-core && gradle test`, or
  inside Fenix `./gradlew :ben-android:testDebugUnitTest`).
- **Not built yet:** share links (needs a server), the Library screen
  (Fenix's own history and downloads still work), media cards in the drawer,
  onboarding, the download animation, and tablet multi-window.
- **GitHub live folders** need a GitHub OAuth app for sign-in; until then they
  work for public data and hit GitHub's anonymous rate limit.
