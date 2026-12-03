package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerFolderOrderTest {
    @Test
    fun ordersAppsAndFoldersTogether() {
        val items = listOf("0/apps/Camera", "folder/social", "0/apps/Maps")
        val order = listOf("0/apps/Maps", "0/apps/Camera", "folder/social")
        assertEquals(order, DrawerFolderOrder.apply(items, order) { it })
    }

    @Test
    fun missingAppsDoNotLoseTheOrderAndNewAppsFollow() {
        val saved = listOf("missing", "Maps", "Camera")
        assertEquals(
            listOf("Maps", "Camera", "New app"),
            DrawerFolderOrder.apply(listOf("Camera", "Maps", "New app"), saved) { it }
        )
    }

    @Test
    fun appIdentityIncludesItsProfile() {
        val keys = listOf("0/pkg/Main", "10/pkg/Main")
        assertEquals(keys.reversed(), DrawerFolderOrder.apply(keys, keys.reversed()) { it })
    }

    @Test
    fun savingOneFolderPreservesOtherFolders() {
        val first = DrawerFolderOrder.updated("{}", "#folder-one", listOf("Maps", "Camera"))
        val folder = DrawerFolderOrder.updated(first, "stable-id", listOf("Chat", "Mail"))
        assertEquals(listOf("Maps", "Camera"), DrawerFolderOrder.read(folder, "#folder-one"))
        assertEquals(listOf("Chat", "Mail"), DrawerFolderOrder.read(folder, "stable-id"))
    }

    @Test
    fun alphabeticalChoiceIsDistinctFromNoChoice() {
        assertNull(DrawerFolderOrder.read("{}", "all"))
        val sorted = DrawerFolderOrder.updated("{}", "all", emptyList())
        assertEquals(emptyList<String>(), DrawerFolderOrder.read(sorted, "all"))
    }

    @Test
    fun sortingOneFolderPreservesTheOtherFoldersOrder() {
        val first = DrawerFolderOrder.updated("{}", "one", listOf("Maps"))
        val both = DrawerFolderOrder.updated(first, "two", listOf("Mail"))
        val sorted = DrawerFolderOrder.updated(both, "one", emptyList())
        assertEquals(emptyList<String>(), DrawerFolderOrder.read(sorted, "one"))
        assertEquals(listOf("Mail"), DrawerFolderOrder.read(sorted, "two"))
    }

    @Test
    fun malformedStoredOrderFallsBackAndCanBeReplaced() {
        assertNull(DrawerFolderOrder.read("broken", "all"))
        val repaired = DrawerFolderOrder.updated("broken", "all", listOf("", "Maps", "Maps", "Camera"))
        assertEquals(listOf("Maps", "Camera"), DrawerFolderOrder.read(repaired, "all"))
    }
}
