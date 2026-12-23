package com.hejitech.kiln.core

import com.hejitech.kiln.core.term.FileBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files

class FileBundleTest {
    @Test fun roundTrip() {
        val a = Files.createTempDirectory("a").toFile(); val b = Files.createTempDirectory("b").toFile()
        a.resolve("plugins/tea/kiln.json").apply { parentFile.mkdirs() }.writeText("{}")
        a.resolve("plugins/tea/index.html").writeText("<p>tea</p>")
        a.resolve("other.txt").writeText("x")
        val out = ByteArrayOutputStream()
        assertEquals(2, FileBundle.write(a, listOf("plugins/tea"), out))
        val got = FileBundle.read(ByteArrayInputStream(out.toByteArray()), b)
        assertEquals(setOf("plugins/tea/kiln.json", "plugins/tea/index.html"), got.toSet())
        assertEquals("<p>tea</p>", b.resolve("plugins/tea/index.html").readText())
        assertFalse(b.resolve("other.txt").exists())
    }

    @Test fun refusesEscapes() {
        listOf("../x", "/etc/passwd", "a/../../b", "a//b", ".", "a\\b").forEach { assertFalse(it, FileBundle.safe(it)) }
        assertTrue(FileBundle.safe("plugins/tea/index.html"))
        val bad = ByteArrayOutputStream().also { DataOutputStream(it).apply { writeUTF("../evil"); writeLong(1); write(1); writeUTF("") } }
        val dest = Files.createTempDirectory("c").toFile()
        val r = runCatching { FileBundle.read(ByteArrayInputStream(bad.toByteArray()), dest) }
        assertTrue(r.isFailure)
        assertFalse(dest.parentFile.resolve("evil").exists())
    }
}
