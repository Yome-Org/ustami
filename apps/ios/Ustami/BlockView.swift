import SwiftUI

struct BlockView: View {
    @Environment(Store.self) private var store
    let attempt: Attempt
    let block: Block
    var writingLetter: FocusState<Bool>.Binding
    @Binding var showingAssignment: Bool
    let scrollToQuestion: (String) -> Void
    @Environment(\.showsTwoColumns) private var showsTwoColumns
    @State private var resumesWriting = false

    var body: some View {
        if block.isOpen(soundChecked: store.draft?.soundChecked == true) { exercise }
        else { ReadyView(attempt: attempt, block: block).id(attempt.step) }
    }

    @ViewBuilder private var exercise: some View {
        VStack(alignment: .leading, spacing: 28) {
            Text(block.label).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
            TimeUpNote(deadline: attempt.deadline)
            RepeatedNote(labels: block.repeated ?? [])
            ForEach(Array(block.parts.enumerated()), id: \.offset) { _, part in
                PartView(part: part, once: block.audio_once, scrollToQuestion: scrollToQuestion)
            }
            if let task = block.writing { writing(task) }
            if block.parts.allSatisfy(\.items.isEmpty) {
                Button("Finish letter") { Task { await store.submit() } }
                    .mainButton()
                    .disabled(store.busy || (attempt.mode == "schreiben" && store.submission.writing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            }
        }
    }

    /// On iPad the task stays next to the letter, and the letter field gets the height of the screen.
    @ViewBuilder private func writing(_ task: Block.Task) -> some View {
        let letter = Binding(get: { store.submission.writing }, set: store.updateWriting)
        let editor = VStack(alignment: .leading, spacing: 8) {
            Text("Letter text").font(.headline).accessibilityAddTraits(.isHeader)
            TextEditor(text: letter)
                // Keyboard suggestions would fix the mistakes the feedback should show.
                .autocorrectionDisabled()
                .focused(writingLetter)
                .scrollContentBackground(.hidden)
                // The page scrolls instead of the field, so it follows the cursor as the letter grows.
                .scrollDisabled(true)
                .padding(8)
                .frame(minHeight: showsTwoColumns ? 520 : 240)
                .background(Color.card, in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
                .overlay(RoundedRectangle(cornerRadius: UstamiDesign.radius).strokeBorder(.separator))
                .accessibilityLabel("Letter text")
                .disabled(store.busy)
            WordCount()
        }
        let prompt = VStack(alignment: .leading, spacing: 16) {
            TaskText(prompt: task.prompt, points: task.points)
            WritingPhotoInput(letter: letter) { try await store.transcribe($0) }.disabled(store.busy)
        }
        Group {
            if showsTwoColumns {
                HStack(alignment: .top, spacing: 32) {
                    prompt.frame(maxWidth: 380, alignment: .leading)
                    editor.frame(maxWidth: .infinity)
                }
            } else {
                prompt
                editor
            }
        }
        .onChange(of: showingAssignment) {
            guard showingAssignment else { return }
            resumesWriting = writingLetter.wrappedValue
            writingLetter.wrappedValue = false
        }
        .sheet(isPresented: $showingAssignment, onDismiss: {
            writingLetter.wrappedValue = resumesWriting
            resumesWriting = false
        }) {
            NavigationStack {
                ScrollView {
                    TaskText(prompt: task.prompt, points: task.points)
                        .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
                }
                .navigationTitle("Writing assignment")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) { Button("Done") { showingAssignment = false } }
                }
            }
        }
    }
}

extension UITextView {
    /// The page scrolls to the end of the field that gets the focus. When the field is taller than the space above the
    /// keyboard, that would hide a cursor near its beginning, so the page goes only as far as the line with the cursor.
    @objc func keepCursorInSight() {
        let page = sequence(first: self, next: \.superview).dropFirst().lazy.compactMap { $0 as? UIScrollView }.first
        guard let page, let cursor = selectedTextRange?.end,
              bounds.height > page.bounds.inset(by: page.adjustedContentInset).height else { return }
        // Stops the scroll that has just started. The next one does nothing if the line is already in sight.
        page.setContentOffset(page.contentOffset, animated: false)
        page.scrollRectToVisible(convert(caretRect(for: cursor), to: page).insetBy(dx: 0, dy: -8), animated: true)
    }
}

private struct WordCount: View {
    @Environment(Store.self) private var store
    var body: some View {
        Text("Words: \(store.submission.writing.split { $0.isWhitespace }.count)").font(.footnote).foregroundStyle(Color.studySecondary)
    }
}

struct TimeUpNote: View {
    let deadline: String?

    var body: some View {
        if let deadline = deadline.flatMap(parseDate) {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                if context.date >= deadline {
                    Text("Time is up. You can still finish this part, it will be marked as late.").foregroundStyle(Color.studyError)
                }
            }
        }
    }
}

/// The iPhone keyboard has no key to hide it and covers the task points and the word count.
/// A `.keyboard` toolbar floats over the page on iOS 26 without reserving space, so this bar is a safe area inset instead.
struct LetterBar: View {
    @Environment(\.showsTwoColumns) private var showsTwoColumns
    var writingLetter: FocusState<Bool>.Binding
    @Binding var showingAssignment: Bool

    var body: some View {
        HStack(spacing: 8) {
            WordCount()
            Spacer()
            if !showsTwoColumns {
                Button { showingAssignment = true } label: {
                    Label("View assignment", systemImage: "doc.text").labelStyle(.iconOnly)
                        .frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
                }
            }
            Button { writingLetter.wrappedValue = false } label: {
                Text("Done").fontWeight(.semibold).frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
            }
        }
        // In landscape the largest sizes would leave no room for the line being typed.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .padding(.horizontal, 20)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("letter-bar")
        // Cover the scrolled page behind the translucent keyboard and its rounded corners, or down to the screen edge with a hardware keyboard.
        .background { Color.page.ignoresSafeArea(edges: .bottom).accessibilityHidden(true) }
        .overlay(alignment: .top) { Divider().accessibilityHidden(true) }
    }
}

private extension EnvironmentValues {
    /// The assignment stays next to the letter when both fit.
    var showsTwoColumns: Bool { horizontalSizeClass == .regular && !dynamicTypeSize.isAccessibilitySize }
}

struct SectionSubmission: View {
    @Environment(Store.self) private var store
    @State private var confirming = false
    let items: [Item]
    /// A part of the mock is handed in for good, practice shows the answers.
    let mock: Bool

    private var answered: Int { items.count { store.submission.answers[$0.id] != nil } }

    var body: some View {
        let left = items.count - answered
        let progress = Text("Answered: \(answered) of \(items.count)").font(.subheadline)
        let action: LocalizedStringKey = mock ? "Finish this part" : "Check answers"
        let submit = Button(action) {
            if left == 0 { Task { await store.submit() } }
            else { confirming = true }
        }
        .mainButton(ready: left == 0).disabled(store.busy)
        // The dialog points at the view it is attached to.
        .confirmationDialog(mock ? "Without an answer: \(left). Finish anyway?" : "Without an answer: \(left). Check anyway?", isPresented: $confirming, titleVisibility: .visible) {
            Button(action) { Task { await store.submit() } }
            Button("Keep answering") {}
        }
        ViewThatFits(in: .horizontal) {
            HStack {
                progress
                Spacer()
                submit
            }
            VStack(alignment: .leading, spacing: 8) {
                progress
                submit
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// One exam part. On iPad a text stays on the left and the answers on the right, as on an answer sheet.
struct PartView: View {
    @Environment(Store.self) private var store
    @Environment(\.horizontalSizeClass) private var size
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var wordBank = WordBankSelection()
    let part: Part
    let once: Bool
    let scrollToQuestion: (String) -> Void

    private var activeGap: Item? {
        part.hasWordBank ? wordBank.target(in: part, answers: store.submission.answers) : nil
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Text(part.label).font(.title2.bold()).accessibilityAddTraits(.isHeader)
                Spacer()
                if let credit = part.credit { CreditButton(credit: credit) }
            }
            if let instruction = part.task { Text(instruction).foregroundStyle(Color.studySecondary) }
            if size == .regular && !textSize.isAccessibilitySize && part.passage != nil {
                HStack(alignment: .top, spacing: 32) {
                    source.frame(maxWidth: .infinity, alignment: .leading)
                    answers.frame(minWidth: 320, maxWidth: 440, alignment: .leading)
                }
            } else if size == .regular && !textSize.isAccessibilitySize {
                // A recording needs no column of its own: the questions share the width below the player.
                source
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 32, alignment: .top), GridItem(.flexible(), alignment: .top)], alignment: .leading, spacing: 16) {
                    ForEach(part.items) { item in QuestionView(item: item, style: part.style(of: item, largeText: false)) }
                }
            } else {
                source
                answers
            }
        }
    }

    @ViewBuilder private var source: some View {
        VStack(alignment: .leading, spacing: 12) {
            if part.isSprachbausteine, let passage = part.passage {
                GapPassage(passage: passage, items: part.items, answers: store.submission.answers, activeGap: activeGap?.id) { item in
                    if part.hasWordBank {
                        if wordBank.focus(item, answers: &store.submission.answers) { store.persist() }
                    } else {
                        scrollToQuestion(item.id)
                    }
                }
            } else {
                ReadingMaterial(part: part)
            }
            if let audio = part.audio { RecordingView(path: audio, once: once).card() }
        }
    }

    @ViewBuilder private var answers: some View {
        if part.hasWordBank {
            WordBank(part: part, answers: store.submission.answers, activeGap: activeGap) { option in
                if wordBank.choose(option, in: part, answers: &store.submission.answers) { store.persist() }
            }
        } else {
            PartAnswers(part: part)
        }
    }
}

struct PartAnswers: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let part: Part
    var inPanel = false

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ForEach(part.items) { item in
                QuestionView(item: item, style: part.style(of: item, largeText: textSize.isAccessibilitySize), inPanel: inPanel)
                    .id(item.id)
            }
        }
    }
}

extension Part {
    /// Matching questions share a list of long choices. Short choices fit in one row.
    func style(of item: Item, largeText: Bool) -> QuestionView.Style {
        if !largeText && item.options.count <= 3 && item.options.allSatisfy({ $0.count <= 16 }) { return .segments }
        let shared = items.count > 1 && items.allSatisfy { $0.options == item.options }
        return shared && item.options.count >= 4 ? .matching(others: Set(items.filter { $0.id != item.id }.map(\.id)), part: self) : .list
    }
}

struct QuestionView: View {
    enum Style { case segments, matching(others: Set<String>, part: Part), list }

    @Environment(Store.self) private var store
    @State private var showingChoices = false
    let item: Item
    let style: Style
    /// The questions of a reading part lie next to its text. A second sheet would hide the text, so the choices open inside the panel.
    var inPanel = false

    private var selected: Int? { store.submission.answers[item.id] }

    private func choose(_ index: Int?) {
        store.submission.answers[item.id] = index
        store.persist()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(item.prompt).font(.headline)
            switch style {
            case .segments:
                Picker(item.prompt, selection: Binding(get: { selected }, set: { choose($0) })) {
                    ForEach(item.options.indices, id: \.self) { Text(item.options[$0]).tag(Optional($0)) }
                }.pickerStyle(.segmented)
            case .matching(let others, let part):
                let choices = MatchingChoices(item: item, others: others, part: part, showsPassageLink: !inPanel, choose: choose)
                Group {
                    if inPanel { NavigationLink { choices } label: { choiceField } }
                    else {
                        Button { showingChoices = true } label: { choiceField }
                            .sheet(isPresented: $showingChoices) { NavigationStack { choices.toolbar { MatchingChoices.Cancel() } } }
                    }
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.prompt)
                .accessibilityValue(selected.map { item.options[$0] } ?? String(localized: "Not chosen"))
            case .list:
                ForEach(item.options.indices, id: \.self) { index in
                    let chosen = selected == index
                    Button { choose(index) } label: {
                        Label(item.options[index], systemImage: chosen ? "largecircle.fill.circle" : "circle")
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).multilineTextAlignment(.leading)
                            // Grey text reads as disabled, so unchosen options keep the text colour.
                            .foregroundStyle(chosen ? Color.brandText : Color.primary)
                    }
                    .buttonStyle(.bordered).tint(chosen ? .brandText : .secondary).accessibilityAddTraits(chosen ? .isSelected : [])
                }
            }
        }
        .haptics(trigger: selected) { _, _ in .selection }
    }

    private var choiceField: some View {
        HStack {
            Text(selected.map { item.options[$0] } ?? String(localized: "Choose"))
                .foregroundStyle(selected == nil ? Color.brandText : Color.primary)
                .multilineTextAlignment(.leading)
            Spacer()
            Image(systemName: inPanel ? "chevron.right" : "chevron.up.chevron.down").font(.footnote).foregroundStyle(Color.brandText)
        }
        .padding(.horizontal, 12).padding(.vertical, 8).frame(minHeight: 44)
        .background(Color.card, in: RoundedRectangle(cornerRadius: 10))
        .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(selected == nil ? Color(UIColor.separator) : Color.brandText))
        .contentShape(Rectangle())
    }
}

/// The long choices of a matching question at full width. A choice closes the list.
struct MatchingChoices: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let item: Item
    let others: Set<String>
    let part: Part
    let showsPassageLink: Bool
    let choose: (Int?) -> Void

    var body: some View {
        let selected = store.submission.answers[item.id]
        let taken = Set(others.compactMap { store.submission.answers[$0] })
        List {
            Section {
                Text(item.prompt).font(.headline)
                if showsPassageLink && part.passage != nil {
                    NavigationLink("Read text") { ReadingPassage(part: part) }
                }
            }
            Section {
                ForEach(item.options.indices, id: \.self) { index in
                    let option = item.options[index]
                    Button {
                        choose(index)
                        dismiss()
                    } label: {
                        Label {
                            VStack(alignment: .leading, spacing: 4) {
                                // A hierarchical style would take the tint of the button and look like a link.
                                optionText(option, index: index).foregroundStyle(Color.primary)
                                // "Keine Anzeige" can be reused for several situations.
                                if taken.contains(index) && option != "Keine Anzeige" {
                                    Text("Already chosen").font(.subheadline).foregroundStyle(Color.studySecondary)
                                }
                            }
                            .fixedSize(horizontal: false, vertical: true)
                        } icon: {
                            Image(systemName: selected == index ? "checkmark.circle.fill" : "circle")
                        }
                        .accessibilityAddTraits(selected == index ? .isSelected : [])
                    }
                }
            }
            if selected != nil {
                Button("Clear answer") {
                    choose(nil)
                    dismiss()
                }
            }
        }
        .navigationTitle("Choose an answer")
        .navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder private func optionText(_ option: String, index: Int) -> some View {
        switch part.readingPrint {
        case .headlines:
            PrintedHeadline(text: option, index: index)
        case .classifieds where option == "Keine Anzeige":
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(verbatim: "x").font(.body.monospaced().weight(.semibold))
                Text(option)
            }
        default:
            Text(option)
        }
    }

    struct Cancel: ToolbarContent {
        @Environment(\.dismiss) private var dismiss
        var body: some ToolbarContent { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
    }
}

struct ReadingPassage: View {
    let part: Part
    var title = String(localized: "Reading text")
    /// Shown where nothing else on the screen names the source.
    var credit: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                ReadingMaterial(part: part)
                if let credit { Text(linked(credit)).font(.footnote).foregroundStyle(Color.studySecondary) }
            }
            .frame(maxWidth: 640, alignment: .leading)
            .padding(20)
            .frame(maxWidth: .infinity)
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// A familiar task is easier than a new one, and the learner should know what such a result is worth.
struct RepeatedNote: View {
    let labels: [String]
    var body: some View {
        if !labels.isEmpty {
            Text("\(labels.formatted(.list(type: .and))): some tasks here are familiar. Your result may be higher than usual.")
                .foregroundStyle(Color.studySecondary)
                .accessibilityIdentifier("repeated-content-note")
        }
    }
}

struct TaskText: View {
    let prompt: String
    let points: [String]
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(prompt).textSelection(.enabled)
            ForEach(points, id: \.self) { Text(verbatim: "• \($0)") }
        }
    }
}

/// The screen before a block. The timer is not running yet: there is time for a break and, for Hören, a sound check.
struct ReadyView: View {
    @Environment(Store.self) private var store
    let attempt: Attempt
    let block: Block
    @State private var heard = false
    @State private var played = false
    @State private var help = false
    @Environment(\.dynamicTypeSize) private var textSize

    private var needsSound: Bool { !block.audio.isEmpty }
    private var sample: String? { store.openExam?.sound_check }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(block.label).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
            if attempt.deadline != nil { Text("The timer for this section is already running.").foregroundStyle(Color.studyWarning) }
            else if block.minutes > 0 { Text("You have \(block.minutes) minutes for this section. The timer starts when you tap “Start”.") }
            RepeatedNote(labels: block.repeated ?? [])
            if needsSound { sound }
            Button("Start") {
                store.player.stop()
                if needsSound { store.confirmSound() }
                if !block.ready { Task { await store.begin() } }
            }
            .mainButton()
            .disabled(store.busy || (needsSound && !(heard && store.audioReady && store.downloaded >= block.audio.count)))
        }
        .frame(maxWidth: 720, alignment: .leading)
        .task(id: attempt.step) {
            guard needsSound else { return }
            await store.downloadAudio()
            store.player.readRoute()
        }
    }

    @ViewBuilder private var sound: some View {
        Text("Sound check before Hören").font(.title2.bold())
        Text(block.audio_once
             ? "You can play each recording once. The narrator tells you when to read the tasks and when to listen."
             : "In practice you can replay the recordings. The narrator tells you when to read the tasks and when to listen.")
        if store.downloadFailed {
            Text("The recordings did not download. Check your connection, the timer has not started yet.").foregroundStyle(Color.studyError)
            Button("Download again") { Task { await store.downloadAudio() } }.buttonStyle(.bordered)
        } else if store.downloaded < block.audio.count + (sample == nil ? 0 : 1) {
            ProgressView("Downloading the recordings to your device")
        } else {
            Label("The recordings are on your device, you no longer need the internet", systemImage: "checkmark.circle")
            if !store.player.output.isEmpty { Text("Sound plays through: \(store.player.output)").font(.footnote) }
            if store.player.volume < 0.3 { Label("The volume is low, turn it up with the buttons", systemImage: "speaker.wave.1").foregroundStyle(Color.studyWarning) }
            Button(store.player.playing ? "Playing the sample…" : played ? "Check again" : "Check the sound") {
                store.player.readRoute()
                store.playSample()
                played = true
            }.buttonStyle(.bordered).controlSize(.large).disabled(store.player.playing || sample == nil)
            if played || sample == nil {
                Text("Can you hear “Nummer eins, Nummer zwei, Nummer drei”?")
                let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout())
                layout {
                    Button("I hear it well") { heard = true; help = false }.buttonStyle(.bordered)
                    Button("I can't hear it") { heard = false; help = true }.buttonStyle(.bordered)
                }.controlSize(.large)
                if heard { Label("You can start", systemImage: "checkmark.circle") }
                if help {
                    Text("Turn up the volume, disconnect or reconnect your headphones and check where the sound goes. Silent mode does not affect the recordings. Then tap “Check again”.")
                }
            }
        }
    }
}

struct RecordingView: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    let path: String
    let once: Bool

    var body: some View {
        let player = store.player
        let mine = player.current == path
        let heard = store.draft?.playedAudio.contains(path) == true
        let position = mine ? player.time : store.draft?.audioPositions[path] ?? 0
        VStack(alignment: .leading, spacing: 8) {
            if mine {
                ProgressView(value: min(player.time, player.duration), total: max(player.duration, 1))
                Text("\(clock(player.time)) of \(clock(player.duration))").font(.footnote).monospacedDigit().foregroundStyle(Color.studySecondary)
            }
            if once && heard { Label("Recording finished", systemImage: "checkmark.circle").foregroundStyle(Color.studySecondary) }
            else if mine && player.playing {
                if once { Text("The recording is playing. Follow the narrator's instructions.").font(.footnote) }
                else { Button("Pause") { player.pause() }.buttonStyle(.bordered).controlSize(.large) }
            } else {
                let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout())
                layout {
                    Button(position > 0 ? "Continue from \(clock(position))" : "Play recording") {
                        if mine { player.resume() } else { store.play(path) }
                    }.buttonStyle(.bordered).disabled(player.playing)
                    if !once && position > 0 { Button("From the start") { store.restart(path) }.buttonStyle(.bordered).disabled(player.playing) }
                }.controlSize(.large)
            }
        }
    }

    private func clock(_ seconds: Double) -> String { String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60) }
}
