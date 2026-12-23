package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickActionsTest {
    private val sampleConfig = HomeConfig(
        layout = HomeLayout.THREE_APPS,
        slots = listOf(
            AppCatalog.PKG_GRUPETTO,
            "com.netflix.mediaclient",
            null,
            null,
            null,
        ),
    )

    @Test
    fun `hero includes change main card and customize, never remove, and ends with app settings`() {
        val actions = QuickActions.forSurface(
            surface = QuickActionSurface.HERO,
            pkg = AppCatalog.PKG_OPENRIDE,
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = true,
        )
        assertEquals(
            listOf(
                QuickAction.CHANGE_MAIN_CARD,
                QuickAction.CUSTOMIZE,
                QuickAction.APP_SETTINGS,
            ),
            actions,
        )
        assertFalse(QuickAction.REMOVE in actions)
    }

    @Test
    fun `tile with replacements shows replace, remove, customize, and app settings last`() {
        val actions = QuickActions.forSurface(
            surface = QuickActionSurface.TILE,
            pkg = "com.netflix.mediaclient",
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = true,
        )
        assertEquals(
            listOf(
                QuickAction.REPLACE,
                QuickAction.REMOVE,
                QuickAction.CUSTOMIZE,
                QuickAction.APP_SETTINGS,
            ),
            actions,
        )
    }

    @Test
    fun `tile without replacements omits replace and keeps app settings last`() {
        val actions = QuickActions.forSurface(
            surface = QuickActionSurface.TILE,
            pkg = "com.netflix.mediaclient",
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = false,
        )
        assertEquals(
            listOf(
                QuickAction.REMOVE,
                QuickAction.CUSTOMIZE,
                QuickAction.APP_SETTINGS,
            ),
            actions,
        )
        assertFalse(QuickAction.REPLACE in actions)
    }

    @Test
    fun `all apps shows add to home only when app is not on home or hero`() {
        val unpinned = QuickActions.forSurface(
            surface = QuickActionSurface.ALL_APPS,
            pkg = "com.spotify.music",
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = false,
        )
        assertEquals(
            listOf(QuickAction.ADD_TO_HOME, QuickAction.APP_SETTINGS),
            unpinned,
        )

        val pinned = QuickActions.forSurface(
            surface = QuickActionSurface.ALL_APPS,
            pkg = "com.netflix.mediaclient",
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = false,
        )
        assertEquals(listOf(QuickAction.APP_SETTINGS), pinned)

        val hero = QuickActions.forSurface(
            surface = QuickActionSurface.ALL_APPS,
            pkg = AppCatalog.PKG_OPENRIDE,
            config = sampleConfig,
            heroPackage = AppCatalog.PKG_OPENRIDE,
            hasReplacements = false,
        )
        assertEquals(listOf(QuickAction.APP_SETTINGS), hero)
    }

    @Test
    fun `every surface returns non-empty list ending with app settings`() {
        for (surface in QuickActionSurface.values()) {
            for (hasReplacements in listOf(true, false)) {
                val actions = QuickActions.forSurface(
                    surface = surface,
                    pkg = "com.example.app",
                    config = sampleConfig,
                    heroPackage = AppCatalog.PKG_OPENRIDE,
                    hasReplacements = hasReplacements,
                )
                assertTrue(actions.isNotEmpty())
                assertEquals(QuickAction.APP_SETTINGS, actions.last())
            }
        }
    }

    @Test
    fun `assignSlot swaps two filled slots without leaving a hole`() {
        val config = HomeConfig(
            layout = HomeLayout.THREE_APPS,
            slots = listOf("com.a", "com.b", "com.c", null, null),
        )
        val swapped = config.assignSlot(0, "com.c")
        assertEquals(listOf("com.c", "com.b", "com.a", null, null), swapped.slots)
    }

    @Test
    fun `assignSlot moves an existing app into an empty slot`() {
        val config = HomeConfig(
            layout = HomeLayout.THREE_APPS,
            slots = listOf("com.a", null, "com.b", null, null),
        )
        val moved = config.assignSlot(1, "com.b")
        assertEquals(listOf("com.a", "com.b", null, null, null), moved.slots)
    }

    @Test
    fun `assignSlot places a new app into target slot without disturbing others`() {
        val config = HomeConfig(
            layout = HomeLayout.THREE_APPS,
            slots = listOf("com.a", "com.b", "com.c", null, null),
        )
        val replaced = config.assignSlot(1, "com.d")
        assertEquals(listOf("com.a", "com.d", "com.c", null, null), replaced.slots)
    }
}
