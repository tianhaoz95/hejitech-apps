package com.hejitech.folio.core

import com.hejitech.folio.core.model.ArtifactReader
import com.hejitech.folio.core.model.FileView
import com.hejitech.folio.core.model.ReaderBlock
import org.junit.Assert.*
import org.junit.Test

class ArtifactReaderTest {

    @Test
    fun prefersIndexHtmlOverOtherFiles() {
        val files = listOf(
            FileView(path = "notes.md", text = true),
            FileView(path = "about.html", text = true),
            FileView(path = "index.html", text = true)
        )
        assertEquals("index.html", ArtifactReader.entryFile(files)?.path)
    }

    @Test
    fun parsesHtmlIntoStructuredBlocks() {
        val html = """
            <html>
              <head><title>Weekly Digest</title><style>body{color:red}</style></head>
              <body>
                <h1>Summary</h1>
                <p>Revenue grew &amp; churn fell.</p>
                <ul><li>Item one</li></ul>
                <blockquote>Great quarter</blockquote>
                <pre>val x = 1</pre>
                <table><tr><th>Metric</th><th>Value</th></tr></table>
              </body>
            </html>
        """.trimIndent()
        val doc = ArtifactReader.parse(html, "index.html")
        assertEquals("Weekly Digest", doc.title)
        assertEquals(6, doc.blocks.size)
        assertTrue(doc.blocks[0] is ReaderBlock.Heading)
        assertEquals("Revenue grew & churn fell.", (doc.blocks[1] as ReaderBlock.Paragraph).text)
        assertEquals("Item one", (doc.blocks[2] as ReaderBlock.ListItem).text)
        assertEquals("Great quarter", (doc.blocks[3] as ReaderBlock.Quote).text)
        assertEquals("val x = 1", (doc.blocks[4] as ReaderBlock.Code).text)
        assertEquals(listOf("Metric", "Value"), (doc.blocks[5] as ReaderBlock.Row).cells)
    }

    @Test
    fun parsesMarkdownHeadingsListsAndCode() {
        val md = """
            # Title
            Hello **world** with [link](https://example.com).

            - First
            > Quoted
            ```
            code()
            ```
        """.trimIndent()
        val doc = ArtifactReader.parse(md, "README.md")
        assertEquals("Title", doc.title)
        assertEquals(5, doc.blocks.size)
        assertEquals("Hello world with link.", (doc.blocks[1] as ReaderBlock.Paragraph).text)
        assertEquals("First", (doc.blocks[2] as ReaderBlock.ListItem).text)
        assertEquals("Quoted", (doc.blocks[3] as ReaderBlock.Quote).text)
        assertEquals("code()", (doc.blocks[4] as ReaderBlock.Code).text)
    }
}
