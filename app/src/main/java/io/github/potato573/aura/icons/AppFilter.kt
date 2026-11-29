package io.github.potato573.aura.icons

/**
 * Plain-Kotlin model of an icon pack's appfilter.xml: which drawable replaces which
 * activity, plus the optional back/mask/front images and scale used for apps the pack does
 * not cover. Kept free of Android types so it is unit-tested on the JVM.
 */
class AppFilter(
    /** "package/class" -> drawable name. */
    val components: Map<String, String>,
    val backs: List<String>,
    val mask: String?,
    val front: String?,
    val scale: Float,
) {
    val hasFallback: Boolean get() = backs.isNotEmpty() || mask != null || front != null

    fun drawableFor(packageName: String, className: String): String? =
        components["$packageName/$className"]
            // Many packs list the class relative to the package ("pkg/.Main").
            ?: if (className.startsWith(packageName)) components["$packageName/${className.removePrefix(packageName)}"] else null

    /** Picks a back plate deterministically, so an app keeps the same one between runs. */
    fun backFor(key: String): String? = if (backs.isEmpty()) null else backs[Math.floorMod(key.hashCode(), backs.size)]

    class Builder {
        private val components = LinkedHashMap<String, String>()
        private val backs = ArrayList<String>()
        private var mask: String? = null
        private var front: String? = null
        private var scale = 1f

        /**
         * Feeds one XML element. [attr] returns the value of an attribute or null. Unknown
         * elements are ignored; a broken entry never stops the rest from loading.
         */
        fun element(name: String, attr: (String) -> String?) {
            when (name) {
                "item" -> {
                    val comp = parseComponent(attr("component")) ?: return
                    val drawable = attr("drawable")?.trim()?.takeIf { it.isNotEmpty() } ?: return
                    components.putIfAbsent(comp, drawable)
                }
                "iconback" -> {
                    // <iconback img1="a" img2="b"/>
                    var i = 1
                    while (true) {
                        val v = attr("img$i") ?: break
                        if (v.isNotBlank()) backs += v.trim()
                        i++
                    }
                }
                "iconmask" -> mask = attr("img1")?.trim()?.takeIf { it.isNotEmpty() }
                "iconupon" -> front = attr("img1")?.trim()?.takeIf { it.isNotEmpty() }
                "scale" -> attr("factor")?.toFloatOrNull()?.let { if (it in 0.1f..2f) scale = it }
            }
        }

        fun build() = AppFilter(components, backs, mask, front, scale)
    }

    companion object {
        /** "ComponentInfo{pkg/cls}" -> "pkg/cls"; null for anything malformed. */
        fun parseComponent(value: String?): String? {
            val v = value?.trim() ?: return null
            val start = v.indexOf('{')
            val end = v.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val inner = v.substring(start + 1, end).trim()
            val slash = inner.indexOf('/')
            if (slash <= 0 || slash == inner.length - 1) return null
            return inner
        }
    }
}
