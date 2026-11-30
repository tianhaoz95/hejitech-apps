// Clean, dependency-free HTML renderers for standalone Markdown (.md) and delimited (.csv/.tsv)
// entry files when viewed in a browser or Folio workspace. Raw fetches (without Accept: text/html
// or with ?raw=1) always receive the original file untouched.

function esc(s: string): string {
  return s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
}

function safeHref(url: string): string {
  const u = url.trim();
  if (/^(https?:|mailto:|#|\.{0,2}\/|[a-z0-9_.-]+\/|[a-z0-9_.-]+\.[a-z0-9]+$)/i.test(u)) return esc(u);
  return "#";
}

function inlineMd(raw: string): string {
  // Stash inline code spans first so formatting inside backticks isn't touched.
  const code: string[] = [];
  let s = raw.replace(/`([^`]+)`/g, (_, c) => {
    const i = code.length;
    code.push(`<code>${esc(c)}</code>`);
    return `\u0000C${i}\u0000`;
  });
  s = esc(s);
  // Links [text](url)
  s = s.replace(/\[([^\]]+)\]\(([^)\s]+)\)/g, (_, label, url) => `<a href="${safeHref(url)}" target="_blank" rel="noopener">${label}</a>`);
  // Bold, italic, strikethrough
  s = s.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  s = s.replace(/__([^_]+)__/g, "<strong>$1</strong>");
  s = s.replace(/(^|[^\w])\*([^*]+)\*(?!\w)/g, "$1<em>$2</em>");
  s = s.replace(/~~([^~]+)~~/g, "<del>$1</del>");
  // Restore code spans
  return s.replace(/\u0000C(\d+)\u0000/g, (_, i) => code[Number(i)] ?? "");
}

export function renderMarkdownBody(md: string): string {
  const lines = md.replace(/\r\n?/g, "\n").split("\n");
  const out: string[] = [];
  let i = 0;

  while (i < lines.length) {
    const line = lines[i];

    // Blank line
    if (!line.trim()) {
      i++;
      continue;
    }

    // Fenced code block
    const fence = line.match(/^```([\w-]*)\s*$/);
    if (fence) {
      const buf: string[] = [];
      i++;
      while (i < lines.length && !/^```\s*$/.test(lines[i])) {
        buf.push(lines[i]);
        i++;
      }
      if (i < lines.length) i++;
      out.push(`<pre><code${fence[1] ? ` class="lang-${esc(fence[1])}"` : ""}>${esc(buf.join("\n"))}</code></pre>`);
      continue;
    }

    // Heading
    const h = line.match(/^(#{1,6})\s+(.+?)\s*#*$/);
    if (h) {
      const level = h[1].length;
      out.push(`<h${level}>${inlineMd(h[2])}</h${level}>`);
      i++;
      continue;
    }

    // Horizontal rule
    if (/^(\*{3,}|-{3,}|_{3,})\s*$/.test(line.trim())) {
      out.push("<hr>");
      i++;
      continue;
    }

    // Blockquote
    if (/^>\s?/.test(line)) {
      const buf: string[] = [];
      while (i < lines.length && /^>\s?/.test(lines[i])) {
        buf.push(lines[i].replace(/^>\s?/, ""));
        i++;
      }
      out.push(`<blockquote>${renderMarkdownBody(buf.join("\n"))}</blockquote>`);
      continue;
    }

    // GFM Table (header + separator row)
    if (line.includes("|") && i + 1 < lines.length && /^\s*\|?(\s*:?-+:?\s*\|)+\s*:?-+:?\s*\|?\s*$/.test(lines[i + 1])) {
      const splitRow = (r: string) =>
        r
          .trim()
          .replace(/^\|/, "")
          .replace(/\|$/, "")
          .split("|")
          .map((c) => c.trim());
      const headers = splitRow(line);
      i += 2;
      const bodyRows: string[][] = [];
      while (i < lines.length && lines[i].includes("|") && lines[i].trim()) {
        bodyRows.push(splitRow(lines[i]));
        i++;
      }
      const thead = `<thead><tr>${headers.map((c) => `<th>${inlineMd(c)}</th>`).join("")}</tr></thead>`;
      const tbody = `<tbody>${bodyRows.map((r) => `<tr>${headers.map((_, idx) => `<td>${inlineMd(r[idx] ?? "")}</td>`).join("")}</tr>`).join("")}</tbody>`;
      out.push(`<div class="tbl-wrap"><table>${thead}${tbody}</table></div>`);
      continue;
    }

    // Unordered list
    if (/^\s*[-*+]\s+/.test(line)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*[-*+]\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*[-*+]\s+/, ""));
        i++;
      }
      out.push(`<ul>${items.map((it) => `<li>${inlineMd(it)}</li>`).join("")}</ul>`);
      continue;
    }

    // Ordered list
    if (/^\s*\d+\.\s+/.test(line)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
        items.push(lines[i].replace(/^\s*\d+\.\s+/, ""));
        i++;
      }
      out.push(`<ol>${items.map((it) => `<li>${inlineMd(it)}</li>`).join("")}</ol>`);
      continue;
    }

    // Paragraph
    const para: string[] = [];
    while (
      i < lines.length &&
      lines[i].trim() &&
      !/^(#{1,6}\s|```|>\s?|\s*[-*+]\s+|\s*\d+\.\s+|(\*{3,}|-{3,}|_{3,})\s*$)/.test(lines[i])
    ) {
      para.push(lines[i]);
      i++;
    }
    out.push(`<p>${inlineMd(para.join(" "))}</p>`);
  }

  return out.join("\n");
}

/** Parses RFC-4180 CSV or TSV into rows of cells. */
export function parseDelimited(text: string, delimiter: "," | "\t"): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = "";
  let inQuotes = false;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === '"') {
        if (text[i + 1] === '"') {
          cell += '"';
          i++;
        } else {
          inQuotes = false;
        }
      } else {
        cell += ch;
      }
    } else if (ch === '"' && !cell) {
      inQuotes = true;
    } else if (ch === delimiter) {
      row.push(cell);
      cell = "";
    } else if (ch === "\r" || ch === "\n") {
      if (ch === "\r" && text[i + 1] === "\n") i++;
      row.push(cell);
      if (row.some((c) => c.length > 0)) rows.push(row);
      row = [];
      cell = "";
    } else {
      cell += ch;
    }
  }
  if (cell.length > 0 || row.length > 0) {
    row.push(cell);
    if (row.some((c) => c.length > 0)) rows.push(row);
  }
  return rows;
}

const DOC_STYLE = `
  :root { color-scheme: light dark; --bg: #fff; --fg: #1c1c1a; --muted: #66665f; --line: #e5e3dc; --surface: #f7f6f2; --accent: #1e2a78; }
  @media (prefers-color-scheme: dark) {
    :root { --bg: #161615; --fg: #ecebe6; --muted: #9e9d95; --line: #2f2e2a; --surface: #20201e; --accent: #8f9bff; }
  }
  * { box-sizing: border-box; }
  body { margin: 0; background: var(--bg); color: var(--fg); font: 16px/1.65 ui-sans-serif, system-ui, -apple-system, "Segoe UI", sans-serif; }
  main { max-width: 780px; margin: 0 auto; padding: 32px 24px 64px; }
  main.wide { max-width: 1200px; }
  .doc-bar { display: flex; align-items: center; gap: 10px; padding-bottom: 14px; margin-bottom: 24px; border-bottom: 1px solid var(--line); font-size: 13px; color: var(--muted); }
  .doc-bar a { margin-left: auto; color: var(--accent); text-decoration: none; }
  .doc-bar a:hover { text-decoration: underline; }
  h1, h2, h3, h4 { line-height: 1.25; margin: 1.5em 0 0.5em; }
  h1 { font-size: 1.9em; margin-top: 0; }
  h2 { font-size: 1.4em; border-bottom: 1px solid var(--line); padding-bottom: 6px; }
  p, ul, ol, blockquote, pre { margin: 0 0 1em; }
  ul, ol { padding-left: 1.5em; }
  a { color: var(--accent); }
  code { font: 0.9em/1.4 ui-monospace, SFMono-Regular, Menlo, monospace; background: var(--surface); padding: 2px 5px; border-radius: 4px; }
  pre { background: var(--surface); border: 1px solid var(--line); border-radius: 8px; padding: 14px 16px; overflow: auto; }
  pre code { background: none; padding: 0; }
  blockquote { border-left: 3px solid var(--line); margin-left: 0; padding: 2px 0 2px 16px; color: var(--muted); }
  hr { border: 0; border-top: 1px solid var(--line); margin: 24px 0; }
  .tbl-wrap { overflow-x: auto; border: 1px solid var(--line); border-radius: 8px; margin-bottom: 1.2em; }
  table { border-collapse: collapse; width: 100%; font-size: 14px; }
  th, td { text-align: left; padding: 8px 12px; border-bottom: 1px solid var(--line); vertical-align: top; }
  th { background: var(--surface); font-weight: 600; position: sticky; top: 0; }
  tr:last-child td { border-bottom: 0; }
`;

export function renderMarkdownDocument(path: string, content: string): string {
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(path)}</title>
<style>${DOC_STYLE}</style>
</head>
<body>
<main>
  <div class="doc-bar"><span>${esc(path)}</span><a href="?raw=1">Raw</a></div>
  ${renderMarkdownBody(content)}
</main>
</body>
</html>`;
}

export function renderDelimitedDocument(path: string, content: string, delimiter: "," | "\t"): string {
  const rows = parseDelimited(content, delimiter);
  const maxCols = rows.reduce((n, r) => Math.max(n, r.length), 0);
  const head = rows[0] ?? [];
  const body = rows.slice(1);
  const thead = head.length
    ? `<thead><tr>${Array.from({ length: maxCols }, (_, i) => `<th>${esc(head[i] ?? "")}</th>`).join("")}</tr></thead>`
    : "";
  const tbody = `<tbody>${body
    .map((r) => `<tr>${Array.from({ length: maxCols }, (_, i) => `<td>${esc(r[i] ?? "")}</td>`).join("")}</tr>`)
    .join("")}</tbody>`;
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(path)}</title>
<style>${DOC_STYLE}</style>
</head>
<body>
<main class="wide">
  <div class="doc-bar"><span>${esc(path)}</span><span>·</span><span>${body.length} row${body.length === 1 ? "" : "s"}, ${maxCols} col${maxCols === 1 ? "" : "s"}</span><a href="?raw=1">Raw</a></div>
  ${rows.length ? `<div class="tbl-wrap"><table>${thead}${tbody}</table></div>` : `<p style="color:var(--muted)">Empty file.</p>`}
</main>
</body>
</html>`;
}
