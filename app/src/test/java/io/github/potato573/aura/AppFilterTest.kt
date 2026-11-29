package io.github.potato573.aura

import io.github.potato573.aura.icons.AppFilter
import io.github.potato573.aura.model.IconShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppFilterTest {

    private fun build(vararg elements: Pair<String, Map<String, String>>): AppFilter {
        val b = AppFilter.Builder()
        for ((name, attrs) in elements) b.element(name) { attrs[it] }
        return b.build()
    }

    @Test fun parsesComponentInfo() {
        assertEquals("com.a/com.a.Main", AppFilter.parseComponent("ComponentInfo{com.a/com.a.Main}"))
        assertEquals("com.a/.Main", AppFilter.parseComponent(" ComponentInfo{ com.a/.Main } "))
        assertNull(AppFilter.parseComponent("ComponentInfo{}"))
        assertNull(AppFilter.parseComponent("ComponentInfo{com.a/}"))
        assertNull(AppFilter.parseComponent("com.a/com.a.Main"))
        assertNull(AppFilter.parseComponent(null))
    }

    @Test fun mapsItemsAndRelativeClassNames() {
        val f = build(
            "item" to mapOf("component" to "ComponentInfo{com.a/com.a.Main}", "drawable" to "a_icon"),
            "item" to mapOf("component" to "ComponentInfo{com.b/.Start}", "drawable" to "b_icon"),
            "item" to mapOf("component" to "ComponentInfo{com.a/com.a.Main}", "drawable" to "dupe"),
            "item" to mapOf("component" to "broken", "drawable" to "x"),
            "item" to mapOf("component" to "ComponentInfo{com.c/com.c.M}", "drawable" to " "),
        )
        assertEquals("a_icon", f.drawableFor("com.a", "com.a.Main"))
        assertEquals("b_icon", f.drawableFor("com.b", "com.b.Start"))
        assertNull(f.drawableFor("com.c", "com.c.M"))
        assertEquals(2, f.components.size)
        assertFalse(f.hasFallback)
    }

    @Test fun readsFallbackImagesAndScale() {
        val f = build(
            "iconback" to mapOf("img1" to "back1", "img2" to "back2"),
            "iconmask" to mapOf("img1" to "mask"),
            "iconupon" to mapOf("img1" to "front"),
            "scale" to mapOf("factor" to "0.8"),
        )
        assertTrue(f.hasFallback)
        assertEquals(listOf("back1", "back2"), f.backs)
        assertEquals("mask", f.mask)
        assertEquals("front", f.front)
        assertEquals(0.8f, f.scale, 0.0001f)
        // Same key always gets the same back plate.
        assertEquals(f.backFor("com.x/A#0"), f.backFor("com.x/A#0"))
    }

    @Test fun ignoresSillyScale() {
        val f = build("scale" to mapOf("factor" to "40"))
        assertEquals(1f, f.scale, 0.0001f)
    }

    @Test fun shapeRadii() {
        assertEquals(IconShape.ROUNDED, IconShape.of(null))
        assertEquals(IconShape.CIRCLE, IconShape.of("circle"))
        assertEquals(0f, IconShape.SYSTEM.radius(100f), 0f)
        assertEquals(50f, IconShape.CIRCLE.radius(100f), 0f)
        val r = IconShape.ROUNDED.radius(100f)
        // Clearly rounded, but far from a circle.
        assertTrue(r in 20f..28f)
    }
}
