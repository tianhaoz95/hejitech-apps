import Foundation

/// A watch-friendly structured representation of an artifact's entry file for Reader Mode.
public struct ReaderDocument: Equatable, Sendable {
    public var title: String?
    public var blocks: [ReaderBlock]

    public init(title: String? = nil, blocks: [ReaderBlock]) {
        self.title = title
        self.blocks = blocks
    }
}

public enum ReaderBlock: Equatable, Hashable, Sendable, Identifiable {
    case heading(id: Int, level: Int, text: String)
    case paragraph(id: Int, text: String)
    case listItem(id: Int, text: String)
    case quote(id: Int, text: String)
    case code(id: Int, text: String)
    case row(id: Int, cells: [String])

    public var id: Int {
        switch self {
        case .heading(let id, _, _),
             .paragraph(let id, _),
             .listItem(let id, _),
             .quote(let id, _),
             .code(let id, _),
             .row(let id, _):
            return id
        }
    }
}

/// Converts an artifact's HTML, Markdown, or plain-text entry file into clean Reader Mode blocks
/// suitable for native SwiftUI rendering on Apple Watch.
public enum ArtifactReader {
    /// Picks the best entry file to display in Reader Mode from an artifact's file manifest.
    public static func entryFile(from files: [FileView]) -> FileView? {
        if let index = files.first(where: { $0.path.lowercased() == "index.html" || $0.path.lowercased() == "index.htm" }) {
            return index
        }
        if let html = files.first(where: {
            let ext = ($0.path as NSString).pathExtension.lowercased()
            return ext == "html" || ext == "htm"
        }) {
            return html
        }
        if let md = files.first(where: {
            let lower = $0.path.lowercased()
            return lower == "readme.md" || lower.hasSuffix(".md") || lower.hasSuffix(".markdown")
        }) {
            return md
        }
        return files.first(where: { $0.text == true }) ?? files.first
    }

    public static func parse(content: String, path: String) -> ReaderDocument {
        let ext = (path as NSString).pathExtension.lowercased()
        if ext == "html" || ext == "htm" || content.lowercased().contains("<html") || content.lowercased().contains("<body") {
            return parseHTML(content)
        }
        if ext == "md" || ext == "markdown" {
            return parseMarkdown(content)
        }
        return parsePlainText(content)
    }

    // MARK: - HTML

    public static func parseHTML(_ raw: String) -> ReaderDocument {
        let title = extractTitle(raw)

        // Strip comments and non-content elements first.
        var html = raw
        html = stripPattern(html, pattern: "<!--[\\s\\S]*?-->")
        for tag in ["script", "style", "noscript", "svg", "template", "head"] {
            html = stripPattern(html, pattern: "<\(tag)\\b[^>]*>[\\s\\S]*?</\(tag)>")
        }

        // Convert <br> to newlines before stripping inline tags.
        html = replacePattern(html, pattern: "<br\\s*/?>", with: "\n")

        // Match semantic block elements in document order.
        let blockPattern = "<(h[1-6]|p|li|blockquote|pre|tr)\\b[^>]*>([\\s\\S]*?)</\\1>"
        var blocks: [ReaderBlock] = []
        var nextId = 0

        if let regex = try? NSRegularExpression(pattern: blockPattern, options: [.caseInsensitive]) {
            let ns = html as NSString
            let matches = regex.matches(in: html, range: NSRange(location: 0, length: ns.length))
            for m in matches {
                let tag = ns.substring(with: m.range(at: 1)).lowercased()
                let inner = ns.substring(with: m.range(at: 2))

                if tag == "tr" {
                    let cells = extractTableCells(inner)
                    if !cells.isEmpty {
                        blocks.append(.row(id: nextId, cells: cells))
                        nextId += 1
                    }
                    continue
                }

                if tag == "pre" {
                    let codeText = decodeEntities(stripAllTags(inner)).trimmingCharacters(in: .whitespacesAndNewlines)
                    if !codeText.isEmpty {
                        blocks.append(.code(id: nextId, text: codeText))
                        nextId += 1
                    }
                    continue
                }

                let text = cleanInline(inner)
                guard !text.isEmpty else { continue }

                if tag.hasPrefix("h"), let level = Int(tag.dropFirst()) {
                    blocks.append(.heading(id: nextId, level: level, text: text))
                } else if tag == "li" {
                    blocks.append(.listItem(id: nextId, text: text))
                } else if tag == "blockquote" {
                    blocks.append(.quote(id: nextId, text: text))
                } else {
                    blocks.append(.paragraph(id: nextId, text: text))
                }
                nextId += 1
            }
        }

        // Fallback for div-heavy / non-semantic HTML pages.
        if blocks.isEmpty {
            let separated = replacePattern(html, pattern: "</?(div|section|article|header|footer|main|aside|hr)[^>]*>", with: "\n\n")
            let plain = decodeEntities(stripAllTags(separated))
            for chunk in plain.components(separatedBy: "\n\n") {
                let cleaned = collapseWhitespace(chunk)
                if !cleaned.isEmpty {
                    blocks.append(.paragraph(id: nextId, text: cleaned))
                    nextId += 1
                }
            }
        }

        return ReaderDocument(title: title, blocks: blocks)
    }

    // MARK: - Markdown & Plain Text

    public static func parseMarkdown(_ raw: String) -> ReaderDocument {
        var blocks: [ReaderBlock] = []
        var nextId = 0
        var title: String?
        var paragraphLines: [String] = []
        var inCode = false
        var codeLines: [String] = []

        func flushParagraph() {
            let joined = collapseWhitespace(paragraphLines.joined(separator: " "))
            paragraphLines.removeAll()
            if !joined.isEmpty {
                blocks.append(.paragraph(id: nextId, text: stripMarkdownInline(joined)))
                nextId += 1
            }
        }

        for line in raw.components(separatedBy: .newlines) {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("```") {
                if inCode {
                    let code = codeLines.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
                    codeLines.removeAll()
                    if !code.isEmpty {
                        blocks.append(.code(id: nextId, text: code))
                        nextId += 1
                    }
                    inCode = false
                } else {
                    flushParagraph()
                    inCode = true
                }
                continue
            }
            if inCode {
                codeLines.append(line)
                continue
            }
            if trimmed.isEmpty {
                flushParagraph()
                continue
            }
            if trimmed.hasPrefix("#") {
                flushParagraph()
                let hashes = trimmed.prefix { $0 == "#" }
                let level = min(6, hashes.count)
                let text = stripMarkdownInline(trimmed.dropFirst(hashes.count).trimmingCharacters(in: .whitespaces))
                if !text.isEmpty {
                    if title == nil, level == 1 { title = text }
                    blocks.append(.heading(id: nextId, level: level, text: text))
                    nextId += 1
                }
            } else if trimmed.hasPrefix("- ") || trimmed.hasPrefix("* ") {
                flushParagraph()
                let text = stripMarkdownInline(String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces))
                if !text.isEmpty {
                    blocks.append(.listItem(id: nextId, text: text))
                    nextId += 1
                }
            } else if trimmed.hasPrefix("> ") {
                flushParagraph()
                let text = stripMarkdownInline(String(trimmed.dropFirst(2)).trimmingCharacters(in: .whitespaces))
                if !text.isEmpty {
                    blocks.append(.quote(id: nextId, text: text))
                    nextId += 1
                }
            } else {
                paragraphLines.append(trimmed)
            }
        }
        flushParagraph()
        return ReaderDocument(title: title, blocks: blocks)
    }

    public static func parsePlainText(_ raw: String) -> ReaderDocument {
        var blocks: [ReaderBlock] = []
        var nextId = 0
        for chunk in raw.components(separatedBy: "\n\n") {
            let cleaned = collapseWhitespace(chunk)
            if !cleaned.isEmpty {
                blocks.append(.paragraph(id: nextId, text: cleaned))
                nextId += 1
            }
        }
        return ReaderDocument(title: nil, blocks: blocks)
    }

    // MARK: - Helpers

    private static func extractTitle(_ html: String) -> String? {
        guard let regex = try? NSRegularExpression(pattern: "<title[^>]*>([\\s\\S]*?)</title>", options: [.caseInsensitive]) else { return nil }
        let ns = html as NSString
        guard let m = regex.firstMatch(in: html, range: NSRange(location: 0, length: ns.length)) else { return nil }
        let t = cleanInline(ns.substring(with: m.range(at: 1)))
        return t.isEmpty ? nil : t
    }

    private static func extractTableCells(_ rowHTML: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: "<(td|th)\\b[^>]*>([\\s\\S]*?)</\\1>", options: [.caseInsensitive]) else { return [] }
        let ns = rowHTML as NSString
        return regex.matches(in: rowHTML, range: NSRange(location: 0, length: ns.length)).compactMap { m in
            let text = cleanInline(ns.substring(with: m.range(at: 2)))
            return text.isEmpty ? nil : text
        }
    }

    private static func stripPattern(_ s: String, pattern: String) -> String {
        replacePattern(s, pattern: pattern, with: "")
    }

    private static func replacePattern(_ s: String, pattern: String, with replacement: String) -> String {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return s }
        return regex.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: (s as NSString).length), withTemplate: replacement)
    }

    private static func stripAllTags(_ s: String) -> String {
        replacePattern(s, pattern: "<[^>]+>", with: "")
    }

    private static func cleanInline(_ s: String) -> String {
        collapseWhitespace(decodeEntities(stripAllTags(s)))
    }

    private static func collapseWhitespace(_ s: String) -> String {
        s.components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.joined(separator: " ")
    }

    private static func stripMarkdownInline(_ s: String) -> String {
        var out = s
        out = replacePattern(out, pattern: "\\[([^\\]]+)\\]\\([^)]+\\)", with: "$1")
        out = out.replacingOccurrences(of: "**", with: "")
        out = out.replacingOccurrences(of: "__", with: "")
        out = out.replacingOccurrences(of: "`", with: "")
        return out
    }

    static func decodeEntities(_ s: String) -> String {
        var out = s
            .replacingOccurrences(of: "&nbsp;", with: " ")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&#39;", with: "'")
            .replacingOccurrences(of: "&apos;", with: "'")
            .replacingOccurrences(of: "&mdash;", with: "—")
            .replacingOccurrences(of: "&ndash;", with: "–")
            .replacingOccurrences(of: "&hellip;", with: "…")

        // Numeric entities: &#123; and &#x1F600;
        guard let regex = try? NSRegularExpression(pattern: "&#(x?[0-9a-fA-F]+);", options: []) else { return out }
        let ns = out as NSString
        let matches = regex.matches(in: out, range: NSRange(location: 0, length: ns.length)).reversed()
        for m in matches {
            let rawNum = ns.substring(with: m.range(at: 1))
            let codePoint: UInt32?
            if rawNum.lowercased().hasPrefix("x") {
                codePoint = UInt32(rawNum.dropFirst(), radix: 16)
            } else {
                codePoint = UInt32(rawNum, radix: 10)
            }
            if let cp = codePoint, let scalar = UnicodeScalar(cp), let range = Range(m.range, in: out) {
                out.replaceSubrange(range, with: String(scalar))
            }
        }
        return out
    }
}
