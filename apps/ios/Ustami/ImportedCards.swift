import SwiftUI
import UniformTypeIdentifiers
import WebKit

/// Both sides of a card from an Anki deck. The server has filled in the template and removed what could run or load something.
struct CardPage: Decodable, Equatable {
    let title: String
    let subtitle: String
    let question: String
    let answer: String
    let css: String
    let question_sounds: [String]
    let answer_sounds: [String]

    /// What the button plays. After the answer the question can be heard again too, and what both sides name is played once.
    func sounds(answer: Bool) -> [String] { answer ? question_sounds.filter { !answer_sounds.contains($0) } + answer_sounds : question_sounds }

    /// The page the way Anki shows it, with its class names, because decks style them. The policy lets nothing in from outside.
    func document(answer: Bool, dark: Bool, textScale: Double) -> String {
        """
        <!doctype html><html style="-webkit-text-size-adjust:\(Int(textScale * 100))%"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src \(CardMedia.scheme):; font-src \(CardMedia.scheme):; style-src 'unsafe-inline'">
        <style>html{color-scheme:\(dark ? "dark" : "light")}body{margin:20px;font:20px -apple-system,sans-serif;overflow-wrap:break-word}img{max-width:100%;height:auto}
        .cloze{font-weight:bold;color:blue}.card.nightMode{color:white;background-color:#1c1c1e}.nightMode .cloze{color:lightblue}
        \(css)</style></head><body dir="auto" class="card card1\(dark ? " nightMode night_mode" : "")"><div id="qa">\(answer ? self.answer : question)</div></body></html>
        """
    }
}

/// One side of an imported card with its sounds.
struct ImportedSide: View {
    @Environment(Store.self) private var store
    let note: Note
    let page: CardPage
    let answer: Bool

    var body: some View {
        VStack(spacing: 0) {
            CardWeb(page: page, answer: answer, media: CardMedia { [book = store.phrases] in try await book.media($0, of: note) })
                .accessibilityIdentifier("imported-card")
            let sounds = page.sounds(answer: answer)
            if !sounds.isEmpty {
                Button("Listen", systemImage: "speaker.wave.2") { Task { await store.phrases.play(sounds, of: note) } }
                    .buttonStyle(.bordered).tint(.brandText).controlSize(.large).padding(12)
            }
        }
    }
}

private struct CardWeb: UIViewRepresentable {
    @Environment(\.colorScheme) private var scheme
    /// Read so that the page follows the text size.
    @Environment(\.dynamicTypeSize) private var textSize
    let page: CardPage
    let answer: Bool
    let media: CardMedia

    func makeUIView(context: Context) -> WKWebView {
        let configuration = WKWebViewConfiguration()
        configuration.websiteDataStore = .nonPersistent()
        configuration.defaultWebpagePreferences.allowsContentJavaScript = false
        configuration.setURLSchemeHandler(media, forURLScheme: CardMedia.scheme)
        let view = WKWebView(frame: .zero, configuration: configuration)
        view.navigationDelegate = context.coordinator
        view.allowsLinkPreview = false
        view.isOpaque = false
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {
        _ = textSize
        let document = page.document(answer: answer, dark: scheme == .dark, textScale: UIFontMetrics.default.scaledValue(for: 100) / 100)
        guard context.coordinator.shown != document else { return }
        context.coordinator.shown = document
        view.loadHTMLString(document, baseURL: nil)
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    final class Coordinator: NSObject, WKNavigationDelegate {
        var shown = ""

        /// The page itself and nothing it could lead to.
        func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
            action.navigationType == .other && action.request.url?.absoluteString == "about:blank" ? .allow : .cancel
        }
        /// As in Anki, a long question moves up for the answer.
        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            webView.evaluateJavaScript("document.getElementById('answer')?.scrollIntoView()")
        }
    }
}

/// Gives the page the pictures and fonts that came with its deck.
final class CardMedia: NSObject, WKURLSchemeHandler {
    static let scheme = "ustami-media"
    private let load: @MainActor (String) async throws -> URL
    private var running: [ObjectIdentifier: Task<Void, Never>] = [:]

    init(load: @escaping @MainActor (String) async throws -> URL) { self.load = load }

    func webView(_ webView: WKWebView, start request: any WKURLSchemeTask) {
        guard let url = request.request.url else { return }
        let id = ObjectIdentifier(request)
        running[id] = Task { @MainActor in
            let result: Result<Data, any Error>
            do { result = .success(try Data(contentsOf: try await load(String(url.path.dropFirst())))) } catch { result = .failure(error) }
            // A stopped request must not get an answer.
            guard running.removeValue(forKey: id) != nil else { return }
            switch result {
            case .success(let data):
                let type = UTType(filenameExtension: url.pathExtension)?.preferredMIMEType
                request.didReceive(URLResponse(url: url, mimeType: type, expectedContentLength: data.count, textEncodingName: nil))
                request.didReceive(data)
                request.didFinish()
            case .failure(let error): request.didFailWithError(error)
            }
        }
    }
    func webView(_ webView: WKWebView, stop request: any WKURLSchemeTask) { running.removeValue(forKey: ObjectIdentifier(request))?.cancel() }
}

// MARK: Import and export

struct ImportReport: Decodable, Equatable {
    let notes: Int
    let cards: Int
    let existing: Int
    let skipped: Int
    let missing_media: Int
}

struct ImportSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var choosing = false
    @State private var busy = false
    @State private var error: String?
    @State private var report: ImportReport?

    private static let types = ["apkg", "colpkg"].compactMap { UTType(filenameExtension: $0) }

    var body: some View {
        NavigationStack {
            Form {
                if let error { Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError).accessibilityIdentifier("error") } }
                if let report { result(report) } else { start }
            }
            .navigationTitle("Import from Anki").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if report == nil { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() }.disabled(busy) } }
                else { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            }
        }
        .interactiveDismissDisabled(busy)
        .sensoryFeedback(.success, trigger: report != nil) { _, done in done }
        .fileImporter(isPresented: $choosing, allowedContentTypes: Self.types) { choice in
            switch choice {
            case .success(let file): Task { await read(file) }
            case .failure(let failure): error = failure.localizedDescription
            }
        }
    }

    @ViewBuilder private var start: some View {
        Section {
            Text("In Anki choose Export and the format “Anki Deck Package (.apkg)”. Include the scheduling information and the media, so that your progress, pictures and sounds come along.")
            Text("Decks can be in any languages. Subdecks, tags and dates of the next reviews stay as they are.")
        } footer: {
            Text("The decks are saved on the Ustami server and only you can see them. They are not sent to AI services.").foregroundStyle(Color.studySecondary)
        }
        Section {
            Button { choosing = true } label: {
                HStack(spacing: 10) {
                    if busy { ProgressView() }
                    Text(busy ? "Importing the decks" : "Choose a file")
                }.frame(maxWidth: .infinity)
            }
            .mainButton().disabled(busy).listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
        } footer: {
            if busy { Text("Large decks take a few minutes. Keep the app open.").foregroundStyle(Color.studySecondary) }
        }
    }

    @ViewBuilder private func result(_ report: ImportReport) -> some View {
        Section {
            row("New cards", report.cards)
            if report.existing > 0 { row("Notes that were already here", report.existing) }
            if report.skipped > 0 { row("Notes that could not be read", report.skipped) }
            if report.missing_media > 0 { row("Pictures and sounds missing in the file", report.missing_media) }
        } footer: {
            VStack(alignment: .leading, spacing: 8) {
                if report.existing > 0 { Text("Notes that were already here did not change and kept their progress.") }
                if report.cards > 0 { Text("Cards that need JavaScript are shown in a simpler form.") }
            }.foregroundStyle(Color.studySecondary)
        }
    }

    private func row(_ title: LocalizedStringKey, _ value: Int) -> some View { LabeledContent(title) { Text(value, format: .number).monospacedDigit() } }

    private func read(_ file: URL) async {
        busy = true
        error = nil
        // A locked screen would interrupt the upload.
        UIApplication.shared.isIdleTimerDisabled = true
        defer { busy = false; UIApplication.shared.isIdleTimerDisabled = false }
        do { report = try await store.phrases.importDecks(from: file) } catch { self.error = PhraseBook.message(error) }
    }
}

/// What to export. Without a deck everything goes into the file.
struct ExportRequest: Identifiable {
    var deck: Deck?
    var id: String { deck?.id ?? "all" }
}

struct ExportSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var file: URL?
    @State private var error: String?
    @State private var attempt = 0
    let request: ExportRequest

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if let error {
                        Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError).accessibilityIdentifier("error")
                        Button("Try again") { attempt += 1 }
                    } else if let file {
                        ShareLink(item: file) { Label("Save or share the file", systemImage: "square.and.arrow.up") }
                    } else {
                        HStack(spacing: 10) { ProgressView(); Text("Preparing the file") }
                    }
                } footer: {
                    Text("The file opens in Anki and in Ustami. It contains the cards with pictures, sounds, dates and the history of your answers. Cards that are already in Anki keep the dates they have there.").foregroundStyle(Color.studySecondary)
                }
            }
            .navigationTitle("Export to Anki").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .task(id: attempt) {
            error = nil
            do { file = try await store.phrases.exportDecks(request.deck) } catch { self.error = PhraseBook.message(error) }
        }
        .onDisappear { if let file { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) } }
    }
}
