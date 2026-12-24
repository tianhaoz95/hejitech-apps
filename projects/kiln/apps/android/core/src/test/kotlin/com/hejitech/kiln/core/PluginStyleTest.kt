package com.hejitech.kiln.core

import com.hejitech.kiln.core.plugins.PluginStyle
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class PluginStyleTest {
    @Test fun kitVariablesPass() {
        val html = """<style>.x{color:var(--o-tint);border:1px solid var(--o-line)} /* #fff in a comment */</style>
            <a href="#add">add</a><svg><circle fill="#ff0000"/></svg>
            <div style="--value:.6"></div><script>ctx.fillStyle = '#123456'</script>"""
        assertEquals(emptyList<String>(), PluginStyle.check(mapOf("index.html" to html, "app.js" to "const c = 'rgb(1,2,3)'")))
    }

    @Test fun hardCodedColoursFail() {
        val p = PluginStyle.check(mapOf(
            "index.html" to """<style>body{background:#111}</style><button style="color: rgba(0,0,0,.5)">x</button>""",
            "style.css" to "@media (prefers-color-scheme: dark) { .a { color: hsl(0 0% 100%) } }",
        ))
        assertEquals(p.toString(), 3, p.size)
        assertTrue(p[0].startsWith("index.html: hard-coded colour #111, rgba()"))
        assertTrue(p[1].startsWith("style.css: hard-coded colour hsl()"))
        assertTrue(p[2].startsWith("style.css: prefers-color-scheme"))
    }
}
