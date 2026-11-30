package io.github.potato573.aura

import io.github.potato573.aura.badge.Badges
import io.github.potato573.aura.model.IconTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BadgesTest {
    @Test fun countsNotificationsWithoutNumberAsOne() {
        assertEquals(0, Badges.countFor(emptyList()))
        assertEquals(3, Badges.countFor(listOf(0, 0, 0)))
        assertEquals(7, Badges.countFor(listOf(5, 0, 1)))
        assertEquals(999, Badges.countFor(listOf(5000)))
    }

    @Test fun iconThemeIdsResolve() {
        assertEquals(IconTheme.ACCENT, IconTheme.of("nonsense"))
        assertEquals("sea", IconTheme.of("sea"))
        // Every id after ACCENT and MULTI is a preset except CUSTOM, which has no fixed tint.
        for (id in IconTheme.IDS.drop(2).filter { it != IconTheme.CUSTOM }) assertNotNull(IconTheme.preset(id))
        assertEquals(null, IconTheme.preset(IconTheme.CUSTOM))
        // Same app always gets the same colours.
        assertEquals(IconTheme.multiFor("com.whatsapp").id, IconTheme.multiFor("com.whatsapp").id)
    }
}
