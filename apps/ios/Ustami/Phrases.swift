import AVFoundation
import CryptoKit
import Foundation
import Observation

// MARK: What the server sends

struct Deck: Decodable, Identifiable, Hashable {
    let id: String
    let parent: String?
    let name: String
    let new_per_day: Int
    let reviews_per_day: Int
    /// Absent in the answer to a change.
    let counts: DeckCounts?
}
/// What waits today with the subdecks. `total` ignores the daily limits.
struct DeckCounts: Decodable, Hashable {
    let new: Int
    let learning: Int
    let review: Int
    let total: Int

    var waiting: Int { new + learning + review }
}
struct PhraseCard: Decodable, Identifiable {
    let id: String
    let deck: String
    var note: Note
    /// Only a card from an Anki deck has it.
    let page: CardPage?
    let state: String
    let due: String?
    let reps: Int
    let lapses: Int
    let suspended: Bool
    /// What each answer would do. Only the cards of a study queue have it.
    let answers: [Forecast]?

    struct Forecast: Decodable {
        let rating: Int
        let minutes: Double?
        let days: Int?
    }
}
struct Note: Decodable, Identifiable {
    let id: String
    /// Empty in an imported note. Its cards are shown by their page.
    let content: PhraseContent
    let generated: Bool
    let audio: [Recording]

    enum CodingKeys: CodingKey { case id, content, generated, audio }
    init(from decoder: any Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        id = try values.decode(String.self, forKey: .id)
        content = try values.decodeIfPresent(PhraseContent.self, forKey: .content) ?? PhraseContent()
        generated = try values.decode(Bool.self, forKey: .generated)
        audio = try values.decode([Recording].self, forKey: .audio)
    }

    /// Nil if the server has no voice. Then the device reads the text and nothing is sent.
    func recording(of text: String) -> String? { audio.first { $0.text == text }?.path }

    struct Recording: Decodable {
        let text: String
        let path: String
    }
}

/// The German parts and their explanations in the card language. Sent back whole after an edit.
struct PhraseContent: Codable, Equatable {
    var phrase = ""
    var pattern: String?
    var meaning = ""
    var usage = ""
    var level: String?
    var examples: [Sentence] = []
    var gap: Gap?
    var forms: Forms?
    var related: [Related] = []
    var mistake: Mistake?
    var colloquial: Colloquial?

    struct Sentence: Codable, Equatable { var text = "", translation = "" }
    struct Gap: Codable, Equatable { var answer = ""; var options: [String]? }
    struct Forms: Codable, Equatable { var present: String?; var past = "", perfect = "" }
    struct Related: Codable, Equatable { var phrase = "", meaning = "", example = "", translation = "" }
    struct Mistake: Codable, Equatable { var wrong = "", right = "", why = "" }
    struct Colloquial: Codable, Equatable { var text = "", note = "" }

    static let levels = ["A1", "A2", "B1", "B2", "C1", "C2"]

    /// The first example around its gap. Without it the card asks by the meaning.
    var question: (before: String, answer: String, after: String)? {
        guard let gap, let text = examples.first?.text else { return nil }
        let word = "(?<![\\p{L}\\p{N}])\(NSRegularExpression.escapedPattern(for: gap.answer))(?![\\p{L}\\p{N}])"
        guard let found = text.range(of: word, options: .regularExpression) else { return nil }
        return (String(text[..<found.lowerBound]), String(text[found]), String(text[found.upperBound...]))
    }
    /// What is read aloud after the answer.
    var spoken: String { question == nil ? phrase : examples[0].text }
}

/// The language of meanings and translations. The examples are German, so German is not one of them.
enum CardLanguage {
    static let key = "cardLanguage"
    static let all = ["en", "ru", "uk"]

    /// The learner's choice, otherwise the language of the app. Nil in a German app without a choice.
    static func current(_ chosen: String, app: String = Bundle.main.preferredLocalizations.first ?? "en") -> String? {
        [chosen, app].first(where: all.contains)
    }
    /// The language by its own name.
    static func name(_ code: String) -> String {
        let locale = Locale(identifier: code)
        return locale.localizedString(forLanguageCode: code)?.capitalized(with: locale) ?? code
    }
}

/// What the learner has typed and not turned into cards yet. It outlives the form.
struct PhraseEntry {
    struct Line: Identifiable, Equatable { let id = UUID(); var text = "" }
    struct Request: Encodable, Equatable {
        var id = ""
        let deck: String
        let phrases: [String]
        let language: String
    }
    static let maxLines = 10
    static let maxLength = 120

    var lines = [Line()]
    /// The request without a confirmed answer. The same words go out with the same id and are not paid twice.
    fileprivate var sent: Request?

    var phrases: [String] { lines.map { $0.text.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty } }
    var tooLong: Bool { phrases.contains { $0.utf16.count > Self.maxLength } }

    /// A pasted list fills one field per line. Returns the field to go on with and how many lines did not fit.
    mutating func split(_ id: UUID) -> (next: UUID, left: Int)? {
        guard let index = lines.firstIndex(where: { $0.id == id }), lines[index].text.contains(where: \.isNewline) else { return nil }
        let parts = lines[index].text.split(whereSeparator: \.isNewline).map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
        lines[index].text = parts.first ?? ""
        let fitting = parts.dropFirst().prefix(Self.maxLines - lines.count)
        lines.insert(contentsOf: fitting.map { Line(text: $0) }, at: index + 1)
        // The return key asks for the next field.
        if parts.count < 2, index == lines.count - 1, !lines[index].text.isEmpty, lines.count < Self.maxLines { lines.append(Line()) }
        return (lines[min(index + max(1, fitting.count), lines.count - 1)].id, max(0, parts.count - 1 - fitting.count))
    }
}

struct CreatedCards: Decodable {
    let notes: [Note]
    let rejected: [String]
}

// MARK: Decks and cards

/// The learner's decks. Study days and limits are counted on the server, so everything here needs a connection.
@MainActor @Observable final class PhraseBook {
    /// Nil until they load for the first time.
    private(set) var decks: [Deck]?
    private(set) var loading = false
    private(set) var creating = false
    var error: String?
    /// The answer in a study session that the server has not confirmed. It is kept here because the session ends with its screen.
    fileprivate(set) var pending: PendingAnswer?
    var entry = PhraseEntry()
    let player = ListeningPlayer()
    @ObservationIgnored var voice = DeviceVoice()

    @ObservationIgnored private unowned let store: Store
    @ObservationIgnored private var version = 0
    /// A repeated attempt to create the first deck does not create a second one.
    @ObservationIgnored private var firstDeck = newID()
    @ObservationIgnored private var downloads: [String: Task<URL, any Error>] = [:]
    /// The text asked for last. A slower download must not talk over it.
    @ObservationIgnored private var wanted = ""
    private static let recordings = URL.cachesDirectory.appending(path: "phrases")

    init(store: Store) {
        self.store = store
        // The headphones were disconnected: nothing may sound aloud, also what is still loading.
        NotificationCenter.default.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            let lost = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt) == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue
            MainActor.assumeIsolated { if lost { self?.silence() } }
        }
    }

    /// The history was deleted or belongs to somebody else now. With a new guest session the request that has asked for it
    /// goes on, so its answer and the entered phrases stay valid. Cards that have joined a profile keep the answer that waits
    /// for the server and the phrases without cards.
    func forget(renewed: Bool = false, joined: Bool = false) {
        decks = nil
        error = nil
        if !joined { pending = nil }
        if !renewed {
            version += 1
            loading = false
            if !joined { entry = PhraseEntry() }
        }
        firstDeck = Self.newID()
        silence()
        downloads.values.forEach { $0.cancel() }
        downloads = [:]
        try? FileManager.default.removeItem(at: Self.recordings)
    }

    func load() async {
        version += 1
        let version = version
        loading = true
        defer { if version == self.version { loading = false } }
        struct Answer: Decodable { let decks: [Deck] }
        do {
            // The counts include an answer that was left waiting.
            try? await deliver()
            guard version == self.version else { return }
            let answer: Answer = try await get("/api/decks?zone=\(Self.zone)")
            guard version == self.version else { return }
            decks = answer.decks
            error = nil
        } catch { if version == self.version { show(error) } }
    }

    /// Every deck under its parent with its depth.
    var tree: [(deck: Deck, depth: Int)] {
        func level(_ parent: String?, _ depth: Int) -> [(deck: Deck, depth: Int)] {
            (decks ?? []).filter { $0.parent == parent }.flatMap { [($0, depth)] + level($0.id, depth + 1) }
        }
        return level(nil, 0)
    }
    /// The deck and everything under it. None of them can become its parent.
    func family(of id: String) -> Set<String> {
        (decks ?? []).filter { $0.parent == id }.reduce(into: [id]) { $0.formUnion(family(of: $1.id)) }
    }

    /// Creates the deck or changes it. `id` stays the same for repeated attempts of one form.
    func save(_ id: String, name: String, parent: String?, newPerDay: Int, reviewsPerDay: Int) async throws {
        if decks?.contains(where: { $0.id == id }) != true { try await create(id, name: name, parent: parent) }
        struct Change: Encodable { let name: String; let parent: String?; let top: Bool; let new_per_day: Int; let reviews_per_day: Int }
        _ = try await send("/api/decks/\(id)", "PATCH", Change(name: name, parent: parent, top: parent == nil, new_per_day: newPerDay, reviews_per_day: reviewsPerDay))
        await load()
    }

    private func create(_ id: String, name: String, parent: String?) async throws {
        struct New: Encodable { let id: String; let name: String; let parent: String? }
        _ = try await send("/api/decks", "POST", New(id: id, name: name, parent: parent))
    }

    func delete(_ deck: Deck) async -> Bool { await change { _ = try await self.store.call("/api/decks/\(deck.id)", method: "DELETE") } }
    func delete(_ card: PhraseCard) async -> Bool { await change { _ = try await self.store.call("/api/cards/\(card.id)", method: "DELETE") } }
    func move(_ card: PhraseCard, to deck: String? = nil, suspended: Bool? = nil) async -> PhraseCard? {
        struct Change: Encodable { let deck: String?; let suspended: Bool? }
        var moved: PhraseCard?
        _ = await change { moved = try JSONDecoder().decode(PhraseCard.self, from: try await self.send("/api/cards/\(card.id)", "PATCH", Change(deck: deck, suspended: suspended))) }
        return moved
    }

    private func change(_ action: () async throws -> Void) async -> Bool {
        do { try await action() } catch { show(error); return false }
        await load()
        return true
    }

    func edit(_ note: Note, _ content: PhraseContent) async throws -> Note {
        struct Change: Encodable { let content: PhraseContent }
        return try JSONDecoder().decode(Note.self, from: try await send("/api/notes/\(note.id)", "PATCH", Change(content: content)))
    }

    func cards(in deck: String, matching query: String, from offset: Int) async throws -> (cards: [PhraseCard], next: Int?) {
        struct Page: Decodable { let cards: [PhraseCard]; let next_offset: Int? }
        var address = URLComponents()
        address.path = "/api/decks/\(deck)/cards"
        address.queryItems = [URLQueryItem(name: "query", value: query), URLQueryItem(name: "offset", value: String(offset))]
        // The server reads a bare plus as a space.
        address.percentEncodedQuery = address.percentEncodedQuery?.replacing("+", with: "%2B")
        let page: Page = try await get(address.string ?? address.path)
        return (page.cards, page.next_offset)
    }

    /// Sends the waiting answer. It goes out with the same id every time, so it counts once.
    func deliver() async throws {
        guard let waiting = pending else { return }
        do { _ = try await send("/api/cards/\(waiting.card)/reviews?zone=\(Self.zone)", "POST", waiting.answer) }
        // Another device was faster, or the card is gone. A refused answer would be refused again.
        catch let refusal as APIError where (400..<500).contains(refusal.status) && ![401, 408, 429].contains(refusal.status) {}
        if pending?.answer.id == waiting.answer.id { pending = nil }
    }

    // MARK: New cards

    /// Writes the cards for what is entered. The first phrases of a learner create their first deck.
    func createCards(in deck: String?, language: String) async -> CreatedCards? {
        let phrases = entry.phrases
        guard !creating, !phrases.isEmpty else { return nil }
        creating = true
        error = nil
        defer { creating = false }
        do {
            // Without the list it is unknown whether there is a deck already.
            if decks == nil { await load() }
            guard let decks else { return nil }
            if decks.isEmpty { try await create(firstDeck, name: String(localized: "My phrases"), parent: nil) }
            var request = PhraseEntry.Request(id: entry.sent?.id ?? "", deck: deck ?? decks.first?.id ?? firstDeck, phrases: phrases, language: language)
            if entry.sent != request { request.id = Self.newID() }
            entry.sent = request
            let created = try JSONDecoder().decode(CreatedCards.self, from: try await send("/api/phrases", "POST", request, timeout: 90))
            // What got no card stays in the form to be corrected.
            entry = PhraseEntry()
            if !created.rejected.isEmpty { entry.lines = created.rejected.map { PhraseEntry.Line(text: $0) } }
            await load()
            return created
        } catch {
            show(error)
            return nil
        }
    }

    // MARK: Anki

    func importDecks(from file: URL) async throws -> ImportReport {
        let scoped = file.startAccessingSecurityScopedResource()
        defer { if scoped { file.stopAccessingSecurityScopedResource() } }
        let report = try JSONDecoder().decode(ImportReport.self, from: try await store.upload("/api/imports?zone=\(Self.zone)", file: file))
        await load()
        return report
    }

    /// Writes the deck, or everything, into a file with a readable name in a folder of its own.
    func exportDecks(_ deck: Deck?) async throws -> URL {
        try await deliver()
        let loaded = try await store.download("/api/export?zone=\(Self.zone)" + (deck.map { "&deck=\($0.id)" } ?? ""))
        let folder = FileManager.default.temporaryDirectory.appending(path: Self.newID())
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let name = (deck?.name ?? "Ustami").components(separatedBy: CharacterSet(charactersIn: "/\\:?*\"<>|").union(.controlCharacters)).joined(separator: " ").prefix(80)
        let file = folder.appending(path: "\(name).apkg")
        try FileManager.default.moveItem(at: loaded, to: file)
        return file
    }

    // MARK: Sound

    /// Plays a text of the note. Without a recording the device reads it. The automatic playback after an answer stays silent about a failure.
    func speak(_ text: String, of note: Note, automatic: Bool = false) async {
        guard let path = note.recording(of: text) else {
            silence()
            if !voice.speak(text) && !automatic { show(APIError(status: 0, code: "speech_unavailable", retryAt: nil)) }
            return
        }
        voice.stop()
        wanted = path
        do {
            let file = try await recording(path)
            guard wanted == path, !Task.isCancelled else { return }
            do { try player.play(file, name: path) }
            catch { try? FileManager.default.removeItem(at: file); throw error }
        } catch {
            guard wanted == path, !Task.isCancelled else { return }
            player.stop()
            if !voice.speak(text) && !automatic { show(error) }
        }
    }
    func prepare(_ text: String, of note: Note) {
        guard let path = note.recording(of: text) else { return }
        Task { _ = try? await recording(path) }
    }
    /// Plays the sounds of an imported card one after another. A side that is left meanwhile falls silent.
    func play(_ names: [String], of note: Note, automatic: Bool = false) async {
        let paths = names.map { Self.path(of: $0, in: note) }
        let turn = paths.joined(separator: " ")
        voice.stop()
        wanted = turn
        do {
            for path in paths {
                let file = try await recording(path)
                guard wanted == turn, !Task.isCancelled else { return }
                do { try player.play(file, name: path) } catch { throw APIError(status: 0, code: "unsupported_sound", retryAt: nil) }
                while player.current == path { try await Task.sleep(for: .milliseconds(100)) }
                guard wanted == turn else { return }
            }
        } catch { if !automatic && wanted == turn { show(error) } }
    }
    /// A picture, a sound or a font that came with an imported note.
    func media(_ name: String, of note: Note) async throws -> URL { try await recording(Self.path(of: name, in: note)) }
    func prepare(_ names: [String], of note: Note) {
        for name in names { Task { _ = try? await media(name, of: note) } }
    }
    private static func path(of name: String, in note: Note) -> String {
        "/api/notes/\(note.id)/media?name=\(name.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")"
    }

    func silence() {
        wanted = ""
        player.stop()
        voice.stop()
    }

    private func recording(_ path: String) async throws -> URL {
        // A name from a deck can be too long for a file.
        let name = path.contains("?") ? SHA256.hash(data: Data(path.utf8)).map { String(format: "%02x", $0) }.joined() : path.split(separator: "/").last.map(String.init) ?? "audio"
        let file = Self.recordings.appending(path: name)
        if FileManager.default.fileExists(atPath: file.path) { return file }
        if let running = downloads[path] { return try await running.value }
        let download = Task {
            let data = try await self.store.call(path, timeout: 30)
            try Task.checkCancellation()
            try FileManager.default.createDirectory(at: Self.recordings, withIntermediateDirectories: true)
            try data.write(to: file, options: .atomic)
            return file
        }
        downloads[path] = download
        defer { downloads[path] = nil }
        return try await download.value
    }

    // MARK: Shared

    nonisolated static func newID() -> String { UUID().uuidString.lowercased() }
    /// The study day begins by the clock of the device.
    static var zone: String { TimeZone.current.identifier.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "UTC" }

    func get<Answer: Decodable>(_ path: String) async throws -> Answer {
        try JSONDecoder().decode(Answer.self, from: try await store.call(path))
    }
    func send(_ path: String, _ method: String, _ body: some Encodable, timeout: TimeInterval = 20) async throws -> Data {
        try await store.call(path, method: method, data: try JSONEncoder().encode(body), timeout: timeout)
    }

    func show(_ failure: any Error) { if let text = Self.message(failure) { error = text } }

    /// Nil for a cancelled request: nothing went wrong for the learner.
    static func message(_ failure: any Error) -> String? {
        switch failure {
        case is CancellationError: nil
        case let failure as URLError where failure.code == .cancelled: nil
        case is URLError: String(localized: "No connection to the server. Try again.")
        case let failure as APIError: failure.phraseMessage
        default: failure.localizedDescription
        }
    }
}

// MARK: Studying

struct PendingAnswer {
    let card: String
    let answer: Answer

    struct Answer: Encodable {
        var id = PhraseBook.newID()
        let rating: Int
        let reps: Int
        let duration_ms: Int
    }
}

/// One study session. An answer moves on to the next card at once and is saved meanwhile.
/// Until it is saved, the next card can be seen but not answered, so at most one answer waits for a connection.
@MainActor @Observable final class PhraseStudy: Identifiable {
    let deck: Deck
    private(set) var cards: [PhraseCard] = []
    private(set) var counts: DeckCounts?
    private(set) var revealed = false
    /// The option the learner tapped.
    private(set) var chosen: String?
    private(set) var answered = 0
    private(set) var busy = false
    /// An answer is not saved yet, maybe one from an earlier session.
    var saving: Bool { book.pending != nil }
    private(set) var loaded = false
    var error: String?

    @ObservationIgnored private let book: PhraseBook
    @ObservationIgnored private var shownAt = Date.now

    static let again = 1, hard = 2, good = 3, easy = 4

    init(_ deck: Deck, _ book: PhraseBook) {
        self.deck = deck
        self.book = book
    }

    var current: PhraseCard? { cards.first }
    var finished: Bool { loaded && cards.isEmpty && !saving && error == nil }
    /// A wrong option means that the learner forgot. The choice stays theirs.
    var suggested: Int { chosen != nil && chosen != current?.note.content.gap?.answer ? Self.again : Self.good }

    func reveal(_ option: String? = nil) {
        guard current != nil, !revealed else { return }
        chosen = option
        revealed = true
    }

    func rate(_ rating: Int) async {
        guard revealed, !saving, let card = current else { return }
        let spent = Int(min(600, Date.now.timeIntervalSince(shownAt)) * 1000)
        book.pending = PendingAnswer(card: card.id, answer: .init(rating: rating, reps: card.reps, duration_ms: max(0, spent)))
        answered += 1
        next()
        await resume()
    }

    /// Saves the waiting answer if there is one and brings the queue up to date.
    func resume() async {
        guard !busy else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            struct Queue: Decodable { let counts: DeckCounts; let cards: [PhraseCard] }
            var queue: Queue
            repeat {
                try await book.deliver()
                queue = try await book.get("/api/decks/\(deck.id)/queue?zone=\(PhraseBook.zone)")
                // The next card may have been answered meanwhile, then this queue is out of date.
            } while saving
            counts = queue.counts
            // The card on the screen stays there, even if the server would show another one first. If it is gone from the queue, so is the card:
            // it was deleted, paused, moved or answered on another device.
            if let shown = queue.cards.first(where: { $0.id == current?.id }) {
                cards = [shown] + queue.cards.filter { $0.id != shown.id }
            } else {
                show(queue.cards)
            }
            loaded = true
        } catch {
            // The cards at hand are enough to go on, and the next answer asks again.
            if saving || cards.isEmpty { self.error = PhraseBook.message(error) }
        }
    }

    func update(_ note: Note) {
        for index in cards.indices where cards[index].note.id == note.id { cards[index].note = note }
    }
    /// The card on the screen was deleted, paused or moved.
    func drop(_ card: PhraseCard) async {
        guard current?.id == card.id else { return }
        next()
        await resume()
    }

    private func next() { show(Array(cards.dropFirst())) }

    private func show(_ queue: [PhraseCard]) {
        cards = queue
        revealed = false
        chosen = nil
        shownAt = .now
    }
}

/// The interval on an answer button, short enough for four buttons in a row.
func interval(_ forecast: PhraseCard.Forecast) -> String {
    let formatter = DateComponentsFormatter()
    formatter.unitsStyle = .abbreviated
    var parts = DateComponents()
    if let days = forecast.days {
        if days < 100 { parts.day = days } else if days < 730 { parts.month = Int((Double(days) / 30.4).rounded()) } else { parts.year = Int((Double(days) / 365).rounded()) }
    } else { parts.minute = max(1, Int((forecast.minutes ?? 1).rounded())) }
    formatter.allowedUnits = [.year, .month, .day, .hour, .minute]
    return formatter.string(from: parts) ?? ""
}
