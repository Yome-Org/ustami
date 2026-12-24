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
        WindowGroup {
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("--component-gallery") {
                DesignGallery().environment(\.colorScheme, .light)
            } else {
                RootView().environment(store).tint(.brandText)
            }
            #else
            RootView().environment(store).tint(.brandText)
            #endif
        }.modelContainer(container)
    }
}

struct RootView: View {
    @Environment(Store.self) private var store
    @State private var leaving = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let error = store.error { StudyNotice(message: error, error: true).accessibilityIdentifier("error") }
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
                        Button(store.attempt?.result == nil ? "Leave" : "Back to home") {
                            if store.attempt?.deadline != nil && store.attempt?.result == nil { leaving = true } else { Task { await store.leave() } }
                        }
                    }
                }
                if store.busy { ToolbarItem(placement: .primaryAction) { ProgressView() } }
            }
            .confirmationDialog("Your answers are saved, but the timer keeps running.", isPresented: $leaving, titleVisibility: .visible) {
                Button("Leave the section") { Task { await store.leave() } }
                Button("Stay", role: .cancel) {}
            }
            .alert("Your session has ended", isPresented: Binding(get: { store.sessionEnded }, set: { store.sessionEnded = $0 })) {
                Button("Delete drafts on this device", role: .destructive) { Task { await store.afterSessionEnded(deleteDrafts: true) } }
                Button("Keep drafts", role: .cancel) { Task { await store.afterSessionEnded(deleteDrafts: false) } }
            } message: {
                Text("The history on the server can no longer be opened from this device, so it was not deleted. Drafts on this device are kept.")
            }
        }
        .task { if store.catalog == nil { await store.loadHome() } }
    }
}

struct HomeView: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false
    @State private var deleting: String?
    @State private var clearing = false

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(store.exam.map { String(localized: "Get ready for \($0.title)") } ?? "Ustami").font(.largeTitle.bold())
            if let exam = store.exam {
                unfinished
                ForEach(exam.modes) { mode in
                    if mode.id == "mock" {
                        Button("Start \(mode.label)") { Task { await store.start(mode.id) } }.mainButton()
                    } else {
                        Button(mode.id == "schreiben" ? "Write a letter" : "Practise \(mode.label)") { Task { await store.start(mode.id) } }
                            .buttonStyle(.bordered)
                    }
                }
                skills(exam)
                finished
                privacy
            } else if !store.busy {
                Button("Try again") { Task { await store.loadHome() } }.mainButton()
            }
            #if DEBUG
            DisclosureGroup("Connection") {
                TextField("API address", text: Binding(get: { store.address }, set: {
                    store.address = $0
                    UserDefaults.standard.set($0, forKey: "apiAddress")
                })).textInputAutocapitalization(.never).keyboardType(.URL)
            }
            #endif
            Text("An independent project, not affiliated with telc gGmbH.").font(.footnote).foregroundStyle(.secondary)
        }
        .disabled(store.busy)
        .deleteAttemptDialog(isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            if let id = deleting { Task { await store.delete(id) } }
        }
        .confirmationDialog("Delete all history?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Delete everything", role: .destructive) { Task { await store.deleteHistory() } }
        } message: {
            Text("All attempts, letters, feedback and skill progress will be deleted from the server and this device. This cannot be undone.")
        }
    }

    private var privacy: some View {
        DisclosureGroup("Privacy and data") {
            VStack(alignment: .leading, spacing: 12) {
                Text("Your attempts are stored on the Ustami server under a random guest ID, without your name or email. To delete one attempt, open it or touch and hold it in the list.")
                    .foregroundStyle(.secondary)
                Toggle("Send letters and photos to OpenAI for feedback", isOn: $consent)
                Link("Privacy policy", destination: Privacy.policy)
                if store.history?.attempts.isEmpty == false {
                    Button("Delete all history", systemImage: "trash", role: .destructive) { clearing = true }
                }
            }.font(.footnote).padding(.top, 8)
        }
    }

    private func deletable(_ id: String) -> some View {
        Button("Delete", systemImage: "trash", role: .destructive) { deleting = id }
    }

    @ViewBuilder private var unfinished: some View {
        let open = store.history?.attempts.filter { $0.submitted_at == nil } ?? []
        if !open.isEmpty {
            Text("Unfinished").font(.title2.bold())
            ForEach(open.prefix(5)) { entry in
                Button("Continue: \(entry.label), \(date(entry.started_at))") { Task { await store.open(entry.id) } }.buttonStyle(.bordered)
                    .contextMenu { deletable(entry.id) }
            }
            Divider()
        }
    }

    private func skills(_ exam: Exam) -> some View {
        DisclosureGroup("Skills") {
            ForEach(exam.skills) { skill in
                Button { Task { await store.start("drill", skill: skill.id) } } label: {
                    HStack {
                        VStack(alignment: .leading) {
                            Text(skill.label)
                            Text(progress(store.history?.skills.first { $0.id == skill.id })).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text("Practise").font(.footnote)
                    }.padding(.vertical, 6).contentShape(Rectangle())
                }.buttonStyle(.plain)
            }
        }
    }

    private func progress(_ state: SkillState?) -> String {
        switch state?.last_check {
        case "correct": String(localized: "Last check: you use it correctly")
        case "repeated": String(localized: "Last check: the mistake came back")
        default: state.map { String(localized: "Mistakes in letters: \($0.errors)") } ?? String(localized: "No data from letters yet")
        }
    }

    @ViewBuilder private var finished: some View {
        let done = store.history?.attempts.filter { $0.submitted_at != nil } ?? []
        if !done.isEmpty {
            DisclosureGroup("History (\(done.count))") {
                ForEach(done) { entry in
                    Button { Task { await store.open(entry.id) } } label: {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(entry.label)
                                Text(date(entry.submitted_at ?? entry.started_at)).font(.footnote).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Text(entry.total > 0 ? "\(entry.score)/\(entry.total)" : entry.reviewed ? String(localized: "Has feedback") : String(localized: "No feedback"))
                        }.padding(.vertical, 6).contentShape(Rectangle())
                    }.buttonStyle(.plain).contextMenu { deletable(entry.id) }
                }
            }
        }
    }

    private func date(_ raw: String) -> String {
        parseDate(raw)?.formatted(.dateTime.day().month().hour().minute()) ?? raw
    }
}

enum Privacy {
    /// The policy is versioned with the code, so the public repository is its permanent address.
    static let policy = URL(string: "https://github.com/Yome-Org/ustami/blob/master/PRIVACY.md")!
}
