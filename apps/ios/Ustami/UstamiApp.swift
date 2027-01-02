import SwiftData
import SwiftUI

@main struct UstamiApp: App {
    private let container: ModelContainer
    @State private var store: Store

    init() {
        let testing = ProcessInfo.processInfo.arguments.contains("--ui-test")
        #if DEBUG
        // Screenshots and taps wait for an idle app, so tests run without animations.
        if testing { UIView.setAnimationsEnabled(false) }
        #endif
        let container = try! ModelContainer(for: SavedAttempt.self, configurations: ModelConfiguration(isStoredInMemoryOnly: testing))
        let configured = Bundle.main.object(forInfoDictionaryKey: "UstamiAPI") as? String ?? ""
        #if DEBUG
        let address = testing ? "http://stub.localhost" : configured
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
                ComponentGalleries().environment(\.colorScheme, .light)
            } else if ProcessInfo.processInfo.arguments.contains("--ui-test-large-text") {
                RootView().environment(store).tint(.brandText).dynamicTypeSize(.accessibility5)
            } else {
                RootView().environment(store).tint(.brandText)
            }
            #else
            RootView().environment(store).tint(.brandText)
            #endif
        }.modelContainer(container)
    }
}

/// The theme of the app. It belongs to the device, so signing out or deleting the profile keeps it.
enum Appearance: String, CaseIterable {
    case system, light, dark

    static let key = "appearance"

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    var label: LocalizedStringKey {
        switch self {
        case .system: "System"
        case .light: "Light"
        case .dark: "Dark"
        }
    }
}

enum AppTab: Hashable { case home, practice, phrases, progress, settings }

/// Tabs for everything around the exam. An open attempt slides over them and takes the whole screen, like the exam itself.
/// The tabs stay as they were underneath, with their scroll position.
struct RootView: View {
    @Environment(Store.self) private var store
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage(Appearance.key) private var appearance = Appearance.system

    var body: some View {
        @Bindable var store = store
        Group {
            if store.choosing { WelcomeView() }
            else {
                TabView(selection: $store.tab) {
                    Tab("Home", systemImage: "house", value: AppTab.home) { NavigationStack { HomeTab() } }
                    Tab("Practice", systemImage: "target", value: AppTab.practice) { NavigationStack { PracticeTab() } }
                    Tab("Phrases", systemImage: "rectangle.on.rectangle.angled", value: AppTab.phrases) { NavigationStack { PhrasesTab() } }
                    Tab("Progress", systemImage: "chart.line.uptrend.xyaxis", value: AppTab.progress) {
                        NavigationStack { ProgressTab { store.tab = .practice } }
                    }
                    Tab("Settings", systemImage: "gearshape", value: AppTab.settings) { NavigationStack { SettingsTab() } }
                }
                .tabViewStyle(.sidebarAdaptable)
            }
        }
        .sessionEndedAlert(overAttempt: false)
        .startingLevel(overAttempt: false)
        .fullScreenCover(isPresented: Binding(get: { store.attempt != nil }, set: { _ in }), onDismiss: store.forgetShown) {
            if let attempt = store.shown { AttemptScreen(attempt: attempt).sessionEndedAlert(overAttempt: true).startingLevel(overAttempt: true) }
        }
        .preferredColorScheme(appearance.colorScheme)
        // A guest session starts only after the choice, so signing in at once leaves no empty guest behind.
        .task(id: store.choosing) {
            if store.choosing { store.tab = .home }
            if !store.choosing && store.history == nil { await store.loadHome() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { store.flushWriting() }
            if phase == .background { store.enterBackground() }
        }
    }
}

private extension View {
    /// Only the screen on top can ask, so the tabs and the attempt over them both carry the question.
    func sessionEndedAlert(overAttempt: Bool) -> some View { modifier(SessionEndedAlert(overAttempt: overAttempt)) }
    func startingLevel(overAttempt: Bool) -> some View { modifier(StartingLevel(overAttempt: overAttempt)) }
}

private struct SessionEndedAlert: ViewModifier {
    @Environment(Store.self) private var store
    let overAttempt: Bool

    func body(content: Content) -> some View {
        content.alert("Your session has ended", isPresented: Binding(get: { store.sessionEnded && (store.attempt != nil) == overAttempt },
                                                                     set: { if !$0 { store.sessionEnded = false } })) {
            Button("Delete drafts on this device", role: .destructive) { Task { await store.afterSessionEnded(deleteDrafts: true) } }
            Button("Keep drafts", role: .cancel) { Task { await store.afterSessionEnded(deleteDrafts: false) } }
        } message: {
            Text("The history on the server can no longer be opened from this device, so it was not deleted. Drafts on this device are kept.")
        }
    }
}

/// Asks where to start, and then opens the practice that waited for it.
private struct StartingLevel: ViewModifier {
    @Environment(Store.self) private var store
    @State private var next: (level: String, practice: WaitingPractice)?
    let overAttempt: Bool

    func body(content: Content) -> some View {
        // The practice covers the screen, so it opens only after the sheet is gone.
        content.sheet(item: Binding(get: { (store.attempt != nil) == overAttempt ? store.waiting : nil }, set: { store.waiting = $0 }), onDismiss: {
            guard let (level, practice) = next else { return }
            next = nil
            Task { if await store.choose(level: level, exam: practice.exam) { await store.start("drill", parent: practice.parent, skill: practice.skill, exam: practice.exam) } }
        }) { practice in
            LevelSheet(first: true, exam: store.catalog?.exams.first { $0.id == practice.exam }) { next = ($0, practice) }
        }
    }
}

/// A section, a letter or a result. The timer stays in the title bar, so it is visible while scrolling.
struct AttemptScreen: View {
    @Environment(Store.self) private var store
    @Environment(\.horizontalSizeClass) private var size
    @State private var leaving = false
    @FocusState private var writingLetter: Bool
    @State private var showingAssignment = false
    let attempt: Attempt

    private var open: Block? {
        guard attempt.result == nil, let block = attempt.block,
              block.isOpen(soundChecked: store.draft?.soundChecked == true) else { return nil }
        return block
    }

    var body: some View {
        // A result opens at its score, however far the section was scrolled, and the next section or exercise at its beginning.
        // They replace each other in place, and the screen stays open.
        let content = "\(attempt.id) \(attempt.step) \(attempt.result == nil) \(open != nil)"
        Group {
            if size != .regular, let open, open.isReading {
                ReadingView(attempt: attempt, block: open, answers: store.submission.answers).id(content)
            } else if let exercises = open?.exercises, !exercises.isEmpty {
                TrainingView(attempt: attempt, exercises: exercises).id(content)
            } else {
                page.id(content)
            }
        }
        .onChange(of: content) { fadeFromTheLastPicture() }
    }

    /// Two screens with their title bars and the panel of Lesen do not fade into each other in SwiftUI: the old one vanishes at once.
    /// So a picture of the old screen covers the change and fades away over the finished new one.
    private func fadeFromTheLastPicture() {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
        guard let window = windows.first, let picture = window.snapshotView(afterScreenUpdates: false) else { return }
        picture.isUserInteractionEnabled = false
        // The panel of the next section joins the window later and would lie above the picture.
        picture.layer.zPosition = 1_000
        window.addSubview(picture)
        UIView.animate(withDuration: 0.3, delay: 0.05, options: .curveEaseInOut) { picture.alpha = 0 } completion: { _ in picture.removeFromSuperview() }
    }

    private var page: some View {
        NavigationStack {
            ScrollViewReader { reader in pageScroll(reader) }
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { AttemptToolbar(attempt: attempt, leaving: $leaving) }
                .confirmationDialog(LeaveChoice.question, isPresented: $leaving, titleVisibility: .visible) { LeaveChoice() }
        }
    }

    private func pageScroll(_ reader: ScrollViewProxy) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let result = attempt.result { ResultView(attempt: attempt, result: result) }
                else if let block = attempt.block {
                    BlockView(attempt: attempt, block: block, writingLetter: $writingLetter, showingAssignment: $showingAssignment) { item in
                        // The letter scrolls together with the questions, so the page moves only as far as the question needs.
                        withAnimation { reader.scrollTo(item) }
                    }
                }
            }
            // Two columns on iPad need the width; a single column stays readable.
            .frame(maxWidth: size == .regular ? 1100 : 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .onScrollPhaseChange { _, phase in
            guard phase == .animating, writingLetter else { return }
            // SwiftUI does not know where the cursor is. The letter field is the first responder and does.
            UIApplication.shared.sendAction(#selector(UITextView.keepCursorInSight), to: nil, from: nil, for: nil)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if writingLetter { LetterBar(writingLetter: $writingLetter, showingAssignment: $showingAssignment) }
        }
        .background { Color.page.ignoresSafeArea() }
        .errorBanner()
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let items = open?.parts.flatMap(\.items), !items.isEmpty {
                SectionSubmission(items: items, mock: attempt.mode == "mock").id(attempt.step)
                    .frame(maxWidth: 1100)
                    .padding(.horizontal, 20).padding(.vertical, 8)
                    .frame(maxWidth: .infinity)
                    .background(.regularMaterial)
            }
        }
    }
}

struct AttemptToolbar: ToolbarContent {
    @Environment(Store.self) private var store
    let attempt: Attempt
    @Binding var leaving: Bool

    var body: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button {
                if attempt.deadline != nil && attempt.result == nil { leaving = true } else { Task { await store.leave() } }
            } label: { Image(systemName: "xmark") }.accessibilityLabel("Close")
        }
        ToolbarItem(placement: .principal) {
            if attempt.result == nil, let deadline = attempt.deadline.flatMap(parseDate) { Countdown(deadline: deadline) }
            else { Text(attempt.label).font(.headline) }
        }
        if store.busy { ToolbarItem(placement: .primaryAction) { ProgressView() } }
    }
}

private struct LeaveChoice: View {
    static let question: LocalizedStringKey = "Leave? Your answers are saved, but the timer keeps running."
    @Environment(Store.self) private var store

    var body: some View {
        Button("Leave") { Task { await store.leave() } }
        Button("Stay", role: .cancel) {}
    }
}

extension View {
    /// The same question as an alert, for a sheet that has no close button to point at.
    func leaveAlert(isPresented: Binding<Bool>) -> some View { alert(LeaveChoice.question, isPresented: isPresented) { LeaveChoice() } }
}

struct Countdown: View {
    let deadline: Date

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let seconds = max(0, Int(ceil(deadline.timeIntervalSince(context.date))))
            HStack(spacing: 6) {
                Image(systemName: "timer")
                if seconds == 0 { Text("Time is up") }
                else { Text(verbatim: String(format: "%02d:%02d", seconds / 60, seconds % 60)) }
            }
                .monospacedDigit().font(.headline)
                .foregroundStyle(seconds < 60 ? Color.studyError : Color.primary)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(seconds == 0 ? Text("Time is up") : Text("Time remaining"))
                .accessibilityValue(seconds == 0 ? "" : Duration.seconds(seconds).formatted(.units(allowed: [.minutes, .seconds], width: .wide)))
                .accessibilityIdentifier("exam-countdown")
        }
    }
}

func formatted(_ raw: String) -> String {
    parseDate(raw)?.formatted(.dateTime.day().month().hour().minute()) ?? raw
}

enum Privacy {
    /// The policy is versioned with the code, so the public repository is its permanent address.
    static let policy = URL(string: "https://github.com/Yome-Org/ustami/blob/master/PRIVACY.md")!
    static let sources = URL(string: "https://github.com/Yome-Org/ustami/blob/master/content/telc-b1/audio/SOURCES.md")!
    static let code = URL(string: "https://github.com/Yome-Org/ustami")!
    /// The imprint on the publisher's website names its representative and register entry.
    static let imprint = URL(string: "https://yome.network/legal/imprint")!
    static let publisher = "Yome Network UG (haftungsbeschränkt)\nKolonnenstraße 8, 10827 Berlin, Germany"
    static let contact = "info@yome.network"
}
