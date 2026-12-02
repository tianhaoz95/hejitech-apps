import XCTest
@testable import FolioKit

final class ArtifactReaderTests: XCTestCase {
    func testParsesSemanticHTMLAndStripsScriptsAndStyles() {
        let html = """
        <!doctype html>
        <html>
        <head>
          <title>Q4 Launch Plan &amp; Notes</title>
          <style>body { color: red; }</style>
        </head>
        <body>
          <script>console.log("ignore me");</script>
          <h1>Regional Rollout</h1>
          <p>Phased launch across <strong>US &amp; EU</strong>.</p>
          <ul>
            <li>US Launch: Dec 2</li>
            <li>EU Launch: Dec 9</li>
          </ul>
          <blockquote>Legal sign-off complete &mdash; ready to ship.</blockquote>
          <table>
            <tr><th>Region</th><th>Date</th></tr>
            <tr><td>EU</td><td>Dec 9</td></tr>
          </table>
        </body>
        </html>
        """

        let doc = ArtifactReader.parse(content: html, path: "index.html")
        XCTAssertEqual(doc.title, "Q4 Launch Plan & Notes")
        XCTAssertEqual(doc.blocks.count, 7)
        XCTAssertEqual(doc.blocks[0], .heading(id: 0, level: 1, text: "Regional Rollout"))
        XCTAssertEqual(doc.blocks[1], .paragraph(id: 1, text: "Phased launch across US & EU."))
        XCTAssertEqual(doc.blocks[2], .listItem(id: 2, text: "US Launch: Dec 2"))
        XCTAssertEqual(doc.blocks[3], .listItem(id: 3, text: "EU Launch: Dec 9"))
        XCTAssertEqual(doc.blocks[4], .quote(id: 4, text: "Legal sign-off complete — ready to ship."))
        XCTAssertEqual(doc.blocks[5], .row(id: 5, cells: ["Region", "Date"]))
        XCTAssertEqual(doc.blocks[6], .row(id: 6, cells: ["EU", "Dec 9"]))
    }

    func testFallsBackForDivOnlyHTML() {
        let html = "<div>First card</div><div>Second card &#x2713;</div>"
        let doc = ArtifactReader.parse(content: html, path: "index.html")
        XCTAssertEqual(doc.blocks.count, 2)
        XCTAssertEqual(doc.blocks[0], .paragraph(id: 0, text: "First card"))
        XCTAssertEqual(doc.blocks[1], .paragraph(id: 1, text: "Second card ✓"))
    }

    func testParsesMarkdown() {
        let md = """
        # Launch Checklist

        - Verify **billing**
        > Ship after legal review

        Final [link](https://example.com) note.
        """
        let doc = ArtifactReader.parse(content: md, path: "README.md")
        XCTAssertEqual(doc.title, "Launch Checklist")
        XCTAssertEqual(doc.blocks, [
            .heading(id: 0, level: 1, text: "Launch Checklist"),
            .listItem(id: 1, text: "Verify billing"),
            .quote(id: 2, text: "Ship after legal review"),
            .paragraph(id: 3, text: "Final link note."),
        ])
    }

    func testEntryFileSelectionPrefersIndexHTML() {
        let files = [
            FileView(path: "style.css", type: "text/css", size: 120, text: true),
            FileView(path: "README.md", type: "text/markdown", size: 200, text: true),
            FileView(path: "index.html", type: "text/html", size: 500, text: true),
        ]
        XCTAssertEqual(ArtifactReader.entryFile(from: files)?.path, "index.html")
    }
}
