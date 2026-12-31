import SwiftUI

/// Studying a deck: the question, then the whole card with four answers.
struct StudyView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize
    @AppStorage(AiConsent.phrasesKey) private var consent = false
    @AppStorage("phraseAutoplay") private var autoplay = true
    @AppStorage("phraseAnswersExplained") private var explained = false
    @State private var hint = false
    @State private var editing: Note?
    @State private var deleting = false
    let study: PhraseStudy

    var body: some View {
        NavigationStack {
            Group {
                if let card = study.current { content(card) }
                else if study.finished { done }
                else if study.error == nil { ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity) }
                else { Color.clear }
            }
            .background { Color.page.ignoresSafeArea() }
            .safeAreaInset(edge: .bottom, spacing: 0) { bottom }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
                ToolbarItem(placement: .principal) { if let counts = study.counts, study.current != nil { Text("Left: \(counts.waiting)").font(.headline).monospacedDigit() } }
                if let card = study.current { ToolbarItem(placement: .primaryAction) { menu(card) } }
            }
        }
        .task { await study.resume() }
        .task(id: study.current?.id) {
            hint = false
            store.phrases.silence()
            guard autoplay, let card = study.current else { return }
            if let page = card.page {
                store.phrases.prepare(page.answer_sounds, of: card.note)
                await store.phrases.play(page.question_sounds, of: card.note, automatic: true)
            } else if consent { store.phrases.prepare(card.note.content.spoken, of: card.note) }
        }
        .onChange(of: study.revealed) { _, revealed in
            guard revealed, autoplay, let card = study.current else { return }
            if let page = card.page { Task { await store.phrases.play(page.answer_sounds, of: card.note, automatic: true) } }
            else if consent { Task { await store.phrases.speak(card.note.content.spoken, of: card.note, automatic: true) } }
        }
        .onDisappear { store.phrases.silence() }
        .sheet(item: $editing) { note in NoteEditor(note: note) { study.update($0) } }
        .confirmationDialog("Delete this card?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                guard let card = study.current else { return }
                Task {
                    if await store.phrases.delete(card.note) { await study.drop(card) }
                    // The question about an ended session is asked under this screen.
                    else if store.sessionEnded { dismiss() }
                }
            }
        } message: { Text("The card and the history of your answers will be deleted from the server. This cannot be undone.") }
    }

    @ViewBuilder private func content(_ card: PhraseCard) -> some View {
        if let page = card.page { ImportedSide(note: card.note, page: page, answer: study.revealed).id(card.id) } else { phrase(card) }
    }

    private func phrase(_ card: PhraseCard) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if study.revealed {
                    if let chosen = study.chosen, let answer = card.note.content.gap?.answer { ChoiceResult(chosen: chosen, answer: answer) }
                    CardAnswer(note: card.note)
                } else { question(card.note.content) }
            }
            .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .id("\(card.id) \(study.revealed)")
    }

    @ViewBuilder private func question(_ content: PhraseContent) -> some View {
        if let parts = content.question {
            Text(gapped(parts)).font(.title2).lineSpacing(6)
                .accessibilityLabel(Text(german("\(parts.before) … \(parts.after)")))
                .accessibilityIdentifier("phrase-question")
            if let translation = content.examples.first?.translation {
                if hint { Text(verbatim: translation).foregroundStyle(Color.studySecondary) }
                else { Button("Show the translation", systemImage: "lightbulb") { hint = true }.font(.subheadline).frame(minHeight: 44) }
            }
            if let options = content.gap?.options {
                VStack(spacing: 10) {
                    ForEach(options, id: \.self) { option in
                        Button { study.reveal(option) } label: { Text(german(option)).frame(maxWidth: .infinity) }
                            .buttonStyle(.bordered).tint(.brandText).controlSize(.large)
                    }
                }
            }
        } else {
            Text("How do you say this in German?").foregroundStyle(Color.studySecondary)
            Text(verbatim: content.meaning).font(.title2).accessibilityIdentifier("phrase-question")
        }
    }

    private func gapped(_ parts: (before: String, answer: String, after: String)) -> AttributedString {
        // One width for every answer, so the gap does not give away its length.
        var gap = AttributedString("\u{00A0}\u{00A0}\u{00A0}\u{00A0}…\u{00A0}\u{00A0}\u{00A0}\u{00A0}")
        gap.backgroundColor = .noticeBackground
        return german(parts.before) + gap + german(parts.after)
    }

    // MARK: Bottom bar

    @ViewBuilder private var bottom: some View {
        VStack(spacing: 12) {
            if let error = study.error {
                StudyNotice(message: error, error: true).accessibilityIdentifier("error")
                Button("Try again") { Task { await study.resume() } }.buttonStyle(.bordered).controlSize(.large)
            }
            if let card = study.current {
                if study.revealed { answers(card) }
                else { Button { study.reveal() } label: { Text("Show the answer").frame(maxWidth: .infinity) }.mainButton(ready: card.note.content.gap?.options == nil).keyboardShortcut(.space, modifiers: []) }
            }
        }
        .frame(maxWidth: 640).padding(.horizontal, 20).padding(.vertical, 12).frame(maxWidth: .infinity)
        .background { if study.current != nil || study.error != nil { Rectangle().fill(.regularMaterial).ignoresSafeArea() } }
    }

    @ViewBuilder private func answers(_ card: PhraseCard) -> some View {
        if !explained {
            VStack(alignment: .leading, spacing: 4) {
                Text("How well did you remember?").font(.headline)
                Text("Again: you forgot. Hard: you remembered with effort. If you press Hard after forgetting, the card comes back too late.").font(.footnote).foregroundStyle(Color.studySecondary)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        let titles: [(Int, LocalizedStringKey)] = [(PhraseStudy.again, "Again"), (PhraseStudy.hard, "Hard"), (PhraseStudy.good, "Good"), (PhraseStudy.easy, "Easy")]
        let columns = Array(repeating: GridItem(.flexible(), spacing: 8), count: textSize.isAccessibilitySize ? 2 : 4)
        LazyVGrid(columns: columns, spacing: 8) {
            ForEach(titles, id: \.0) { rating, title in
                let time = card.answers?.first { $0.rating == rating }.map(interval) ?? ""
                AnswerButton(title: title, time: time, suggested: rating == study.suggested) {
                    explained = true
                    Task { await study.rate(rating) }
                }
                .keyboardShortcut(KeyEquivalent(Character(String(rating))), modifiers: [])
            }
        }
        .disabled(study.saving)
    }

    private var done: some View {
        ContentUnavailableView {
            Label("Done for today", systemImage: "checkmark.circle")
        } description: {
            Text(study.answered > 0 ? "Answers in this session: \(study.answered)" : "Nothing waits in this deck now.").foregroundStyle(Color.studySecondary)
        } actions: { Button("Back to the deck") { dismiss() }.mainButton() }
    }

    private func menu(_ card: PhraseCard) -> some View {
        Menu {
            Toggle(card.page == nil ? "Read aloud after the answer" : "Play sounds automatically", isOn: $autoplay)
            if card.page == nil { Button("Edit", systemImage: "pencil") { editing = card.note } }
            Button("Pause the card", systemImage: "pause") { Task { if await store.phrases.move(card, suspended: true) != nil { await study.drop(card) } } }
            Button("Delete", systemImage: "trash", role: .destructive) { deleting = true }
        } label: { Label("Card actions", systemImage: "ellipsis.circle") }
            .disabled(study.saving)
    }
}

private struct AnswerButton: View {
    let title: LocalizedStringKey
    let time: String
    let suggested: Bool
    let action: () -> Void

    var body: some View {
        let label = Button(action: action) {
            VStack(spacing: 2) {
                Text(title).font(.subheadline.weight(.semibold))
                Text(verbatim: time).font(.caption).monospacedDigit()
            }.lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity, minHeight: 36)
        }
        if suggested { label.buttonStyle(.borderedProminent).tint(.brand) } else { label.buttonStyle(.bordered).tint(.brandText) }
    }
}

/// Whether the tapped option was right. The symbol and the words differ, not only the colour.
private struct ChoiceResult: View {
    let chosen: String
    let answer: String

    var body: some View {
        if chosen == answer { Label("Correct", systemImage: "checkmark.circle.fill").font(.headline).foregroundStyle(Color.brandText) }
        else { Label("Your answer: \(chosen)", systemImage: "xmark.circle.fill").font(.headline).foregroundStyle(Color.studyError) }
    }
}

// MARK: The card

/// Everything the card says. Parts without content are left out.
struct CardAnswer: View {
    let note: Note

    var body: some View {
        let content = note.content
        VStack(alignment: .leading, spacing: 20) {
            if let parts = content.question {
                SpokenText(text: content.examples[0].text, shown: solved(parts), note: note, font: .title2)
                Text(verbatim: content.examples[0].translation).foregroundStyle(Color.studySecondary)
            }
            VStack(alignment: .leading, spacing: 8) {
                SpokenText(text: content.phrase, note: note, font: .title3.bold())
                Text(verbatim: content.meaning)
                if let pattern = content.pattern { Text(german(pattern)).font(.subheadline.weight(.medium)) }
                if let forms = content.forms { Text(german([forms.present, forms.past, forms.perfect].compactMap { $0 }.joined(separator: " · "))).font(.subheadline) }
                if let level = content.level { Text("Level: about \(level)").font(.footnote).foregroundStyle(Color.studySecondary) }
                if !content.usage.isEmpty { Text(verbatim: content.usage).foregroundStyle(Color.studySecondary) }
            }.card()
            let more = content.question == nil ? content.examples[...] : content.examples.dropFirst()
            ForEach(Array(more.enumerated()), id: \.offset) { _, example in sentence(example.text, example.translation) }
            if let colloquial = content.colloquial {
                block("In conversation") {
                    SpokenText(text: colloquial.text, note: note, font: .body.bold())
                    Text(verbatim: colloquial.note).foregroundStyle(Color.studySecondary)
                }
            }
            if let mistake = content.mistake {
                block("Common mistake") {
                    Label { Text(german(mistake.wrong)) } icon: { Image(systemName: "xmark").foregroundStyle(Color.studyError).accessibilityLabel("Wrong") }
                    Label { Text(german(mistake.right)) } icon: { Image(systemName: "checkmark").foregroundStyle(Color.brandText).accessibilityLabel("Correct") }
                    Text(verbatim: mistake.why).foregroundStyle(Color.studySecondary)
                }
            }
            if !content.related.isEmpty {
                block("Other uses") {
                    ForEach(Array(content.related.enumerated()), id: \.offset) { _, related in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(german(related.phrase)).bold()
                            Text(verbatim: related.meaning).foregroundStyle(Color.studySecondary)
                            sentence(related.example, related.translation)
                        }
                    }
                }
            }
            if note.generated { Label("Written by AI, it can be wrong", systemImage: "sparkles").font(.footnote).foregroundStyle(Color.studySecondary) }
        }
        .textSelection(.enabled)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func sentence(_ text: String, _ translation: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            SpokenText(text: text, note: note)
            Text(verbatim: translation).foregroundStyle(Color.studySecondary)
        }
    }

    private func block<Content: View>(_ title: LocalizedStringKey, @ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.headline).accessibilityAddTraits(.isHeader)
            content()
        }.card()
    }

    private func solved(_ parts: (before: String, answer: String, after: String)) -> AttributedString {
        var answer = german(parts.answer)
        answer.font = .title2.bold()
        answer.backgroundColor = .noticeBackground
        return german(parts.before) + answer + german(parts.after)
    }
}

/// A German text with a button that reads it aloud. Without a recording on the server only the text is left.
private struct SpokenText: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.phrasesKey) private var consent = false
    @State private var asking = false
    let text: String
    var shown: AttributedString?
    let note: Note
    var font = Font.body

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(shown ?? german(text)).font(font).frame(maxWidth: .infinity, alignment: .leading)
            if note.audio.contains(where: { $0.text == text }) {
                Button("Listen", systemImage: "speaker.wave.2") { if consent { play() } else { asking = true } }
                    .labelStyle(.iconOnly).buttonStyle(.borderless).tint(.brandText)
                    .frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
                    .alert("Send phrases to OpenAI and Google?", isPresented: $asking) {
                        Button("Send") { consent = true; play() }
                        Button("Don't send", role: .cancel) {}
                    } message: { Text(AiConsent.phrases) }
            }
        }
    }

    private func play() { Task { await store.phrases.speak(text, of: note) } }
}

/// A card opened from its deck.
struct CardView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State var card: PhraseCard
    @State private var editing: Note?
    @State private var deleting = false
    let changed: () async -> Void

    var body: some View {
        let book = store.phrases
        Group {
            if let page = card.page { ImportedSide(note: card.note, page: page, answer: true) }
            else { ScrollView { CardAnswer(note: card.note).padding(20).frame(maxWidth: 640).frame(maxWidth: .infinity) } }
        }
            .background(Color.page)
            .phraseError(book.error)
            .navigationTitle(card.page?.title ?? card.note.content.phrase).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if card.page == nil { ToolbarItem(placement: .primaryAction) { Button("Edit") { editing = card.note } } }
                ToolbarItem(placement: .secondaryAction) {
                    Menu("Move to a deck", systemImage: "folder") {
                        ForEach(book.tree.filter { $0.deck.id != card.deck }, id: \.deck.id) { item in Button(item.deck.name) { change(deck: item.deck.id) } }
                    }
                }
                ToolbarItem(placement: .secondaryAction) {
                    Button(card.suspended ? "Resume" : "Pause the card", systemImage: card.suspended ? "play" : "pause") { change(suspended: !card.suspended) }
                }
                ToolbarItem(placement: .secondaryAction) { Button("Delete", systemImage: "trash", role: .destructive) { deleting = true } }
            }
            .onAppear { book.error = nil }
            .onDisappear { book.silence() }
            .sheet(item: $editing) { note in NoteEditor(note: note) { card.note = $0; Task { await changed() } } }
            .confirmationDialog("Delete this card?", isPresented: $deleting, titleVisibility: .visible) {
                Button("Delete", role: .destructive) { Task { if await book.delete(card.note) { await changed(); dismiss() } } }
            } message: { Text("The card and the history of your answers will be deleted from the server. This cannot be undone.") }
    }

    private func change(deck: String? = nil, suspended: Bool? = nil) {
        Task { if let moved = await store.phrases.move(card, to: deck, suspended: suspended) { card = moved; await changed() } }
    }
}

// MARK: Editing

struct NoteEditor: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var content: PhraseContent
    @State private var busy = false
    @State private var error: String?
    private let note: Note
    private let saved: (Note) -> Void

    init(note: Note, saved: @escaping (Note) -> Void) {
        self.note = note
        self.saved = saved
        _content = State(initialValue: note.content)
    }

    var body: some View {
        NavigationStack {
            Form {
                if let error { Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError) } }
                Section {
                    field("Phrase", $content.phrase)
                    field("Case or preposition", text(\.pattern))
                    field("Meaning", $content.meaning)
                    field("When to use it", $content.usage)
                    Picker("Level", selection: $content.level) {
                        Text("Not set").tag(String?.none)
                        ForEach(PhraseContent.levels, id: \.self) { Text(verbatim: $0).tag(String?.some($0)) }
                    }
                }
                ForEach(content.examples.indices, id: \.self) { index in
                    Section(index == 0 ? "First example, the question of the card" : "Example") {
                        field("Sentence", $content.examples[index].text)
                        field("Translation", $content.examples[index].translation)
                        if index == 0 { field("Word in the gap", part(\.gap, .init(), \.answer)) }
                    }
                }
                Section("In conversation") {
                    field("Phrase", part(\.colloquial, .init(), \.text))
                    field("Note", part(\.colloquial, .init(), \.note))
                }
                Section("Common mistake") {
                    field("Wrong", part(\.mistake, .init(), \.wrong))
                    field("Correct", part(\.mistake, .init(), \.right))
                    field("Explanation", part(\.mistake, .init(), \.why))
                }
                ForEach(content.related.indices, id: \.self) { index in
                    Section("Other uses") {
                        field("Phrase", $content.related[index].phrase)
                        field("Meaning", $content.related[index].meaning)
                        field("Sentence", $content.related[index].example)
                        field("Translation", $content.related[index].translation)
                    }
                }
                Section { } footer: { Text("Clear a part to remove it from the card.").foregroundStyle(Color.studySecondary) }
            }
            .disabled(busy)
            .navigationTitle("Card").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save") { Task { await save() } }.disabled(busy || content == note.content) }
            }
        }.interactiveDismissDisabled(busy || content != note.content)
    }

    /// The label stays visible above the text, a placeholder would vanish in a filled field.
    private func field(_ title: LocalizedStringKey, _ text: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.footnote).foregroundStyle(Color.studySecondary).accessibilityHidden(true)
            TextField(title, text: text, prompt: Text(verbatim: ""), axis: .vertical).autocorrectionDisabled()
        }
    }
    private func text(_ path: WritableKeyPath<PhraseContent, String?>) -> Binding<String> {
        Binding { content[keyPath: path] ?? "" } set: { content[keyPath: path] = $0.isEmpty ? nil : $0 }
    }
    private func part<Part>(_ path: WritableKeyPath<PhraseContent, Part?>, _ empty: Part, _ value: WritableKeyPath<Part, String>) -> Binding<String> {
        Binding { content[keyPath: path]?[keyPath: value] ?? "" } set: {
            var next = content[keyPath: path] ?? empty
            next[keyPath: value] = $0
            content[keyPath: path] = next
        }
    }

    private func save() async {
        busy = true
        defer { busy = false }
        do {
            saved(try await store.phrases.edit(note, content.trimmed(from: note.content)))
            dismiss()
        } catch { self.error = PhraseBook.message(error) }
    }
}

extension PhraseContent {
    /// Without the examples that were cleared. A changed gap word takes the place of the old one among the options.
    func trimmed(from old: PhraseContent) -> PhraseContent {
        var result = self
        result.examples.removeAll { $0.text.isEmpty && $0.translation.isEmpty }
        if let answer = gap?.answer, let before = old.gap?.answer, answer != before {
            result.gap?.options = gap?.options.map { options in options.map { $0 == before ? answer : $0 } }
        }
        return result
    }
}
