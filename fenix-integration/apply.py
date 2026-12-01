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


def edit(path: Path, anchor: str, insert: str, *, after: bool = True, marker: str) -> None:
    """Insert text next to the line containing [anchor], once."""
    text = path.read_text()
    if marker in text:
        print(f"  already applied: {path.name} ({marker})")
        return
    index = text.find(anchor)
    if index < 0:
        raise AnchorMissing(f"ERROR: anchor not found in {path}:\n    {anchor!r}\nFirefox changed; update fenix-integration/apply.py.")
    line_end = text.find("\n", index)
    line_start = text.rfind("\n", 0, index) + 1
    if after:
        pos = len(text) if line_end < 0 else line_end + 1
    else:
        pos = line_start
    path.write_text(text[:pos] + insert + text[pos:])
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


# Milestone 1: Ben compiles inside Fenix. Later milestones add the hooks from
# INTEGRATION.md (startup, middleware, tab drawer, ...) as further steps.
STEPS = [
    ("Copy Ben modules", step_copy_modules),
    ("Add Ben to the Gradle build", step_gradle),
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
