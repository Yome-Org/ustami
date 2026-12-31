import SwiftUI

/// The learner's decks with what waits in them today.
struct PhrasesTab: View {
    @Environment(Store.self) private var store
    @State private var adding = false
    @State private var editing: DeckForm?
    @State private var importing = false
    @State private var exporting: ExportRequest?

    var body: some View {
        let book = store.phrases
        List {
            ForEach(book.tree, id: \.deck.id) { deck, depth in
                NavigationLink(value: deck.id) { DeckRow(deck: deck).padding(.leading, Double(depth) * 16) }
            }
        }
        .overlay {
            if book.decks?.isEmpty == true {
                ContentUnavailableView {
                    Label("No phrases yet", systemImage: "rectangle.on.rectangle.angled")
                } description: {
                    Text("Enter a German word or phrase. Ustami writes a card with examples and reminds you to repeat it in time.").foregroundStyle(Color.studySecondary)
                } actions: {
                    Button("Add phrases") { adding = true }.mainButton()
                    Button("Import from Anki") { importing = true }.frame(minHeight: 44)
                }
            } else if book.decks == nil {
                if book.loading { ProgressView() } else {
                    ContentUnavailableView {
                        Label("The decks did not load", systemImage: "exclamationmark.circle")
                    } actions: {
                        Button("Try again") { Task { await book.load() } }.buttonStyle(.bordered).controlSize(.large)
                    }
                }
            }
        }
        // A list without rows has another colour.
        .scrollContentBackground(.hidden).background(Color.page)
        .phraseError(book.error)
        .navigationTitle("Phrases")
        .toolbar {
            if book.decks != nil {
                ToolbarItem(placement: .secondaryAction) { Button("New deck", systemImage: "folder.badge.plus") { editing = DeckForm() } }
                ToolbarItem(placement: .secondaryAction) { Button("Import from Anki", systemImage: "square.and.arrow.down") { importing = true } }
                if book.decks?.isEmpty == false {
                    ToolbarItem(placement: .secondaryAction) { Button("Export everything", systemImage: "square.and.arrow.up") { exporting = ExportRequest() } }
                }
                ToolbarItem(placement: .primaryAction) { Button("Add phrases", systemImage: "plus") { adding = true } }
            }
        }
        .refreshable { await book.load() }
        // Also after the history was deleted or a session began.
        .task(id: book.decks == nil) { if book.decks == nil { await book.load() } }
        .navigationDestination(for: String.self) { DeckView(id: $0) }
        .sheet(isPresented: $adding) { AddPhrasesSheet(deck: nil) }
        .sheet(isPresented: $importing) { ImportSheet() }
        .sheet(item: $exporting) { ExportSheet(request: $0) }
        .sheet(item: $editing) { DeckSheet(form: $0) }
    }
}

private struct DeckRow: View {
    let deck: Deck

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(verbatim: deck.name).font(.headline)
            if let counts = deck.counts { Text(countsText(counts)).font(.footnote).foregroundStyle(Color.studySecondary) }
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
    }
}

private func countsText(_ counts: DeckCounts) -> String {
    if counts.total == 0 { return String(localized: "No cards yet") }
    if counts.waiting == 0 { return String(localized: "Done for today") }
    return [counts.review + counts.learning > 0 ? String(localized: "To repeat: \(counts.review + counts.learning)") : nil,
            counts.new > 0 ? String(localized: "New: \(counts.new)") : nil].compactMap { $0 }.joined(separator: " · ")
}

/// The cards of one deck and its subdecks, and the way into studying.
private struct DeckView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var cards: [PhraseCard] = []
    @State private var next: Int?
    @State private var loaded = false
    @State private var query = ""
    @State private var adding = false
    @State private var editing: DeckForm?
    @State private var deleting = false
    @State private var study: PhraseStudy?
    @State private var exporting: ExportRequest?
    let id: String

    private var deck: Deck? { store.phrases.decks?.first { $0.id == id } }

    var body: some View {
        let book = store.phrases
        List {
            if let deck, let counts = deck.counts, query.isEmpty {
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(countsText(counts)).foregroundStyle(Color.studySecondary)
                        if counts.waiting > 0 { Button("Study") { study = PhraseStudy(deck, book) }.mainButton() }
                        else if counts.total == 0 { Button("Add phrases") { adding = true }.mainButton() }
                    }.padding(.vertical, 4)
                }
            }
            if !cards.isEmpty {
                Section("Cards") {
                    ForEach(cards) { card in
                        NavigationLink { CardView(card: card) { await reload() } } label: { CardRow(card: card) }
                            .swipeActions {
                                Button("Delete", systemImage: "trash", role: .destructive) { Task { if await book.delete(card.note) { await reload() } } }
                                Button(card.suspended ? "Resume" : "Pause", systemImage: card.suspended ? "play" : "pause") {
                                    Task { _ = await book.move(card, suspended: !card.suspended); await reload() }
                                }
                            }
                    }
                    if next != nil { ProgressView().frame(maxWidth: .infinity).task(id: next) { await more() } }
                }
            } else if loaded && !query.isEmpty {
                ContentUnavailableView.search(text: query).listRowBackground(Color.clear)
            }
        }
        .phraseError(book.error)
        .navigationTitle(deck?.name ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, prompt: "Search the cards")
        .toolbar {
            ToolbarItem(placement: .secondaryAction) { Button("Deck settings", systemImage: "slider.horizontal.3") { editing = deck.map(DeckForm.init) } }
            ToolbarItem(placement: .secondaryAction) { Button("New subdeck", systemImage: "folder.badge.plus") { editing = DeckForm(parent: id) } }
            ToolbarItem(placement: .secondaryAction) { Button("Export the deck", systemImage: "square.and.arrow.up") { exporting = ExportRequest(deck: deck) } }
            ToolbarItem(placement: .secondaryAction) { Button("Delete deck", systemImage: "trash", role: .destructive) { deleting = true } }
            ToolbarItem(placement: .primaryAction) { Button("Add phrases", systemImage: "plus") { adding = true } }
        }
        .task(id: query) {
            // Typing asks once it pauses.
            if loaded, (try? await Task.sleep(for: .milliseconds(300))) == nil { return }
            await reload()
        }
        .refreshable { await book.load(); await reload() }
        // The deck was deleted, or the decks belong to another history now.
        .onChange(of: deck == nil) { _, gone in if gone { dismiss() } }
        .sheet(isPresented: $adding, onDismiss: { Task { await reload() } }) { AddPhrasesSheet(deck: id) }
        .sheet(item: $editing) { DeckSheet(form: $0) }
        .sheet(item: $exporting) { ExportSheet(request: $0) }
        .fullScreenCover(item: $study, onDismiss: { Task { await book.load(); await reload() } }) { StudyView(study: $0) }
        .confirmationDialog("Delete this deck?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Delete deck", role: .destructive) { Task { if let deck { _ = await book.delete(deck) } } }
        } message: {
            Text("Its subdecks, cards and the history of your answers will be deleted from the server. This cannot be undone.")
        }
    }

    private func reload() async {
        // A deck that was deleted while another tab was in front has nothing to load before it closes.
        guard deck != nil else { return }
        let asked = query
        do {
            let page = try await store.phrases.cards(in: id, matching: asked, from: 0)
            guard asked == query, !Task.isCancelled else { return }
            (cards, next) = (page.cards, page.next)
            loaded = true
        } catch { if deck != nil { store.phrases.show(error) } }
    }

    private func more() async {
        guard let offset = next else { return }
        let asked = query
        do {
            let page = try await store.phrases.cards(in: id, matching: asked, from: offset)
            guard asked == query, next == offset else { return }
            let known = Set(cards.map(\.id))
            cards += page.cards.filter { !known.contains($0.id) }
            next = page.next
        } catch {
            // Without this the row would ask again and again.
            next = nil
            store.phrases.show(error)
        }
    }
}

private struct CardRow: View {
    let card: PhraseCard

    private var status: String {
        if card.suspended { return String(localized: "Paused") }
        guard card.state != "new", let due = card.due.flatMap(parseDate) else { return String(localized: "New") }
        return due <= .now ? String(localized: "To repeat") : due.formatted(.relative(presentation: .named))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            if let page = card.page {
                Text(verbatim: page.title).font(.headline).lineLimit(2)
                if !page.subtitle.isEmpty { Text(verbatim: page.subtitle).font(.subheadline).foregroundStyle(Color.studySecondary).lineLimit(2) }
            } else {
                Text(german(card.note.content.phrase)).font(.headline)
                Text(verbatim: card.note.content.meaning).font(.subheadline).foregroundStyle(Color.studySecondary).lineLimit(2)
            }
            Text(verbatim: status).font(.footnote).foregroundStyle(Color.studySecondary)
        }.accessibilityElement(children: .combine)
    }
}

// MARK: Deck settings

struct DeckForm: Identifiable {
    let id: String
    let known: Bool
    var name = ""
    var parent: String?
    var newPerDay = 20
    var reviewsPerDay = 200

    init(parent: String? = nil) {
        id = PhraseBook.newID()
        known = false
        self.parent = parent
    }
    init(_ deck: Deck) {
        id = deck.id
        known = true
        name = deck.name
        parent = deck.parent
        newPerDay = deck.new_per_day
        reviewsPerDay = deck.reviews_per_day
    }
}

private struct DeckSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State var form: DeckForm
    @State private var busy = false
    @State private var error: String?

    private var name: String { form.name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        let family = store.phrases.family(of: form.id)
        NavigationStack {
            Form {
                if let error { Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError) } }
                Section {
                    TextField("Name", text: $form.name)
                    Picker("Inside", selection: $form.parent) {
                        Text("No other deck").tag(String?.none)
                        ForEach(store.phrases.tree.filter { !family.contains($0.deck.id) }, id: \.deck.id) { Text(verbatim: $0.deck.name).tag(String?.some($0.deck.id)) }
                    }
                }
                Section {
                    limit("New cards a day", $form.newPerDay, step: 5)
                    limit("Reviews a day", $form.reviewsPerDay, step: 25)
                } footer: {
                    Text("More new cards a day mean more reviews later. The limits include the subdecks.").foregroundStyle(Color.studySecondary)
                }
            }
            .disabled(busy)
            .navigationTitle(form.known ? "Deck" : "New deck").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save") { Task { await save() } }.disabled(name.isEmpty || name.utf16.count > 100 || busy) }
            }
        }.interactiveDismissDisabled(busy)
    }

    private func limit(_ title: LocalizedStringKey, _ value: Binding<Int>, step: Int) -> some View {
        Stepper(value: value, in: 0...9_999, step: step) { LabeledContent(title) { Text(verbatim: "\(value.wrappedValue)").monospacedDigit() } }
    }

    private func save() async {
        busy = true
        defer { busy = false }
        do {
            try await store.phrases.save(form.id, name: name, parent: form.parent, newPerDay: form.newPerDay, reviewsPerDay: form.reviewsPerDay)
            dismiss()
        } catch { self.error = PhraseBook.message(error) }
    }
}

// MARK: Entering phrases

/// One field, more with the plus. The return key and pasted lists open further fields.
private struct AddPhrasesSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @AppStorage(AiConsent.phrasesKey) private var consent = false
    @AppStorage(CardLanguage.key) private var chosenLanguage = ""
    @State private var asking = false
    @State private var created: CreatedCards?
    /// How many pasted lines did not fit.
    @State private var left = 0
    @State var deck: String?
    @FocusState private var focused: UUID?

    var body: some View {
        let book = store.phrases
        NavigationStack {
            Group { if let created { CreatedView(created: created) { self.created = nil } } else { form(book) } }
                .navigationTitle(created?.notes.isEmpty == false ? "Your new cards" : "New phrases").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    if created != nil { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
                    else { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() }.disabled(book.creating) } }
                }
        }
        .interactiveDismissDisabled(book.creating)
        .onAppear { book.error = nil; deck = deck ?? book.tree.first?.deck.id }
        .sensoryFeedback(.success, trigger: created != nil) { _, done in done }
        .alert("Send phrases to OpenAI and Google?", isPresented: $asking) {
            Button("Send") { consent = true; create() }
            Button("Don't send", role: .cancel) {}
        } message: { Text(AiConsent.phrases) }
    }

    private func form(_ book: PhraseBook) -> some View {
        @Bindable var book = book
        let language = CardLanguage.current(chosenLanguage)
        return Form {
            if let error = book.error { Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError) } }
            Section {
                ForEach($book.entry.lines) { $line in
                    HStack {
                        TextField("German word or phrase", text: $line.text, prompt: Text(verbatim: "warten auf"), axis: .vertical)
                            .focused($focused, equals: line.id)
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                            .environment(\.locale, Locale(identifier: "de"))
                            .onChange(of: line.text) { split(line.id) }
                        if book.entry.lines.count > 1 {
                            Button("Remove this field", systemImage: "minus.circle") { book.entry.lines.removeAll { $0.id == line.id } }
                                .labelStyle(.iconOnly).foregroundStyle(Color.studySecondary).buttonStyle(.borderless)
                                .frame(minWidth: 44, minHeight: 44)
                        }
                    }
                }
                if book.entry.lines.count < PhraseEntry.maxLines {
                    Button("Another phrase", systemImage: "plus") {
                        let line = PhraseEntry.Line()
                        book.entry.lines.append(line)
                        focused = line.id
                    }
                }
            } footer: {
                if book.entry.tooLong { Text("A phrase can have up to \(PhraseEntry.maxLength) characters. Shorten it.").foregroundStyle(Color.studyError) }
                else if left > 0 { Text("Only \(PhraseEntry.maxLines) phrases fit at once. Lines left out: \(left)").foregroundStyle(Color.studyWarning) }
                else { Text("You can paste a list, one phrase per line.").foregroundStyle(Color.studySecondary) }
            }
            Section {
                if book.tree.count > 1 {
                    Picker("Deck", selection: $deck) { ForEach(book.tree, id: \.deck.id) { Text(verbatim: $0.deck.name).tag(String?.some($0.deck.id)) } }
                }
                Picker("Translations in", selection: Binding(get: { language ?? "" }, set: { chosenLanguage = $0 })) {
                    if language == nil { Text("Choose").tag("") }
                    ForEach(CardLanguage.all, id: \.self) { Text(verbatim: CardLanguage.name($0)).tag($0) }
                }
            } footer: {
                if language == nil { Text("The examples are in German. Choose the language of their translations and explanations.").foregroundStyle(Color.studySecondary) }
            }
            Section {
                Button { if consent { create() } else { asking = true } } label: {
                    HStack(spacing: 10) {
                        if book.creating { ProgressView() }
                        Text(book.creating ? "Writing the cards" : "Create cards")
                    }.frame(maxWidth: .infinity)
                }
                .mainButton().listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                .disabled(book.entry.phrases.isEmpty || book.entry.tooLong || language == nil || book.creating)
            } footer: {
                if book.creating { Text("This can take a minute.").foregroundStyle(Color.studySecondary) }
            }
        }
        .disabled(book.creating)
        .onAppear { focused = book.entry.lines.last?.id }
    }

    private func split(_ id: UUID) {
        guard let result = store.phrases.entry.split(id) else { return }
        left = result.left
        focused = result.next
    }

    private func create() {
        guard let language = CardLanguage.current(chosenLanguage) else { return }
        focused = nil
        left = 0
        Task { created = await store.phrases.createCards(in: deck, language: language) }
    }
}

/// What came out of the request. The learner reads the cards before studying them, because a model wrote them.
private struct CreatedView: View {
    let created: CreatedCards
    let again: () -> Void

    var body: some View {
        List {
            if !created.notes.isEmpty {
                Section {
                    ForEach(created.notes) { note in
                        NavigationLink {
                            ScrollView { CardAnswer(note: note).padding(20).frame(maxWidth: 640).frame(maxWidth: .infinity) }
                                .background(Color.page).navigationTitle(note.content.phrase).navigationBarTitleDisplayMode(.inline)
                        } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(german(note.content.phrase)).font(.headline)
                                Text(verbatim: note.content.meaning).font(.subheadline).foregroundStyle(Color.studySecondary)
                            }.accessibilityElement(children: .combine)
                        }
                    }
                } footer: { Text("AI wrote these cards and can be wrong. Open a card to read it. You can correct or delete it in the deck.").foregroundStyle(Color.studySecondary) }
            }
            if !created.rejected.isEmpty {
                Section { ForEach(created.rejected, id: \.self) { Text(verbatim: $0) } } header: { Text("No card for") } footer: {
                    Text("These were not understood. Check the spelling and try again.").foregroundStyle(Color.studySecondary)
                }
            }
            Section { Button(created.rejected.isEmpty ? "Add more" : "Correct and add more", action: again) }
        }
    }
}

// MARK: Shared

/// German text, so that VoiceOver reads it with a German voice.
func german(_ text: String) -> AttributedString {
    var result = AttributedString(text)
    result.languageIdentifier = "de"
    return result
}

extension View {
    func phraseError(_ error: String?) -> some View {
        safeAreaInset(edge: .bottom, spacing: 0) {
            if let error {
                StudyNotice(message: error, error: true).accessibilityIdentifier("error")
                    .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1100).frame(maxWidth: .infinity).background(Color.page)
            }
        }
    }
}
