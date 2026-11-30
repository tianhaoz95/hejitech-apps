import { describe, expect, it } from "vitest";
import { parseDelimited, renderDelimitedDocument, renderMarkdownDocument } from "../src/worker/doc-render.ts";

describe("doc-render", () => {
  it("renders markdown headings, lists, code, tables and escapes raw HTML", () => {
    const html = renderMarkdownDocument(
      "spec.md",
      [
        "# Hello <script>alert(1)</script>",
        "",
        "A paragraph with **bold**, `code`, and [link](https://example.com) plus [bad](javascript:alert(1)).",
        "",
        "| Name | Value |",
        "| --- | --- |",
        "| Alpha | 42 |",
        "",
        "- one",
        "- two",
      ].join("\n")
    );
    expect(html).toContain("<h1>Hello &lt;script&gt;alert(1)&lt;/script&gt;</h1>");
    expect(html).not.toContain("<script>alert(1)</script>");
    expect(html).toContain("<strong>bold</strong>");
    expect(html).toContain("<code>code</code>");
    expect(html).toContain('href="https://example.com"');
    expect(html).toContain('href="#"');
    expect(html).toContain("<th>Name</th>");
    expect(html).toContain("<td>Alpha</td>");
    expect(html).toContain("<ul><li>one</li><li>two</li></ul>");
    expect(html).toContain('href="?raw=1"');
  });

  it("parses RFC-4180 CSV with quotes and escaped quotes and renders a table", () => {
    const rows = parseDelimited('Name,Note\n"Ada, Lovelace","Said ""hi"""\nBob,Simple', ",");
    expect(rows).toEqual([
      ["Name", "Note"],
      ["Ada, Lovelace", 'Said "hi"'],
      ["Bob", "Simple"],
    ]);
    const html = renderDelimitedDocument("metrics.csv", 'Name,Note\n"Ada, Lovelace","<tag>"', ",");
    expect(html).toContain("<th>Name</th>");
    expect(html).toContain("<td>Ada, Lovelace</td>");
    expect(html).toContain("<td>&lt;tag&gt;</td>");
    expect(html).toContain("1 row, 2 cols");
  });
});
