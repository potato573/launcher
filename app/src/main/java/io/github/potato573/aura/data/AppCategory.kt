package io.github.potato573.aura.data

import android.content.pm.ApplicationInfo
import io.github.potato573.aura.R

/**
 * Drawer groups, read from the category each app declares in its manifest (Android 8+).
 * Apps that declare none fall under [OTHER]; nothing is guessed from names.
 */
enum class AppCategory(val label: Int) {
    ALL(R.string.cat_all),
    GAME(R.string.cat_game),
    SOCIAL(R.string.cat_social),
    MEDIA(R.string.cat_media),
    PHOTO(R.string.cat_photo),
    PRODUCTIVITY(R.string.cat_productivity),
    INFO(R.string.cat_info),
    OTHER(R.string.cat_other);

    companion object {
        fun of(app: AppEntry): AppCategory {
            val info = app.info.applicationInfo ?: return OTHER
            @Suppress("DEPRECATION")
            if (info.flags and ApplicationInfo.FLAG_IS_GAME != 0) return GAME
            return when (info.category) {
                ApplicationInfo.CATEGORY_GAME -> GAME
                ApplicationInfo.CATEGORY_SOCIAL -> SOCIAL
                ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> MEDIA
                ApplicationInfo.CATEGORY_IMAGE -> PHOTO
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> PRODUCTIVITY
                ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_MAPS -> INFO
                else -> OTHER
            }
        }
    }
}
