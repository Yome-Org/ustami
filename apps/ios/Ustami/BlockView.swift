import SwiftUI

struct BlockView: View {
    @Environment(Store.self) private var store
    let attempt: Attempt
    let block: Block
    @FocusState private var writingLetter: Bool

    private var needsSound: Bool { !block.audio.isEmpty && store.draft?.soundChecked != true }

    var body: some View {
        if !block.ready || needsSound { ReadyView(attempt: attempt, block: block).id(attempt.step) }
        else { exercise }
    }

    @ViewBuilder private var exercise: some View {
        @Bindable var store = store
        VStack(alignment: .leading, spacing: 24) {
            Text(block.label).font(.largeTitle.bold())
            if let deadline = attempt.deadline.flatMap(parseDate) {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    let seconds = max(0, Int(deadline.timeIntervalSince(context.date)))
                    if seconds == 0 { Text("Time is up. You can still submit this section, it will be marked as late.").foregroundStyle(.red) }
                    else {
                        Text(String(format: "%02d:%02d", seconds / 60, seconds % 60)).monospacedDigit()
                            .foregroundStyle(seconds < 60 ? .red : .secondary).accessibilityLabel("Minutes left: \(seconds / 60)")
                    }
                }
            }
            RepeatedNote(labels: block.repeated ?? [])
            ForEach(Array(block.parts.enumerated()), id: \.offset) { _, part in
                VStack(alignment: .leading, spacing: 12) {
                    Text(part.label).font(.title2.bold())
                    if let instruction = part.instruction { Text(instruction).foregroundStyle(.secondary) }
                    if let passage = part.passage { Text(passage).textSelection(.enabled) }
                    if let audio = part.audio { RecordingView(path: audio, once: block.audio_once) }
                    ForEach(part.items) { item in question(item) }
                }
            }
            if let task = block.writing {
                TaskText(prompt: task.prompt, points: task.points)
                WritingPhotoInput(letter: $store.submission.writing) { try await store.transcribe($0) }
                TextEditor(text: $store.submission.writing)
                    // Keyboard suggestions would fix the mistakes the feedback should show.
                    .autocorrectionDisabled()
                    .focused($writingLetter)
                    .frame(minHeight: 220).padding(4).border(.secondary)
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
            Button("Submit section") { Task { await store.submit() } }
                .mainButton()
                .disabled(store.busy || (attempt.mode == "schreiben" && store.submission.writing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
        }
    }

    private var wordCount: some View {
        Text("Words: \(store.submission.writing.split { $0.isWhitespace }.count)").font(.footnote).foregroundStyle(.secondary)
    }

    private func question(_ item: Item) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(item.prompt).font(.headline)
            ForEach(item.options.indices, id: \.self) { index in
                let selected = store.submission.answers[item.id] == index
                Button {
                    store.submission.answers[item.id] = index
                    store.persist()
                } label: {
                    Label(item.options[index], systemImage: selected ? "largecircle.fill.circle" : "circle")
                        .frame(maxWidth: .infinity, alignment: .leading).multilineTextAlignment(.leading)
                }.buttonStyle(.bordered).accessibilityAddTraits(selected ? .isSelected : [])
            }
        }.padding(.vertical, 6)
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
