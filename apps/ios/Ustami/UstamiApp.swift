import SwiftData
import SwiftUI

@main struct UstamiApp: App {
    private let container: ModelContainer
    @State private var store: Store

    init() {
        let testing = ProcessInfo.processInfo.arguments.contains("--ui-test")
        let container = try! ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: testing))
        let configured = Bundle.main.object(forInfoDictionaryKey: "UstamiAPI") as? String ?? ""
        #if DEBUG
        let address = testing ? "http://stub.localhost" : UserDefaults.standard.string(forKey: "apiAddress") ?? configured
        #else
        let address = configured
        #endif
        self.container = container
        _store = State(initialValue: Store(context: container.mainContext, address: address, testing: testing))
    }

    var body: some Scene {
        WindowGroup { RootView().environment(store).tint(.brandText) }
            .modelContainer(container)
    }
}

struct RootView: View {
    @Environment(Store.self) private var store
    @State private var leaving = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let error = store.error { Text(error).foregroundStyle(.red).accessibilityIdentifier("error") }
                    if let attempt = store.attempt {
                        if let result = attempt.result { ResultView(attempt: attempt, result: result) }
                        else if let block = attempt.block { BlockView(attempt: attempt, block: block) }
                    } else { HomeView() }
                }
                .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Ustami").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if store.attempt != nil {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(store.attempt?.result == nil ? "Выйти" : "К началу") {
                            if store.attempt?.deadline != nil && store.attempt?.result == nil { leaving = true } else { Task { await store.leave() } }
                        }
                    }
                }
                if store.busy { ToolbarItem(placement: .primaryAction) { ProgressView() } }
            }
            .confirmationDialog("Ответы сохранятся, но таймер продолжит идти.", isPresented: $leaving, titleVisibility: .visible) {
                Button("Выйти из раздела") { Task { await store.leave() } }
                Button("Остаться", role: .cancel) {}
            }
        }
        .task { if store.catalog == nil { await store.loadHome() } }
    }
}

struct HomeView: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(store.exam.map { "Подготовка к \($0.title)" } ?? "Ustami").font(.largeTitle.bold())
            if let exam = store.exam {
                unfinished
                ForEach(exam.modes) { mode in
                    if mode.id == "mock" {
                        Button("Начать \(mode.label)") { Task { await store.start(mode.id) } }.mainButton()
                    } else {
                        Button(mode.id == "schreiben" ? "Написать письмо" : "Тренировка \(mode.label)") { Task { await store.start(mode.id) } }
                            .buttonStyle(.bordered)
                    }
                }
                skills(exam)
                finished
                Toggle("Отправлять письма и фото в OpenAI для разбора", isOn: $consent).font(.footnote)
            } else if !store.busy {
                Button("Повторить") { Task { await store.loadHome() } }.mainButton()
            }
            #if DEBUG
            DisclosureGroup("Подключение") {
                TextField("Адрес API", text: Binding(get: { store.address }, set: {
                    store.address = $0
                    UserDefaults.standard.set($0, forKey: "apiAddress")
                })).textInputAutocapitalization(.never).keyboardType(.URL)
            }
            #endif
            Text("Независимый проект, не связан с telc gGmbH.").font(.footnote).foregroundStyle(.secondary)
        }.disabled(store.busy)
    }

    @ViewBuilder private var unfinished: some View {
        let open = store.history?.attempts.filter { $0.submitted_at == nil } ?? []
        if !open.isEmpty {
            Text("Не закончено").font(.title2.bold())
            ForEach(open.prefix(5)) { entry in
                Button("Продолжить: \(entry.label), \(date(entry.started_at))") { Task { await store.open(entry.id) } }.buttonStyle(.bordered)
            }
            Divider()
        }
    }

    private func skills(_ exam: Exam) -> some View {
        DisclosureGroup("Навыки") {
            ForEach(exam.skills) { skill in
                Button { Task { await store.start("drill", skill: skill.id) } } label: {
                    HStack {
                        VStack(alignment: .leading) {
                            Text(skill.label)
                            Text(progress(store.history?.skills.first { $0.id == skill.id })).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text("Тренировать").font(.footnote)
                    }.padding(.vertical, 6).contentShape(Rectangle())
                }.buttonStyle(.plain)
            }
        }
    }

    private func progress(_ state: SkillState?) -> String {
        switch state?.last_check {
        case "correct": "Последняя проверка: применяешь верно"
        case "repeated": "Последняя проверка: ошибка повторилась"
        default: state.map { "Ошибок в письмах: \($0.errors)" } ?? "Пока нет данных из писем"
        }
    }

    @ViewBuilder private var finished: some View {
        let done = store.history?.attempts.filter { $0.submitted_at != nil } ?? []
        if !done.isEmpty {
            DisclosureGroup("История (\(done.count))") {
                ForEach(done) { entry in
                    Button { Task { await store.open(entry.id) } } label: {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(entry.label)
                                Text(date(entry.submitted_at ?? entry.started_at)).font(.footnote).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Text(entry.total > 0 ? "\(entry.score)/\(entry.total)" : entry.reviewed ? "Есть разбор" : "Без разбора")
                        }.padding(.vertical, 6).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                }
            }
        }
    }

    private func date(_ raw: String) -> String {
        parseDate(raw)?.formatted(.dateTime.day().month().hour().minute().locale(Locale(identifier: "ru_RU"))) ?? raw
    }
}

extension Color {
    /// Фон главных кнопок, белый текст читается на нём в обеих темах.
    static let brand = Color(red: 0.05, green: 0.37, blue: 0.28)
    /// Текст и контуры. На тёмном фоне нужен светлый оттенок.
    static let brandText = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.45, green: 0.83, blue: 0.67, alpha: 1) : UIColor(red: 0.05, green: 0.37, blue: 0.28, alpha: 1) })
}

extension View {
    func mainButton() -> some View { buttonStyle(.borderedProminent).tint(.brand) }
}
