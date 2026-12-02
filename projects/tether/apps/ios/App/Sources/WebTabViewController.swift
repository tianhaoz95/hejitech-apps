import TetherKit
import UIKit
import WebKit

private final class WeakScriptMessageHandler: NSObject, WKScriptMessageHandler {
    weak var delegate: WKScriptMessageHandler?
    init(_ delegate: WKScriptMessageHandler) {
        self.delegate = delegate
    }
    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        delegate?.userContentController(userContentController, didReceive: message)
    }
}

@MainActor
public final class WebTabViewController: UIViewController, WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate, UITextFieldDelegate, WKScriptMessageHandler {
    private let store: WorkspaceStore
    public var paneId: String
    public var tabItem: TetherKit.Tab

    private static let desktopSafariUserAgent =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.3 Safari/605.1.15"

    private var webView: WKWebView!
    private var popupContainer: UIView?
    private var popupWebView: WKWebView?
    private var popupTitleLabel: UILabel?
    private var popupTitleObservation: NSKeyValueObservation?
    private var popupURLObservation: NSKeyValueObservation?
    private var activeWebView: WKWebView { popupWebView ?? webView }
    private let clickChannelToken = UUID().uuidString

    private let addressField = UITextField()
    private let backButton = UIButton(type: .system)
    private let forwardButton = UIButton(type: .system)
    private let reloadStopButton = UIButton(type: .system)
    private let bookmarkButton = UIButton(type: .system)
    private let progressView = UIProgressView(progressViewStyle: .bar)
    private let statusBannerContainer = UIView()
    private let statusBanner = UILabel()
    private let statusBannerSafariButton = UIButton(type: .system)
    private let scrollIndicatorBubble = UILabel()
    private let findBar = UIView()
    private let findTextField = UITextField()
    private let findStatusLabel = UILabel()
    private var findBarHeightConstraint: NSLayoutConstraint!
    public private(set) var isFindBarVisible: Bool = false
    private var omnibarDropdown: OmnibarDropdownView?
    private var progressObservation: NSKeyValueObservation?
    private var titleObservation: NSKeyValueObservation?
    private var urlObservation: NSKeyValueObservation?
    private var bannerDismissTask: Task<Void, Never>?

    deinit {
        webView?.configuration.userContentController.removeScriptMessageHandler(forName: "passkeyHandler")
    }

    public init(store: WorkspaceStore, paneId: String, tab: TetherKit.Tab) {
        self.store = store
        self.paneId = paneId
        self.tabItem = tab
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    public override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 0.05, green: 0.08, blue: 0.13, alpha: 1.0)
        setupToolbarAndWebView()
        let initialURLString = tabItem.url ?? TetherConstants.defaultWebHomeURL
        loadInput(initialURLString)
    }

    public private(set) var isAddressBarActive: Bool = false

    public func focusAddressBar() {
        isAddressBarActive = true
        if tabItem.url == "about:home" || addressField.text == "about:home" {
            addressField.text = ""
        }
        addressField.layer.borderColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0).cgColor
        addressField.layer.borderWidth = 1.5
        addressField.becomeFirstResponder()
        showOmnibarDropdown()
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.addressField.selectAll(nil)
            if let start = self.addressField.beginningOfDocument as UITextPosition?,
               let end = self.addressField.endOfDocument as UITextPosition? {
                self.addressField.selectedTextRange = self.addressField.textRange(from: start, to: end)
            }
        }
    }

    public func deactivateAddressBar() {
        guard isAddressBarActive || addressField.isFirstResponder else { return }
        isAddressBarActive = false
        addressField.layer.borderColor = UIColor(white: 1.0, alpha: 0.14).cgColor
        addressField.layer.borderWidth = 1.0
        hideOmnibarDropdown()
        addressField.resignFirstResponder()
    }

    private func showOmnibarDropdown() {
        if omnibarDropdown == nil {
            let dropdown = OmnibarDropdownView(frame: .zero)
            dropdown.translatesAutoresizingMaskIntoConstraints = false
            dropdown.onCommit = { [weak self] url in
                self?.deactivateAddressBar()
                self?.loadInput(url)
            }
            view.addSubview(dropdown)
            NSLayoutConstraint.activate([
                dropdown.topAnchor.constraint(equalTo: addressField.bottomAnchor, constant: 4),
                dropdown.leadingAnchor.constraint(equalTo: addressField.leadingAnchor),
                dropdown.trailingAnchor.constraint(equalTo: addressField.trailingAnchor),
            ])
            self.omnibarDropdown = dropdown
        }
        omnibarDropdown?.update(query: addressField.text ?? "", bookmarks: store.bookmarks)
    }

    private func hideOmnibarDropdown() {
        omnibarDropdown?.removeFromSuperview()
        omnibarDropdown = nil
    }

    public func reloadCurrentPage() {
        webView.reload()
    }

    public func navigateBack() {
        if webView.canGoBack { webView.goBack() }
    }

    public func navigateForward() {
        if webView.canGoForward { webView.goForward() }
    }

    public func zoomIn() {
        webView.pageZoom = min(2.5, (webView.pageZoom + 0.1).roundedToTenth)
        showStatusBanner("Zoom: \(Int((webView.pageZoom * 100).rounded()))%", isWarning: false)
    }

    public func zoomOut() {
        webView.pageZoom = max(0.5, (webView.pageZoom - 0.1).roundedToTenth)
        showStatusBanner("Zoom: \(Int((webView.pageZoom * 100).rounded()))%", isWarning: false)
    }

    public func resetZoom() {
        webView.pageZoom = 1.0
        showStatusBanner("Zoom: 100%", isWarning: false)
    }

    public func toggleFindBar() {
        if isFindBarVisible {
            dismissFindBar()
        } else {
            deactivateAddressBar()
            isFindBarVisible = true
            findBar.isHidden = false
            findBarHeightConstraint.constant = 34
            findTextField.becomeFirstResponder()
            view.layoutIfNeeded()
        }
    }

    public func dismissFindBar() {
        guard isFindBarVisible else { return }
        isFindBarVisible = false
        findBar.isHidden = true
        findBarHeightConstraint.constant = 0
        findTextField.resignFirstResponder()
        findStatusLabel.text = ""
        view.layoutIfNeeded()
    }

    public func findInPage(backwards: Bool = false) {
        let query = (findTextField.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else {
            findStatusLabel.text = ""
            return
        }
        let cfg = WKFindConfiguration()
        cfg.backwards = backwards
        cfg.caseSensitive = false
        cfg.wraps = true
        webView.find(query, configuration: cfg) { [weak self] result in
            Task { @MainActor in
                self?.findStatusLabel.text = result.matchFound ? "Found" : "No match"
                self?.findStatusLabel.textColor = result.matchFound
                    ? UIColor(red: 0.20, green: 0.83, blue: 0.60, alpha: 1.0)
                    : UIColor(red: 0.95, green: 0.45, blue: 0.45, alpha: 1.0)
            }
        }
    }

    public func simulateClick(at pointInView: CGPoint) {
        let targetWebView = activeWebView
        let ptInWeb = view.convert(pointInView, to: targetWebView)
        let zoom = max(targetWebView.pageZoom, 0.1)
        let cssX = ptInWeb.x / zoom
        let cssY = ptInWeb.y / zoom
        // Typing from the phone goes to the focused pane's active tab and to the address bar while it is active.
        store.focusPane(paneId)
        deactivateAddressBar()
        targetWebView.becomeFirstResponder()
        guard let tokenLiteral = Self.jsStringLiteral(clickChannelToken) else { return }
        let script = """
        (function() {
            var x = \(cssX);
            var y = \(cssY);

            // 1. Find all elements at the click position (handling overlays/wrappers)
            var elements = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [];
            var el = document.elementFromPoint(x, y);
            if (!el && (!elements || elements.length === 0)) return;

            // Handle shadow DOM piercing
            var probe = el || elements[0];
            while (probe && probe.shadowRoot && probe.shadowRoot.elementFromPoint) {
                var inner = probe.shadowRoot.elementFromPoint(x, y);
                if (!inner || inner === probe) break;
                probe = inner;
            }
            if (probe) el = probe;

            // 1b. Forward clicks into same-origin or cross-origin iframes (e.g. Google's ogs.google.com sign-in callout).
            if (el && el.tagName === 'IFRAME' && el.contentWindow) {
                var rect = el.getBoundingClientRect();
                var cs = window.getComputedStyle(el);
                var ix = x - rect.left - (parseFloat(cs.borderLeftWidth) || 0) - (parseFloat(cs.paddingLeft) || 0);
                var iy = y - rect.top - (parseFloat(cs.borderTopWidth) || 0) - (parseFloat(cs.paddingTop) || 0);
                try {
                    el.contentWindow.postMessage({ __tetherClickToken: \(tokenLiteral), x: ix, y: iy }, '*');
                } catch (e) {}
                return null;
            }

            // 2. Locate the best interactive target (link, button, input, role)
            var target = null;
            if (el) {
                target = el.closest('a, button, [role="button"], [role="link"], [role="tab"], [role="menuitem"], input, select, textarea, [tabindex], label');
            }
            if (!target && elements && elements.length > 0) {
                for (var i = 0; i < elements.length; i++) {
                    var candidate = elements[i].closest('a, button, [role="button"], [role="link"], [role="tab"], [role="menuitem"], input, select, textarea, [tabindex], label');
                    if (candidate) {
                        target = candidate;
                        break;
                    }
                }
            }
            if (!target) {
                target = el || (elements && elements.length > 0 ? elements[0] : null);
            }
            if (!target) return;

            // 2b. Controls whose WebKit UI is a system popover (select lists, date/time/color pickers, file
            // pickers) are answered by Tether's own dialog instead: on the external monitor a popover
            // draws above the virtual cursor, which then can't reach it.
            var pickerEl = target.closest ? target.closest('select, input') : null;
            if (!pickerEl && target.tagName === 'LABEL' && target.control) pickerEl = target.control;
            if (pickerEl && !pickerEl.disabled) {
                var pickerType = (pickerEl.type || '').toLowerCase();
                if (pickerEl.tagName === 'SELECT' && !pickerEl.multiple) {
                    window.__tetherPickerTarget = pickerEl;
                    var opts = [];
                    for (var oi = 0; oi < pickerEl.options.length; oi++) {
                        var o = pickerEl.options[oi];
                        var group = o.parentElement && o.parentElement.tagName === 'OPTGROUP' ? o.parentElement.label : '';
                        opts.push({ label: (group ? group + ' › ' : '') + (o.label || o.text || o.value), disabled: !!o.disabled || (o.parentElement && o.parentElement.disabled) });
                    }
                    var lbl = (pickerEl.labels && pickerEl.labels[0] && pickerEl.labels[0].innerText) || pickerEl.getAttribute('aria-label') || pickerEl.name || '';
                    return JSON.stringify({ kind: 'select', label: lbl.trim(), selected: pickerEl.selectedIndex, options: opts });
                }
                var formats = { 'date': 'YYYY-MM-DD', 'time': 'HH:MM', 'datetime-local': 'YYYY-MM-DDTHH:MM', 'month': 'YYYY-MM', 'week': 'YYYY-W##', 'color': '#RRGGBB' };
                if (pickerEl.tagName === 'INPUT' && formats[pickerType] && !pickerEl.readOnly) {
                    window.__tetherPickerTarget = pickerEl;
                    return JSON.stringify({ kind: 'value', type: pickerType, format: formats[pickerType], value: pickerEl.value || '' });
                }
                if (pickerEl.tagName === 'INPUT' && pickerType === 'file') {
                    return JSON.stringify({ kind: 'file' });
                }
            }

            // 3. Dispatch standard pointer/mouse sequence
            var commonOpts = {
                bubbles: true,
                cancelable: true,
                composed: true,
                view: window,
                detail: 1,
                screenX: x,
                screenY: y,
                clientX: x,
                clientY: y,
                button: 0,
                buttons: 1
            };

            target.dispatchEvent(new PointerEvent('pointerover', commonOpts));
            target.dispatchEvent(new MouseEvent('mouseover', commonOpts));
            target.dispatchEvent(new PointerEvent('pointerdown', commonOpts));
            target.dispatchEvent(new MouseEvent('mousedown', commonOpts));

            if (typeof target.focus === 'function') {
                target.focus();
            }

            var upOpts = Object.assign({}, commonOpts, { buttons: 0 });
            target.dispatchEvent(new PointerEvent('pointerup', upOpts));
            target.dispatchEvent(new MouseEvent('mouseup', upOpts));

            // Use native target.click() when available so checkboxes, forms, SPA routers, and <a> links
            // fire exactly once (avoiding double-toggles and duplicate target="_blank" tabs).
            if (typeof target.click === 'function') {
                try { target.click(); } catch (e) {}
            } else {
                target.dispatchEvent(new MouseEvent('click', commonOpts));
            }

            // 5. Handle form elements. The field is remembered because WebKit drops DOM focus when the
            // web view stops being first responder (the phone controller takes it back), and typing
            // from the phone then has to find the field again.
            var input = target.closest('input, textarea, [contenteditable="true"], [contenteditable=""], [role="textbox"]');
            if (!input && target.tagName === 'LABEL' && target.control) input = target.control;
            if (!input && el && el.isContentEditable) input = el;
            if (input && typeof input.focus === 'function') {
                input.focus();
            } else {
                // Like a real click, clicking outside the field leaves it, so keys go back to page shortcuts.
                var focused = document.activeElement;
                if (focused && focused !== document.body && !focused.contains(target) && typeof focused.blur === 'function') {
                    focused.blur();
                }
            }
            window.__tetherTypingTarget = input || null;
            return null;
        })();
        """
        targetWebView.evaluateJavaScript(script) { [weak self] result, _ in
            guard let json = result as? String, let data = json.data(using: .utf8),
                  let picker = try? JSONDecoder().decode(WebPickerRequest.self, from: data) else { return }
            Task { @MainActor in self?.showWebPicker(picker) }
        }
    }

    /// What a clicked page control wants WebKit to show as a system popover.
    private struct WebPickerRequest: Decodable {
        struct Option: Decodable {
            let label: String
            let disabled: Bool?
        }
        let kind: String
        let label: String?
        let selected: Int?
        let options: [Option]?
        let type: String?
        let format: String?
        let value: String?
    }

    private func showWebPicker(_ picker: WebPickerRequest) {
        switch picker.kind {
        case "select":
            let options = picker.options ?? []
            var actions: [DesktopAlertAction] = []
            for (idx, option) in options.enumerated() where option.disabled != true {
                let mark = idx == picker.selected ? "✓ " : ""
                actions.append(DesktopAlertAction(title: "\(mark)\(option.label)", style: .default) { [weak self] _ in
                    self?.applyWebPicker(script: "el.selectedIndex = \(idx);")
                })
            }
            actions.append(DesktopAlertAction(title: "Cancel", style: .cancel))
            let title = (picker.label?.isEmpty == false) ? picker.label! : "Choose an Option"
            showDesktopAlert(title: title, message: nil, actions: actions)
        case "value":
            showDesktopAlert(
                title: picker.type == "color" ? "Choose a Color" : "Enter a Value",
                message: "Format: \(picker.format ?? "")",
                actions: [
                    DesktopAlertAction(title: "Cancel", style: .cancel),
                    DesktopAlertAction(title: "Set", style: .default) { [weak self] text in
                        let value = (text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                        guard let literal = Self.jsStringLiteral(value) else { return }
                        self?.applyWebPicker(script: "el.value = \(literal);")
                    }
                ],
                textFieldPlaceholder: picker.format ?? "",
                textFieldDefaultText: picker.value ?? ""
            )
        case "file":
            showDesktopAlert(
                title: "File Uploads",
                message: "Web pages can't open the file picker here. Add the file to a Files tab, or open this page on your phone to upload it.",
                actions: [DesktopAlertAction(title: "OK", style: .default)]
            )
        default:
            break
        }
    }

    /// Runs `script` with `el` bound to the control the picker was opened for, then fires the events a
    /// real choice would.
    private func applyWebPicker(script: String) {
        let full = """
        (function() {
            var el = window.__tetherPickerTarget;
            if (!el) return;
            \(script)
            el.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
            window.__tetherPickerTarget = null;
        })();
        """
        activeWebView.evaluateJavaScript(full, completionHandler: nil)
    }

    private static func jsStringLiteral(_ value: String) -> String? {
        guard let data = try? JSONSerialization.data(withJSONObject: [value]),
              let array = String(data: data, encoding: .utf8) else { return nil }
        return String(array.dropFirst().dropLast())
    }

    public func handleKeyInput(text: String) {
        if isFindBarVisible {
            if text == "\r" || text == "\n" {
                findInPage(backwards: false)
            } else if text == "\u{7F}" || text == "\u{08}" {
                var cur = findTextField.text ?? ""
                if !cur.isEmpty {
                    cur.removeLast()
                    findTextField.text = cur
                }
                findInPage(backwards: false)
            } else {
                let printable = text.filter { !$0.isASCII || ($0 >= " " && $0 != "\u{7F}") }
                if !printable.isEmpty {
                    findTextField.text = (findTextField.text ?? "") + printable
                    findInPage(backwards: false)
                }
            }
            return
        }

        if isAddressBarActive || addressField.isFirstResponder {
            if text == "\r" || text == "\n" {
                let target = omnibarDropdown?.selectedSuggestionUrl ?? addressField.text ?? ""
                deactivateAddressBar()
                loadInput(target)
            } else if text == "\u{7F}" || text == "\u{08}" {
                if let range = addressField.selectedTextRange,
                   range == addressField.textRange(from: addressField.beginningOfDocument, to: addressField.endOfDocument) {
                    addressField.text = ""
                } else {
                    var cur = addressField.text ?? ""
                    if !cur.isEmpty {
                        cur.removeLast()
                        addressField.text = cur
                    }
                }
                omnibarDropdown?.update(query: addressField.text ?? "", bookmarks: store.bookmarks)
            } else {
                if let range = addressField.selectedTextRange,
                   range == addressField.textRange(from: addressField.beginningOfDocument, to: addressField.endOfDocument) {
                    addressField.text = text
                    addressField.selectedTextRange = addressField.textRange(from: addressField.endOfDocument, to: addressField.endOfDocument)
                } else {
                    addressField.text = (addressField.text ?? "") + text
                }
                omnibarDropdown?.update(query: addressField.text ?? "", bookmarks: store.bookmarks)
            }
            return
        }

        guard let data = try? JSONSerialization.data(withJSONObject: [text], options: []),
              let jsonArray = String(data: data, encoding: .utf8) else { return }

        let js = """
        (function(args) {
            var text = args[0];

            function isEditable(node) {
                if (!node || node.disabled || node.readOnly) return false;
                if (node.tagName === 'TEXTAREA') return true;
                if (node.tagName === 'INPUT') {
                    return !/^(button|submit|reset|checkbox|radio|file|image|range|color|hidden)$/i.test(node.type || '');
                }
                return node.isContentEditable || node.getAttribute('role') === 'textbox';
            }

            // The focused element, looking inside shadow roots and same-origin iframes.
            function deepActiveElement() {
                var node = document.activeElement;
                while (node) {
                    if (node.shadowRoot && node.shadowRoot.activeElement) {
                        node = node.shadowRoot.activeElement;
                    } else if (node.tagName === 'IFRAME') {
                        var inner = null;
                        try { inner = node.contentDocument && node.contentDocument.activeElement; } catch (e) {}
                        if (!inner || inner === node.contentDocument.body) break;
                        node = inner;
                    } else {
                        break;
                    }
                }
                return node;
            }

            var el = deepActiveElement();
            if (!isEditable(el)) {
                // DOM focus is dropped when the web view stops being first responder; the field
                // clicked last with the trackpad is still the one the user is typing into.
                var remembered = window.__tetherTypingTarget;
                if (!remembered || !remembered.isConnected || !isEditable(remembered)) return false;
                el = remembered;
                try { el.focus({ preventScroll: true }); } catch (e) {}
            }
            window.__tetherTypingTarget = el;

            var doc = el.ownerDocument || document;
            var win = doc.defaultView || window;
            var isInput = (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA');

            // setRangeText throws on email/number inputs; fall back to setting the value through the
            // native setter so frameworks (React) see the change.
            function replaceRange(insert, start, end, inputType) {
                try {
                    el.setRangeText(insert, start, end, 'end');
                } catch (e) {
                    var value = el.value || '';
                    if (start == null) {
                        // These inputs expose no caret, so edit at the end.
                        end = value.length;
                        start = inputType === 'deleteContentBackward' ? Math.max(0, end - 1) : end;
                    }
                    var proto = el.tagName === 'TEXTAREA' ? win.HTMLTextAreaElement.prototype : win.HTMLInputElement.prototype;
                    var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                    setter.call(el, value.slice(0, start) + insert + value.slice(end));
                }
                el.dispatchEvent(new win.InputEvent('input', { bubbles: true, cancelable: true, data: insert || null, inputType: inputType }));
            }

            if (text === '\\u007F' || text === '\\b') {
                if (isInput) {
                    var start = el.selectionStart;
                    var end = el.selectionEnd;
                    if (start == null) {
                        replaceRange('', null, null, 'deleteContentBackward');
                    } else if (start === end && start > 0) {
                        replaceRange('', start - 1, start, 'deleteContentBackward');
                    } else if (start !== end) {
                        replaceRange('', start, end, 'deleteContentBackward');
                    }
                } else {
                    doc.execCommand('delete', false, null);
                }
                return true;
            }

            if (text === '\\r' || text === '\\n') {
                if (el.tagName === 'TEXTAREA') {
                    replaceRange('\\n', el.selectionStart, el.selectionEnd, 'insertLineBreak');
                } else if (el.tagName === 'INPUT') {
                    var ev = new win.KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true });
                    el.dispatchEvent(ev);
                    if (!ev.defaultPrevented && el.form) {
                        if (typeof el.form.requestSubmit === 'function') {
                            el.form.requestSubmit();
                        } else {
                            el.form.submit();
                        }
                    }
                } else if (el.isContentEditable) {
                    doc.execCommand('insertParagraph', false, null);
                }
                return true;
            }

            // execCommand only types into the focused element and can report success without
            // changing anything, so check the field actually changed before trusting it.
            var before = isInput ? el.value : el.textContent;
            var success = false;
            if (doc.activeElement === el || el.contains(doc.activeElement)) {
                try {
                    success = doc.execCommand('insertText', false, text);
                } catch(e) {}
            }
            if (success && (isInput ? el.value : el.textContent) === before) success = false;

            if (!success) {
                if (isInput) {
                    replaceRange(text, el.selectionStart, el.selectionEnd, 'insertText');
                } else if (el.isContentEditable) {
                    var sel = win.getSelection();
                    var range;
                    if (sel && sel.rangeCount > 0 && el.contains(sel.getRangeAt(0).startContainer)) {
                        range = sel.getRangeAt(0);
                    } else {
                        range = doc.createRange();
                        range.selectNodeContents(el);
                        range.collapse(false);
                    }
                    range.deleteContents();
                    var textNode = doc.createTextNode(text);
                    range.insertNode(textNode);
                    range.setStartAfter(textNode);
                    range.setEndAfter(textNode);
                    if (sel) {
                        sel.removeAllRanges();
                        sel.addRange(range);
                    }
                    el.dispatchEvent(new win.InputEvent('input', { bubbles: true, cancelable: true, data: text, inputType: 'insertText' }));
                }
            }
            return true;
        })(\(jsonArray));
        """

        activeWebView.evaluateJavaScript(js) { [weak self] result, _ in
            if let isHandled = result as? Bool, !isHandled {
                Task { @MainActor in
                    guard let self else { return }
                    let sv = self.activeWebView.scrollView
                    let cur = sv.contentOffset
                    let maxY = max(0, sv.contentSize.height - sv.bounds.height + sv.adjustedContentInset.bottom)
                    if text == " " {
                        sv.setContentOffset(CGPoint(x: cur.x, y: min(maxY, cur.y + 350)), animated: true)
                        self.showScrollIndicator()
                    } else if text == "j" {
                        sv.setContentOffset(CGPoint(x: cur.x, y: min(maxY, cur.y + 120)), animated: true)
                        self.showScrollIndicator()
                    } else if text == "k" {
                        sv.setContentOffset(CGPoint(x: cur.x, y: max(0, cur.y - 120)), animated: true)
                        self.showScrollIndicator()
                    }
                }
            }
        }
    }

    public func handleSpecialKey(_ key: SpecialKey) {
        if isFindBarVisible {
            switch key {
            case .escape:
                dismissFindBar()
            case .enter:
                findInPage(backwards: false)
            case .up:
                findInPage(backwards: true)
            case .down:
                findInPage(backwards: false)
            case .backspace:
                handleKeyInput(text: "\u{7F}")
            default:
                break
            }
            return
        }

        if isAddressBarActive || addressField.isFirstResponder {
            switch key {
            case .escape:
                deactivateAddressBar()
                addressField.text = (tabItem.url == "about:home") ? "" : (tabItem.url ?? "")
            case .enter:
                let target = omnibarDropdown?.selectedSuggestionUrl ?? addressField.text ?? ""
                deactivateAddressBar()
                loadInput(target)
            case .up:
                omnibarDropdown?.selectPrevious()
            case .down:
                omnibarDropdown?.selectNext()
            case .backspace:
                handleKeyInput(text: "\u{7F}")
            default:
                break
            }
            return
        }

        switch key {
        case .enter:
            handleKeyInput(text: "\n")
        case .backspace:
            handleKeyInput(text: "\u{7F}")
        case .escape:
            activeWebView.evaluateJavaScript("if (document.activeElement && typeof document.activeElement.blur === 'function') document.activeElement.blur();", completionHandler: nil)
        case .up, .down, .left, .right:
            let dir: String
            switch key {
            case .up: dir = "up"
            case .down: dir = "down"
            case .left: dir = "left"
            case .right: dir = "right"
            default: dir = ""
            }

            let js = """
            (function(dir) {
                var el = document.activeElement;
                if (!el) return false;
                var isInput = (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA');
                if (!isInput && !el.isContentEditable) return false;

                if (isInput && typeof el.selectionStart === 'number') {
                    var start = el.selectionStart;
                    var end = el.selectionEnd;
                    if (dir === 'left') {
                        var pos = Math.max(0, (start === end ? start - 1 : start));
                        el.setSelectionRange(pos, pos);
                        return true;
                    } else if (dir === 'right') {
                        var pos = Math.min(el.value.length, (start === end ? start + 1 : end));
                        el.setSelectionRange(pos, pos);
                        return true;
                    }
                }
                return false;
            })('\(dir)');
            """

            activeWebView.evaluateJavaScript(js) { [weak self] result, _ in
                if let isHandled = result as? Bool, isHandled {
                    return
                }
                Task { @MainActor in
                    guard let self else { return }
                    let cur = self.activeWebView.scrollView.contentOffset
                    switch key {
                    case .up:
                        self.activeWebView.scrollView.setContentOffset(CGPoint(x: cur.x, y: max(0, cur.y - 120)), animated: true)
                        self.showScrollIndicator()
                    case .down:
                        self.activeWebView.scrollView.setContentOffset(CGPoint(x: cur.x, y: cur.y + 120), animated: true)
                        self.showScrollIndicator()
                    case .left:
                        self.activeWebView.scrollView.setContentOffset(CGPoint(x: max(0, cur.x - 80), y: cur.y), animated: true)
                    case .right:
                        self.activeWebView.scrollView.setContentOffset(CGPoint(x: cur.x + 80, y: cur.y), animated: true)
                    default:
                        break
                    }
                }
            }
        default:
            break
        }
    }

    @objc private func addressFieldDidChange() {
        omnibarDropdown?.update(query: addressField.text ?? "", bookmarks: store.bookmarks)
    }

    public func showScrollIndicator() {
        let offset = activeWebView.scrollView.contentOffset.y
        let total = activeWebView.scrollView.contentSize.height - activeWebView.scrollView.bounds.height
        let pct = total > 0 ? Int((offset / total * 100).rounded()) : 0
        let clamped = max(0, min(100, pct))
        scrollIndicatorBubble.text = " ↕ Scroll \(clamped)% "
        UIView.animate(withDuration: 0.15) {
            self.scrollIndicatorBubble.alpha = 1.0
        }
        NSObject.cancelPreviousPerformRequests(withTarget: self, selector: #selector(hideScrollIndicator), object: nil)
        perform(#selector(hideScrollIndicator), with: nil, afterDelay: 1.0)
    }

    @objc private func hideScrollIndicator() {
        UIView.animate(withDuration: 0.25) {
            self.scrollIndicatorBubble.alpha = 0.0
        }
    }

    private func setupToolbarAndWebView() {
        // Toolbar container
        let toolbar = UIView()
        toolbar.translatesAutoresizingMaskIntoConstraints = false
        toolbar.backgroundColor = UIColor(red: 0.06, green: 0.09, blue: 0.16, alpha: 1.0)

        backButton.setImage(UIImage(systemName: "chevron.left"), for: .normal)
        backButton.tintColor = .white
        backButton.addTarget(self, action: #selector(goBackTapped), for: .touchUpInside)

        forwardButton.setImage(UIImage(systemName: "chevron.right"), for: .normal)
        forwardButton.tintColor = .white
        forwardButton.addTarget(self, action: #selector(goForwardTapped), for: .touchUpInside)

        reloadStopButton.setImage(UIImage(systemName: "arrow.clockwise"), for: .normal)
        reloadStopButton.tintColor = .white
        reloadStopButton.addTarget(self, action: #selector(reloadOrStopTapped), for: .touchUpInside)

        bookmarkButton.setImage(UIImage(systemName: "star"), for: .normal)
        bookmarkButton.tintColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0)
        bookmarkButton.addTarget(self, action: #selector(bookmarkTapped), for: .touchUpInside)

        addressField.delegate = self
        addressField.font = UIFont.monospacedSystemFont(ofSize: 12, weight: .regular)
        addressField.textColor = .white
        addressField.backgroundColor = UIColor(red: 0.03, green: 0.05, blue: 0.09, alpha: 1.0)
        addressField.layer.cornerRadius = 5
        addressField.layer.borderWidth = 1
        addressField.layer.borderColor = UIColor(white: 1.0, alpha: 0.14).cgColor
        addressField.leftView = UIView(frame: CGRect(x: 0, y: 0, width: 8, height: 1))
        addressField.leftViewMode = .always
        addressField.autocapitalizationType = .none
        addressField.autocorrectionType = .no
        addressField.keyboardType = .URL
        addressField.returnKeyType = .go
        addressField.clearButtonMode = .whileEditing
        addressField.placeholder = "Enter URL or search query…"
        addressField.text = (tabItem.url == "about:home") ? "" : (tabItem.url ?? "")
        addressField.addTarget(self, action: #selector(addressFieldDidChange), for: .editingChanged)

        let stack = UIStackView(arrangedSubviews: [backButton, forwardButton, reloadStopButton, addressField, bookmarkButton])
        stack.translatesAutoresizingMaskIntoConstraints = false
        stack.axis = .horizontal
        stack.spacing = 6
        stack.alignment = .center
        toolbar.addSubview(stack)

        progressView.translatesAutoresizingMaskIntoConstraints = false
        progressView.progressTintColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0)
        progressView.trackTintColor = .clear
        progressView.isHidden = true
        toolbar.addSubview(progressView)

        // Native WKWebView configured for desktop mode & shared cookie store
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        config.defaultWebpagePreferences.preferredContentMode = .desktop
        config.allowsInlineMediaPlayback = true
        // Synthetic virtual-cursor clicks run via evaluateJavaScript (non-trusted gesture);
        // without this, WebKit's popup blocker silently drops target="_blank" and window.open() flows (e.g. Google Sign-In).
        config.preferences.javaScriptCanOpenWindowsAutomatically = true

        let userContentController = WKUserContentController()
        userContentController.add(WeakScriptMessageHandler(self), name: "passkeyHandler")

        // Intercept WebAuthn credential calls (both get and create) to provide clear user guidance
        // when iOS restricts platform passkeys in embedded web views.
        let passkeySupportScript = WKUserScript(
            source: """
            (function() {
              if (!window.navigator || !window.navigator.credentials) return;
              function wrapCred(methodName) {
                var orig = window.navigator.credentials[methodName];
                if (typeof orig !== 'function') return;
                var bound = orig.bind(window.navigator.credentials);
                window.navigator.credentials[methodName] = function(options) {
                  return bound(options).catch(function(err) {
                    try {
                      if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.passkeyHandler) {
                        window.webkit.messageHandlers.passkeyHandler.postMessage({
                          method: methodName,
                          error: err ? (err.message || err.name) : 'NotAllowedError'
                        });
                      }
                    } catch(e) {}
                    throw err;
                  });
                };
              }
              wrapCred('get');
              wrapCred('create');
            })();
            """,
            injectionTime: .atDocumentStart,
            forMainFrameOnly: false
        )
        userContentController.addUserScript(passkeySupportScript)

        // Receive forwarded virtual-cursor clicks inside same-origin and cross-origin iframes
        // (such as Google's ogs.google.com sign-in callout and accounts.google.com/gsi/button).
        if let tokenLiteral = Self.jsStringLiteral(clickChannelToken) {
            let iframeClickScript = WKUserScript(
                source: """
                (function() {
                  var TOKEN = \(tokenLiteral);
                  window.addEventListener('message', function(ev) {
                    var data = ev && ev.data;
                    if (!data || data.__tetherClickToken !== TOKEN) return;
                    var x = Number(data.x);
                    var y = Number(data.y);
                    if (!isFinite(x) || !isFinite(y)) return;

                    var elements = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [];
                    var el = document.elementFromPoint(x, y);
                    if (!el && (!elements || elements.length === 0)) return;

                    var probe = el || elements[0];
                    while (probe && probe.shadowRoot && probe.shadowRoot.elementFromPoint) {
                      var inner = probe.shadowRoot.elementFromPoint(x, y);
                      if (!inner || inner === probe) break;
                      probe = inner;
                    }
                    if (probe) el = probe;

                    if (el && el.tagName === 'IFRAME' && el.contentWindow) {
                      var rect = el.getBoundingClientRect();
                      var cs = window.getComputedStyle(el);
                      var ix = x - rect.left - (parseFloat(cs.borderLeftWidth) || 0) - (parseFloat(cs.paddingLeft) || 0);
                      var iy = y - rect.top - (parseFloat(cs.borderTopWidth) || 0) - (parseFloat(cs.paddingTop) || 0);
                      try {
                        el.contentWindow.postMessage({ __tetherClickToken: TOKEN, x: ix, y: iy }, '*');
                      } catch (e) {}
                      return;
                    }

                    var selector = 'a, button, [role="button"], [role="link"], [role="tab"], [role="menuitem"], input, select, textarea, [tabindex], label';
                    var target = el && el.closest ? el.closest(selector) : null;
                    if (!target && elements && elements.length > 0) {
                      for (var i = 0; i < elements.length; i++) {
                        var candidate = elements[i].closest ? elements[i].closest(selector) : null;
                        if (candidate) { target = candidate; break; }
                      }
                    }
                    if (!target) target = el || (elements && elements.length > 0 ? elements[0] : null);
                    if (!target) return;

                    var commonOpts = {
                      bubbles: true, cancelable: true, composed: true, view: window, detail: 1,
                      screenX: x, screenY: y, clientX: x, clientY: y, button: 0, buttons: 1
                    };
                    target.dispatchEvent(new PointerEvent('pointerover', commonOpts));
                    target.dispatchEvent(new MouseEvent('mouseover', commonOpts));
                    target.dispatchEvent(new PointerEvent('pointerdown', commonOpts));
                    target.dispatchEvent(new MouseEvent('mousedown', commonOpts));
                    if (typeof target.focus === 'function') target.focus();
                    var upOpts = Object.assign({}, commonOpts, { buttons: 0 });
                    target.dispatchEvent(new PointerEvent('pointerup', upOpts));
                    target.dispatchEvent(new MouseEvent('mouseup', upOpts));
                    if (typeof target.click === 'function') {
                      try { target.click(); } catch (e) {}
                    } else {
                      target.dispatchEvent(new MouseEvent('click', commonOpts));
                    }
                  }, false);
                })();
                """,
                injectionTime: .atDocumentStart,
                forMainFrameOnly: false
            )
            userContentController.addUserScript(iframeClickScript)
        }

        config.userContentController = userContentController

        webView = WKWebView(frame: .zero, configuration: config)
        webView.customUserAgent = Self.desktopSafariUserAgent
        webView.translatesAutoresizingMaskIntoConstraints = false
        webView.navigationDelegate = self
        webView.uiDelegate = self
        // Link previews and context menus are system popovers that draw above the external monitor's cursor.
        webView.allowsLinkPreview = false
        webView.allowsBackForwardNavigationGestures = true

        statusBannerContainer.translatesAutoresizingMaskIntoConstraints = false
        statusBannerContainer.backgroundColor = UIColor(red: 0.06, green: 0.32, blue: 0.20, alpha: 0.95)
        statusBannerContainer.isHidden = true

        statusBanner.translatesAutoresizingMaskIntoConstraints = false
        statusBanner.textColor = .white
        statusBanner.font = .systemFont(ofSize: 12, weight: .medium)
        statusBanner.textAlignment = .center
        statusBanner.numberOfLines = 0

        var safariBtnConfig = UIButton.Configuration.filled()
        safariBtnConfig.title = "Open in Safari"
        safariBtnConfig.baseForegroundColor = .white
        safariBtnConfig.baseBackgroundColor = UIColor(white: 1.0, alpha: 0.18)
        safariBtnConfig.cornerStyle = .medium
        safariBtnConfig.contentInsets = NSDirectionalEdgeInsets(top: 4, leading: 10, bottom: 4, trailing: 10)
        safariBtnConfig.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { incoming in
            var outgoing = incoming
            outgoing.font = .systemFont(ofSize: 11, weight: .semibold)
            return outgoing
        }
        statusBannerSafariButton.translatesAutoresizingMaskIntoConstraints = false
        statusBannerSafariButton.configuration = safariBtnConfig
        statusBannerSafariButton.isHidden = true
        statusBannerSafariButton.setContentHuggingPriority(.required, for: .horizontal)
        statusBannerSafariButton.setContentCompressionResistancePriority(.required, for: .horizontal)
        statusBannerSafariButton.addTarget(self, action: #selector(openBannerURLInSafari), for: .touchUpInside)

        let bannerStack = UIStackView(arrangedSubviews: [statusBanner, statusBannerSafariButton])
        bannerStack.translatesAutoresizingMaskIntoConstraints = false
        bannerStack.axis = .horizontal
        bannerStack.spacing = 10
        bannerStack.alignment = .center
        statusBannerContainer.addSubview(bannerStack)
        NSLayoutConstraint.activate([
            bannerStack.leadingAnchor.constraint(equalTo: statusBannerContainer.leadingAnchor, constant: 12),
            bannerStack.trailingAnchor.constraint(equalTo: statusBannerContainer.trailingAnchor, constant: -12),
            bannerStack.topAnchor.constraint(equalTo: statusBannerContainer.topAnchor, constant: 6),
            bannerStack.bottomAnchor.constraint(equalTo: statusBannerContainer.bottomAnchor, constant: -6),
        ])

        // Compact Find-in-Page bar (Cmd+F)
        findBar.translatesAutoresizingMaskIntoConstraints = false
        findBar.backgroundColor = UIColor(red: 0.08, green: 0.12, blue: 0.20, alpha: 1.0)
        findBar.isHidden = true

        findTextField.translatesAutoresizingMaskIntoConstraints = false
        findTextField.delegate = self
        findTextField.placeholder = "Find in page… (↵ next, Esc close)"
        findTextField.font = .monospacedSystemFont(ofSize: 12, weight: .regular)
        findTextField.textColor = .white
        findTextField.backgroundColor = UIColor(red: 0.03, green: 0.05, blue: 0.09, alpha: 1.0)
        findTextField.layer.cornerRadius = 4
        findTextField.layer.borderWidth = 1
        findTextField.layer.borderColor = UIColor(white: 1.0, alpha: 0.16).cgColor
        findTextField.leftView = UIView(frame: CGRect(x: 0, y: 0, width: 8, height: 1))
        findTextField.leftViewMode = .always
        findTextField.autocorrectionType = .no
        findTextField.autocapitalizationType = .none
        findTextField.addTarget(self, action: #selector(findFieldDidChange), for: .editingChanged)

        findStatusLabel.font = .monospacedSystemFont(ofSize: 11, weight: .semibold)
        findStatusLabel.textColor = UIColor(white: 0.7, alpha: 1.0)

        let findPrevBtn = UIButton(type: .system)
        findPrevBtn.setImage(UIImage(systemName: "chevron.up"), for: .normal)
        findPrevBtn.tintColor = .white
        findPrevBtn.addTarget(self, action: #selector(findPrevTapped), for: .touchUpInside)

        let findNextBtn = UIButton(type: .system)
        findNextBtn.setImage(UIImage(systemName: "chevron.down"), for: .normal)
        findNextBtn.tintColor = .white
        findNextBtn.addTarget(self, action: #selector(findNextTapped), for: .touchUpInside)

        let findCloseBtn = UIButton(type: .system)
        findCloseBtn.setImage(UIImage(systemName: "xmark"), for: .normal)
        findCloseBtn.tintColor = UIColor(white: 0.75, alpha: 1.0)
        findCloseBtn.addTarget(self, action: #selector(findCloseTapped), for: .touchUpInside)

        let findStack = UIStackView(arrangedSubviews: [findTextField, findStatusLabel, findPrevBtn, findNextBtn, findCloseBtn])
        findStack.translatesAutoresizingMaskIntoConstraints = false
        findStack.axis = .horizontal
        findStack.spacing = 6
        findStack.alignment = .center
        findBar.addSubview(findStack)

        view.addSubview(toolbar)
        view.addSubview(findBar)
        view.addSubview(webView)
        view.addSubview(statusBannerContainer)

        findBarHeightConstraint = findBar.heightAnchor.constraint(equalToConstant: 0)

        scrollIndicatorBubble.translatesAutoresizingMaskIntoConstraints = false
        scrollIndicatorBubble.backgroundColor = UIColor(red: 0.08, green: 0.12, blue: 0.20, alpha: 0.9)
        scrollIndicatorBubble.textColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0)
        scrollIndicatorBubble.font = .monospacedSystemFont(ofSize: 11, weight: .bold)
        scrollIndicatorBubble.layer.cornerRadius = 4
        scrollIndicatorBubble.layer.borderWidth = 1
        scrollIndicatorBubble.layer.borderColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 0.5).cgColor
        scrollIndicatorBubble.layer.masksToBounds = true
        scrollIndicatorBubble.textAlignment = .center
        scrollIndicatorBubble.alpha = 0
        view.addSubview(scrollIndicatorBubble)

        NSLayoutConstraint.activate([
            toolbar.topAnchor.constraint(equalTo: view.topAnchor),
            toolbar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            toolbar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            toolbar.heightAnchor.constraint(equalToConstant: 36),

            stack.leadingAnchor.constraint(equalTo: toolbar.leadingAnchor, constant: 8),
            stack.trailingAnchor.constraint(equalTo: toolbar.trailingAnchor, constant: -8),
            stack.centerYAnchor.constraint(equalTo: toolbar.centerYAnchor),
            addressField.heightAnchor.constraint(equalToConstant: 26),
            backButton.widthAnchor.constraint(equalToConstant: 26),
            forwardButton.widthAnchor.constraint(equalToConstant: 26),
            reloadStopButton.widthAnchor.constraint(equalToConstant: 26),
            bookmarkButton.widthAnchor.constraint(equalToConstant: 26),

            progressView.leadingAnchor.constraint(equalTo: toolbar.leadingAnchor),
            progressView.trailingAnchor.constraint(equalTo: toolbar.trailingAnchor),
            progressView.bottomAnchor.constraint(equalTo: toolbar.bottomAnchor),
            progressView.heightAnchor.constraint(equalToConstant: 2),

            findBar.topAnchor.constraint(equalTo: toolbar.bottomAnchor),
            findBar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            findBar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            findBarHeightConstraint,

            findStack.leadingAnchor.constraint(equalTo: findBar.leadingAnchor, constant: 8),
            findStack.trailingAnchor.constraint(equalTo: findBar.trailingAnchor, constant: -8),
            findStack.centerYAnchor.constraint(equalTo: findBar.centerYAnchor),
            findTextField.heightAnchor.constraint(equalToConstant: 24),

            webView.topAnchor.constraint(equalTo: findBar.bottomAnchor),
            webView.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            webView.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            webView.bottomAnchor.constraint(equalTo: view.bottomAnchor),

            statusBannerContainer.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            statusBannerContainer.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            statusBannerContainer.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            statusBannerContainer.heightAnchor.constraint(greaterThanOrEqualToConstant: 32),

            scrollIndicatorBubble.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -16),
            scrollIndicatorBubble.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -16),
            scrollIndicatorBubble.heightAnchor.constraint(equalToConstant: 24),
            scrollIndicatorBubble.widthAnchor.constraint(greaterThanOrEqualToConstant: 80),
        ])

        progressObservation = webView.observe(\.estimatedProgress, options: [.new]) { [weak self] wv, _ in
            Task { @MainActor in
                guard let self else { return }
                let p = Float(wv.estimatedProgress)
                self.progressView.isHidden = p >= 1.0
                self.progressView.setProgress(p, animated: true)
                let icon = wv.isLoading ? "xmark" : "arrow.clockwise"
                self.reloadStopButton.setImage(UIImage(systemName: icon), for: .normal)
                self.backButton.isEnabled = wv.canGoBack
                self.forwardButton.isEnabled = wv.canGoForward
            }
        }

        titleObservation = webView.observe(\.title, options: [.new]) { [weak self] wv, _ in
            Task { @MainActor in
                guard let self, let pageTitle = wv.title, !pageTitle.isEmpty else { return }
                self.updateTabState(url: wv.url?.absoluteString, pageTitle: pageTitle)
            }
        }

        urlObservation = webView.observe(\.url, options: [.new]) { [weak self] wv, _ in
            Task { @MainActor in
                guard let self, let urlStr = wv.url?.absoluteString else { return }
                let isHome = (urlStr == "about:home" || urlStr == "about:blank")
                if !self.addressField.isFirstResponder {
                    self.addressField.text = isHome ? "" : urlStr
                }
                self.updateTabState(url: isHome ? "about:home" : urlStr, pageTitle: wv.title)
            }
        }
    }

    private func loadInput(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed == "about:home" || trimmed == "tether://start" || trimmed.isEmpty {
            addressField.text = ""
            updateTabState(url: "about:home", pageTitle: "New Tab")
            loadStarterPage()
            return
        }

        let resolved = PaneTreeOps.resolveAddressBarInput(
            raw,
            searchEngineUrl: store.settings.defaultSearchEngineUrl
        )
        addressField.text = resolved
        updateTabState(url: resolved, pageTitle: nil)
        if let url = URL(string: resolved) {
            if url.isFileURL {
                webView.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
            } else {
                webView.load(URLRequest(url: url))
            }
        }
    }

    private func loadStarterPage() {
        let defaultEngine = store.settings.defaultSearchEngineUrl
        let formAction = defaultEngine.contains("%s") ? defaultEngine.replacingOccurrences(of: "%s", with: "") : "https://duckduckgo.com/?q="
        let html = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <title>New Tab</title>
          <style>
            * { box-sizing: border-box; margin: 0; padding: 0; }
            body {
              background: #060911;
              color: #f1f5f9;
              font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
              min-height: 100vh;
              display: flex;
              flex-direction: column;
              align-items: center;
              justify-content: center;
              padding: 24px;
            }
            .hero {
              text-align: center;
              margin-bottom: 24px;
            }
            .logo {
              font-size: 30px;
              font-weight: 800;
              letter-spacing: -0.5px;
              background: linear-gradient(135deg, #38bdf8 0%, #818cf8 100%);
              -webkit-background-clip: text;
              -webkit-text-fill-color: transparent;
              margin-bottom: 6px;
            }
            .tagline {
              font-size: 13px;
              color: #94a3b8;
            }
            .search-box {
              width: 100%;
              max-width: 560px;
              margin-bottom: 24px;
            }
            .search-form {
              display: flex;
              background: #0d1322;
              border: 1px solid rgba(255, 255, 255, 0.12);
              border-radius: 10px;
              overflow: hidden;
              box-shadow: 0 4px 20px rgba(0, 0, 0, 0.4);
            }
            .search-input {
              flex: 1;
              background: transparent;
              border: none;
              padding: 12px 16px;
              font-size: 14px;
              color: #ffffff;
              outline: none;
            }
            .search-btn {
              background: #0284c7;
              color: #ffffff;
              border: none;
              padding: 0 18px;
              font-weight: 600;
              font-size: 13px;
              cursor: pointer;
            }
            .grid {
              display: grid;
              grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
              gap: 10px;
              width: 100%;
              max-width: 560px;
              margin-bottom: 24px;
            }
            .card {
              background: #0f172a;
              border: 1px solid rgba(255, 255, 255, 0.08);
              border-radius: 8px;
              padding: 12px 10px;
              text-align: center;
              text-decoration: none;
              color: #e2e8f0;
              display: flex;
              flex-direction: column;
              align-items: center;
              gap: 6px;
              transition: all 0.15s ease;
            }
            .card:hover {
              background: #1e293b;
              border-color: #38bdf8;
              transform: translateY(-2px);
            }
            .card-icon {
              font-size: 20px;
            }
            .card-title {
              font-size: 12px;
              font-weight: 600;
            }
            .shortcuts {
              max-width: 560px;
              width: 100%;
              background: rgba(15, 23, 42, 0.6);
              border: 1px solid rgba(255, 255, 255, 0.06);
              border-radius: 8px;
              padding: 14px 18px;
            }
            .shortcuts-title {
              font-size: 11px;
              text-transform: uppercase;
              letter-spacing: 0.5px;
              color: #64748b;
              font-weight: 700;
              margin-bottom: 8px;
            }
            .shortcut-row {
              display: flex;
              justify-content: space-between;
              font-size: 12px;
              color: #94a3b8;
              padding: 3px 0;
            }
            .kbd {
              background: #1e293b;
              border: 1px solid rgba(255, 255, 255, 0.15);
              border-radius: 4px;
              padding: 2px 6px;
              font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
              color: #38bdf8;
              font-size: 11px;
            }
          </style>
        </head>
        <body>
          <div class="hero">
            <div class="logo">Tether Web</div>
            <div class="tagline">Desktop browser for your split-pane workspace</div>
          </div>

          <div class="search-box">
            <form class="search-form" action="\(formAction)" method="get">
              <input class="search-input" type="text" name="q" placeholder="Search the web or type a URL..." autofocus>
              <button class="search-btn" type="submit">Search</button>
            </form>
          </div>

          <div class="grid">
            <a class="card" href="https://github.com">
              <span class="card-icon">🐙</span>
              <span class="card-title">GitHub</span>
            </a>
            <a class="card" href="https://news.ycombinator.com">
              <span class="card-icon">⚡</span>
              <span class="card-title">Hacker News</span>
            </a>
            <a class="card" href="https://duckduckgo.com">
              <span class="card-icon">🦆</span>
              <span class="card-title">DuckDuckGo</span>
            </a>
            <a class="card" href="https://en.wikipedia.org">
              <span class="card-icon">📚</span>
              <span class="card-title">Wikipedia</span>
            </a>
            <a class="card" href="https://supabase.com">
              <span class="card-icon">⚡</span>
              <span class="card-title">Supabase</span>
            </a>
            <a class="card" href="http://localhost:3000">
              <span class="card-icon">💻</span>
              <span class="card-title">Localhost:3000</span>
            </a>
          </div>

          <div class="shortcuts">
            <div class="shortcuts-title">Keyboard Shortcuts</div>
            <div class="shortcut-row"><span>Global Command Palette</span><span class="kbd">⌘K / Ctrl+K</span></div>
            <div class="shortcut-row"><span>New Web Tab</span><span class="kbd">⌘T / Ctrl+T</span></div>
            <div class="shortcut-row"><span>Focus Address Bar</span><span class="kbd">⌘L / Ctrl+L</span></div>
            <div class="shortcut-row"><span>Cycle Split Layouts</span><span class="kbd">⌘1 – ⌘4</span></div>
          </div>
        </body>
        </html>
        """
        webView.loadHTMLString(html, baseURL: URL(string: "about:home"))
    }

    public func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        if message.name == "passkeyHandler" {
            showStatusBanner(
                "Passkeys in embedded views are restricted by iOS. Use password + Face ID AutoFill, or open in Safari.",
                isWarning: true,
                showSafariAction: true
            )
        }
    }

    public func showStatusBanner(_ message: String, isWarning: Bool = false, showSafariAction: Bool = false) {
        statusBanner.text = message
        statusBannerContainer.backgroundColor = isWarning
            ? UIColor(red: 0.65, green: 0.25, blue: 0.05, alpha: 0.95)
            : UIColor(red: 0.06, green: 0.32, blue: 0.20, alpha: 0.95)
        let canOpenSafari = showSafariAction && (activeWebView.url?.scheme?.hasPrefix("http") == true)
        statusBannerSafariButton.isHidden = !canOpenSafari
        statusBannerContainer.isHidden = false
        view.bringSubviewToFront(statusBannerContainer)
        bannerDismissTask?.cancel()
        let durationNs: UInt64 = canOpenSafari ? 8_000_000_000 : 5_000_000_000
        bannerDismissTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: durationNs)
            guard !Task.isCancelled else { return }
            self?.statusBannerContainer.isHidden = true
        }
    }

    @objc private func openBannerURLInSafari() {
        if let url = activeWebView.url, url.scheme?.hasPrefix("http") == true {
            UIApplication.shared.open(url)
        }
        statusBannerContainer.isHidden = true
    }

    private func updateTabState(url: String?, pageTitle: String?) {
        store.tree = PaneTreeOps.updateTab(store.tree, paneId: paneId, tabId: tabItem.id) { t in
            if let url { t.url = url }
            if let pageTitle, !pageTitle.isEmpty {
                t.title = "Web: \(pageTitle)"
            } else {
                t.title = PaneTreeOps.computeTabTitle(tab: t, hosts: store.hosts)
            }
            self.tabItem = t
        }
    }

    @objc private func goBackTapped() {
        if webView.canGoBack { webView.goBack() }
    }

    @objc private func goForwardTapped() {
        if webView.canGoForward { webView.goForward() }
    }

    @objc private func reloadOrStopTapped() {
        if webView.isLoading {
            webView.stopLoading()
        } else {
            webView.reload()
        }
    }

    @objc private func bookmarkTapped() {
        let currentURL = webView.url?.absoluteString ?? tabItem.url ?? TetherConstants.defaultWebHomeURL
        let currentTitle = webView.title ?? tabItem.title

        var actions: [DesktopAlertAction] = []
        actions.append(DesktopAlertAction(title: "Bookmark This Page", style: .default) { [weak self] _ in
            guard let self else { return }
            let bm = Bookmark(title: currentTitle.isEmpty ? currentURL : currentTitle, url: currentURL)
            self.store.bookmarks.insert(bm, at: 0)
        })
        if let url = webView.url ?? URL(string: currentURL), url.scheme?.hasPrefix("http") == true {
            actions.append(DesktopAlertAction(title: "Open in Safari", style: .default) { _ in
                UIApplication.shared.open(url)
            })
        }
        for bm in store.bookmarks.prefix(6) {
            actions.append(DesktopAlertAction(title: "Open: \(bm.title)", style: .default) { [weak self] _ in
                self?.loadInput(bm.url)
            })
        }
        actions.append(DesktopAlertAction(title: "Cancel", style: .cancel))

        showDesktopAlert(
            title: "Bookmarks",
            message: currentURL,
            actions: actions
        )
    }

    @objc private func findFieldDidChange() {
        findInPage(backwards: false)
    }

    @objc private func findPrevTapped() {
        findInPage(backwards: true)
    }

    @objc private func findNextTapped() {
        findInPage(backwards: false)
    }

    @objc private func findCloseTapped() {
        dismissFindBar()
    }

    public func textFieldDidBeginEditing(_ textField: UITextField) {
        if textField === findTextField {
            store.focusPane(paneId)
            return
        }
        isAddressBarActive = true
        addressField.layer.borderColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0).cgColor
        addressField.layer.borderWidth = 1.5
        store.focusPane(paneId)
        showOmnibarDropdown()
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.addressField.selectAll(nil)
            if let start = self.addressField.beginningOfDocument as UITextPosition?,
               let end = self.addressField.endOfDocument as UITextPosition? {
                self.addressField.selectedTextRange = self.addressField.textRange(from: start, to: end)
            }
        }
    }

    public func textFieldDidEndEditing(_ textField: UITextField) {
        if textField === findTextField { return }
        isAddressBarActive = false
        addressField.layer.borderColor = UIColor(white: 1.0, alpha: 0.14).cgColor
        addressField.layer.borderWidth = 1.0
        hideOmnibarDropdown()
    }

    public func textFieldShouldReturn(_ textField: UITextField) -> Bool {
        if textField === findTextField {
            findInPage(backwards: false)
            return true
        }
        let target = omnibarDropdown?.selectedSuggestionUrl ?? textField.text ?? ""
        deactivateAddressBar()
        loadInput(target)
        return true
    }

    // MARK: - WKUIDelegate (target="_blank", JS alert/confirm/prompt)

    public func webView(
        _ webView: WKWebView,
        runJavaScriptAlertPanelWithMessage message: String,
        initiatedByFrame frame: WKFrameInfo,
        completionHandler: @escaping () -> Void
    ) {
        let host = frame.request.url?.host ?? "Web Page"
        showDesktopAlert(
            title: host,
            message: message,
            actions: [DesktopAlertAction(title: "OK", style: .default) { _ in completionHandler() }]
        )
    }

    public func webView(
        _ webView: WKWebView,
        runJavaScriptConfirmPanelWithMessage message: String,
        initiatedByFrame frame: WKFrameInfo,
        completionHandler: @escaping (Bool) -> Void
    ) {
        let host = frame.request.url?.host ?? "Web Page"
        showDesktopAlert(
            title: host,
            message: message,
            actions: [
                DesktopAlertAction(title: "Cancel", style: .cancel) { _ in completionHandler(false) },
                DesktopAlertAction(title: "OK", style: .default) { _ in completionHandler(true) }
            ]
        )
    }

    public func webView(
        _ webView: WKWebView,
        runJavaScriptTextInputPanelWithPrompt prompt: String,
        defaultText: String?,
        initiatedByFrame frame: WKFrameInfo,
        completionHandler: @escaping (String?) -> Void
    ) {
        let host = frame.request.url?.host ?? "Web Page"
        showDesktopAlert(
            title: host,
            message: prompt,
            actions: [
                DesktopAlertAction(title: "Cancel", style: .cancel) { _ in completionHandler(nil) },
                DesktopAlertAction(title: "OK", style: .default) { text in completionHandler(text ?? "") }
            ],
            textFieldPlaceholder: "Enter text…",
            textFieldDefaultText: defaultText
        )
    }

    public func webView(
        _ webView: WKWebView,
        contextMenuConfigurationForElement elementInfo: WKContextMenuElementInfo,
        completionHandler: @escaping (UIContextMenuConfiguration?) -> Void
    ) {
        // No system context menus (they'd cover the virtual cursor on the external monitor).
        completionHandler(nil)
    }

    public func webView(
        _ webView: WKWebView,
        createWebViewWith configuration: WKWebViewConfiguration,
        for navigationAction: WKNavigationAction,
        windowFeatures: WKWindowFeatures
    ) -> WKWebView? {
        // Direct user-tapped target="_blank" links without popup dimensions open cleanly in a new tab.
        let hasPopupSize = (windowFeatures.width != nil || windowFeatures.height != nil)
        if navigationAction.navigationType == .linkActivated,
           !hasPopupSize,
           let targetURL = navigationAction.request.url,
           targetURL.scheme?.hasPrefix("http") == true,
           targetURL.absoluteString != "about:blank" {
            store.openTab(type: .web, inPaneId: paneId, url: targetURL.absoluteString)
            return nil
        }

        // JS window.open() popups (such as Google Sign-In OAuth popups) and synthetic target="_blank"
        // clicks need a real child WKWebView built with `configuration` so window.opener stays intact.
        return presentPopupWebView(configuration: configuration)
    }

    public func webViewDidClose(_ webView: WKWebView) {
        if webView === popupWebView {
            dismissPopupWebView()
        }
    }

    private func presentPopupWebView(configuration: WKWebViewConfiguration) -> WKWebView {
        dismissPopupWebView()

        let container = UIView()
        container.translatesAutoresizingMaskIntoConstraints = false
        container.backgroundColor = UIColor(red: 0.05, green: 0.08, blue: 0.13, alpha: 1.0)
        container.layer.borderColor = UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 0.5).cgColor
        container.layer.borderWidth = 1

        let header = UIView()
        header.translatesAutoresizingMaskIntoConstraints = false
        header.backgroundColor = UIColor(red: 0.08, green: 0.12, blue: 0.20, alpha: 1.0)

        let titleLabel = UILabel()
        titleLabel.translatesAutoresizingMaskIntoConstraints = false
        titleLabel.text = "Sign-In / Popup"
        titleLabel.textColor = .white
        titleLabel.font = .systemFont(ofSize: 12, weight: .semibold)
        titleLabel.lineBreakMode = .byTruncatingMiddle

        let openTabBtn = UIButton(type: .system)
        openTabBtn.translatesAutoresizingMaskIntoConstraints = false
        openTabBtn.setTitle("Open in Tab", for: .normal)
        openTabBtn.setTitleColor(UIColor(red: 0.22, green: 0.74, blue: 0.97, alpha: 1.0), for: .normal)
        openTabBtn.titleLabel?.font = .systemFont(ofSize: 11, weight: .semibold)
        openTabBtn.addTarget(self, action: #selector(openPopupInNewTab), for: .touchUpInside)

        let closeBtn = UIButton(type: .system)
        closeBtn.translatesAutoresizingMaskIntoConstraints = false
        closeBtn.setImage(UIImage(systemName: "xmark"), for: .normal)
        closeBtn.tintColor = .white
        closeBtn.addTarget(self, action: #selector(closePopupTapped), for: .touchUpInside)

        let headerStack = UIStackView(arrangedSubviews: [titleLabel, openTabBtn, closeBtn])
        headerStack.translatesAutoresizingMaskIntoConstraints = false
        headerStack.axis = .horizontal
        headerStack.spacing = 10
        headerStack.alignment = .center
        header.addSubview(headerStack)

        let childWebView = WKWebView(frame: .zero, configuration: configuration)
        childWebView.customUserAgent = Self.desktopSafariUserAgent
        childWebView.translatesAutoresizingMaskIntoConstraints = false
        childWebView.navigationDelegate = self
        childWebView.uiDelegate = self
        childWebView.allowsLinkPreview = false

        container.addSubview(header)
        container.addSubview(childWebView)
        view.addSubview(container)
        view.bringSubviewToFront(statusBannerContainer)

        NSLayoutConstraint.activate([
            container.topAnchor.constraint(equalTo: webView.topAnchor),
            container.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            container.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            container.bottomAnchor.constraint(equalTo: view.bottomAnchor),

            header.topAnchor.constraint(equalTo: container.topAnchor),
            header.leadingAnchor.constraint(equalTo: container.leadingAnchor),
            header.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            header.heightAnchor.constraint(equalToConstant: 32),

            headerStack.leadingAnchor.constraint(equalTo: header.leadingAnchor, constant: 10),
            headerStack.trailingAnchor.constraint(equalTo: header.trailingAnchor, constant: -10),
            headerStack.centerYAnchor.constraint(equalTo: header.centerYAnchor),
            closeBtn.widthAnchor.constraint(equalToConstant: 26),

            childWebView.topAnchor.constraint(equalTo: header.bottomAnchor),
            childWebView.leadingAnchor.constraint(equalTo: container.leadingAnchor),
            childWebView.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            childWebView.bottomAnchor.constraint(equalTo: container.bottomAnchor),
        ])

        popupContainer = container
        popupWebView = childWebView
        popupTitleLabel = titleLabel

        popupTitleObservation = childWebView.observe(\.title, options: [.new]) { [weak self] wv, _ in
            Task { @MainActor in
                if let title = wv.title, !title.isEmpty {
                    self?.popupTitleLabel?.text = title
                }
            }
        }
        popupURLObservation = childWebView.observe(\.url, options: [.new]) { [weak self] wv, _ in
            Task { @MainActor in
                if let host = wv.url?.host, !host.isEmpty, (wv.title ?? "").isEmpty {
                    self?.popupTitleLabel?.text = host
                }
            }
        }

        return childWebView
    }

    @objc private func closePopupTapped() {
        dismissPopupWebView()
    }

    @objc private func openPopupInNewTab() {
        let urlString = popupWebView?.url?.absoluteString
        dismissPopupWebView()
        if let urlString, !urlString.isEmpty, urlString != "about:blank" {
            store.openTab(type: .web, inPaneId: paneId, url: urlString)
        }
    }

    private func dismissPopupWebView() {
        popupTitleObservation?.invalidate()
        popupTitleObservation = nil
        popupURLObservation?.invalidate()
        popupURLObservation = nil
        popupWebView?.navigationDelegate = nil
        popupWebView?.uiDelegate = nil
        popupWebView?.stopLoading()
        popupWebView = nil
        popupTitleLabel = nil
        popupContainer?.removeFromSuperview()
        popupContainer = nil
    }

    // MARK: - WKNavigationDelegate & WKDownloadDelegate (PRD §9.2 Downloads)

    public func webView(
        _ webView: WKWebView,
        decidePolicyFor navigationResponse: WKNavigationResponse,
        decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void
    ) {
        if !navigationResponse.canShowMIMEType {
            decisionHandler(.download)
        } else {
            decisionHandler(.allow)
        }
    }

    public func webView(_ webView: WKWebView, navigationResponse: WKNavigationResponse, didBecome download: WKDownload) {
        download.delegate = self
    }

    public func download(
        _ download: WKDownload,
        decideDestinationUsing response: URLResponse,
        suggestedFilename: String,
        completionHandler: @escaping (URL?) -> Void
    ) {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first!
        let downloadsDir = docs.appendingPathComponent("Downloads", isDirectory: true)
        try? FileManager.default.createDirectory(at: downloadsDir, withIntermediateDirectories: true)
        let dest = downloadsDir.appendingPathComponent(suggestedFilename)
        try? FileManager.default.removeItem(at: dest)
        completionHandler(dest)
    }

    public func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        showStatusBanner("Web process restarted — reloading page…", isWarning: true)
        webView.reload()
    }

    public func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let nsErr = error as NSError
        guard nsErr.code != NSURLErrorCancelled else { return }
        showStatusBanner("Couldn't load page: \(error.localizedDescription)", isWarning: true)
    }

    public func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        let nsErr = error as NSError
        guard nsErr.code != NSURLErrorCancelled else { return }
        showStatusBanner("Navigation error: \(error.localizedDescription)", isWarning: true)
    }

    public func downloadDidFinish(_ download: WKDownload) {
        showStatusBanner("Downloaded to Documents/Downloads", isWarning: false)
    }
}

private extension CGFloat {
    var roundedToTenth: CGFloat {
        (self * 10).rounded() / 10
    }
}
