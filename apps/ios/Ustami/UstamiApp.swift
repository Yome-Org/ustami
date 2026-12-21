import AVFoundation
import SwiftData
import SwiftUI

struct Attempt: Decodable, Identifiable {
    let id: String
    let mode: String
    let step: Int
    let deadline: String?
    let block: Block?
    let result: Result?
}
struct Block: Decodable {
    let label: String
    let writing: String?
    let parts: [Part]
}
struct Part: Decodable {
    let label: String
    let passage: String?
    let audio: String?
    let items: [Item]
}
struct Item: Decodable, Identifiable {
    let id: String
    let prompt: String
    let options: [String]
}
struct Result: Decodable {
    let sections: [SectionResult]
    let writingSubmitted: Bool
    let overdue: Bool?
}
struct SectionResult: Decodable {
    let label: String
    let score: Int
    let total: Int
    let answers: [Answer]
}
struct Answer: Decodable {
    let prompt: String
    let selected: String?
    let correct: String
    let passed: Bool
    let explanation: String
}
struct Submission: Codable {
    var answers: [String: Int] = [:]
    var writing = ""
}
struct Token: Decodable { let token: String }
struct Prompt: Decodable { let prompt: String }
struct Feedback: Decodable { let feedback: String }

@Model final class SavedAttempt {
    var identifier = ""
    var mode = ""
    var step = 0
    var payload = Data()
    var playedAudio: [String] = []
    init() {}
}

struct API {
    let base: URL
    func request(_ path: String, method: String = "GET", token: String = "", data: Data? = nil) async throws -> Data {
        guard let url = URL(string: path, relativeTo: base)?.absoluteURL else { throw URLError(.badURL) }
        var request = URLRequest(url: url, timeoutInterval: 35)
        request.httpMethod = method
        request.httpBody = data
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (body, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard 200..<300 ~= http.statusCode else {
            throw NSError(domain: "Ustami", code: http.statusCode,
                          userInfo: [NSLocalizedDescriptionKey: "Сервер ответил кодом \(http.statusCode)."])
        }
        return body
    }
}

@main struct UstamiApp: App {
    var body: some Scene {
        WindowGroup { ExamView() }.modelContainer(for: SavedAttempt.self,
            inMemory: ProcessInfo.processInfo.arguments.contains("--ui-test"))
    }
}

struct ExamView: View {
    @Environment(\.modelContext) private var context
    @Query private var drafts: [SavedAttempt]
    @AppStorage("learnerToken") private var token = ""
    @AppStorage("apiAddress") private var address = "http://127.0.0.1:8091"
    @AppStorage("mockForRetest") private var mockForRetest = ""
    @AppStorage("completedDrill") private var completedDrill = ""
    @State private var attempt: Attempt?
    @State private var submission = Submission()
    @State private var player: AVPlayer?
    @State private var busy = false
    @State private var error: String?
    @State private var advice: String?
    @State private var prompt: String?
    @State private var newLetter = ""
    @State private var finishedRetest = false

    private var draft: SavedAttempt? { drafts.first }
    private var api: API? {
        guard let url = URL(string: address), let scheme = url.scheme, ["http", "https"].contains(scheme), url.host != nil else { return nil }
        return API(base: url)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let error { Text(error).foregroundStyle(.red).accessibilityIdentifier("error") }
                    if let attempt, let result = attempt.result {
                        results(attempt, result)
                    } else if let attempt, let block = attempt.block {
                        exercise(attempt, block)
                    } else {
                        home
                    }
                }.frame(maxWidth: 640).padding(20)
            }
            .navigationTitle("Ustami")
            .toolbar { if busy { ProgressView() } }
        }
        .tint(Color(red: 0.05, green: 0.37, blue: 0.28))
        .task {
            if let draft, !draft.identifier.isEmpty, attempt == nil { await resume(draft) }
        }
    }

    private var home: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Подготовка к telc B1").font(.largeTitle.bold())
            Text("Lesen · Sprachbausteine · Hören · Schreiben").foregroundStyle(.secondary)
            if let draft, !draft.identifier.isEmpty {
                Button("Продолжить сохранённую попытку") { Task { await resume(draft) } }
                    .buttonStyle(.borderedProminent).disabled(busy)
            } else {
                Button("Начать Modelltest") { Task { await start("mock") } }
                    .buttonStyle(.borderedProminent).disabled(busy)
                Button("Тренировка Sprachbausteine") { Task { await start("practice") } }
                    .buttonStyle(.bordered).disabled(busy)
                ForEach([("Lesen", "lesen"), ("Hören", "hoeren"), ("Schreiben", "schreiben")], id: \.1) { title, mode in
                    Button("Тренировка \(title)") { Task { await start(mode) } }
                        .buttonStyle(.bordered).disabled(busy)
                }
            }
            DisclosureGroup("Подключение") {
                TextField("Адрес API", text: $address).textInputAutocapitalization(.never).keyboardType(.URL)
            }
        }
    }

    private func exercise(_ attempt: Attempt, _ block: Block) -> some View {
        VStack(alignment: .leading, spacing: 24) {
            Text(block.label).font(.largeTitle.bold())
            if let raw = attempt.deadline, let deadline = ISO8601DateFormatter().date(from: raw) ?? fractionalDate(raw) {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    let seconds = max(0, Int(deadline.timeIntervalSince(context.date)))
                    Text(String(format: "%02d:%02d", seconds / 60, seconds % 60))
                        .monospacedDigit().foregroundStyle(seconds < 60 ? .red : .secondary)
                }
            }
            ForEach(block.parts, id: \.label) { part in
                VStack(alignment: .leading, spacing: 12) {
                    Text(part.label).font(.title2.bold())
                    if let passage = part.passage { Text(passage).textSelection(.enabled) }
                    if let audio = part.audio {
                        Button("Воспроизвести запись") { play(audio) }
                            .disabled(draft?.playedAudio.contains(audio) == true)
                    }
                    ForEach(part.items) { item in
                        VStack(alignment: .leading, spacing: 6) {
                            Text(item.prompt).font(.headline)
                            ForEach(item.options.indices, id: \.self) { index in
                                Button {
                                    submission.answers[item.id] = index
                                    persist()
                                } label: {
                                    Label(item.options[index], systemImage: submission.answers[item.id] == index ? "largecircle.fill.circle" : "circle")
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                }.buttonStyle(.bordered)
                            }
                        }.padding(.vertical, 6)
                    }
                }
            }
            if let writing = block.writing {
                Text(writing)
                TextEditor(text: $submission.writing)
                    .frame(minHeight: 180).padding(4).border(.secondary)
                    .accessibilityLabel("Текст письма")
                    .onChange(of: submission.writing) { persist() }
            }
            Button("Сдать раздел") { Task { await send(attempt) } }
                .buttonStyle(.borderedProminent).disabled(busy)
        }
    }

    private func results(_ attempt: Attempt, _ result: Result) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Результат").font(.largeTitle.bold())
            if result.overdue == true { Text("Сдано после окончания времени").foregroundStyle(.orange) }
            ForEach(result.sections, id: \.label) { section in
                DisclosureGroup("\(section.label) · \(section.score)/\(section.total)") {
                    ForEach(Array(section.answers.enumerated()), id: \.offset) { _, answer in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(answer.prompt).font(.headline)
                            Text("Твой ответ: \(answer.selected ?? "—")")
                            Text(answer.explanation).foregroundStyle(.secondary)
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 6)
                    }
                }
            }
            if result.writingSubmitted {
                Button("Получить разбор письма") {
                    Task { await perform { api in
                        let data = try await api.request("/api/attempts/\(attempt.id)/feedback", method: "POST", token: token)
                        advice = try JSONDecoder().decode(Feedback.self, from: data).feedback
                    } }
                }.disabled(busy)
                if let advice { Text(advice).textSelection(.enabled) }
                if attempt.mode == "mock" && prompt == nil && completedDrill.isEmpty {
                    Button("Потренировать грамматику") {
                        mockForRetest = attempt.id
                        if let draft { context.delete(draft); saveContext() }
                        self.attempt = nil
                        submission = Submission()
                        Task { await start("practice") }
                    }.disabled(busy)
                } else if attempt.mode == "mock" && prompt == nil {
                    Button("Открыть новое письмо") {
                        Task { await perform { api in
                            let data = try await api.request("/api/attempts/\(attempt.id)/practice?completed=\(completedDrill)", method: "POST", token: token)
                            prompt = try JSONDecoder().decode(Prompt.self, from: data).prompt
                        } }
                    }.disabled(busy)
                }
                if let prompt {
                    Text(prompt)
                    if finishedRetest { Text("Новое письмо сохранено.") }
                    else {
                        TextEditor(text: $newLetter).frame(minHeight: 140).border(.secondary)
                        Button("Сдать новое письмо") {
                            Task { await perform { api in
                                _ = try await api.request("/api/attempts/\(attempt.id)/retest", method: "PUT", token: token,
                                                          data: JSONEncoder().encode(Submission(writing: newLetter)))
                                finishedRetest = true
                            } }
                        }.disabled(busy || newLetter.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
            if attempt.mode == "practice", !mockForRetest.isEmpty {
                Button("Вернуться к письму") {
                    completedDrill = attempt.id
                    if let draft { context.delete(draft) }
                    let saved = SavedAttempt()
                    saved.identifier = mockForRetest
                    saved.mode = "mock"
                    context.insert(saved)
                    saveContext()
                    Task { await resume(saved) }
                }.buttonStyle(.borderedProminent).disabled(busy)
            }
            Button("К началу") {
                if let draft { context.delete(draft); saveContext() }
                mockForRetest = ""; completedDrill = ""
                self.attempt = nil; submission = Submission(); advice = nil; prompt = nil; newLetter = ""; finishedRetest = false
            }
        }.task(id: attempt.id) {
            guard let api else { return }
            _ = try? await api.request("/api/attempts/\(attempt.id)/view", method: "POST", token: token)
        }
    }

    private func fractionalDate(_ raw: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions.insert(.withFractionalSeconds)
        return formatter.date(from: raw)
    }

    private func play(_ name: String) {
        guard let url = api?.base.appendingPathComponent("api/audio/\(name)"), let draft else { return }
        player?.pause()
        player = AVPlayer(url: url)
        draft.playedAudio.append(name)
        saveContext()
        player?.play()
    }

    private func perform(_ action: (API) async throws -> Void) async {
        guard !busy else { return }
        guard let api else { error = "Проверь адрес API."; return }
        busy = true; error = nil
        defer { busy = false }
        do { try await action(api) } catch { self.error = error.localizedDescription }
    }

    private func start(_ mode: String) async {
        await perform { api in
            if token.isEmpty {
                let body = try await api.request("/api/sessions", method: "POST")
                token = try JSONDecoder().decode(Token.self, from: body).token
            }
            let saved = SavedAttempt()
            saved.identifier = UUID().uuidString
            saved.mode = mode
            context.insert(saved)
            try context.save()
            try await load(saved, using: api)
        }
    }

    private func resume(_ saved: SavedAttempt) async {
        await perform { api in try await load(saved, using: api) }
    }

    private func load(_ saved: SavedAttempt, using api: API) async throws {
        let parent = saved.mode == "practice" && !mockForRetest.isEmpty ? "&parent=\(mockForRetest)" : ""
        let response = try await api.request("/api/attempts?mode=\(saved.mode)&id=\(saved.identifier)\(parent)", method: "POST", token: token)
        let current = try JSONDecoder().decode(Attempt.self, from: response)
        if saved.step == current.step {
            submission = (try? JSONDecoder().decode(Submission.self, from: saved.payload)) ?? Submission()
        } else {
            saved.step = current.step
            saved.payload = Data()
            submission = Submission()
            try context.save()
        }
        attempt = current
    }

    private func send(_ current: Attempt) async {
        await perform { api in
            let data = try JSONEncoder().encode(submission)
            let response = try await api.request("/api/attempts/\(current.id)/blocks/\(current.step)", method: "PUT", token: token, data: data)
            attempt = try JSONDecoder().decode(Attempt.self, from: response)
            submission = Submission()
            player?.pause()
            persist()
        }
    }

    private func persist() {
        guard let draft else { return }
        do {
            draft.payload = try JSONEncoder().encode(submission)
            draft.step = attempt?.step ?? draft.step
            try context.save()
        } catch { self.error = "Не удалось сохранить черновик: \(error.localizedDescription)" }
    }

    private func saveContext() {
        do { try context.save() } catch { self.error = error.localizedDescription }
    }
}
