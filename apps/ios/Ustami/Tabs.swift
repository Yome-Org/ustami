import SwiftUI

/// What to do today: continue, take the mock, practise the skill the last letter asked for, or open a section.
struct HomeTab: View {
    @Environment(Store.self) private var store
    @Environment(\.horizontalSizeClass) private var size
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                if let exam = store.exam {
                    if textSize.isAccessibilitySize {
                        Text(exam.title).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 16, alignment: .top)], spacing: 16) {
                        if let open = store.unfinished.first { ContinueCard(entry: open) }
                        if let mock = exam.modes.first(where: { $0.id == "mock" }) { MockCard(mode: mock) }
                        if let skill = store.nextSkill { SkillCard(skill: skill) }
                    }
                    Text("Sections").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    let columns = [GridItem(textSize.isAccessibilitySize ? .flexible() : .adaptive(minimum: size == .regular ? 200 : 150), spacing: 12)]
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(exam.modes.filter { $0.id != "mock" }) { mode in SectionTile(mode: mode) }
                    }
                } else if store.busy {
                    ProgressView("Loading exam")
                } else {
                    Button("Try again") { Task { await store.loadHome() } }.mainButton()
                }
            }
            .frame(maxWidth: 1100, alignment: .leading).padding(20).frame(maxWidth: .infinity)
        }
        .background(Color.page)
        .errorBanner(on: .home)
        .navigationTitle(store.exam?.title ?? "Ustami")
        .navigationBarTitleDisplayMode(textSize.isAccessibilitySize ? .inline : .large)
        .refreshable { await store.loadHome() }
        .disabled(store.busy)
    }
}

private struct ContinueCard: View {
    @Environment(Store.self) private var store
    let entry: Entry

    var body: some View {
        Button { Task { await store.open(entry.id) } } label: {
            HStack(spacing: 12) {
                Image(systemName: sectionSymbol(entry.mode)).font(.title2).foregroundStyle(Color.brandText).frame(width: 32)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Continue").font(.footnote).foregroundStyle(Color.studySecondary)
                    Text(entry.label).font(.headline)
                    Text(formatted(entry.started_at)).font(.footnote).foregroundStyle(Color.studySecondary)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundStyle(.tertiary)
            }.card(fill: true).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Continue: \(entry.label), \(formatted(entry.started_at))")
    }
}

private struct MockCard: View {
    @Environment(Store.self) private var store
    let mode: Named

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(mode.label, systemImage: sectionSymbol(mode.id)).font(.headline).foregroundStyle(Color.brandText)
            Text("The whole written exam with a timer, section by section, in the order of the exam.").foregroundStyle(Color.studySecondary)
            Button("Start \(mode.label)") { Task { await store.start(mode.id) } }.mainButton().padding(.top, 4)
        }.card(fill: true)
    }
}

private struct SkillCard: View {
    @Environment(Store.self) private var store
    let skill: SkillState

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Practise next").font(.footnote).foregroundStyle(Color.studySecondary)
            Label(skill.label, systemImage: sectionSymbol("drill")).font(.headline)
            Text(skillProgress(skill)).font(.footnote).foregroundStyle(Color.studySecondary)
            Button("Practise") { Task { await store.start("drill", skill: skill.id) } }.buttonStyle(.bordered).tint(.brandText)
        }.card(fill: true)
    }
}

private struct SectionTile: View {
    @Environment(Store.self) private var store
    let mode: Named

    var body: some View {
        Button { Task { await store.start(mode.id) } } label: {
            VStack(alignment: .leading, spacing: 10) {
                Image(systemName: sectionSymbol(mode.id)).font(.title2).foregroundStyle(Color.brandText)
                Text(mode.label).font(.headline).multilineTextAlignment(.leading)
            }.card(fill: true).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// Every way to practise in one list: the mock, each section and each skill.
struct PracticeTab: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        List {
            if let exam = store.exam {
                Section {
                    ForEach(exam.modes) { mode in
                        row(mode.label, symbol: sectionSymbol(mode.id)) { await store.start(mode.id) }
                    }
                } header: { Text("Sections").foregroundStyle(Color.studySecondary) }
                footer: { Text("In practice you can replay the recordings.").foregroundStyle(Color.studySecondary) }
                Section {
                    ForEach(exam.skills) { skill in
                        let state = store.history?.skills.first { $0.id == skill.id }
                        row(skill.label, detail: state.map(skillProgress) ?? String(localized: "No data from letters yet"), symbol: sectionSymbol("drill")) {
                            await store.start("drill", skill: skill.id)
                        }
                    }
                } header: { Text("Skills").foregroundStyle(Color.studySecondary) }
            }
        }
        .errorBanner(on: .practice)
        .navigationTitle("Practice")
        .disabled(store.busy)
    }

    private func row(_ title: String, detail: String? = nil, symbol: String, action: @escaping () async -> Void) -> some View {
        let label = Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundStyle(.primary)
                if let detail { Text(detail).font(.footnote).foregroundStyle(Color.studySecondary) }
            }
        } icon: {
            Image(systemName: symbol).foregroundStyle(Color.brandText)
        }
        return Button { Task { await action() } } label: {
            Group {
                if textSize.isAccessibilitySize {
                    label.labelStyle(.titleOnly)
                } else {
                    LabeledContent {
                        Image(systemName: "chevron.right").font(.footnote).foregroundStyle(.tertiary).accessibilityHidden(true)
                    } label: { label }
                }
            }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// Unfinished attempts, finished ones with their results and how the letter skills develop.
struct ProgressTab: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var deleting: String?
    let browsePractice: () -> Void

    var body: some View {
        let done = store.history?.attempts.filter { $0.submitted_at != nil } ?? []
        List {
            if !store.unfinished.isEmpty {
                Section("Unfinished") {
                    ForEach(store.unfinished) { entry in
                        row(entry, detail: formatted(entry.started_at), trailing: nil)
                    }
                }
            }
            if let skills = store.history?.skills, !skills.isEmpty {
                Section("Skills") {
                    ForEach(skills) { skill in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(skill.label)
                            Text(skillProgress(skill)).font(.footnote).foregroundStyle(Color.studySecondary)
                        }
                    }
                }
            }
            if !done.isEmpty {
                Section("History") {
                    ForEach(done) { entry in
                        row(entry, detail: formatted(entry.submitted_at ?? entry.started_at),
                            trailing: entry.total > 0 ? "\(entry.score)/\(entry.total)" : entry.reviewed ? String(localized: "Has feedback") : String(localized: "No feedback"))
                    }
                }
            }
        }
        .overlay {
            if store.history?.attempts.isEmpty != false && !store.busy {
                ContentUnavailableView {
                    Label("No attempts yet", systemImage: "chart.line.uptrend.xyaxis")
                } description: {
                    Text("Finished sections, letters and their feedback will appear here.").foregroundStyle(Color.studySecondary)
                } actions: {
                    Button("Browse practice", action: browsePractice).buttonStyle(.bordered).controlSize(.large)
                }
            }
        }
        .errorBanner(on: .progress)
        .navigationTitle("Progress")
        .refreshable { await store.loadHome() }
        .disabled(store.busy)
        .deleteAttemptDialog(isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            if let id = deleting { Task { await store.delete(id) } }
        }
    }

    private func row(_ entry: Entry, detail: String, trailing: String?) -> some View {
        let label = Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(entry.label).foregroundStyle(.primary)
                Text(detail).font(.footnote).foregroundStyle(Color.studySecondary)
                if textSize.isAccessibilitySize, let trailing {
                    Text(trailing).font(.subheadline).foregroundStyle(Color.studySecondary)
                }
            }
        } icon: {
            Image(systemName: sectionSymbol(entry.mode)).foregroundStyle(Color.brandText)
        }
        return Button { Task { await store.open(entry.id) } } label: {
            Group {
                if textSize.isAccessibilitySize {
                    label.labelStyle(.titleOnly)
                } else {
                    LabeledContent {
                        if let trailing { Text(trailing).foregroundStyle(Color.studySecondary) }
                    } label: { label }
                }
            }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { deleting = entry.id } }
        .contextMenu { Button("Delete", systemImage: "trash", role: .destructive) { deleting = entry.id } }
    }
}

/// Privacy controls and information about the project.
struct SettingsTab: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false
    @State private var clearing = false

    var body: some View {
        Form {
            Section {
                Toggle("Send letters and photos to OpenAI for feedback", isOn: $consent)
                Link("Privacy policy", destination: Privacy.policy)
                if store.history?.attempts.isEmpty == false {
                    Button(role: .destructive) { clearing = true } label: {
                        Label("Delete all history", systemImage: "trash").foregroundStyle(Color.studyError)
                    }
                }
            } header: { Text("Privacy and data") } footer: {
                Text("Your attempts are stored on the Ustami server under a random guest ID, without your name or email. To delete one attempt, swipe it in Progress or open it.")
                    .foregroundStyle(Color.studySecondary)
            }
            Section { NavigationLink("About Ustami") { AboutView() } }
            #if DEBUG
            Section("Connection") {
                TextField("API address", text: Binding(get: { store.address }, set: {
                    store.address = $0
                    UserDefaults.standard.set($0, forKey: "apiAddress")
                })).textInputAutocapitalization(.never).keyboardType(.URL)
            }
            #endif
        }
        .errorBanner(on: .settings)
        .navigationTitle("Settings")
        .disabled(store.busy)
        .confirmationDialog("Delete all history?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Delete everything", role: .destructive) { Task { await store.deleteHistory() } }
        } message: {
            Text("All attempts, letters, feedback and skill progress will be deleted from the server and this device. This cannot be undone.")
        }
    }
}

struct AboutView: View {
    private var version: String {
        let info = Bundle.main.infoDictionary
        return "\(info?["CFBundleShortVersionString"] as? String ?? "") (\(info?["CFBundleVersion"] as? String ?? ""))"
    }

    var body: some View {
        Form {
            Section {
                LabeledContent("Version", value: version)
            } footer: {
                Text("Ustami is an independent open-source project and is not affiliated with telc gGmbH. The name of the exam only describes the format of the tasks.")
            }
            Section {
                Link("Sources of the recordings", destination: Privacy.sources)
                Link("Source code", destination: Privacy.code)
                Link("Privacy policy", destination: Privacy.policy)
            } header: { Text("Sources and licences") } footer: {
                Text("The tasks are published under CC BY-SA 4.0. The recordings come from open archives under CC BY or CC BY-SA; the source of each one opens with the ⓘ button next to it. The app is licensed under MPL-2.0.")
            }
        }
        .navigationTitle("About Ustami")
    }
}

/// The error of the last action, pinned to the bottom of the screen where it was started, above the tab bar.
/// Inside a list or a scroll view it would stay out of sight after an action further down,
/// and a top inset would hide the large navigation title.
/// Other tabs do not show it, except before the catalog has loaded: then all of them are empty for the same reason.
private struct ErrorBanner: ViewModifier {
    @Environment(Store.self) private var store
    let tab: AppTab?

    func body(content: Content) -> some View {
        content.safeAreaInset(edge: .bottom, spacing: 0) {
            if let error = store.error, tab == nil || store.errorTab == tab || store.catalog == nil {
                StudyNotice(message: error, error: true)
                    .accessibilityIdentifier("error")
                    .padding(.horizontal, 16).padding(.vertical, 8)
                    .frame(maxWidth: 1100)
                    .frame(maxWidth: .infinity)
                    .background(Color.page)
            }
        }
    }
}

extension View {
    /// `tab` is nil for an open attempt, which covers all tabs.
    func errorBanner(on tab: AppTab? = nil) -> some View { modifier(ErrorBanner(tab: tab)) }
}

func skillProgress(_ state: SkillState) -> String {
    switch state.last_check {
    case "correct": String(localized: "Last check: you use it correctly")
    case "repeated": String(localized: "Last check: the mistake came back")
    default: String(localized: "Mistakes in letters: \(state.errors)")
    }
}

extension Store {
    var unfinished: [Entry] { history?.attempts.filter { $0.submitted_at == nil } ?? [] }

    /// The skill to suggest on the home screen: a mistake that came back first, then the most frequent one.
    var nextSkill: SkillState? {
        (history?.skills ?? []).filter { $0.last_check != "correct" && $0.errors > 0 }
            .max { ($0.last_check == "repeated" ? 1 : 0, $0.errors) < ($1.last_check == "repeated" ? 1 : 0, $1.errors) }
    }
}
