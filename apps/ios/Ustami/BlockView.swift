import SwiftUI

struct BlockView: View {
    @Environment(Store.self) private var store
    let attempt: Attempt
    let block: Block
    @FocusState private var writingLetter: Bool
    @Environment(\.horizontalSizeClass) private var size

    private var needsSound: Bool { !block.audio.isEmpty && store.draft?.soundChecked != true }

    var body: some View {
        if !block.ready || needsSound { ReadyView(attempt: attempt, block: block).id(attempt.step) }
        else { exercise }
    }

    @ViewBuilder private var exercise: some View {
        VStack(alignment: .leading, spacing: 28) {
            Text(block.label).font(.largeTitle.bold())
            if let deadline = attempt.deadline.flatMap(parseDate) {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    if context.date >= deadline {
                        Text("Time is up. You can still submit this section, it will be marked as late.").foregroundStyle(.red)
                    }
                }
            }
            RepeatedNote(labels: block.repeated ?? [])
            ForEach(Array(block.parts.enumerated()), id: \.offset) { _, part in PartView(part: part, once: block.audio_once) }
            if let task = block.writing { writing(task) }
            VStack(alignment: .leading, spacing: 8) {
                let items = block.parts.flatMap(\.items)
                if !items.isEmpty {
                    Text("Answered: \(items.filter { store.submission.answers[$0.id] != nil }.count) of \(items.count)")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Button("Submit section") { Task { await store.submit() } }
                    .mainButton()
                    .disabled(store.busy || (attempt.mode == "schreiben" && store.submission.writing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            }
        }
    }

    /// On iPad the task stays next to the letter, and the letter field gets the height of the screen.
    @ViewBuilder private func writing(_ task: Block.Task) -> some View {
        @Bindable var store = store
        let editor = VStack(alignment: .leading, spacing: 8) {
            TextEditor(text: $store.submission.writing)
                // Keyboard suggestions would fix the mistakes the feedback should show.
                .autocorrectionDisabled()
                .focused($writingLetter)
                .scrollContentBackground(.hidden)
                .padding(8)
                .frame(minHeight: size == .regular ? 520 : 240)
                .background(Color.card, in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
                .overlay(RoundedRectangle(cornerRadius: UstamiDesign.radius).strokeBorder(.separator))
                .accessibilityLabel("Letter text")
                .onChange(of: store.submission.writing) { store.persist() }
                // The iPhone keyboard has no key to hide it and covers the task points and the word count.
                .toolbar {
                    ToolbarItemGroup(placement: .keyboard) {
                        wordCount.fixedSize()
                        Spacer()
                        Button("Done") { writingLetter = false }
                    }
                }
            wordCount
        }
        let prompt = VStack(alignment: .leading, spacing: 16) {
            TaskText(prompt: task.prompt, points: task.points)
            WritingPhotoInput(letter: $store.submission.writing) { try await store.transcribe($0) }
        }
        if size == .regular {
            HStack(alignment: .top, spacing: 32) {
                prompt.frame(maxWidth: 380, alignment: .leading)
                editor.frame(maxWidth: .infinity)
            }
        } else {
            prompt
            editor
        }
    }

    private var wordCount: some View {
        Text("Words: \(store.submission.writing.split { $0.isWhitespace }.count)").font(.footnote).foregroundStyle(.secondary)
    }
}

/// One exam part. On iPad a text stays on the left and the answers on the right, as on an answer sheet.
struct PartView: View {
    @Environment(\.horizontalSizeClass) private var size
    let part: Part
    let once: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Text(part.label).font(.title2.bold())
                Spacer()
                if let credit = part.credit { CreditButton(credit: credit) }
            }
            if let instruction = part.task { Text(instruction).foregroundStyle(.secondary) }
            if size == .regular && part.passage != nil {
                HStack(alignment: .top, spacing: 32) {
                    source.frame(maxWidth: .infinity, alignment: .leading)
                    answers.frame(minWidth: 320, maxWidth: 440, alignment: .leading)
                }
            } else if size == .regular {
                // A recording needs no column of its own: the questions share the width below the player.
                source
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 32, alignment: .top), GridItem(.flexible(), alignment: .top)], alignment: .leading, spacing: 16) {
                    ForEach(part.items) { item in QuestionView(item: item, style: style(item)) }
                }
            } else {
                source
                answers
            }
        }
    }

    @ViewBuilder private var source: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let passage = part.passage { Text(passage).textSelection(.enabled).lineSpacing(3) }
            if let audio = part.audio { RecordingView(path: audio, once: once).card() }
        }
    }

    private var answers: some View {
        VStack(alignment: .leading, spacing: 16) {
            ForEach(part.items) { item in QuestionView(item: item, style: style(item)) }
        }
    }

    /// Matching tasks share one list of options. Showing it under every question repeats it five to ten times,
    /// so they get a menu. Short choices such as Richtig and Falsch fit in one row.
    private func style(_ item: Item) -> QuestionView.Style {
        if item.options.count <= 3 && item.options.allSatisfy({ $0.count <= 16 }) { return .segments }
        let shared = part.items.count > 1 && part.items.allSatisfy { $0.options == item.options }
        return shared && item.options.count >= 4 ? .menu(others: Set(part.items.filter { $0.id != item.id }.map(\.id))) : .list
    }
}

struct QuestionView: View {
    enum Style { case segments, menu(others: Set<String>), list }

    @Environment(Store.self) private var store
    let item: Item
    let style: Style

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
            case .menu(let others):
                // "Keine Anzeige" may answer several situations, so it is never taken.
                let taken = Set(others.compactMap { store.submission.answers[$0] }).filter { !item.options[$0].hasPrefix("Keine ") }
                Menu {
                    ForEach(item.options.indices, id: \.self) { index in
                        Button { choose(index) } label: {
                            if selected == index { Label(item.options[index], systemImage: "checkmark") }
                            else if taken.contains(index) { Text(item.options[index]); Text("Already chosen") }
                            else { Text(item.options[index]) }
                        }
                    }
                } label: {
                    HStack {
                        Text(selected.map { item.options[$0] } ?? String(localized: "Choose"))
                            .foregroundStyle(selected == nil ? .secondary : .primary).multilineTextAlignment(.leading)
                        Spacer()
                        Image(systemName: "chevron.up.chevron.down").font(.footnote).foregroundStyle(.secondary)
                    }
                    .padding(12)
                    .background(Color.card, in: RoundedRectangle(cornerRadius: 10))
                    .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(selected == nil ? Color(UIColor.separator) : Color.brandText))
                }
                .accessibilityLabel(item.prompt)
                .accessibilityValue(selected.map { item.options[$0] } ?? String(localized: "Not chosen"))
            case .list:
                ForEach(item.options.indices, id: \.self) { index in
                    let chosen = selected == index
                    Button { choose(index) } label: {
                        Label(item.options[index], systemImage: chosen ? "largecircle.fill.circle" : "circle")
                            .frame(maxWidth: .infinity, alignment: .leading).multilineTextAlignment(.leading)
                            // Grey text reads as disabled, so unchosen options keep the text colour.
                            .foregroundStyle(chosen ? Color.brandText : Color.primary)
                    }
                    .buttonStyle(.bordered).tint(chosen ? .brandText : .secondary).accessibilityAddTraits(chosen ? .isSelected : [])
                }
            }
        }
    }
}

/// A familiar task is easier than a new one, and the learner should know what such a result is worth.
struct RepeatedNote: View {
    let labels: [String]
    var body: some View {
        if !labels.isEmpty {
            Text("\(labels.formatted(.list(type: .and))): some tasks here are familiar. Your result may be higher than usual.")
                .foregroundStyle(.secondary)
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

    private var needsSound: Bool { !block.audio.isEmpty }
    private var sample: String? { store.exam?.sound_check }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(block.label).font(.largeTitle.bold())
            if attempt.deadline != nil { Text("The timer for this section is already running.").foregroundStyle(.orange) }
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
            try? store.player.prepare()
        }
    }

    @ViewBuilder private var sound: some View {
        Text("Sound check before Hören").font(.title2.bold())
        Text(block.audio_once
             ? "You can play each recording once. The narrator tells you when to read the tasks and when to listen."
             : "In practice you can replay the recordings. The narrator tells you when to read the tasks and when to listen.")
        if store.downloadFailed {
            Text("The recordings did not download. Check your connection, the timer has not started yet.").foregroundStyle(.red)
            Button("Download again") { Task { await store.downloadAudio() } }.buttonStyle(.bordered)
        } else if store.downloaded < block.audio.count + (sample == nil ? 0 : 1) {
            ProgressView("Downloading the recordings to your device")
        } else {
            Label("The recordings are on your device, you no longer need the internet", systemImage: "checkmark.circle")
            if !store.player.output.isEmpty { Text("Sound plays through: \(store.player.output)").font(.footnote) }
            if store.player.volume < 0.3 { Label("The volume is low, turn it up with the buttons", systemImage: "speaker.wave.1").foregroundStyle(.orange) }
            Button(store.player.playing ? "Playing the sample…" : played ? "Check again" : "Check the sound") {
                store.player.readRoute()
                store.playSample()
                played = true
            }.buttonStyle(.bordered).disabled(store.player.playing || sample == nil)
            if played || sample == nil {
                Text("Can you hear “Nummer eins, Nummer zwei, Nummer drei”?")
                HStack {
                    Button("I hear it well") { heard = true; help = false }.buttonStyle(.bordered)
                    Button("I can't hear it") { heard = false; help = true }.buttonStyle(.bordered)
                }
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
                Text("\(clock(player.time)) of \(clock(player.duration))").font(.footnote).monospacedDigit().foregroundStyle(.secondary)
            }
            if once && heard { Label("Recording finished", systemImage: "checkmark.circle").foregroundStyle(.secondary) }
            else if mine && player.playing {
                if once { Text("The recording is playing. Follow the narrator's instructions.").font(.footnote) }
                else { Button("Pause") { player.pause() }.buttonStyle(.bordered) }
            } else {
                HStack {
                    Button(position > 0 ? "Continue from \(clock(position))" : "Play recording") {
                        if mine { player.resume() } else { store.play(path) }
                    }.buttonStyle(.bordered).disabled(player.playing)
                    if !once && position > 0 { Button("From the start") { store.restart(path) }.buttonStyle(.bordered).disabled(player.playing) }
                }
            }
        }
    }

    private func clock(_ seconds: Double) -> String { String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60) }
}
