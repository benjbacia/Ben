#!/usr/bin/env python3
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.

"""Adds Ben Browser to a checkout of the Firefox source tree.

Usage: python3 fenix-integration/apply.py <path-to-firefox-checkout>

Each step edits Firefox's files by finding an exact anchor line. If Firefox
changes and an anchor is missing, the script stops with a clear message
instead of guessing, so the cloud build fails early and says where.

Steps are added one milestone at a time (see STEPS at the bottom).
"""

import shutil
import sys
from pathlib import Path

BEN = Path(__file__).resolve().parent.parent


class AnchorMissing(SystemExit):
    pass


def edit(path: Path, anchor: str, insert: str, *, after: bool = True, at_end: bool = False, marker: str) -> None:
    """Insert text next to [anchor], once.

    after=True: after the line where the anchor starts (or, with at_end, after the
    line where a multi-line anchor ends). after=False: before the anchor's first line.
    """
    text = path.read_text()
    if marker in text:
        print(f"  already applied: {path.name} ({marker})")
        return
    index = text.find(anchor)
    if index < 0:
        raise AnchorMissing(f"ERROR: anchor not found in {path}:\n    {anchor!r}\nFirefox changed; update fenix-integration/apply.py.")
    if text.find(anchor, index + 1) >= 0:
        raise AnchorMissing(f"ERROR: anchor is not unique in {path}:\n    {anchor!r}")
    ref = index + len(anchor) - 1 if at_end else index
    line_end = text.find("\n", ref)
    line_start = text.rfind("\n", 0, index) + 1
    if after:
        pos = len(text) if line_end < 0 else line_end + 1
    else:
        pos = line_start
    path.write_text(text[:pos] + insert + text[pos:])
    print(f"  patched {path}")


def replace(path: Path, old: str, new: str, *, marker: str) -> None:
    """Replace one exact, unique piece of text, once."""
    text = path.read_text()
    if marker in text:
        print(f"  already applied: {path.name} ({marker})")
        return
    count = text.count(old)
    if count != 1:
        raise AnchorMissing(f"ERROR: expected exactly one match in {path}, found {count}:\n    {old!r}\nFirefox changed; update fenix-integration/apply.py.")
    path.write_text(text.replace(old, new))
    print(f"  patched {path}")


def step_copy_modules(ff: Path) -> None:
    """Copy ben-android next to Fenix's app module, with ben-core's code merged in.

    ben-core stays a separate folder in Ben's repository (so it can be built and
    tested on its own), but inside Firefox it is compiled as part of ben-android:
    Firefox's Gradle setup does not pick up extra source folders.
    """
    target = ff / "mobile/android/fenix/ben-android"
    if target.exists():
        shutil.rmtree(target)
    shutil.copytree(BEN / "ben-android", target, ignore=shutil.ignore_patterns("build", ".gradle"))
    shutil.copytree(BEN / "ben-core/src/main/kotlin", target / "src/main/java", dirs_exist_ok=True)
    shutil.copytree(BEN / "ben-core/src/test/kotlin", target / "src/test/java", dirs_exist_ok=True)
    print(f"  copied ben-android + ben-core -> {target}")


def step_gradle(ff: Path) -> None:
    """Include :ben-android in the build and make Fenix depend on it."""
    edit(
        ff / "settings.gradle",
        anchor="project(':fenix').projectDir",
        insert=(
            "    // Ben Browser\n"
            "    include ':ben-android'\n"
            "    project(':ben-android').projectDir = new File(\"${gradle.mozconfig.topsrcdir}/mobile/android/fenix/ben-android\")\n"
        ),
        marker="include ':ben-android'",
    )
    edit(
        ff / "mobile/android/fenix/app/build.gradle",
        anchor="implementation project(':components:browser-state')",
        insert="    implementation project(':ben-android') // Ben Browser\n",
        after=False,
        marker="project(':ben-android')",
    )


FENIX = "mobile/android/fenix/app/src/main"
FENIX_JAVA = FENIX + "/java/org/mozilla/fenix"


def step_versioning(ff: Path) -> None:
    """Give each cloud build its own version name (e.g. 149.0a1-ben.12) so Obtainium sees updates."""
    edit(
        ff / "mobile/android/fenix/app/build.gradle",
        anchor='            applicationIdSuffix ".fenix.debug"\n',
        insert='            versionNameSuffix "-ben." + (System.getenv("BEN_BUILD_NUMBER") ?: "local") // Ben Browser\n',
        marker="versionNameSuffix \"-ben.",
    )


def step_rename(ff: Path) -> None:
    """Call the app Ben."""
    replace(
        ff / FENIX / "res/values/static_strings.xml",
        '<string name="app_name" translatable="false">Firefox Fenix</string>',
        '<string name="app_name" translatable="false">Ben</string><!-- Ben Browser -->',
        marker="<!-- Ben Browser -->",
    )


def step_startup(ff: Path) -> None:
    """Create Ben with the BrowserStore, start its extras, save on exit."""
    edit(
        ff / FENIX_JAVA / "components/Core.kt",
        anchor="                PictureInPictureMiddleware(),\n",
        insert="                com.benbrowser.android.BenComponents.init(context).middleware, // Ben Browser\n",
        marker="BenComponents.init(context)",
    )
    app = ff / FENIX_JAVA / "FenixApplication.kt"
    edit(
        app,
        anchor="        val store = components.core.store\n\n        // StartupMetrics accesses shared preferences",
        insert="        com.benbrowser.android.fenix.BenStartup.onStoreReady(this, components.core.engine, store) // Ben Browser\n",
        marker="BenStartup.onStoreReady",
    )
    edit(
        app,
        anchor="                onUpdatePermissionRequest = components.addonUpdater::onUpdatePermissionRequest,\n            )\n",
        at_end=True,
        insert=(
            "            // Ben Browser: Boosts, subscription-banner hiding and ad blocking.\n"
            "            com.benbrowser.android.fenix.BenStartup.onWebExtensionsReady(\n"
            "                this,\n"
            "                components.core.engine,\n"
            "                components.core.store,\n"
            "                components.addonManager,\n"
            "            ) {\n"
            "                components.useCases.settingsUseCases.updateTrackingProtection(\n"
            "                    components.core.trackingProtectionPolicyFactory.createTrackingProtectionPolicy(),\n"
            "                )\n"
            "            }\n"
        ),
        marker="BenStartup.onWebExtensionsReady",
    )
    edit(
        ff / FENIX_JAVA / "HomeActivity.kt",
        anchor=(
            "    final override fun onStop() {\n"
            "        // DO NOT MOVE ANYTHING ABOVE THIS getProfilerTime CALL.\n"
            "        val startTimeProfiler = components.core.engine.profiler?.getProfilerTime()\n"
        ),
        at_end=True,
        insert="        com.benbrowser.android.fenix.BenStartup.onStop() // Ben Browser\n",
        marker="BenStartup.onStop()",
    )


def step_ad_blocking(ff: Path) -> None:
    """Block ads with Firefox's own ad list (uBlock Origin is installed by BenStartup)."""
    replace(
        ff / FENIX_JAVA / "components/TrackingProtectionPolicyFactory.kt",
        "                else -> TrackingProtectionPolicy.recommended()\n",
        "                else -> com.benbrowser.android.adblock.AdBlockFeature.policyFor(\n"
        "                    com.benbrowser.android.BenComponents.currentAdBlockLevel(),\n"
        "                ) // Ben Browser\n",
        marker="AdBlockFeature.policyFor",
    )


def step_tab_tray(ff: Path) -> None:
    """Show Ben's tab drawer instead of Firefox's tab manager."""
    frag = ff / FENIX_JAVA / "tabstray/ui/TabManagementFragment.kt"
    edit(
        frag,
        anchor="        tabManagerInteractor = DefaultTabManagerInteractor(controller = tabManagerController)\n",
        insert=(
            "\n"
            "        // Ben Browser: Ben's tab drawer instead of Firefox's tab manager.\n"
            "        if (com.benbrowser.android.fenix.BenTabTray.enabled && com.benbrowser.android.BenComponents.getOrNull() != null) {\n"
            "            return com.benbrowser.android.fenix.BenTabTray.createView(\n"
            "                context = requireContext(),\n"
            "                openTab = { id ->\n"
            "                    requireComponents.useCases.tabsUseCases.selectTab(id)\n"
            "                    tabManagerController.handleNavigateToBrowser()\n"
            "                },\n"
            "                newTab = { tabManagerController.handleNavigateToHome() },\n"
            "            )\n"
            "        }\n"
        ),
        marker="BenTabTray.createView",
    )
    edit(
        frag,
        anchor=(
            "    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {\n"
            "        super.onViewCreated(view, savedInstanceState)\n"
        ),
        at_end=True,
        insert="        if (com.benbrowser.android.fenix.BenTabTray.isBenView(view)) return // Ben Browser\n",
        marker="BenTabTray.isBenView",
    )


def step_browser_screen(ff: Path) -> None:
    """Glance, messages and the Boost editor over the page; Glance in the link menu; palette in the address bar."""
    base = ff / FENIX_JAVA / "browser/BaseBrowserFragment.kt"
    replace(
        base,
        '            "BaseBrowserFragment.onCreateView",\n        )\n        return binding.root\n',
        '            "BaseBrowserFragment.onCreateView",\n        )\n'
        "        com.benbrowser.android.fenix.BenBrowserHooks.attach(binding.root as android.view.ViewGroup) {\n"
        "            findNavController().navigate(R.id.homeFragment)\n"
        "        } // Ben Browser\n"
        "        return binding.root\n",
        marker="BenBrowserHooks.attach",
    )
    replace(
        base,
        "candidates = getContextMenuCandidates(context, binding.dynamicSnackbarContainer),",
        "candidates = com.benbrowser.android.fenix.BenBrowserHooks.withGlance(\n"
        "                        context,\n"
        "                        getContextMenuCandidates(context, binding.dynamicSnackbarContainer),\n"
        "                    ), // Ben Browser",
        marker="BenBrowserHooks.withGlance",
    )
    edit(
        ff / FENIX_JAVA / "search/awesomebar/SearchSuggestionsProvidersBuilder.kt",
        anchor="        return providersToAdd\n",
        after=False,
        insert=(
            "        com.benbrowser.android.BenComponents.getOrNull()?.let {\n"
            "            providersToAdd.add(com.benbrowser.android.fenix.BenPalette.provider(it))\n"
            "        } // Ben Browser\n"
        ),
        marker="BenPalette.provider",
    )


# Milestone 1: Ben compiles inside Fenix.
# Milestone 2: Ben runs: named Ben, starts with the app, tracks tabs, replaces
# the tab tray, adds Glance, messages, Boosts, ad blocking and the palette.
STEPS = [
    ("Copy Ben modules", step_copy_modules),
    ("Add Ben to the Gradle build", step_gradle),
    ("Name the app Ben", step_rename),
    ("Version each build", step_versioning),
    ("Start Ben with the app", step_startup),
    ("Ad blocking", step_ad_blocking),
    ("Ben's tab drawer", step_tab_tray),
    ("Browser screen hooks", step_browser_screen),
]


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    ff = Path(sys.argv[1]).resolve()
    if not (ff / "mobile/android/fenix/app/build.gradle").exists():
        sys.exit(f"ERROR: {ff} does not look like a Firefox checkout (no mobile/android/fenix/app/build.gradle)")
    for title, step in STEPS:
        print(f"== {title}")
        step(ff)
    print("Ben applied.")


if __name__ == "__main__":
    main()
