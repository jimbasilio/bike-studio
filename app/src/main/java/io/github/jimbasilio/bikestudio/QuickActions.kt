package io.github.jimbasilio.bikestudio

enum class QuickActionSurface {
    HERO,
    TILE,
    ALL_APPS,
}

enum class QuickAction {
    CHANGE_MAIN_CARD,
    REPLACE,
    ADD_TO_HOME,
    REMOVE,
    CUSTOMIZE,
    APP_SETTINGS,
}

object QuickActions {
    fun forSurface(
        surface: QuickActionSurface,
        pkg: String,
        config: HomeConfig,
        heroPackage: String?,
        hasReplacements: Boolean,
    ): List<QuickAction> = buildList {
        when (surface) {
            QuickActionSurface.HERO -> {
                add(QuickAction.CHANGE_MAIN_CARD)
                add(QuickAction.CUSTOMIZE)
            }
            QuickActionSurface.TILE -> {
                if (hasReplacements) add(QuickAction.REPLACE)
                add(QuickAction.REMOVE)
                add(QuickAction.CUSTOMIZE)
            }
            QuickActionSurface.ALL_APPS -> {
                val isOnHome = pkg == heroPackage || pkg in config.visibleSlots()
                if (!isOnHome) add(QuickAction.ADD_TO_HOME)
            }
        }
        add(QuickAction.APP_SETTINGS)
    }
}
