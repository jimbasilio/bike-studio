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
            InstalledApp("org.mozilla.firefox", null, "Firefox", AppCategory.WATCH, 0),
            InstalledApp("com.android.chrome", null, "Chrome", AppCategory.WATCH, 0),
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
        val expanded = AppCatalog.defaultPinned(installed, limit = 8)
        assertFalse(expanded.contains("com.plexapp.android"))
        assertFalse(expanded.contains("org.mozilla.firefox"))
        assertFalse(expanded.contains("com.android.chrome"))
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

    @Test
    fun `resolveHero honors explicit pin over OpenRide and falls back cleanly if uninstalled`() {
        val installed = listOf(
            InstalledApp(AppCatalog.PKG_OPENRIDE, null, "OpenRide", AppCategory.RIDE, 0),
            InstalledApp(AppCatalog.PKG_GRUPETTO, null, "Grupetto", AppCategory.RIDE, 0),
            InstalledApp("com.zwift.zwiftgame", null, "Zwift", AppCategory.RIDE, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
        )

        // Explicit Zwift pin wins even when OpenRide is installed on API 29+
        val pinned = AppCatalog.resolveHero("com.zwift.zwiftgame", OpenRideVariant.STANDARD, installed, apiLevel = 29)
        assertTrue(pinned is HeroResolution.Resolved)
        assertEquals("com.zwift.zwiftgame", (pinned as HeroResolution.Resolved).app.packageName)
        assertTrue(pinned.isExplicitPin)

        // If pinned app is uninstalled, falls back automatically to OpenRide on API 29+
        val withoutZwift = installed.filter { it.packageName != "com.zwift.zwiftgame" }
        val fallback = AppCatalog.resolveHero("com.zwift.zwiftgame", OpenRideVariant.STANDARD, withoutZwift, apiLevel = 29)
        assertTrue(fallback is HeroResolution.Resolved)
        assertEquals(AppCatalog.PKG_OPENRIDE, (fallback as HeroResolution.Resolved).app.packageName)
        assertFalse(fallback.isExplicitPin)
    }

    @Test
    fun `resolveHero auto-promotes Grupetto on Android 7-9 and dedupes from default shelf`() {
        val installed = listOf(
            InstalledApp(AppCatalog.PKG_GRUPETTO, null, "Grupetto", AppCategory.RIDE, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
            InstalledApp("org.smarttube.stable", null, "SmartTube", AppCategory.WATCH, 0),
            InstalledApp("com.spotify.music", null, "Spotify", AppCategory.LISTEN, 0),
        )

        val hero = AppCatalog.resolveHero(null, OpenRideVariant.STANDARD, installed, apiLevel = 24)
        assertTrue(hero is HeroResolution.Resolved)
        assertEquals(AppCatalog.PKG_GRUPETTO, (hero as HeroResolution.Resolved).app.packageName)

        // Grupetto should not duplicate into the right-hand default shelf
        val pins = AppCatalog.defaultPinned(installed, heroPackage = hero.app.packageName)
        assertFalse(pins.contains(AppCatalog.PKG_GRUPETTO))
        assertEquals(listOf("com.netflix.mediaclient", "org.smarttube.stable", "com.spotify.music"), pins)
    }

    @Test
    fun `resolveHero picks single ride sim or asks rider when multiple sims or streaming only`() {
        val zwiftOnly = listOf(
            InstalledApp("com.zwift.zwiftgame", null, "Zwift", AppCategory.RIDE, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
        )
        val single = AppCatalog.resolveHero(null, OpenRideVariant.STANDARD, zwiftOnly, apiLevel = 28)
        assertTrue(single is HeroResolution.Resolved)
        assertEquals("com.zwift.zwiftgame", (single as HeroResolution.Resolved).app.packageName)

        val twoSims = zwiftOnly + InstalledApp("com.rouvy.app", null, "ROUVY", AppCategory.RIDE, 0)
        val ambiguous = AppCatalog.resolveHero(null, OpenRideVariant.STANDARD, twoSims, apiLevel = 28)
        assertEquals(HeroResolution.ChoosePrimary, ambiguous)

        val mediaOnly = listOf(InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0))
        val none = AppCatalog.resolveHero(null, OpenRideVariant.STANDARD, mediaOnly, apiLevel = 24)
        assertEquals(HeroResolution.ChoosePrimary, none)
    }

    @Test
    fun `allAppsOrdered places Ride and Watch apps first and Tools last deterministically`() {
        val installed = listOf(
            InstalledApp("com.android.gallery3d", null, "Gallery", AppCategory.TOOLS, 0),
            InstalledApp("com.android.settings", null, "Settings", AppCategory.TOOLS, 0),
            InstalledApp(AppCatalog.PKG_AFFERFREE, null, "AfferFree", AppCategory.TOOLS, 0),
            InstalledApp("com.spotify.music", null, "Spotify", AppCategory.LISTEN, 0),
            InstalledApp("com.silicondust.view", null, "HDHomeRun", AppCategory.OTHER, 0),
            InstalledApp("com.wbd.stream", null, "Max", AppCategory.WATCH, 0),
            InstalledApp("com.hbo.hbonow", null, "Max", AppCategory.WATCH, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
            InstalledApp(AppCatalog.PKG_OPENRIDE, null, "OpenRide", AppCategory.RIDE, 0),
            InstalledApp("com.zwift.zwiftgame", null, "Zwift", AppCategory.RIDE, 0),
            InstalledApp(AppCatalog.PKG_GRUPETTO, null, "Grupetto", AppCategory.RIDE, 0),
            InstalledApp("org.smarttube.stable", null, "SmartTube", AppCategory.WATCH, 0),
            InstalledApp("example.zeta", null, "Zebra", AppCategory.OTHER, 0),
            InstalledApp("example.alpha", null, "apple", AppCategory.OTHER, 0),
        )
        val ordered = AppCatalog.allAppsOrdered(installed).map { it.packageName }
        assertEquals(
            listOf(
                AppCatalog.PKG_GRUPETTO,
                "com.zwift.zwiftgame",
                AppCatalog.PKG_OPENRIDE,
                "com.netflix.mediaclient",
                "org.smarttube.stable",
                "com.hbo.hbonow",
                "com.wbd.stream",
                "com.spotify.music",
                "example.alpha",
                "com.silicondust.view",
                "example.zeta",
                "com.android.settings",
                AppCatalog.PKG_AFFERFREE,
                "com.android.gallery3d",
            ),
            ordered,
        )
    }

    @Test
    fun `metrolist and app stores are classified cleanly and stores sort deterministically`() {
        val (metroName, metroCat, _) = AppCatalog.classify("com.metrolist.music", "Metrolist", null)
        assertEquals("Metrolist", metroName)
        assertEquals(AppCategory.LISTEN, metroCat)

        val (obtName, obtCat, _) = AppCatalog.classify("dev.imranr.obtainium", "Obtainium", null)
        assertEquals("Obtainium", obtName)
        assertEquals(AppCategory.TOOLS, obtCat)

        val installed = listOf(
            InstalledApp("org.fdroid.fdroid", null, "F-Droid", AppCategory.TOOLS, 0),
            InstalledApp("com.netflix.mediaclient", null, "Netflix", AppCategory.WATCH, 0),
            InstalledApp("dev.imranr.obtainium.fdroid", null, "Obtainium", AppCategory.TOOLS, 0),
            InstalledApp("com.aurora.store", null, "Aurora Store", AppCategory.TOOLS, 0),
            InstalledApp("dev.imranr.obtainium", null, "Obtainium", AppCategory.TOOLS, 0),
            InstalledApp("com.metrolist.music", null, "Metrolist", AppCategory.LISTEN, 0),
        )
        val stores = AppCatalog.installedAppStores(installed).map { it.packageName }
        assertEquals(
            listOf("com.aurora.store", "dev.imranr.obtainium", "org.fdroid.fdroid"),
            stores,
        )

        // Metrolist auto-pins cleanly into the default shelf when Spotify isn't installed
        val pins = AppCatalog.defaultPinned(installed, heroPackage = AppCatalog.PKG_OPENRIDE)
        assertEquals(listOf("com.netflix.mediaclient", "com.metrolist.music"), pins)

        assertTrue(AppCatalog.appStoreDescription("com.aurora.store").contains("Netflix"))
        assertTrue(AppCatalog.appStoreDescription("dev.imranr.obtainium").contains("Metrolist"))
    }
}
