/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core

import com.benbrowser.core.adblock.AdBlock
import com.benbrowser.core.boosts.Boost
import com.benbrowser.core.boosts.BoostCodec
import com.benbrowser.core.boosts.BoostCss
import com.benbrowser.core.boosts.TextCase
import com.benbrowser.core.importer.MozLz4
import com.benbrowser.core.importer.ZenImporter
import com.benbrowser.core.json.Json
import com.benbrowser.core.livefolders.FeedParser
import com.benbrowser.core.livefolders.FetchResult
import com.benbrowser.core.livefolders.HttpResponse
import com.benbrowser.core.livefolders.LiveFolders
import com.benbrowser.core.model.AdBlockLevel
import com.benbrowser.core.model.BenState
import com.benbrowser.core.model.LiveSource
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.SplitLayout
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.palette.CommandPalette
import com.benbrowser.core.palette.KeyCombo
import com.benbrowser.core.palette.Shortcuts
import com.benbrowser.core.palette.PaletteOutcome
import com.benbrowser.core.palette.UsageStats
import com.benbrowser.core.persist.BenStateCodec
import com.benbrowser.core.state.BenAction
import com.benbrowser.core.state.BenEffect
import com.benbrowser.core.state.BenMessage
import com.benbrowser.core.state.BenReducer
import com.benbrowser.core.state.BenStore
import com.benbrowser.core.state.BrowserTab
import com.benbrowser.core.state.LiveItem
import com.benbrowser.core.state.PinnedNode
import com.benbrowser.core.state.Reduction
import com.benbrowser.core.state.Selectors
import com.benbrowser.core.state.SpaceRouter
import com.benbrowser.core.state.TabRow
import com.benbrowser.core.theme.Colors
import com.benbrowser.core.theme.Gradients
import com.benbrowser.core.theme.Harmony
import com.benbrowser.core.theme.ThemePacks

/**
 * ben-core's tests, written without a test framework so they run anywhere:
 * `CoreTests.runAll()` returns the failures. JUnit wraps it in CoreJUnitTest.
 */
object CoreTests {

    private class Failure(msg: String) : AssertionError(msg)

    private fun check(cond: Boolean, msg: () -> String) { if (!cond) throw Failure(msg()) }
    private fun <T> eq(expected: T, actual: T, what: String = "value") = check(expected == actual) { "$what: expected <$expected> but was <$actual>" }

    /** A harness that plays the browser: it applies effects the way Fenix would. */
    private class Harness {
        private var n = 0
        val reducer = BenReducer(newId = { "id${++n}" }, now = { 1000L + n })
        var state = BenState()
        val effects = mutableListOf<BenEffect>()

        fun run(action: BenAction): Reduction {
            val r = reducer.reduce(state, action)
            state = r.state
            effects += r.effects
            return r
        }

        /** Like the real middleware: browser-side effects come back as events. */
        fun runAndApply(action: BenAction): Reduction {
            val r = run(action)
            for (e in r.effects) when (e) {
                is BenEffect.CloseTabs -> run(BenAction.TabsRemoved(e.tabIds))
                is BenEffect.AddTab -> run(BenAction.TabAdded(e.tabId, e.url, e.title, e.contextId, e.parentId, e.select))
                else -> Unit
            }
            return r
        }

        fun browserOpens(id: String, url: String, select: Boolean = true, parent: String? = null, external: Boolean = false) =
            run(BenAction.TabAdded(id, url, "Title $id", null, parent, select, external))
    }

    private val tests = linkedMapOf<String, () -> Unit>()
    private fun test(name: String, body: () -> Unit) { tests[name] = body }

    init {
        /* ---------------- JSON ---------------- */
        test("json round trip") {
            val v = Json.parse("""{"a":1,"b":[true,false,null,2.5,-3e2],"c":"x\"yé\n","d":{}}""")
            eq(Json.parse(Json.stringify(v)), v, "round trip")
            eq(-300.0, (v as Map<*, *>)["b"].let { (it as List<*>)[4] }, "exponent")
        }
        test("json rejects junk") {
            val bad = listOf("{", "[1,]", "{\"a\" 1}", "tru", "\"unterminated", "1 2")
            for (b in bad) check(runCatching { Json.parse(b) }.isFailure) { "should reject $b" }
        }

        /* ---------------- mozLz4 ---------------- */
        test("mozlz4 stored round trip") {
            for (size in listOf(0, 1, 14, 15, 16, 269, 270, 271, 5000)) {
                val data = ByteArray(size) { (it * 31 % 251).toByte() }
                val packed = MozLz4.compressStored(data)
                check(MozLz4.isMozLz4(packed)) { "magic" }
                check(MozLz4.decompress(packed).contentEquals(data)) { "size $size" }
            }
        }
        test("mozlz4 real compressed block with overlapping match") {
            // "abcabcabcabcabcabcX": literals "abc", then a 15-byte match at offset 3 (overlaps itself), then literal "X".
            val block = byteArrayOf(
                ((3 shl 4) or 11).toByte(), 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte(), 3, 0,
                (1 shl 4).toByte(), 'X'.code.toByte(),
            )
            val expected = "abc".repeat(6) + "X"
            val header = "mozLz40".toByteArray() + byteArrayOf(0) + byteArrayOf(expected.length.toByte(), 0, 0, 0)
            eq(expected, String(MozLz4.decompress(header + block)), "decoded")
        }
        test("mozlz4 rejects corrupt input") {
            val header = "mozLz40".toByteArray() + byteArrayOf(0, 10, 0, 0, 0)
            check(runCatching { MozLz4.decompress(header + byteArrayOf(0x10, 'a'.code.toByte(), 9, 0)) }.isFailure) { "bad offset accepted" }
            check(runCatching { MozLz4.decompress("hello world!".toByteArray()) }.isFailure) { "no magic accepted" }
        }

        /* ---------------- Zen import ---------------- */
        test("zen import reads spaces, essentials, pinned, folders, splits") {
            val data = ZenImporter.parse(MozLz4.compressStored(ZEN_FIXTURE.toByteArray()))
            eq(listOf("Personal", "Work"), data.spaces.map { it.name }, "spaces in position order")
            eq(2, data.spaces[1].containerId, "container")
            eq(Rgb(120, 80, 200), data.spaces[0].theme?.primary, "theme primary")
            eq(2, data.tabs.count { it.kind == TabKind.ESSENTIAL }, "essentials")
            val docs = data.tabs.first { it.syncId == "t-docs" }
            eq("https://docs.example.com/home", docs.pinnedUrl, "pinned url from _zenPinnedInitialState")
            eq("https://docs.example.com/page2", docs.url, "current url from entries[index-1]")
            eq("Team docs", docs.customTitle, "zenStaticLabel")
            eq("f-1", docs.folderId, "folder")
            check(data.tabs.none { it.syncId == "t-empty" }) { "empty folder placeholder imported" }
            check(data.tabs.none { it.syncId == "t-glance" }) { "glance tab imported" }
            check(data.tabs.none { it.syncId == "t-live" }) { "live folder item imported" }
            check(data.tabs.none { it.url.startsWith("about:preferences") }) { "desktop about: page imported" }
            eq(listOf("f-1", "f-2"), data.folders.map { it.id }, "folders (live and split groups skipped)")
            eq("f-1", data.folders[1].parentId, "nested folder")
            eq(1, data.splits.size, "splits")
            eq(SplitLayout.SIDE_BY_SIDE, data.splits[0].layout, "vsep layout")
            eq("f-1", data.tabs.first { it.syncId == "t-in-split" }.folderId, "tab in split inside folder lands in folder")
        }
        test("zen import into ben state") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            val data = ZenImporter.parse(ZEN_FIXTURE.toByteArray())
            val r = h.run(BenAction.ImportZen(data, includeNormalTabs = false))
            eq(3, h.state.spaces.size, "default + 2 imported")
            check(h.state.tabs.none { it.kind == TabKind.NORMAL && it.folderId == null }) { "normal tabs imported though excluded" }
            val adds = r.effects.filterIsInstance<BenEffect.AddTab>()
            check(adds.isNotEmpty() && adds.all { !it.startLoading && !it.select }) { "imported tabs must load lazily" }
            eq("zen-container-2", h.state.spaces.first { it.name == "Work" }.contextId, "container mapped")
            val ess = h.state.tabs.filter { it.kind == TabKind.ESSENTIAL }
            eq(2, ess.size, "essentials imported")
            check(r.effects.any { it is BenEffect.Notify && it.message is BenMessage.ImportFinished }) { "finish message" }
            // Importing twice must not duplicate spaces.
            h.run(BenAction.ImportZen(data))
            eq(3, h.state.spaces.size, "re-import keeps spaces unique")
        }
        test("zen import rejects non-session files") {
            check(runCatching { ZenImporter.parse("not json".toByteArray()) }.isFailure) { "junk accepted" }
            check(runCatching { ZenImporter.parse("[1,2]".toByteArray()) }.isFailure) { "array accepted" }
        }

        /* ---------------- Spaces ---------------- */
        test("default space and switching restores last tab") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            val personal = h.state.activeSpaceId!!
            h.run(BenAction.CreateSpace("Work"))
            val work = h.state.activeSpaceId!!
            check(work != personal) { "should switch to new space" }
            eq(null, h.state.selectedTabId, "empty new space has no selection")
            h.browserOpens("b", "https://b.com")
            eq(work, h.state.tab("b")?.spaceId, "new tab joins active space")
            val r = h.run(BenAction.SwitchSpace(personal))
            eq("a", h.state.selectedTabId, "remembered tab")
            check(r.effects.contains(BenEffect.SelectTab("a"))) { "select effect" }
        }
        test("next/previous space wraps") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            h.run(BenAction.CreateSpace("Two"))
            h.run(BenAction.CreateSpace("Three"))
            val ids = h.state.spaces.map { it.id }
            h.run(BenAction.NextSpace)
            eq(ids[0], h.state.activeSpaceId, "wrapped to first")
            h.run(BenAction.PreviousSpace)
            eq(ids[2], h.state.activeSpaceId, "wrapped to last")
            h.run(BenAction.UpdateSettings(h.state.settings.copy(wrapAroundSpaces = false)))
            h.run(BenAction.NextSpace)
            eq(ids[2], h.state.activeSpaceId, "no wrap")
        }
        test("delete space closes its tabs, refuses the last one") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            val first = h.state.activeSpaceId!!
            val r0 = h.run(BenAction.DeleteSpace(first))
            check(r0.effects.any { it is BenEffect.Notify && it.message == BenMessage.CannotDeleteLastSpace }) { "last space deleted" }
            h.run(BenAction.CreateSpace("Work"))
            h.browserOpens("b", "https://b.com")
            val work = h.state.activeSpaceId!!
            val r = h.runAndApply(BenAction.DeleteSpace(work))
            check(r.effects.contains(BenEffect.CloseTabs(listOf("b")))) { "close effect" }
            eq(first, h.state.activeSpaceId, "back to remaining space")
            eq(null, h.state.tab("b"), "tab gone")
        }
        test("own container space gives new tabs its context id") {
            val h = Harness()
            h.run(BenAction.CreateSpace("Bank", ownContainer = true))
            val sp = h.state.activeSpace!!
            check(sp.contextId != null) { "context id" }
            val p = SpaceRouter.placementFor(h.state, "https://x.com", null, false)
            eq(sp.contextId, p.contextId, "placement context")
        }

        /* ---------------- Tabs ---------------- */
        test("pin, essentials limit, unpin") {
            val h = Harness()
            h.browserOpens("a", "https://a.com/start")
            h.run(BenAction.PinTab("a"))
            eq(TabKind.PINNED, h.state.tab("a")?.kind, "pinned")
            eq("https://a.com/start", h.state.tab("a")?.pinnedUrl, "pinned url")
            h.run(BenAction.UpdateSettings(h.state.settings.copy(maxEssentials = 2)))
            h.browserOpens("b", "https://b.com"); h.browserOpens("c", "https://c.com")
            h.run(BenAction.AddToEssentials("a")); h.run(BenAction.AddToEssentials("b"))
            val r = h.run(BenAction.AddToEssentials("c"))
            check(r.effects.any { it is BenEffect.Notify && it.message == BenMessage.EssentialsFull(2) }) { "limit message" }
            eq(TabKind.NORMAL, h.state.tab("c")?.kind, "third not added")
            h.run(BenAction.UnpinTab("a"))
            eq(TabKind.NORMAL, h.state.tab("a")?.kind, "unpinned essential")
            eq(null, h.state.tab("a")?.pinnedUrl, "pinned url cleared")
        }
        test("essentials separate per space by default, shared when off") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.run(BenAction.AddToEssentials("a"))
            val s1 = h.state.activeSpaceId
            h.run(BenAction.CreateSpace("Two"))
            eq(0, Selectors.essentials(h.state, h.state.activeSpaceId).size, "separate")
            h.run(BenAction.UpdateSettings(h.state.settings.copy(separateEssentials = false)))
            eq(1, Selectors.essentials(h.state, h.state.activeSpaceId).size, "shared")
            eq(1, Selectors.essentials(h.state, s1).size, "still in first")
        }
        test("closing a pinned tab unloads it, reset returns to pinned url") {
            val h = Harness()
            h.browserOpens("a", "https://a.com/home")
            h.browserOpens("b", "https://b.com")
            h.run(BenAction.PinTab("a"))
            h.run(BenAction.TabSelected("a"))
            h.run(BenAction.TabUrlChanged("a", "https://a.com/elsewhere"))
            check(h.state.tab("a")!!.awayFromPinnedUrl) { "away flag" }
            val r = h.run(BenAction.CloseTab("a"))
            check(r.effects.contains(BenEffect.UnloadTabs(listOf("a")))) { "unload not close" }
            check(r.effects.none { it is BenEffect.CloseTabs }) { "must not close" }
            eq("b", h.state.selectedTabId, "selection moved")
            eq(true, h.state.tab("a")?.unloaded, "unloaded")
            val reset = h.run(BenAction.ResetPinnedTab("a"))
            check(reset.effects.contains(BenEffect.LoadUrl("a", "https://a.com/home"))) { "reset load" }
        }
        test("clear space and undo") {
            val h = Harness()
            h.browserOpens("a", "https://a.com"); h.browserOpens("b", "https://b.com"); h.browserOpens("p", "https://p.com")
            h.run(BenAction.PinTab("p"))
            val r = h.runAndApply(BenAction.ClearSpace())
            check(r.effects.contains(BenEffect.CloseTabs(listOf("a", "b")))) { "closes normal tabs only: ${r.effects}" }
            eq(listOf("p"), h.state.tabs.map { it.id }, "pinned kept")
            h.runAndApply(BenAction.UndoClear)
            eq(listOf("https://p.com", "https://a.com", "https://b.com"), h.state.tabs.map { it.url }, "restored")
            eq(null, h.state.lastCleared, "undo consumed")
        }
        test("new tab opens address bar by default") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            eq(listOf<BenEffect>(BenEffect.OpenAddressBar), h.run(BenAction.NewTab()).effects, "address bar")
            val r = h.run(BenAction.NewTab("https://x.com"))
            check(r.effects.single() is BenEffect.AddTab) { "adds tab" }
            eq("https://x.com", h.state.tab(h.state.selectedTabId)?.url, "selected new tab")
        }
        test("moving a tab to a space with another container re-creates it") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.run(BenAction.CreateSpace("Bank", ownContainer = true, switchTo = false))
            val bank = h.state.spaces.last()
            val r = h.runAndApply(BenAction.MoveTabToSpace("a", bank.id))
            check(r.effects.any { it is BenEffect.AddTab && it.contextId == bank.contextId }) { "re-create in container" }
            check(r.effects.contains(BenEffect.CloseTabs(listOf("a")))) { "close old" }
            eq(1, h.state.tabs.size, "one tab")
            eq(bank.id, h.state.tabs.single().spaceId, "in bank")
        }
        test("move tab within its section") {
            val h = Harness()
            listOf("a", "b", "c").forEach { h.browserOpens(it, "https://$it.com") }
            h.run(BenAction.MoveTab("c", 0))
            eq(listOf("c", "a", "b"), Selectors.normalTabs(h.state, h.state.activeSpaceId!!).map { it.id }, "order")
        }
        test("child tab opens next to parent and inherits space") {
            val h = Harness()
            h.browserOpens("a", "https://a.com"); h.browserOpens("b", "https://b.com")
            h.browserOpens("c", "https://c.com", parent = "a")
            eq(listOf("a", "c", "b"), h.state.tabs.map { it.id }, "after parent")
        }

        /* ---------------- Routing ---------------- */
        test("routing sends external links to the right space") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            h.run(BenAction.CreateSpace("Work", switchTo = false))
            val work = h.state.spaces.last().id
            h.run(BenAction.AddRoutingRule("https://www.GitHub.com/", work))
            eq("github.com", h.state.routing.single().host, "normalized host")
            val r = h.browserOpens("x", "https://gist.github.com/abc", select = false, external = true)
            eq(work, h.state.tab("x")?.spaceId, "routed")
            check(r.effects.any { it is BenEffect.Notify && it.message == BenMessage.TabRouted("Work") }) { "toast" }
            h.browserOpens("y", "https://notgithub.com", select = false, external = true)
            check(h.state.tab("y")?.spaceId != work) { "suffix must match on a dot boundary" }
        }
        test("hostOf edge cases") {
            eq("example.com", SpaceRouter.hostOf("https://user:pw@WWW.Example.com:8443/path?q#f"), "host")
            eq(null, SpaceRouter.hostOf("about:blank"), "about")
            eq(null, SpaceRouter.hostOf("file:///sdcard/x.html"), "file")
        }

        /* ---------------- Folders ---------------- */
        test("folders pin their tabs, respect depth, delete keeps or closes tabs") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.run(BenAction.UpdateSettings(h.state.settings.copy(maxSubfolders = 2)))
            h.run(BenAction.CreateFolder("Top", tabIds = listOf("a")))
            val top = h.state.folders.single()
            eq(TabKind.PINNED, h.state.tab("a")?.kind, "tab pinned by folder")
            eq(top.id, h.state.tab("a")?.folderId, "in folder")
            h.run(BenAction.CreateFolder("Child", parentId = top.id))
            val child = h.state.folders.last()
            val r = h.run(BenAction.CreateFolder("Too deep", parentId = child.id))
            check(r.effects.any { it is BenEffect.Notify && it.message == BenMessage.FolderTooDeep(2) }) { "depth limit" }
            check(h.run(BenAction.MoveFolder(top.id, child.id)).state.folder(top.id)?.parentId == null) { "cycle refused" }
            val tree = Selectors.pinnedTree(h.state, h.state.activeSpaceId!!)
            check(tree.first() is PinnedNode.FolderNode) { "tree" }
            h.run(BenAction.DeleteFolder(top.id))
            eq(0, h.state.folders.size, "subtree deleted")
            eq(null, h.state.tab("a")?.folderId, "tab kept, moved out")
            eq(TabKind.PINNED, h.state.tab("a")?.kind, "still pinned")
        }
        test("live folder sync adds, keeps and removes items") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            h.run(BenAction.CreateLiveFolder("News", LiveSource.Rss("https://feed", itemLimit = 2)))
            val f = h.state.folders.single()
            h.runAndApply(BenAction.LiveFolderFetched(f.id, listOf(LiveItem("1", "One", "https://n/1"), LiveItem("2", "Two", "https://n/2"), LiveItem("3", "Three", "https://n/3")), 5000))
            eq(listOf("https://n/1", "https://n/2"), h.state.tabs.map { it.url }, "limited to 2")
            check(h.state.tabs.all { it.folderId == f.id && it.unloaded }) { "in folder, unloaded" }
            h.runAndApply(BenAction.LiveFolderFetched(f.id, listOf(LiveItem("2", "Two", "https://n/2"), LiveItem("4", "Four", "https://n/4")), 9000))
            eq(listOf("https://n/2", "https://n/4"), h.state.tabs.map { it.url }, "replaced 1 with 4")
            eq(9000L, h.state.folder(f.id)?.liveLastFetch, "fetch time")
            check(!LiveFolders.isDue(h.state.folder(f.id)!!, 9000 + 29 * 60_000)) { "not due yet" }
            check(LiveFolders.isDue(h.state.folder(f.id)!!, 9000 + 30 * 60_000)) { "due" }
        }

        /* ---------------- Split view ---------------- */
        test("split view limits, layout and dissolve on close") {
            val h = Harness()
            listOf("a", "b", "c").forEach { h.browserOpens(it, "https://$it.com") }
            val r = h.run(BenAction.CreateSplit(listOf("a", "b", "c")))
            check(r.effects.any { it is BenEffect.Notify && it.message == BenMessage.SplitFull(2) }) { "phone limit 2" }
            h.run(BenAction.CreateSplit(listOf("a", "b"), SplitLayout.SIDE_BY_SIDE))
            val sv = h.state.splits.single()
            eq(listOf(0.5, 0.5), sv.weights, "even weights")
            h.run(BenAction.ResizeSplit(sv.id, listOf(0.95, 0.05)))
            check(h.state.splits.single().weights.all { it >= 0.15 - 1e-9 }) { "min pane size: ${h.state.splits.single().weights}" }
            val rows = Selectors.tabRows(h.state, h.state.activeSpaceId!!)
            eq(2, rows.size, "split shown as one row + c")
            check(rows.first() is TabRow.Split) { "split row" }
            h.run(BenAction.TabsRemoved(listOf("b")))
            eq(0, h.state.splits.size, "dissolved")
        }
        test("tablet split of four") {
            val h = Harness()
            h.run(BenAction.EnsureDefaultSpace())
            h.run(BenAction.UpdateSettings(h.state.settings.copy(maxSplitPanes = 4)))
            listOf("a", "b", "c", "d").forEach { h.browserOpens(it, "https://$it.com") }
            h.run(BenAction.CreateSplit(listOf("a", "b", "c", "d"), SplitLayout.GRID))
            eq(4, h.state.splits.single().tabIds.size, "4 panes")
            h.run(BenAction.RemoveFromSplit("d"))
            eq(3, h.state.splits.single().tabIds.size, "3 left")
            check(Math.abs(h.state.splits.single().weights.sum() - 1.0) < 1e-9) { "weights sum to 1" }
        }

        /* ---------------- Glance ---------------- */
        test("glance open, replace, expand, split, close with parent") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.runAndApply(BenAction.OpenGlance("https://g1.com", "a"))
            val g1 = Selectors.glanceFor(h.state, "a")!!
            eq(1, Selectors.normalTabs(h.state, h.state.activeSpaceId!!).size, "glance not listed")
            h.runAndApply(BenAction.OpenGlance("https://g2.com", "a"))
            eq(null, h.state.tab(g1.id), "old glance closed")
            val g2 = Selectors.glanceFor(h.state, "a")!!
            h.runAndApply(BenAction.OpenGlance("https://g3.com", g2.id))
            eq("https://g3.com", Selectors.glanceFor(h.state, "a")?.url, "nested glance opens on parent")
            val g3 = Selectors.glanceFor(h.state, "a")!!
            h.run(BenAction.GlanceToSplit(g3.id))
            eq(listOf("a", g3.id), h.state.splits.single().tabIds, "split with parent")
            h.runAndApply(BenAction.OpenGlance("https://g4.com", "a"))
            val g4 = Selectors.glanceFor(h.state, "a")!!
            h.run(BenAction.TabsRemoved(listOf("a")))
            eq(null, h.state.tab(g4.id), "glance closes with parent")
        }
        test("expand glance makes it a normal tab after its parent") {
            val h = Harness()
            h.browserOpens("a", "https://a.com"); h.browserOpens("b", "https://b.com")
            h.run(BenAction.TabSelected("a"))
            h.runAndApply(BenAction.OpenGlance("https://g.com", "a"))
            val g = Selectors.glanceFor(h.state, "a")!!
            h.run(BenAction.ExpandGlance(g.id))
            eq(listOf("a", g.id, "b"), h.state.tabs.map { it.id }, "position")
            eq(g.id, h.state.selectedTabId, "selected")
        }

        /* ---------------- Reconcile / persistence ---------------- */
        test("restore re-creates missing pinned tabs and adopts unknown ones") {
            val h = Harness()
            h.browserOpens("a", "https://a.com"); h.browserOpens("p", "https://p.com/home")
            h.run(BenAction.PinTab("p"))
            val saved = BenStateCodec.decode(BenStateCodec.encode(h.state))
            val h2 = Harness()
            val r = h2.run(BenAction.Restore(saved, listOf(BrowserTab("a", "https://a.com"), BrowserTab("new", "https://new.com"), BrowserTab("priv", "https://x", private = true))))
            check(r.effects.any { it is BenEffect.AddTab && it.tabId == "p" && !it.startLoading }) { "pinned re-created" }
            check(h2.state.tab("new") != null) { "unknown tab adopted" }
            eq(null, h2.state.tab("priv"), "private ignored")
        }
        test("codec round trip keeps everything") {
            val h = Harness()
            h.browserOpens("a", "https://a.com"); h.browserOpens("b", "https://b.com")
            h.run(BenAction.SetSpaceTheme(h.state.activeSpaceId!!, Gradients.harmonize(Rgb(200, 40, 90), Harmony.TRIADIC)))
            h.run(BenAction.CreateFolder("F", tabIds = listOf("a")))
            h.run(BenAction.RenameTab("b", "My B"))
            h.browserOpens("c", "https://c.com")
            h.run(BenAction.CreateSplit(listOf("b", "c")))
            h.run(BenAction.AddRoutingRule("x.com", h.state.activeSpaceId!!))
            h.run(BenAction.CreateLiveFolder("PRs", LiveSource.GitHub("octocat", reviewRequests = true)))
            h.run(BenAction.UpdateSettings(h.state.settings.copy(compactMode = true, maxSplitPanes = 3, hideSubscriptionBanners = false)))
            val back = BenStateCodec.decode(BenStateCodec.encode(h.state))
            eq(h.state.copy(lastCleared = null), back, "state")
        }

        /* ---------------- Palette ---------------- */
        test("palette finds and ranks actions") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.run(BenAction.CreateSpace("Work", switchTo = false))
            check(CommandPalette.isPaletteQuery(" >pin")) { "prefix" }
            eq("pin-tab", CommandPalette.search(h.state, ">pin").first().command.id, "pin first")
            eq("toggle-compact-mode", CommandPalette.search(h.state, "tcm").first().command.id, "initials")
            val focus = CommandPalette.search(h.state, "work").map { it.command.id }
            check(focus.any { it.startsWith("focus-space:") } && focus.any { it.startsWith("move-to-space:") }) { "dynamic space actions: $focus" }
            var usage = UsageStats()
            repeat(5) { usage = usage.record("reload-tab") }
            eq("reload-tab", CommandPalette.search(h.state, "re", usage).first().command.id, "usage boost")
            val pin = CommandPalette.search(h.state, "pin tab").first().command.outcome
            check(pin is PaletteOutcome.Dispatch && pin.action == BenAction.PinTab("a")) { "dispatches PinTab" }
        }

        /* ---------------- Themes ---------------- */
        test("harmonies use Zen's angles and readable text colours") {
            val t = Gradients.harmonize(Rgb(255, 0, 0), Harmony.COMPLEMENTARY)
            eq(Rgb(0, 255, 255), t.colors[1].rgb, "complement of red")
            eq(3, Gradients.harmonize(Rgb(10, 120, 200), Harmony.TRIADIC).colors.size, "triadic")
            eq(Rgb(255, 255, 255), Colors.onColor(Rgb(20, 20, 60)), "white on dark")
            eq(Rgb(0, 0, 0), Colors.onColor(Rgb(250, 240, 200)), "black on light")
            for (dark in listOf(true, false)) {
                val c = Gradients.chromeColors(t, dark)
                check(Colors.contrast(c.onChrome, Colors.mix(c.gradientStart, c.gradientEnd, 0.5)) >= 4.5) { "contrast dark=$dark" }
            }
            val back = Colors.fromHsl(Colors.toHsl(Rgb(12, 200, 99)))
            eq(Rgb(12, 200, 99), back, "hsl round trip")
        }

        /* ---------------- Boosts ---------------- */
        test("boost css and codec") {
            val b = Boost("1", "news.example.com", brightness = 0.9, invert = true, fontFamily = "Inter\"}", textCase = TextCase.LOWER, zapped = listOf(".ad", "div{}", "#cookie-banner"), customCss = "p{line-height:1.6}")
            val css = BoostCss.generate(b)
            check(css.contains("invert(1)") && css.contains("brightness(0.9)")) { css }
            check(css.contains("\"Inter\"")) { "font sanitized: $css" }
            check(css.contains(".ad,\n#cookie-banner { display: none !important; }")) { "zap: $css" }
            check(!css.contains("div{}")) { "unsafe selector dropped" }
            eq("", BoostCss.generate(b.copy(enabled = false)), "disabled")
            eq(b.domain, BoostCss.forUrl(listOf(b), "https://news.example.com/a")?.domain, "match")
            eq(null, BoostCss.forUrl(listOf(b), "https://example.com/a"), "parent domain not matched")
            val back = BoostCodec.decode(BoostCodec.encode(b))!!
            eq(b.copy(zapped = listOf(".ad", "#cookie-banner")), back, "codec")
        }

        /* ---------------- Live folders ---------------- */
        test("rss and atom parsing") {
            val rss = """<?xml version="1.0"?><rss version="2.0"><channel><title>T</title>
                <item><title>One</title><link>https://x/1</link><pubDate>Mon, 30 Nov 2026 10:00:00 +0000</pubDate></item>
                <item><title>Old</title><link>https://x/old</link><pubDate>Mon, 02 Nov 2026 10:00:00 +0000</pubDate></item>
                <item><title>Dup</title><link>https://x/1</link></item></channel></rss>"""
            val now = FeedParser.parseDate("Mon, 30 Nov 2026 12:00:00 +0000")!!
            eq(listOf("https://x/1", "https://x/old"), FeedParser.parse(rss.toByteArray()).map { it.url }, "rss dedupe")
            eq(listOf("https://x/1"), FeedParser.parse(rss.toByteArray(), maxAgeHours = 24, now = now).map { it.url }, "age filter")
            val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><id>a1</id><title>A</title><link rel="alternate" href="https://y/a"/><updated>2026-11-29T08:00:00Z</updated></entry></feed>"""
            eq(listOf(LiveItem("a1", "A", "https://y/a")), FeedParser.parse(atom.toByteArray()), "atom")
            check(runCatching { FeedParser.parse("""<!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><rss><channel><item><title>&e;</title><link>https://z</link></item></channel></rss>""".toByteArray()) }.let { r -> r.isFailure || r.getOrThrow().none { it.title.contains("root") } }) { "XXE" }
        }
        test("github live folder") {
            val q = LiveFolders.gitHubQueries(LiveSource.GitHub("octo", createdByMe = true, reviewRequests = true))
            eq(listOf("is:pr is:open author:octo draft:false", "is:pr is:open review-requested:octo draft:false"), q, "queries")
            val body = """{"items":[{"html_url":"https://github.com/o/r/pull/1","title":"Fix","repository_url":"https://api.github.com/repos/o/r","draft":false},{"html_url":"https://github.com/o/r/pull/2","title":"WIP","draft":true}]}"""
            val res = LiveFolders.fetch(LiveSource.GitHub("octo"), { _, _ -> HttpResponse(200, body.toByteArray()) })
            eq(FetchResult.Ok(listOf(LiveItem("https://github.com/o/r/pull/1", "Fix · o/r", "https://github.com/o/r/pull/1"))), res, "drafts filtered")
            eq(FetchResult.Failed("Not signed in to GitHub"), LiveFolders.fetch(LiveSource.GitHub("octo"), { _, _ -> HttpResponse(401, ByteArray(0)) }), "401")
            eq(FetchResult.Failed("Filter is not set"), LiveFolders.fetch(LiveSource.GitHub(" "), { _, _ -> error("no call") }), "no user")
        }

        /* ---------------- Shortcuts and theme packs ---------------- */
        test("keyboard shortcuts") {
            eq(KeyCombo("e", ctrl = true, shift = true), KeyCombo.parse("Cmd+Shift+E"), "parse")
            eq(null, KeyCombo.parse("Hyper+E"), "unknown modifier")
            eq("add-to-essentials", Shortcuts.commandFor(KeyCombo("e", ctrl = true, shift = true)), "default")
            val custom = mapOf(KeyCombo("p", ctrl = true, alt = true) to "pin-tab", KeyCombo("w", ctrl = true) to "")
            eq("pin-tab", Shortcuts.commandFor(KeyCombo("p", ctrl = true, alt = true), custom), "override")
            eq(null, Shortcuts.commandFor(KeyCombo("d", ctrl = true, shift = true), custom), "old combo freed")
            eq(null, Shortcuts.commandFor(KeyCombo("w", ctrl = true), custom), "removed")
            eq(2, Shortcuts.spaceIndexFor(KeyCombo("3", ctrl = true)), "ctrl+3")
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            val ids = CommandPalette.commands(h.state).map { it.id }.toSet()
            val missing = Shortcuts.defaults.values.filter { it !in ids && it != "next-space" && it != "previous-space" && it != "unsplit-view" && it != "remove-from-essentials" }
            check(missing.isEmpty()) { "shortcuts without a palette command: $missing" }
        }
        test("theme packs") {
            val text = """{"format":"ben-theme-pack-1","id":"dusk.v1","name":"Dusk","colors":["#7b5cff","#ff8a5c","nothex"],"opacity":2,"cornerRadius":99,"density":"compact","pageCss":"a{color:red}"}"""
            val p = ThemePacks.parse(text)!!
            eq(2, p.theme!!.colors.size, "bad colour skipped")
            eq(1.0, p.theme!!.opacity, "clamped opacity")
            eq(28, p.cornerRadiusDp, "clamped radius")
            eq(36, p.rowHeightDp, "compact rows")
            eq(p, ThemePacks.parse(ThemePacks.encode(p)), "round trip")
            eq(null, ThemePacks.parse("""{"format":"ben-theme-pack-1","id":"../evil"}"""), "bad id")
            eq(null, ThemePacks.parse("""{"format":"zen-mod","id":"x"}"""), "wrong format")
        }

        /* ---------------- Ad blocking ---------------- */
        test("ad blocking layers by level") {
            eq(AdBlockLevel.STANDARD, BenState().settings.adBlocking, "on by default")
            check(AdBlock.Category.ADS in AdBlock.categoriesFor(AdBlockLevel.STANDARD)) { "standard blocks ads" }
            check(AdBlock.Category.TRACKING_CONTENT !in AdBlock.categoriesFor(AdBlockLevel.STANDARD)) { "standard avoids breakage" }
            eq(AdBlock.Category.values().toSet(), AdBlock.categoriesFor(AdBlockLevel.STRICT), "strict blocks all")
            check(AdBlock.Category.ADS !in AdBlock.categoriesFor(AdBlockLevel.OFF)) { "off allows ads" }
            check(AdBlock.Category.CRYPTOMINING in AdBlock.categoriesFor(AdBlockLevel.OFF)) { "off still blocks miners" }
        }
        test("uBlock Origin install follows the user") {
            val fresh = AdBlock.Memory()
            val s = AdBlockLevel.STANDARD
            eq(AdBlock.Step.INSTALL, AdBlock.decide(s, installed = false, enabled = false, memory = fresh, trigger = AdBlock.Trigger.STARTUP), "first run installs")
            val failed = AdBlock.afterInstall(fresh, success = false)
            eq(AdBlock.Step.INSTALL, AdBlock.decide(s, false, false, failed, AdBlock.Trigger.STARTUP), "retry after failure")
            var many = fresh
            repeat(AdBlock.MAX_STARTUP_ATTEMPTS) { many = AdBlock.afterInstall(many, false) }
            eq(AdBlock.Step.NOTHING, AdBlock.decide(s, false, false, many, AdBlock.Trigger.STARTUP), "gives up after 5 tries")
            val ok = AdBlock.afterInstall(failed, success = true)
            eq(AdBlock.Memory(installedByBen = true, failedAttempts = 0), ok, "memory after success")
            eq(AdBlock.Step.NOTHING, AdBlock.decide(s, false, false, ok, AdBlock.Trigger.STARTUP), "user removed it: not reinstalled at startup")
            eq(AdBlock.Step.NOTHING, AdBlock.decide(s, true, false, ok, AdBlock.Trigger.STARTUP), "user disabled it: left alone at startup")
            eq(AdBlock.Step.INSTALL, AdBlock.decide(s, false, false, ok, AdBlock.Trigger.LEVEL_CHANGED), "turning it on in settings reinstalls")
            eq(AdBlock.Step.ENABLE, AdBlock.decide(s, true, false, ok, AdBlock.Trigger.LEVEL_CHANGED), "turning it on re-enables")
            eq(AdBlock.Step.DISABLE, AdBlock.decide(AdBlockLevel.OFF, true, true, ok, AdBlock.Trigger.LEVEL_CHANGED), "turning it off disables")
            eq(AdBlock.Step.NOTHING, AdBlock.decide(AdBlockLevel.OFF, false, false, fresh, AdBlock.Trigger.STARTUP), "off: never installs")
        }
        test("ad blocking setting saves and toggles from the palette") {
            val h = Harness()
            h.browserOpens("a", "https://a.com")
            h.run(BenAction.UpdateSettings(h.state.settings.copy(adBlocking = AdBlockLevel.STRICT)))
            eq(AdBlockLevel.STRICT, BenStateCodec.decode(BenStateCodec.encode(h.state)).settings.adBlocking, "saved")
            val toggle = CommandPalette.search(h.state, ">ad block").first().command
            eq("toggle-ad-blocking", toggle.id, "palette finds it")
            h.run((toggle.outcome as PaletteOutcome.Dispatch).action)
            eq(AdBlockLevel.OFF, h.state.settings.adBlocking, "toggled off")
        }

        test("subscription banner setting") {
            val h = Harness()
            eq(true, h.state.settings.hideSubscriptionBanners, "on by default")
            val cmd = CommandPalette.search(h.state, ">newsletter").first().command
            eq("toggle-subscription-banners", cmd.id, "palette finds it by keyword")
            h.run((cmd.outcome as PaletteOutcome.Dispatch).action)
            eq(false, h.state.settings.hideSubscriptionBanners, "toggled off")
            eq(false, BenStateCodec.decode(BenStateCodec.encode(h.state)).settings.hideSubscriptionBanners, "saved")
        }

        /* ---------------- Store ---------------- */
        test("store runs effects after commit and handles re-entrant dispatch") {
            lateinit var store: BenStore
            val seen = mutableListOf<String>()
            store = BenStore(effectHandler = { e ->
                if (e is BenEffect.CloseTabs) store.dispatch(BenAction.TabsRemoved(e.tabIds))
            })
            store.observe { s -> seen.add(s.tabs.joinToString(",") { it.id }) }
            store.dispatch(BenAction.TabAdded("a", "https://a.com", select = true))
            store.dispatch(BenAction.TabAdded("b", "https://b.com"))
            store.dispatch(BenAction.CloseTab("a"))
            eq(listOf("b"), store.state.tabs.map { it.id }, "closed via effect")
            eq("", seen.first(), "initial callback")
        }
    }

    fun runAll(): List<String> {
        val failures = ArrayList<String>()
        for ((name, body) in tests) {
            try { body() } catch (t: Throwable) { failures.add("$name: ${t.message ?: t}") }
        }
        return failures
    }

    val count: Int get() = tests.size

    @JvmStatic
    fun main(args: Array<String>) {
        val failures = runAll()
        failures.forEach { println("FAIL $it") }
        println("${count - failures.size}/$count passed")
        if (failures.isNotEmpty()) kotlin.system.exitProcess(1)
    }

    /** Modelled on a real zen-sessions.jsonlz4 from Zen 1.25b, with the edge cases the importer must handle. */
    val ZEN_FIXTURE = """
    {
      "spaces": [
        {"uuid": "{work}", "name": "Work", "icon": "💼", "containerTabId": 2, "position": 2000, "theme": null},
        {"uuid": "{personal}", "name": "Personal", "icon": "🏠", "containerTabId": 0, "position": 1000,
         "theme": {"type": "gradient", "opacity": 0.6, "rotation": 30, "texture": 0.2,
                   "gradientColors": [{"c": [120, 80, 200], "isPrimary": true, "isCustom": false, "algorithm": "", "lightness": 55},
                                      {"c": [200, 120, 80], "isPrimary": false, "isCustom": false, "algorithm": "complementary", "lightness": 55}]}}
      ],
      "tabs": [
        {"entries": [{"url": "https://mail.example.com", "title": "Mail"}], "index": 1, "pinned": true, "zenEssential": true, "zenWorkspace": "{personal}", "zenSyncId": "t-mail"},
        {"entries": [{"url": "https://cal.example.com", "title": "Calendar"}], "index": 1, "pinned": true, "zenEssential": true, "zenWorkspace": "{work}", "zenSyncId": "t-cal"},
        {"entries": [{"url": "https://docs.example.com/home", "title": "Docs"}, {"url": "https://docs.example.com/page2", "title": "Docs p2"}], "index": 2,
         "pinned": true, "zenWorkspace": "{work}", "zenSyncId": "t-docs", "zenStaticLabel": "Team docs", "groupId": "f-1",
         "_zenPinnedInitialState": {"entry": {"url": "https://docs.example.com/home", "title": "Docs"}}},
        {"entries": [{"url": "about:blank"}], "index": 1, "pinned": true, "zenWorkspace": "{work}", "zenSyncId": "t-empty", "groupId": "f-2"},
        {"entries": [{"url": "https://news.example.com", "title": "News"}], "index": 1, "pinned": false, "zenWorkspace": "{personal}", "zenSyncId": "t-news"},
        {"entries": [{"url": "https://peek.example.com"}], "index": 1, "zenWorkspace": "{personal}", "zenSyncId": "t-glance", "zenIsGlance": true},
        {"entries": [{"url": "https://feed.example.com/1"}], "index": 1, "pinned": true, "zenWorkspace": "{personal}", "zenSyncId": "t-live", "groupId": "f-live"},
        {"entries": [{"url": "about:preferences"}], "index": 1, "pinned": true, "zenWorkspace": "{personal}", "zenSyncId": "t-prefs"},
        {"entries": [{"url": "https://left.example.com"}], "index": 1, "pinned": true, "zenWorkspace": "{work}", "zenSyncId": "t-in-split", "groupId": "sv-1"},
        {"entries": [{"url": "https://right.example.com"}], "index": 1, "pinned": true, "zenWorkspace": "{work}", "zenSyncId": "t-in-split-2", "groupId": "sv-1"}
      ],
      "folders": [
        {"id": "f-1", "name": "Projects", "pinned": true, "collapsed": false, "parentId": null, "workspaceId": "{work}", "emptyTabIds": [], "splitViewGroup": false},
        {"id": "f-2", "name": "Archive", "pinned": true, "collapsed": true, "parentId": "f-1", "workspaceId": "{work}", "emptyTabIds": ["t-empty"], "splitViewGroup": false},
        {"id": "f-live", "name": "Feed", "pinned": true, "isLiveFolder": true, "workspaceId": "{personal}", "emptyTabIds": []},
        {"id": "sv-1", "pinned": true, "splitViewGroup": true, "parentId": "f-1", "emptyTabIds": []}
      ],
      "splitViewData": [
        {"groupId": "sv-1", "gridType": "vsep", "tabs": ["t-in-split", "t-in-split-2"],
         "layoutTree": {"type": "splitter", "direction": "row", "sizeInParent": 100, "children": []}}
      ]
    }
    """.trimIndent()
}
