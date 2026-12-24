package com.hejitech.kiln.core

import com.hejitech.kiln.core.timeline.ToolGist
import org.junit.Assert.assertEquals
import org.junit.Test

class ToolGistTest {
    @Test fun aPathIsShown() = assertEquals("plugins/x/kiln.json", ToolGist.of("""{"content":"…","file_path":"plugins/x/kiln.json"}"""))

    @Test fun aTodoListIsCounted() = assertEquals(
        "3 steps · 1 done · now: Write index.html",
        ToolGist.of("""{"todos":[{"content":"Write kiln.json","status":"completed"},{"content":"Write index.html","status":"in_progress"},{"content":"Install","status":"pending"}]}"""),
    )

    @Test fun allDoneHasNoNext() = assertEquals("1 step · 1 done", ToolGist.of("""{"todos":[{"content":"Install","status":"completed"}]}"""))

    @Test fun otherArraysAreCounted() = assertEquals("2 items", ToolGist.of("""{"files":[{"path":"a"},{"path":"b"}]}"""))

    @Test fun notJsonIsCut() = assertEquals("plain", ToolGist.of("plain"))
}
