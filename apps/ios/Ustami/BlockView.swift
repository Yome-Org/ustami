import SwiftUI

struct BlockView: View {
    @Environment(Store.self) private var store
    let attempt: Attempt
    let block: Block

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
                    if seconds == 0 { Text("Время вышло. Раздел можно сдать, он будет отмечен как поздний.").foregroundStyle(.red) }
                    else {
                        Text(String(format: "%02d:%02d", seconds / 60, seconds % 60)).monospacedDigit()
                            .foregroundStyle(seconds < 60 ? .red : .secondary).accessibilityLabel("Осталось минут: \(seconds / 60)")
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
                    // Подсказки клавиатуры исправили бы ошибки, которые нужно увидеть в разборе.
                    .autocorrectionDisabled()
                    .frame(minHeight: 220).padding(4).border(.secondary)
                    .accessibilityLabel("Текст письма")
                    .onChange(of: store.submission.writing) { store.persist() }
                Text("Слов: \(store.submission.writing.split { $0.isWhitespace }.count)").font(.footnote).foregroundStyle(.secondary)
            }
            Button("Сдать раздел") { Task { await store.submit() } }
                .mainButton()
                .disabled(store.busy || (attempt.mode == "schreiben" && store.submission.writing.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
        }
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

/// Знакомое задание легче нового, и ученик должен понимать, чего стоит такой результат.
struct RepeatedNote: View {
    let labels: [String]
    var body: some View {
        if !labels.isEmpty {
            Text("\(labels.formatted(.list(type: .and).locale(Locale(identifier: "ru")))): здесь есть знакомые задания. Результат может получиться выше обычного.")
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
            ForEach(points, id: \.self) { Text("• \($0)") }
        }
    }
}

/// Экран перед блоком. Таймер ещё не идёт: можно передохнуть, а для Hören проверить звук.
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
            if attempt.deadline != nil { Text("Таймер этого раздела уже идёт.").foregroundStyle(.orange) }
            else if block.minutes > 0 { Text("На раздел \(block.minutes) минут. Таймер начнётся, когда нажмёшь «Начать».") }
            RepeatedNote(labels: block.repeated ?? [])
            if needsSound { sound }
            Button("Начать") {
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
        Text("Проверка перед Hören").font(.title2.bold())
        Text(block.audio_once
             ? "Каждую запись можно включить один раз. Диктор объяснит, когда читать задания и когда слушать."
             : "На тренировке записи можно повторять. Диктор объяснит, когда читать задания и когда слушать.")
        if store.downloadFailed {
            Text("Записи не загрузились. Проверь связь, таймер ещё не запущен.").foregroundStyle(.red)
            Button("Загрузить ещё раз") { Task { await store.downloadAudio() } }.buttonStyle(.bordered)
        } else if store.downloaded < block.audio.count + (sample == nil ? 0 : 1) {
            ProgressView("Загружаем записи на устройство")
        } else {
            Label("Записи загружены, интернет больше не нужен", systemImage: "checkmark.circle")
            if !store.player.output.isEmpty { Text("Звук идёт через: \(store.player.output)").font(.footnote) }
            if store.player.volume < 0.3 { Label("Громкость низкая, прибавь звук кнопками", systemImage: "speaker.wave.1").foregroundStyle(.orange) }
            Button(store.player.playing ? "Звучит образец…" : played ? "Проверить ещё раз" : "Проверить звук") {
                store.player.readRoute()
                store.playSample()
                played = true
            }.buttonStyle(.bordered).disabled(store.player.playing || sample == nil)
            if played || sample == nil {
                Text("Слышно «Nummer eins, Nummer zwei, Nummer drei»?")
                HStack {
                    Button("Слышу хорошо") { heard = true; help = false }.buttonStyle(.bordered)
                    Button("Не слышу") { heard = false; help = true }.buttonStyle(.bordered)
                }
                if heard { Label("Можно начинать", systemImage: "checkmark.circle") }
                if help {
                    Text("Прибавь громкость, отключи или заново подключи наушники и проверь, куда идёт звук. Беззвучный режим записям не мешает. Затем нажми «Проверить ещё раз».")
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
                Text(clock(player.time) + " из " + clock(player.duration)).font(.footnote).monospacedDigit().foregroundStyle(.secondary)
            }
            if once && heard { Label("Запись прослушана", systemImage: "checkmark.circle").foregroundStyle(.secondary) }
            else if mine && player.playing {
                if once { Text("Запись идёт. Следуй инструкциям диктора.").font(.footnote) }
                else { Button("Пауза") { player.pause() }.buttonStyle(.bordered) }
            } else {
                HStack {
                    Button(position > 0 ? "Продолжить с \(clock(position))" : "Воспроизвести запись") {
                        if mine { player.resume() } else { store.play(path) }
                    }.buttonStyle(.bordered).disabled(player.playing)
                    if !once && position > 0 { Button("Сначала") { store.restart(path) }.buttonStyle(.bordered).disabled(player.playing) }
                }
            }
        }
    }

    private func clock(_ seconds: Double) -> String { String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60) }
}
