import FolioKit
import SwiftUI
import WebKit

/// An artifact rendered by the Worker's sandbox (`/r/…`). It keeps no cookies or storage, and links
/// that leave the artifact open in Safari instead of inside it.
///
/// With `onComment`, selecting text adds "Comment" to the edit menu; it hands back the selection as
/// an anchor (the text and a CSS selector of its element) and the file it's in. `highlight` finds
/// a comment's quoted text in the page, scrolls to it and selects it. Both run in an isolated
/// JavaScript world, so the artifact's own scripts can't see or change them.
struct WebPreview: UIViewRepresentable {
    let url: URL
    var pageZoom: Double = 1.0
    var fitToWidth: Bool = false
    var onComment: ((CommentAnchor, String?) -> Void)? = nil
    var highlight: QuoteRequest? = nil
    var highlightMissed: (() -> Void)? = nil
    var onOverflowChange: ((Bool) -> Void)? = nil
    var onChromeHiddenChange: ((Bool) -> Void)? = nil
    /// Room to leave under the page for something floating over its bottom edge (the artifact's
    /// tab bar), so the end of the page can still scroll into view.
    var bottomInset: CGFloat = 0

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> SelectableWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true
        // Inject a default mobile viewport when an artifact omits one (prevents 980px desktop shrink-to-fit).
        config.userContentController.addUserScript(WKUserScript(source: PreviewScript.ensureViewport, injectionTime: .atDocumentEnd, forMainFrameOnly: true, in: .defaultClient))
        // Tells the app whether text is selected, so "Comment" only shows up over a selection.
        config.userContentController.addUserScript(WKUserScript(source: PreviewScript.watchSelection, injectionTime: .atDocumentEnd, forMainFrameOnly: true, in: .defaultClient))
        config.userContentController.add(context.coordinator, contentWorld: .defaultClient, name: "folioSelection")
        let web = SelectableWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.uiDelegate = context.coordinator
        web.isOpaque = false
        web.backgroundColor = .systemBackground
        web.allowsBackForwardNavigationGestures = true
        web.pageZoom = CGFloat(pageZoom)
        context.coordinator.base = url
        context.coordinator.web = web
        context.coordinator.fitToWidth = fitToWidth
        context.coordinator.onOverflowChange = onOverflowChange
        context.coordinator.onChromeHiddenChange = onChromeHiddenChange
        context.coordinator.observeScroll(web.scrollView)
        web.scrollView.contentInset.bottom = bottomInset
        web.scrollView.verticalScrollIndicatorInsets.bottom = bottomInset
        web.load(URLRequest(url: url))
        return web
    }

    func updateUIView(_ web: SelectableWebView, context: Context) {
        let c = context.coordinator
        c.onComment = onComment
        c.highlightMissed = highlightMissed
        c.onOverflowChange = onOverflowChange
        c.onChromeHiddenChange = onChromeHiddenChange
        web.onComment = onComment == nil ? nil : { [weak c] in c?.commentOnSelection() }
        if abs(web.pageZoom - CGFloat(pageZoom)) > 0.005 {
            web.pageZoom = CGFloat(pageZoom)
            c.checkOverflow()
        }
        if c.fitToWidth != fitToWidth {
            c.fitToWidth = fitToWidth
            c.applyFitToWidth()
        }
        if web.scrollView.contentInset.bottom != bottomInset {
            web.scrollView.contentInset.bottom = bottomInset
            web.scrollView.verticalScrollIndicatorInsets.bottom = bottomInset
        }
        if c.base != url {
            c.base = url
            web.load(URLRequest(url: url))
        }
        if let highlight, highlight.id != c.lastHighlight {
            c.lastHighlight = highlight.id
            c.show(highlight)
        }
    }

    static func dismantleUIView(_ web: SelectableWebView, coordinator: Coordinator) {
        coordinator.stopObservingScroll()
        web.configuration.userContentController.removeScriptMessageHandler(forName: "folioSelection", contentWorld: .defaultClient)
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
        var base: URL?
        weak var web: WKWebView?
        var fitToWidth = false
        var onComment: ((CommentAnchor, String?) -> Void)?
        var highlightMissed: (() -> Void)?
        var onOverflowChange: ((Bool) -> Void)?
        var onChromeHiddenChange: ((Bool) -> Void)?
        var lastHighlight: UUID?
        private var pending: QuoteRequest?
        private var loading = true
        private var scrollObservation: NSKeyValueObservation?
        private var lastScrollY: CGFloat = 0
        private var chromeHidden = false

        func observeScroll(_ scrollView: UIScrollView) {
            scrollObservation?.invalidate()
            lastScrollY = scrollView.contentOffset.y
            // KVO on contentOffset avoids replacing WKWebView's own UIScrollViewDelegate (which handles pinch zoom).
            scrollObservation = scrollView.observe(\.contentOffset, options: [.new]) { [weak self, weak scrollView] _, change in
                guard let self, let scrollView, let newY = change.newValue?.y else { return }
                guard self.onChromeHiddenChange != nil else { return }
                let maxY = max(0, scrollView.contentSize.height - scrollView.bounds.height)
                guard maxY > 80 else {
                    if self.chromeHidden {
                        self.chromeHidden = false
                        DispatchQueue.main.async { self.onChromeHiddenChange?(false) }
                    }
                    return
                }
                let delta = newY - self.lastScrollY
                if newY <= 20 {
                    if self.chromeHidden {
                        self.chromeHidden = false
                        DispatchQueue.main.async { self.onChromeHiddenChange?(false) }
                    }
                    self.lastScrollY = newY
                } else if delta > 14, newY > 44, newY < maxY - 12 {
                    if !self.chromeHidden {
                        self.chromeHidden = true
                        DispatchQueue.main.async { self.onChromeHiddenChange?(true) }
                    }
                    self.lastScrollY = newY
                } else if delta < -14 {
                    if self.chromeHidden {
                        self.chromeHidden = false
                        DispatchQueue.main.async { self.onChromeHiddenChange?(false) }
                    }
                    self.lastScrollY = newY
                }
            }
        }

        func stopObservingScroll() {
            scrollObservation?.invalidate()
            scrollObservation = nil
        }

        func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
            (web as? SelectableWebView)?.hasSelection = (message.body as? Bool) ?? false
        }

        func commentOnSelection() {
            guard let web, let base else { return }
            web.evaluateJavaScript(PreviewScript.selection, in: nil, in: .defaultClient) { [weak self] result in
                guard let self, case .success(let value) = result, let json = value as? String,
                      let d = try? JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: String],
                      let text = d["text"], !text.isEmpty else { return }
                let path = web.url.flatMap { RenderPath.file(of: $0, base: base) }
                self.onComment?(CommentAnchor(selector: d["selector"], text: text), path)
            }
        }

        func applyFitToWidth() {
            guard let web, !loading else { return }
            web.callAsyncJavaScript(
                PreviewScript.setFitToWidth,
                arguments: ["enabled": fitToWidth],
                in: nil,
                in: .defaultClient
            ) { [weak self] _ in
                self?.checkOverflow()
            }
        }

        func checkOverflow() {
            guard let web, !loading, onOverflowChange != nil else { return }
            web.evaluateJavaScript(PreviewScript.detectOverflow, in: nil, in: .defaultClient) { [weak self] result in
                if case .success(let value) = result, let overflowing = value as? Bool {
                    DispatchQueue.main.async { self?.onOverflowChange?(overflowing) }
                }
            }
        }

        /// Opens the comment's file when it's another one, then finds the quote once it has loaded.
        func show(_ q: QuoteRequest) {
            guard let web, let base else { return }
            let current = web.url.flatMap { RenderPath.file(of: $0, base: base) }
            if let path = q.path, path != current, let u = URL(string: path.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? path, relativeTo: base) {
                pending = q
                loading = true
                web.load(URLRequest(url: u.absoluteURL))
            } else if loading {
                pending = q
            } else {
                find(q)
            }
        }

        private func find(_ q: QuoteRequest) {
            guard let web else { return }
            web.evaluateJavaScript(PreviewScript.find, in: nil, in: .defaultClient, completionHandler: nil)
            web.callAsyncJavaScript("return folioFind(text, selector)", arguments: ["text": q.text ?? "", "selector": q.selector ?? ""], in: nil, in: .defaultClient) { [weak self] result in
                if case .success(let found) = result, (found as? Bool) == true { return }
                self?.highlightMissed?()
            }
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            loading = true
            (webView as? SelectableWebView)?.hasSelection = false
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            loading = false
            if fitToWidth {
                applyFitToWidth()
            } else {
                checkOverflow()
            }
            if let q = pending {
                pending = nil
                find(q)
            }
        }

        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            guard let u = action.request.url, let base else { return .allow }
            // Inside the artifact's own render path: allow. Anything else: Safari (taps only).
            let prefix = base.absoluteString // ends in "/": every file of this version
            if u.absoluteString.hasPrefix(prefix) || u.scheme == "about" || u.scheme == "data" || u.scheme == "blob" { return .allow }
            if action.navigationType == .linkActivated, ["http", "https", "mailto", "tel"].contains(u.scheme ?? "") {
                await UIApplication.shared.open(u)
            }
            return action.targetFrame?.isMainFrame == false ? .allow : .cancel
        }

        // target="_blank": open outside.
        func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for action: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
            if let u = action.request.url { UIApplication.shared.open(u) }
            return nil
        }
    }
}

/// A request to find a comment's quote in the preview; a new id runs it again.
struct QuoteRequest: Equatable {
    let id = UUID()
    let text: String?
    let selector: String?
    let path: String?
}

/// Adds "Comment" to the menu that appears over selected text.
final class SelectableWebView: WKWebView {
    var onComment: (() -> Void)?
    var hasSelection = false

    override func buildMenu(with builder: UIMenuBuilder) {
        super.buildMenu(with: builder)
        guard let onComment, hasSelection, builder.system == .context else { return }
        let action = UIAction(title: "Comment", image: UIImage(systemName: "text.bubble")) { _ in onComment() }
        builder.insertChild(UIMenu(options: .displayInline, children: [action]), atStartOfMenu: .root)
    }
}

/// Scripts the app runs in its own JavaScript world (`WKContentWorld.defaultClient`): the page's
/// scripts share the DOM but not these functions or variables.
enum PreviewScript {
    /// Ensures the page has a responsive viewport meta tag so desktop-only HTML doesn't shrink to a
    /// 980px virtual width on iPhone.
    static let ensureViewport = """
    (() => {
      if (document.querySelector('meta[name="viewport" i]')) return;
      const m = document.createElement('meta');
      m.name = 'viewport';
      m.content = 'width=device-width, initial-scale=1';
      (document.head || document.documentElement).prepend(m);
    })();
    """

    /// Toggles a lightweight mobile-reflow stylesheet for desktop-first artifacts that overflow the
    /// iPhone screen width.
    static let setFitToWidth = """
    const id = '__folio_fit_mobile';
    const existing = document.getElementById(id);
    if (!enabled) {
      if (existing) existing.remove();
      return;
    }
    if (existing) return;
    const style = document.createElement('style');
    style.id = id;
    style.textContent = `
      html, body {
        max-width: 100vw !important;
        overflow-x: hidden !important;
        -webkit-text-size-adjust: 100%;
      }
      body {
        font-size: max(16px, 1em) !important;
        line-height: 1.5 !important;
        padding-left: min(16px, 4vw) !important;
        padding-right: min(16px, 4vw) !important;
      }
      img, svg, video, canvas, iframe {
        max-width: 100% !important;
        height: auto !important;
      }
      pre, code {
        max-width: 100% !important;
        overflow-x: auto !important;
      }
      table {
        display: block !important;
        max-width: 100% !important;
        overflow-x: auto !important;
        -webkit-overflow-scrolling: touch;
      }
      [style*="width:"], [style*="min-width:"] {
        max-width: 100% !important;
        min-width: 0 !important;
      }
      @media (max-width: 640px) {
        main, article, section, .container, .wrapper, .content, .grid, .columns {
          max-width: 100% !important;
          min-width: 0 !important;
        }
        .grid, [class*="grid-cols"], [style*="grid-template-columns"] {
          grid-template-columns: minmax(0, 1fr) !important;
        }
      }
    `;
    (document.head || document.documentElement).appendChild(style);
    """

    /// True when the rendered document is noticeably wider than the viewport.
    static let detectOverflow = """
    (() => {
      const root = document.documentElement;
      return root ? root.scrollWidth > window.innerWidth + 12 : false;
    })()
    """

    /// The selected text (whitespace collapsed, at most 500 characters, the server's limit) and a
    /// CSS selector for the element around it: from the nearest id, else from body, at most six steps.
    static let selection = """
    (() => {
      const s = getSelection();
      const text = s ? s.toString().replace(/\\s+/g, " ").trim() : "";
      if (!text || !s.rangeCount) return null;
      let n = s.getRangeAt(0).commonAncestorContainer;
      if (n.nodeType !== 1) n = n.parentElement;
      const parts = [];
      while (n && n.nodeType === 1 && n !== document.body && n !== document.documentElement && parts.length < 6) {
        if (n.id) { parts.unshift("#" + CSS.escape(n.id)); break; }
        let i = 1, p = n;
        while ((p = p.previousElementSibling)) if (p.tagName === n.tagName) i++;
        parts.unshift(n.tagName.toLowerCase() + ":nth-of-type(" + i + ")");
        n = n.parentElement;
      }
      if (parts.length && n === document.body) parts.unshift("body");
      return JSON.stringify({ text: text.slice(0, 500), selector: parts.join(" > ") });
    })()
    """

    /// Reports whether any text is selected, whenever that changes.
    static let watchSelection = """
    (() => {
      let last = null;
      document.addEventListener("selectionchange", () => {
        const s = getSelection();
        const has = !!s && !s.isCollapsed && s.toString().trim().length > 0;
        if (has !== last) { last = has; window.webkit.messageHandlers.folioSelection.postMessage(has); }
      });
    })();
    """

    /// `folioFind(text, selector)`: selects and scrolls to the quote (whole, then its first words, for
    /// a quote that spans paragraphs), else scrolls to the selector's element. True when it found either.
    static let find = """
    window.folioFind = (text, selector) => {
      const sel = getSelection();
      const tryFind = (q) => {
        if (!q) return false;
        sel.removeAllRanges();
        const ok = window.find(q, false, false, true, false, false, false);
        if (ok && sel.rangeCount) {
          const r = sel.getRangeAt(0).getBoundingClientRect();
          window.scrollBy({ top: r.top - innerHeight / 3, behavior: "smooth" });
        }
        return ok;
      };
      const words = (text || "").split(" ");
      if (tryFind(text) || tryFind(words.slice(0, 8).join(" ")) || tryFind(words.slice(0, 4).join(" "))) return true;
      sel.removeAllRanges();
      try {
        const el = selector && document.querySelector(selector);
        if (el) { el.scrollIntoView({ behavior: "smooth", block: "center" }); return true; }
      } catch (e) {}
      return false;
    };
    """
}

/// Edge-to-edge full-screen preview with a compact floating pill for zoom/fit and dismiss (auto-hides
/// while scrolling down, reappears on scroll up).
struct FullScreenPreview: View {
    let url: URL
    let title: String
    @Binding var zoom: Double
    @Binding var fitToWidth: Bool
    @Environment(\.dismiss) private var dismiss
    @State private var chromeHidden = false
    @State private var isOverflowing = false

    var body: some View {
        ZStack(alignment: .topTrailing) {
            WebPreview(
                url: url,
                pageZoom: zoom,
                fitToWidth: fitToWidth,
                onOverflowChange: { isOverflowing = $0 },
                onChromeHiddenChange: { hidden in
                    withAnimation(.snappy) { chromeHidden = hidden }
                }
            )
            .ignoresSafeArea(edges: .bottom)

            if !chromeHidden {
                HStack(spacing: 4) {
                    PreviewDisplayMenu(zoom: $zoom, fitToWidth: $fitToWidth, isOverflowing: isOverflowing) {
                        Image(systemName: "textformat.size")
                            .font(.body.weight(.semibold))
                            .frame(width: 36, height: 36)
                    }
                    Divider().frame(height: 18)
                    Button { dismiss() } label: {
                        Image(systemName: "xmark")
                            .font(.body.weight(.semibold))
                            .frame(width: 36, height: 36)
                    }
                    .accessibilityLabel("Close full screen")
                }
                .foregroundStyle(.primary)
                .padding(.horizontal, 6)
                .background(.regularMaterial, in: Capsule())
                .overlay(Capsule().strokeBorder(Color.primary.opacity(0.08)))
                .shadow(color: .black.opacity(0.14), radius: 10, y: 4)
                .padding(.trailing, 14)
                .padding(.top, 8)
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .accessibilityLabel(title)
    }
}

/// The system share sheet for files (an exported .zip).
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
