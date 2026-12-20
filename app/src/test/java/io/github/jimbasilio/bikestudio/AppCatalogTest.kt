package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCatalogTest {
    @Test
    fun `hides peloton internals and self packages`() {
        assertTrue(AppCatalog.isHiddenPackage("com.peloton.activity"))
        assertTrue(AppCatalog.isHiddenPackage("com.onepeloton.systempluginui"))
        assertTrue(AppCatalog.isHiddenPackage("io.github.jimbasilio.bikestudio"))
        assertFalse(AppCatalog.isHiddenPackage("com.netflix.mediaclient"))
        assertFalse(AppCatalog.isHiddenPackage(AppCatalog.PKG_OPENRIDE))
    }

    @Test
    fun `curated apps get expected labels and categories`() {
        val (name, cat, _) = AppCatalog.classify("org.smarttube.stable", "SmartTubeNext", null)
        assertEquals("SmartTube", name)
        assertEquals(AppCategory.WATCH, cat)

        val (plexName, plexCat, _) = AppCatalog.classify("com.plexapp.android", "Plex", null)
        assertEquals("Plex", plexName)
        assertEquals(AppCategory.WATCH, plexCat)

        val (galleryName, galleryCat, _) = AppCatalog.classify("com.android.gallery3d", "Gallery", null)
        assertEquals("Gallery", galleryName)
        assertEquals(AppCategory.TOOLS, galleryCat)

        val (chromeName, chromeCat, _) = AppCatalog.classify("com.android.chrome", "Chrome", null)
        assertEquals("Chrome", chromeName)
        assertEquals(AppCategory.WATCH, chromeCat)
    }

    @Test
    fun `default pinned defaults to top 3 verified landscape apps and skips Plex, OpenRide, and Tools`() {
        val installed = listOf(
            InstalledApp(AppCatalog.PKG_OPENRIDE, null, "OpenRide", AppCategory.RIDE, 0),
            InstalledApp(AppCatalog.PKG_GRUPETTO, null, "Grupetto", AppCategory.RIDE, 0),
            InstalledApp("com.android.settings", null, "Settings", AppCategory.TOOLS, 0),
            InstalledApp("com.android.gallery3d", null, "Gallery", AppCategory.TOOLS, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
            InstalledApp("com.plexapp.android", null, "Plex", AppCategory.WATCH, 0),
            InstalledApp("org.smarttube.stable", null, "SmartTube", AppCategory.WATCH, 0),
            InstalledApp("com.disney.disneyplus", null, "Disney+", AppCategory.WATCH, 0),
            InstalledApp("com.spotify.music", null, "Spotify", AppCategory.LISTEN, 0),
            InstalledApp("com.zwift.zwiftgame", null, "Zwift", AppCategory.RIDE, 0),
        )
        val pins = AppCatalog.defaultPinned(installed)
        assertEquals(
            listOf(
                AppCatalog.PKG_GRUPETTO,
                "com.netflix.mediaclient",
                "org.smarttube.stable",
            ),
            pins,
        )
        val expanded = AppCatalog.defaultPinned(installed, limit = 5)
        assertFalse(expanded.contains("com.plexapp.android"))
    }

    @Test
    fun `replacePinned preserves slot order and removePinned keeps remaining order`() {
        val initial = listOf(AppCatalog.PKG_GRUPETTO, "com.netflix.mediaclient", "org.smarttube.stable")
        val replaced = AppCatalog.replacePinned(initial, "com.netflix.mediaclient", "com.spotify.music")
        assertEquals(
            listOf(AppCatalog.PKG_GRUPETTO, "com.spotify.music", "org.smarttube.stable"),
            replaced,
        )
        val removed = AppCatalog.removePinned(replaced, "org.smarttube.stable")
        assertEquals(
            listOf(AppCatalog.PKG_GRUPETTO, "com.spotify.music"),
            removed,
        )
    }

    @Test
    fun `homeConfig preserves explicit empty slots without reflow and swaps deterministically`() {
        val cfg = HomeConfig.fromOrdered(
            listOf(AppCatalog.PKG_GRUPETTO, "com.netflix.mediaclient", "org.smarttube.stable"),
            HomeLayout.FIVE_APPS,
        )
        assertEquals(
            listOf(AppCatalog.PKG_GRUPETTO, "com.netflix.mediaclient", "org.smarttube.stable", null, null),
            cfg.visibleSlots(),
        )

        // Removing slot 1 leaves an explicit null in slot 1 — slot 2 does NOT shift left!
        val afterRemove = cfg.withSlot(1, null)
        assertEquals(
            listOf(AppCatalog.PKG_GRUPETTO, null, "org.smarttube.stable", null, null),
            afterRemove.visibleSlots(),
        )

        // Swapping slot 2 with slot 1 moves SmartTube cleanly into slot 1
        val afterSwap = afterRemove.swapSlots(2, 1)
        assertEquals(
            listOf(AppCatalog.PKG_GRUPETTO, "org.smarttube.stable", null, null, null),
            afterSwap.visibleSlots(),
        )

        // Switching layout back to THREE_APPS slices cleanly to 3 slots without losing slots 3..4
        val withFifth = afterSwap.withSlot(4, "com.plexapp.android")
        val compact = withFifth.copy(layout = HomeLayout.THREE_APPS)
        assertEquals(3, compact.visibleSlots().size)
        assertEquals("com.plexapp.android", compact.slots[4])
    }

    @Test
    fun `shelfCandidates excludes OpenRide and OpenRide Beta`() {
        val installed = listOf(
            InstalledApp(AppCatalog.PKG_OPENRIDE, null, "OpenRide", AppCategory.RIDE, 0),
            InstalledApp(AppCatalog.PKG_OPENRIDE_BETA, null, "OpenRide Beta", AppCategory.RIDE, 0),
            InstalledApp("com.plexapp.android", null, "Plex", AppCategory.WATCH, 0),
            InstalledApp("com.android.settings", null, "Settings", AppCategory.TOOLS, 0),
        )
        val candidates = AppCatalog.shelfCandidates(installed).map { it.packageName }
        assertFalse(candidates.contains(AppCatalog.PKG_OPENRIDE))
        assertFalse(candidates.contains(AppCatalog.PKG_OPENRIDE_BETA))
        assertEquals(listOf("com.plexapp.android", "com.android.settings"), candidates)
    }
}
