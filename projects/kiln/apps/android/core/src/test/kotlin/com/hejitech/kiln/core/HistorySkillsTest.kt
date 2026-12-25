package com.hejitech.kiln.core

import com.hejitech.kiln.core.timeline.Item
import com.hejitech.kiln.core.timeline.Timeline
import org.junit.Assert.assertEquals
import org.junit.Test

/** The conversation list's titles and Settings → Skills (ported from the dsh-gaps branch). */
class HistorySkillsTest {
    @Test fun timelineTitle() {
        assertEquals("New conversation", Timeline().title())
        assertEquals("Photo", Timeline().withUser("", images = listOf("/x.jpg")).title())
        val t = Timeline().withNotice("hi").withUser("  Build me\n a tea   timer ").withUser("second")
        assertEquals("Build me a tea timer", t.title())
        assertEquals(80, Timeline().withUser("x".repeat(200)).title().length)
    }

    @Test fun timelinePreviewIsHowItEnded() {
        assertEquals(null, Timeline().withUser("hi").preview())
        val noAnswer = Timeline().withUser("How's my battery?").withNotice("That needs the main model.")
        assertEquals("That needs the main model.", noAnswer.preview())
        val answered = Timeline(noAnswer.items + Item.Agent("a1", "Your battery is at **100%**.\n\nAnything else?"))
        assertEquals("Your battery is at 100%. Anything else?", answered.preview())
        assertEquals(120, Timeline(listOf(Item.Agent("a", "y".repeat(300)))).preview()!!.length)
    }

    @Test fun frontMatterAndListing() {
        val root = java.nio.file.Files.createTempDirectory("skills").toFile()
        java.io.File(root, "tea/SKILL.md").apply { parentFile.mkdirs() }.writeText(
            "---\nname: tea-timer\ndescription: >\n  Builds tea timers\n  with presets\n---\n# Tea\n",
        )
        java.io.File(root, "quoted/SKILL.md").apply { parentFile.mkdirs() }.writeText("---\nname: \"a: b\"\ndescription: 'One line'\n---\n")
        java.io.File(root, "nofront/SKILL.md").apply { parentFile.mkdirs() }.writeText("# Just text\n")
        java.io.File(root, "empty").mkdirs()
        val list = com.hejitech.kiln.core.skills.Skills.list(listOf(root, java.io.File(root, "missing")))
        assertEquals(listOf("a: b", "nofront", "tea-timer"), list.map { it.name })
        assertEquals("Builds tea timers with presets", list.last().description)
        assertEquals("One line", list.first().description)
        root.deleteRecursively()
    }
}
