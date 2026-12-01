/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

package com.benbrowser.core.importer

import com.benbrowser.core.json.Json
import com.benbrowser.core.json.asObject
import com.benbrowser.core.json.bool
import com.benbrowser.core.json.double
import com.benbrowser.core.json.int
import com.benbrowser.core.json.list
import com.benbrowser.core.json.obj
import com.benbrowser.core.json.str
import com.benbrowser.core.model.Rgb
import com.benbrowser.core.model.SpaceTheme
import com.benbrowser.core.model.SplitLayout
import com.benbrowser.core.model.TabKind
import com.benbrowser.core.model.ThemeColor

data class ZenSpace(
    val uuid: String,
    val name: String,
    val icon: String?,
    val containerId: Int?,
    val theme: SpaceTheme?,
    val position: Int,
)

data class ZenTab(
    /** Zen's tab element id (`zenSyncId`); split views refer to tabs by it. */
    val syncId: String?,
    val url: String,
    val title: String,
    val kind: TabKind,
    val spaceUuid: String?,
    val folderId: String?,
    val pinnedUrl: String?,
    val pinnedTitle: String?,
    val customTitle: String?,
)

data class ZenFolder(
    val id: String,
    val name: String,
    val parentId: String?,
    val spaceUuid: String?,
    val collapsed: Boolean,
)

data class ZenSplit(val tabSyncIds: List<String>, val layout: SplitLayout)

data class ZenImport(
    val spaces: List<ZenSpace>,
    val tabs: List<ZenTab>,
    val folders: List<ZenFolder>,
    val splits: List<ZenSplit>,
) {
    val pinnedCount: Int get() = tabs.count { it.kind != TabKind.NORMAL }
    val normalCount: Int get() = tabs.count { it.kind == TabKind.NORMAL }
}

/**
 * Reads Zen desktop's `zen-sessions.jsonlz4` (in the Zen profile folder) and
 * turns it into a [ZenImport]. Field names follow Zen 1.25b:
 * `ZenSessionManager.sys.mjs`, `ZenFolders.mjs` (storeDataForSessionStore),
 * `ZenViewSplitter.mjs` (storeDataForSessionStore) and Zen's TabState patch
 * (zenWorkspace, zenEssential, zenStaticLabel, zenSyncId, _zenPinnedInitialState).
 *
 * The parser is deliberately forgiving: unknown fields are ignored and missing
 * ones get defaults, so small format changes in Zen do not break the import.
 */
object ZenImporter {

    class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

    /** Accepts the compressed file, or plain JSON (for example a decompressed copy). */
    fun parse(bytes: ByteArray): ZenImport {
        val text = try {
            if (MozLz4.isMozLz4(bytes)) String(MozLz4.decompress(bytes), Charsets.UTF_8) else String(bytes, Charsets.UTF_8)
        } catch (e: MozLz4.FormatException) {
            throw ImportException("The file is damaged or not a Zen session file", e)
        }
        val root = try {
            Json.parse(text).asObject()
        } catch (e: Json.ParseException) {
            throw ImportException("The file is not valid JSON", e)
        } ?: throw ImportException("The file does not contain a Zen session")
        return parseRoot(root)
    }

    fun parseRoot(root: Map<String, Any?>): ZenImport {
        // zen-sessions.jsonlz4 holds the sidebar object directly; a Firefox-style
        // session (sessionstore.jsonlz4) keeps the same data per window.
        val sidebar = when {
            root.containsKey("spaces") || root.containsKey("tabs") -> root
            else -> root.list("windows").mapNotNull { it.asObject() }.firstOrNull { it.containsKey("spaces") }
                ?: root.list("windows").firstOrNull().asObject()
                ?: throw ImportException("No spaces or tabs found in this file")
        }

        val spaces = sidebar.list("spaces").mapNotNull { it.asObject() }.mapIndexedNotNull { i, s ->
            val uuid = s.str("uuid") ?: return@mapIndexedNotNull null
            ZenSpace(
                uuid = uuid,
                name = s.str("name")?.ifBlank { null } ?: "Space ${i + 1}",
                icon = s.str("icon")?.ifBlank { null },
                containerId = s.int("containerTabId"),
                theme = parseTheme(s.obj("theme")),
                position = s.int("position") ?: i,
            )
        }.sortedBy { it.position }

        // Folder records; split-view groups nested in folders are recorded there too.
        val folderRecords = sidebar.list("folders").mapNotNull { it.asObject() }
            .ifEmpty { sidebar.list("groups").mapNotNull { it.asObject() }.filter { it.bool("pinned") } }
        val splitGroupParent = HashMap<String, String?>()
        val emptyTabIds = HashSet<String>()
        val folders = ArrayList<ZenFolder>()
        for (f in folderRecords) {
            val id = f.str("id") ?: continue
            f.list("emptyTabIds").forEach { (it as? String)?.let(emptyTabIds::add) }
            if (f.bool("splitViewGroup") || f.bool("splitView")) {
                splitGroupParent[id] = f.str("parentId")
                continue
            }
            if (f.bool("isLiveFolder")) continue // Ben re-creates live folders from their source, not from a snapshot
            folders.add(
                ZenFolder(
                    id = id,
                    name = f.str("name")?.ifBlank { null } ?: "Folder",
                    parentId = f.str("parentId"),
                    spaceUuid = f.str("workspaceId"),
                    collapsed = f.bool("collapsed"),
                ),
            )
        }
        val folderIds = folders.map { it.id }.toSet()
        // Live-folder children and empty placeholders are dropped with their folder.
        val liveFolderIds = folderRecords.filter { it.bool("isLiveFolder") }.mapNotNull { it.str("id") }.toSet()

        val tabs = sidebar.list("tabs").mapNotNull { it.asObject() }.mapNotNull { t -> parseTab(t, emptyTabIds, liveFolderIds, splitGroupParent, folderIds) }

        val splits = sidebar.list("splitViewData").mapNotNull { it.asObject() }.mapNotNull { sv ->
            val ids = sv.list("tabs").mapNotNull { it as? String }
            if (ids.size < 2) null else ZenSplit(ids, SplitLayout.fromZen(sv.str("gridType")))
        }

        return ZenImport(spaces, tabs, folders, splits)
    }

    private fun parseTab(
        t: Map<String, Any?>,
        emptyTabIds: Set<String>,
        liveFolderIds: Set<String>,
        splitGroupParent: Map<String, String?>,
        folderIds: Set<String>,
    ): ZenTab? {
        if (t.bool("zenIsGlance") || t.bool("zenIsEmpty")) return null
        val syncId = t.str("zenSyncId")
        if (syncId != null && syncId in emptyTabIds) return null
        val entries = t.list("entries").mapNotNull { it.asObject() }
        val index = ((t.int("index") ?: entries.size) - 1).coerceIn(0, (entries.size - 1).coerceAtLeast(0))
        val entry = entries.getOrNull(index)
        val pinnedEntry = t.obj("_zenPinnedInitialState")?.obj("entry")
        val url = entry?.str("url") ?: pinnedEntry?.str("url") ?: return null
        if (url.startsWith("about:") && url != "about:blank" && entry != null) {
            // Internal desktop pages (about:preferences and so on) do not exist on Android.
            if (!url.startsWith("about:reader")) return null
        }
        val groupId = t.str("groupId")
        if (groupId != null && groupId in liveFolderIds) return null
        val folderId = when {
            groupId == null -> null
            groupId in folderIds -> groupId
            groupId in splitGroupParent -> splitGroupParent[groupId]?.takeIf { it in folderIds }
            else -> null
        }
        val kind = when {
            t.bool("zenEssential") -> TabKind.ESSENTIAL
            t.bool("pinned") -> TabKind.PINNED
            else -> TabKind.NORMAL
        }
        return ZenTab(
            syncId = syncId,
            url = url,
            title = entry?.str("title") ?: pinnedEntry?.str("title") ?: "",
            kind = kind,
            spaceUuid = t.str("zenWorkspace")?.ifBlank { null },
            folderId = folderId,
            pinnedUrl = pinnedEntry?.str("url"),
            pinnedTitle = pinnedEntry?.str("title"),
            customTitle = t.str("zenStaticLabel")?.ifBlank { null },
        )
    }

    private fun parseTheme(theme: Map<String, Any?>?): SpaceTheme? {
        if (theme == null) return null
        val colors = theme.list("gradientColors").mapNotNull { it.asObject() }.mapNotNull { c ->
            val rgb = c.list("c").mapNotNull { (it as? Number)?.toDouble() }
            if (rgb.size < 3) return@mapNotNull null
            ThemeColor(
                rgb = Rgb(rgb[0].toInt().coerceIn(0, 255), rgb[1].toInt().coerceIn(0, 255), rgb[2].toInt().coerceIn(0, 255)),
                isPrimary = c.bool("isPrimary"),
                isCustom = c.bool("isCustom"),
                algorithm = c.str("algorithm") ?: "",
                lightness = (c.int("lightness") ?: 50).coerceIn(0, 100),
            )
        }
        if (colors.isEmpty()) return null
        return SpaceTheme(
            colors = colors,
            opacity = (theme.double("opacity") ?: 0.5).coerceIn(0.0, 1.0),
            rotation = theme.int("rotation") ?: 45,
            texture = (theme.double("texture") ?: 0.0).coerceIn(0.0, 1.0),
        )
    }
}
