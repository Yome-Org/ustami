import SwiftData
import SwiftUI

/// What to do today: continue, take the mock, practise the skill the last letter asked for, or open a section.
struct HomeTab: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var width = 0.0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                if let exam = store.exam {
                    if textSize.isAccessibilitySize {
                        Text(exam.title).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 16, alignment: .top)], spacing: 16) {
                        if let open = store.continued { ContinueCard(entry: open) }
                        if let mock = exam.modes.first(where: { $0.id == "mock" }) { MockCard(mode: mock) }
                        if let skill = store.nextSkill { SkillCard(skill: skill) }
                    }
                    Text("Sections").font(.title2.bold()).accessibilityAddTraits(.isHeader)
                    let sections = exam.modes.filter { $0.id != "mock" }
                    let layout = SectionLayout(names: sections.map(\.label), width: width, textSize: textSize)
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: SectionLayout.spacing), count: layout.columns), spacing: SectionLayout.spacing) {
                        ForEach(sections) { mode in SectionTile(mode: mode, inset: layout.inset) }
                    }
                } else if store.busy {
                    ProgressView("Loading exam")
                } else {
                    Button("Try again") { Task { await store.loadHome() } }.mainButton()
                }
            }
            .frame(maxWidth: 1100, alignment: .leading)
            .onGeometryChange(for: Double.self) { $0.size.width } action: { width = $0 }
            .padding(20).frame(maxWidth: .infinity)
        }
        .background(Color.page)
        .errorBanner(on: .home)
        .navigationTitle(store.exam?.title ?? "Ustami")
        .navigationBarTitleDisplayMode(textSize.isAccessibilitySize ? .inline : .large)
        .refreshable { await store.loadHome() }
        .choosesExam()
        .opensAttempts()
    }
}

private struct ContinueCard: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    let entry: Entry

    var body: some View {
        // As in StudyRow, the symbol and the chevron give their width to the text at accessibility sizes.
        let showsSymbols = !textSize.isAccessibilitySize
        Button { Task { await store.open(entry.id) } } label: {
            HStack(spacing: 12) {
                if showsSymbols { Image(systemName: sectionSymbol(entry.mode)).font(.title2).foregroundStyle(Color.brandText).frame(width: 32) }
                VStack(alignment: .leading, spacing: 2) {
                    Text("Continue").font(.footnote).foregroundStyle(Color.studySecondary)
                    Text(entry.label).font(.headline)
                    Text(formatted(entry.started_at)).font(.footnote).foregroundStyle(Color.studySecondary)
                }
                Spacer(minLength: 0)
                if showsSymbols { Image(systemName: "chevron.right").foregroundStyle(.tertiary) }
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
            Button("Practise") { Task { await store.practise(skill) } }.buttonStyle(.bordered).tint(.brandText)
        }.card(fill: true)
    }
}

/// Two tiles in a row, four on a wide screen and one when the text is too large for two. Three would leave one alone.
/// The longest word of the names always fits on one line. For that a narrow screen may take a little from the side insets.
struct SectionLayout: Equatable {
    static let spacing = 12.0
    var columns = 1
    var inset = UstamiDesign.spacing

    init(names: [String], width: Double, textSize: DynamicTypeSize) {
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(textSize))
        let font = UIFont.preferredFont(forTextStyle: .headline, compatibleWith: traits)
        let words = names.flatMap { $0.split(separator: " ") }
        let longest: Double = words.map { word in ceil(String(word).size(withAttributes: [.font: font]).width) }.max() ?? 0
        for count in [4, 2] {
            let tile: Double = (width - Self.spacing * Double(count - 1)) / Double(count)
            let room: Double = (tile - longest) / 2
            guard room >= 12 else { continue }
            columns = count
            inset = min(UstamiDesign.spacing, room)
            return
        }
    }
}

private struct SectionTile: View {
    @Environment(Store.self) private var store
    /// Symbols differ in height. One height for all keeps the names in a row on one line.
    @ScaledMetric(relativeTo: .title2) private var symbolHeight = 28.0
    let mode: Named
    let inset: Double

    var body: some View {
        Button { Task { await store.start(mode.id) } } label: {
            VStack(alignment: .leading, spacing: 10) {
                Image(systemName: sectionSymbol(mode.id)).font(.title2).foregroundStyle(Color.brandText).frame(height: symbolHeight)
                Text(mode.label).font(.headline).multilineTextAlignment(.leading)
            }.card(fill: true, inset: inset).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// Training by choice: a skill to work on, a whole section or one of its parts. The mock is an exam with a single play, so it starts from Home.
struct PracticeTab: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        List {
            if let exam = store.exam {
                let known = store.skills
                let levels = exam.levels ?? []
                if !levels.isEmpty || store.mistakes > 0 {
                    Section {
                        if !levels.isEmpty {
                            row(String(localized: "Mixed practice"), detail: String(localized: "10 questions, about 5 minutes"), symbol: "shuffle") { await store.start("drill") }
                        }
                        if store.mistakes > 0 {
                            row(String(localized: "My mistakes"), detail: String(localized: "To correct: \(store.mistakes)"), symbol: "arrow.uturn.left.circle") {
                                await store.start("drill", practice: "mistakes")
                            }
                        }
                    } header: { Text("Short practice").foregroundStyle(Color.studySecondary) }
                    footer: { if !levels.isEmpty { Text("The exam is on level B1. Here the app adapts the level of each skill to your answers.").foregroundStyle(Color.studySecondary) } }
                }
                Section {
                    ForEach(exam.skills) { skill in
                        row(skill.label, detail: known.first { $0.id == skill.id }.map(skillProgress), symbol: sectionSymbol("drill"), level: store.levels[skill.id]) {
                            await store.start("drill", skill: skill.id)
                        }
                    }
                } header: { Text("Skills").foregroundStyle(Color.studySecondary) }
                footer: {
                    // Said once instead of under every skill. Feedback without mistakes in these skills leaves the list empty, so the note promises only mistakes.
                    if !exam.skills.contains(where: { skill in known.contains { $0.id == skill.id } }) {
                        Text("If the feedback on a letter finds a mistake in one of these skills, you will see it here.").foregroundStyle(Color.studySecondary)
                    }
                }
                Section {
                    ForEach(exam.modes.filter { $0.id != "mock" }) { mode in
                        row(mode.label, symbol: sectionSymbol(mode.id)) { await store.start(mode.id) }
                        ForEach(mode.parts ?? []) { part in row(part.label, symbol: nil) { await store.start(part.id) } }
                    }
                } header: { Text("Sections").foregroundStyle(Color.studySecondary) }
                footer: { Text("Practise a whole section or one of its parts. You can replay the recordings.").foregroundStyle(Color.studySecondary) }
            } else if !store.busy {
                Button("Try again") { Task { await store.loadHome() } }
            }
        }
        .errorBanner(on: .practice)
        .navigationTitle("Practice")
        .choosesExam()
        .opensAttempts()
    }

    private func row(_ title: String, detail: String? = nil, symbol: String?, level: String? = nil, action: @escaping () async -> Void) -> some View {
        Button { Task { await action() } } label: {
            StudyRow(symbol: symbol) {
                Text(title).foregroundStyle(.primary)
                if let detail { Text(detail).font(.footnote).foregroundStyle(Color.studySecondary) }
                // The largest text leaves no room at the end of the row.
                if let level, textSize.isAccessibilitySize { Text("Level \(level)").font(.footnote).foregroundStyle(Color.studySecondary) }
            } trailing: {
                if let level { Text(verbatim: level).foregroundStyle(Color.studySecondary).monospacedDigit().accessibilityLabel("Level \(level)") }
                RowChevron()
            }
        }.buttonStyle(.plain)
    }
}

/// How far every part of the exam and every skill is, and the learning history: how the mocks go and every step in order.
struct ProgressTab: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var deleting: String?
    @State private var signingIn = false
    @State private var skill: SkillState?
    /// The practice chosen in the sheet of a skill. It opens after the sheet is gone, because it may ask for the level first.
    @State private var practising: SkillState?
    @State private var results: ResultsSheet.Bar?
    /// The section or part chosen in the sheet with its results, for the same reason.
    @State private var starting: ResultsSheet.Bar?
    let browsePractice: () -> Void

    var body: some View {
        let mocks = store.done.filter { $0.mode == "mock" && $0.total > 0 }.reversed().map { Double($0.score) / Double($0.total) }
        let skills = store.skills
        List {
            // What was loaded before stays below. It does not wait for `busy`, so the list does not jump while it loads again.
            if store.historyOutdated && !store.attempts.isEmpty {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        Label("The history did not load", systemImage: "exclamationmark.circle").font(.headline)
                        Text("Your attempts are not lost. Try again in a moment.").font(.subheadline).foregroundStyle(Color.studySecondary)
                    }
                    Button("Try again") { Task { await store.loadHome() } }
                }
            }
            if !store.unfinished.isEmpty {
                Section("Unfinished") {
                    ForEach(store.unfinished) { entry in
                        row(entry, detail: formatted(entry.started_at), trailing: nil)
                    }
                }
            }
            // Without attempts the list stays empty and leads to practice.
            let progress = store.attempts.isEmpty ? nil : store.progress
            if let progress {
                if let ready = progress.readiness { Section { ReadinessCard(progress: progress, ready: ready) } }
                else { Section("Written exam") { PointsCard(progress: progress) } }
                ForEach(progress.sections) { section in
                    Section {
                        bar(section.label, section.percent, section.estimate) { results = .init(exam: progress.exam, id: section.id, label: section.label, parts: section.parts) }
                        ForEach(section.parts) { part in
                            bar(part.label, part.percent, part.estimate, part: true) { results = .init(exam: progress.exam, id: part.id, label: part.label, parts: [part]) }
                        }
                    }.listRowSeparator(.hidden)
                }
                if let writing = progress.writing {
                    Section {
                        bar(writing.label, writing.percent, writing.estimate, detail: writing.percent == nil ? nil : String(localized: "Estimated by the app")) { results = .init(exam: progress.exam, id: writing.id, label: writing.label, parts: writing.parts, letters: true) }
                        ForEach(writing.parts) { part in
                            bar(part.label, part.percent, part.estimate, part: true) { results = .init(exam: progress.exam, id: writing.id, label: part.label, parts: [part], letters: true) }
                        }
                    }.listRowSeparator(.hidden)
                }
                if !progress.skills.isEmpty {
                    Section {
                        ForEach(progress.skills) { entry in
                            let known = skills.first { $0.id == entry.id }
                            bar(entry.label, entry.percent, entry.estimate, detail: caption(entry, known)) {
                                skill = known ?? SkillState(id: entry.id, exam: progress.exam, label: entry.label, errors: 0, letters: 0, last_check: nil, state: nil, since: nil)
                            }
                        }
                    } header: { Text("Skills on the way to \(store.exam?.level ?? store.exam?.title ?? "")") }
                }
            }
            // A skill without exercises has no bar.
            let others = skills.filter { skill in progress?.skills.contains { $0.id == skill.id } != true }
            skillSection("To work on", others.filter { $0.state != "fixed" })
            skillSection("Fixed", others.filter { $0.state == "fixed" })
            if !mocks.isEmpty { Section("Modelltest") { ScoreTrend(shares: Array(mocks)).padding(.vertical, 4) } }
            if store.history != nil && store.email == nil && !store.done.isEmpty {
                Section { Button { signingIn = true } label: { ProfileInvite() }.buttonStyle(.plain) }
            }
            ForEach(store.months, id: \.title) { month in
                Section(month.title) {
                    ForEach(month.entries) { entry in
                        row(entry, detail: formatted(entry.submitted_at ?? entry.started_at),
                            trailing: entry.total > 0 ? "\(entry.score)/\(entry.total)" : entry.mode == "drill" ? nil : entry.reviewed ? String(localized: "Has feedback") : String(localized: "No feedback"))
                    }
                }
            }
        }
        .overlay {
            if store.busy || !store.attempts.isEmpty {
                EmptyView()
            } else if store.history == nil || store.historyOutdated {
                ContentUnavailableView {
                    Label("The history did not load", systemImage: "exclamationmark.circle")
                } description: {
                    Text("Your attempts are not lost. Try again in a moment.").foregroundStyle(Color.studySecondary)
                } actions: {
                    Button("Try again") { Task { await store.loadHome() } }.buttonStyle(.bordered).controlSize(.large)
                }
            } else {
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
        .choosesExam()
        .opensAttempts()
        .sheet(isPresented: $signingIn) { SignInSheet() }
        .sheet(item: $skill, onDismiss: {
            guard let skill = practising else { return }
            practising = nil
            Task { await store.practise(skill) }
        }) { skill in SkillSheet(skill: skill, bar: store.progress?.skills.first { $0.id == skill.id && skill.exam ?? store.examID == store.progress?.exam }) { practising = skill } }
        .sheet(item: $results, onDismiss: {
            guard let bar = starting else { return }
            starting = nil
            Task { await store.start(bar.id, exam: bar.exam) }
        }) { bar in ResultsSheet(bar: bar) { starting = bar } }
        .deleteAttemptDialog(isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            if let id = deleting { Task { await store.delete(id) } }
        }
    }

    private func bar(_ title: String, _ percent: Int?, _ estimate: Bool, detail: String? = nil, part: Bool = false, open: @escaping () -> Void) -> some View {
        Button(action: open) { BarRow(title: title, percent: percent, estimate: estimate, detail: detail, part: part) }.buttonStyle(.plain)
    }

    /// The level, and what the letters say about the skill. Before the first one the level can be the learner's own choice.
    private func caption(_ bar: ExamProgress.SkillBar, _ known: SkillState?) -> String? {
        guard let level = bar.level else { return nil }
        let more = known.map(skillProgress) ?? (bar.estimate ? String(localized: "your own estimate") : nil)
        return [String(localized: "Level \(level)"), more].compactMap { $0 }.joined(separator: " · ")
    }

    @ViewBuilder private func skillSection(_ title: LocalizedStringKey, _ skills: [SkillState]) -> some View {
        if !skills.isEmpty {
            Section(title) {
                ForEach(skills) { state in
                    Button { skill = state } label: {
                        StudyRow(symbol: state.state == "fixed" ? "checkmark.circle.fill" : state.state == "practised" ? "circle.lefthalf.filled" : "circle") {
                            Text(state.label).foregroundStyle(.primary)
                            Text(skillProgress(state)).font(.footnote).foregroundStyle(Color.studySecondary)
                        } trailing: { RowChevron() }
                    }.buttonStyle(.plain)
                }
            }
        }
    }

    private func row(_ entry: Entry, detail: String, trailing: String?) -> some View {
        Button { Task { await store.open(entry.id) } } label: {
            StudyRow(symbol: sectionSymbol(entry.mode)) {
                Text(entry.label).foregroundStyle(.primary)
                Text(detail).font(.footnote).foregroundStyle(Color.studySecondary)
                if textSize.isAccessibilitySize, let trailing {
                    Text(trailing).font(.subheadline).foregroundStyle(Color.studySecondary)
                }
                if let outcomes = entry.outcomes, entry.mode != "drill", !outcomes.isEmpty {
                    VStack(alignment: .leading, spacing: 4) {
                        ForEach(outcomes, id: \.skill) { OutcomeLabel(kind: $0.kind, skill: $0.label) }
                    }.padding(.top, 6)
                }
            } trailing: {
                if let trailing { Text(trailing).foregroundStyle(Color.studySecondary) }
            }
        }
        .buttonStyle(.plain)
        .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { deleting = entry.id } }
        .contextMenu { Button("Delete", systemImage: "trash", role: .destructive) { deleting = entry.id } }
    }
}

/// The profile, privacy controls and information about the project.
struct SettingsTab: View {
    @Environment(Store.self) private var store
    @Environment(\.openURL) private var openURL
    @AppStorage(AiConsent.key) private var consent = false
    @AppStorage(AiConsent.phrasesKey) private var phraseConsent = false
    @AppStorage(Appearance.key) private var appearance = Appearance.system
    @AppStorage(Haptics.key) private var haptics = true
    @State private var clearing = false
    @State private var signingIn = false
    @State private var signingOut = false
    @State private var signingOutOthers = false
    @State private var othersSignedOut = false
    @State private var deletingProfile = false
    @State private var reporting = false
    @State private var restarting = false

    /// The language the app is shown in, by its own name.
    private var language: String {
        let code = Bundle.main.preferredLocalizations.first ?? "en"
        let locale = Locale(identifier: code)
        return locale.localizedString(forLanguageCode: code)?.capitalized(with: locale) ?? code
    }

    /// Promises only what is known: the history that tells a guest from a profile may not have loaded.
    private var privacyNote: LocalizedStringKey {
        switch store.learner {
        case .guest: "Your attempts are stored on the Ustami server under a random guest ID, without your name or email. To delete one attempt, swipe it in Progress or open it."
        case .profile: "Your attempts are stored on the Ustami server with your email address, which is used only to sign you in. To delete one attempt, swipe it in Progress or open it."
        case .unknown: "Your attempts are stored on the Ustami server. If you have a profile, your email address is stored with them and is used only to sign you in. To delete one attempt, swipe it in Progress or open it."
        }
    }

    var body: some View {
        @Bindable var store = store
        Form {
            if let email = store.email {
                Section("Profile") {
                    LabeledContent("Email", value: email)
                    Button("Sign out") { signingOut = true }
                        .confirmationDialog("Sign out?", isPresented: $signingOut, titleVisibility: .visible) {
                            Button("Sign out") { Task { await store.signOut() } }
                        } message: {
                            Text("Your history stays in your profile. Answers you have not submitted yet will be deleted from this device.")
                        }
                    Button("Sign out other devices") { signingOutOthers = true }
                        .confirmationDialog("Sign out other devices?", isPresented: $signingOutOthers, titleVisibility: .visible) {
                            Button("Sign out other devices") { Task { othersSignedOut = await store.signOutOtherDevices() } }
                        } message: {
                            Text("You stay signed in here. Opening your history on another device will need a new code from the email.")
                        }
                        .alert("Other devices are signed out", isPresented: $othersSignedOut) {}
                }
            } else if !store.hasProfile {
                Section { Button { signingIn = true } label: { ProfileInvite() }.buttonStyle(.plain) } header: { Text("Profile") }
            }
            Section {
                Picker("Appearance", selection: $appearance) {
                    ForEach(Appearance.allCases, id: \.self) { Text($0.label) }
                }
                // An iPad does not vibrate.
                if UIDevice.current.userInterfaceIdiom == .phone { Toggle("Vibration", isOn: $haptics) }
                // iOS keeps the language of each app, so the row only leads there.
                Button { openURL(URL(string: UIApplication.openSettingsURLString)!) } label: {
                    LabeledContent {
                        HStack(spacing: 6) {
                            Text(verbatim: language)
                            Image(systemName: "arrow.up.forward").font(.footnote.weight(.semibold)).accessibilityHidden(true)
                        }
                    } label: { Text("Language").foregroundStyle(Color.primary) }
                }
            } footer: {
                Text("The language is changed in the iOS settings and only for Ustami.").foregroundStyle(Color.studySecondary)
            }
            if !store.levels.isEmpty {
                Section("Short practice") {
                    Button("Start from another level") { restarting = true }
                        .sheet(isPresented: $restarting) { LevelSheet(first: false, exam: store.exam) { level in
                            // The bars of the skills start again with the new level.
                            Task { if await store.choose(level: level) { await store.loadHome() } }
                        } }
                }
            }
            Section {
                Toggle("Send letters and photos to OpenAI for feedback", isOn: $consent)
                Toggle("Send phrases to OpenAI and Google for cards", isOn: $phraseConsent)
                Link("Privacy policy", destination: Privacy.policy)
                if store.history?.attempts.isEmpty == false || store.phrases.decks?.isEmpty == false {
                    Button(role: .destructive) { clearing = true } label: {
                        Label("Delete all history", systemImage: "trash").foregroundStyle(Color.studyError)
                    }
                }
                if store.email != nil {
                    Button(role: .destructive) { deletingProfile = true } label: {
                        Label("Delete profile", systemImage: "person.crop.circle.badge.xmark").foregroundStyle(Color.studyError)
                    }
                        .confirmationDialog("Delete your profile?", isPresented: $deletingProfile, titleVisibility: .visible) {
                            Button("Delete profile", role: .destructive) { Task { await store.deleteProfile() } }
                        } message: {
                            Text("Your email address, all attempts, letters, feedback, progress and phrase decks will be deleted from the server on every device. This cannot be undone.")
                        }
                }
            } header: { Text("Privacy and data") } footer: {
                Text(privacyNote).foregroundStyle(Color.studySecondary)
            }
            Section {
                Button { reporting = true } label: { Label("Report a problem", systemImage: "exclamationmark.bubble") }
                NavigationLink("About Ustami") { AboutView() }
            }
        }
        .errorBanner(on: .settings)
        .navigationTitle("Settings")
        .disabled(store.busy)
        // Deleting the history also deletes the decks, so the button has to know about them.
        .task(id: store.history == nil) { if store.history != nil && store.phrases.decks == nil { await store.phrases.load() } }
        .sheet(isPresented: $signingIn) { SignInSheet() }
        .sheet(isPresented: $reporting) { ReportSheet(draft: $store.report, isPresented: $reporting) }
        .confirmationDialog("Delete all history?", isPresented: $clearing, titleVisibility: .visible) {
            Button("Delete everything", role: .destructive) { Task { await store.deleteHistory() } }
        } message: {
            Text("All attempts, letters, feedback, skill progress and phrase decks will be deleted from the server and this device. This cannot be undone.")
        }
    }
}

struct AboutView: View {
    var body: some View {
        Form {
            Section {
                LabeledContent("Version", value: ReportContext.version)
            } footer: {
                Text("Ustami is an independent open-source project and is not affiliated with telc gGmbH. The name of the exam only describes the format of the tasks.")
            }
            Section("Publisher") {
                Text(verbatim: Privacy.publisher)
                Link(destination: URL(string: "mailto:\(Privacy.contact)")!) { Text(verbatim: Privacy.contact) }
                Link("Imprint", destination: Privacy.imprint)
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

/// A tab that opens attempts. While one loads, the tab keeps its look and only ignores taps, because the attempt is about to cover it.
/// If that takes a moment, a spinner in the title bar shows that the tap has worked.
private struct OpensAttempts: ViewModifier {
    @Environment(Store.self) private var store
    @State private var slow = false

    func body(content: Content) -> some View {
        content
            .disabled(store.busy && !store.opening)
            .allowsHitTesting(!store.opening)
            .toolbar { if slow { ToolbarItem(placement: .primaryAction) { ProgressView() } } }
            .task(id: store.opening) {
                slow = false
                guard store.opening, (try? await Task.sleep(for: .milliseconds(400))) != nil else { return }
                slow = true
            }
    }
}

/// Switches the exam of the tabs. It appears once the catalog offers more than one.
private struct ChoosesExam: ViewModifier {
    @Environment(Store.self) private var store

    func body(content: Content) -> some View {
        content.toolbar {
            if let exams = store.catalog?.exams, exams.count > 1, let exam = store.exam {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Picker("Exam", selection: Binding(get: { exam.id }, set: { store.choose(exam: $0) })) {
                            ForEach(exams.sorted { $0.title < $1.title }) { Text(verbatim: $0.title).tag($0.id) }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Text(verbatim: exam.level ?? exam.title).fontWeight(.semibold)
                            Image(systemName: "chevron.down").font(.footnote.weight(.semibold))
                        }
                    }
                    // An attempt that is opening belongs to the exam it was started from.
                    .disabled(store.busy)
                    .accessibilityLabel("Exam")
                    .accessibilityValue(Text(verbatim: exam.title))
                    .accessibilityIdentifier("exam-choice")
                }
            }
        }
    }
}

extension View {
    func choosesExam() -> some View { modifier(ChoosesExam()) }
    func opensAttempts() -> some View { modifier(OpensAttempts()) }

    /// `tab` is nil for an open attempt, which covers all tabs.
    func errorBanner(on tab: AppTab? = nil) -> some View { modifier(ErrorBanner(tab: tab)) }
}

func skillProgress(_ skill: SkillState) -> String {
    switch (skill.state, skill.last_check) {
    case ("fixed", _), (nil, "correct"): String(localized: "Last check: you use it correctly")
    case ("practised", _): String(localized: "Practised. A new letter will check it")
    case (_, "repeated"): String(localized: "Last check: the mistake came back")
    default: String(localized: "Mistakes in letters: \(skill.errors)")
    }
}

extension Store {
    /// The history of the exam on the screen. The levels share the names of sections and skills, so mixed lists would mislead.
    var attempts: [Entry] { attempts(of: examID) }
    private func attempts(of exam: String?) -> [Entry] { history?.attempts.filter { $0.exam == nil || exam == nil || $0.exam == exam } ?? [] }
    var skills: [SkillState] { history?.skills.filter { $0.exam == nil || examID == nil || $0.exam == examID } ?? [] }
    /// How a skill developed and its practice belong to the exam of the skill. While its card is open, a newer attempt
    /// from another device can move the tabs to another exam.
    func journey(of skill: SkillState) -> [(entry: Entry, outcome: Outcome)] {
        done(of: skill.exam ?? examID).flatMap { entry in (entry.outcomes ?? []).filter { $0.skill == skill.id }.map { (entry, $0) } }
    }
    func practise(_ skill: SkillState) async { await start("drill", skill: skill.id, exam: skill.exam) }

    var unfinished: [Entry] { attempts.filter { $0.submitted_at == nil } }
    /// The attempt to continue on the home screen: the latest one with work in it. An attempt this device knows to be untouched
    /// gives way, such as a section left without a connection. In a mock the timer may be running, so it never gives way.
    var continued: Entry? {
        let drafts = (try? context.fetch(FetchDescriptor<SavedAttempt>())) ?? []
        let untouched = Set(drafts.filter { $0.mode != "mock" && isUntouched($0) }.map(\.identifier))
        return unfinished.first { !untouched.contains($0.id) } ?? unfinished.first
    }
    /// Finished attempts, the latest first.
    var done: [Entry] { done(of: examID) }
    private func done(of exam: String?) -> [Entry] { attempts(of: exam).filter { $0.submitted_at != nil }.sorted { finished($0) > finished($1) } }

    var months: [(title: String, entries: [Entry])] {
        done.reduce(into: []) { months, entry in
            let title = finished(entry).formatted(.dateTime.month(.wide).year())
            if months.last?.title == title { months[months.count - 1].entries.append(entry) } else { months.append((title, [entry])) }
        }
    }

    /// The skill to suggest on the home screen: an open mistake before a practised one, one that came back first, then the most frequent.
    var nextSkill: SkillState? {
        func rank(_ skill: SkillState) -> (Int, Int, Int) { (skill.state == "practised" ? 0 : 1, skill.last_check == "repeated" ? 1 : 0, skill.errors) }
        return skills.filter { ($0.state ?? ($0.last_check == "correct" ? "fixed" : "open")) != "fixed" && $0.errors > 0 }
            // The optimiser of Swift 6.4 crashes on max(by:) here, and a release does not build.
            .sorted { rank($0) > rank($1) }.first
    }

    private func finished(_ entry: Entry) -> Date { entry.submitted_at.flatMap(parseDate) ?? .distantPast }
}
