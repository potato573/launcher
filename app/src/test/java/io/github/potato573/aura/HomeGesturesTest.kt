package io.github.potato573.aura

import io.github.potato573.aura.model.HomeAction
import io.github.potato573.aura.model.HomeGesture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGesturesTest {

    @Test
    fun unknownIdsFallBackToTheDefault() {
        assertEquals(HomeAction.NONE, HomeAction.of("teleport", HomeGesture.DOUBLE_TAP.default))
        // Actions that used to need the removed accessibility service now fall back safely.
        assertEquals(HomeAction.NONE, HomeAction.of("lock", HomeGesture.DOUBLE_TAP.default))
        assertEquals(HomeAction.NONE, HomeAction.of("none", HomeAction.DRAWER))
    }

    @Test
    fun idsAreUnique() {
        assertEquals(HomeAction.entries.size, HomeAction.entries.map { it.id }.toSet().size)
        assertTrue(HomeAction.entries.none { it.id == "lock" || it.id == "recents" })
    }
}
