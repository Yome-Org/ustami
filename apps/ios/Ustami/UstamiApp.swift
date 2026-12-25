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

enum AppTab: Hashable { case home, practice, progress, settings }

/// Tabs for everything around the exam. An open attempt takes the whole screen, like the exam itself.
struct RootView: View {
    @Environment(Store.self) private var store
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        @Bindable var store = store
        Group {
            if store.choosing { WelcomeView() }
            else if let attempt = store.attempt { AttemptScreen(attempt: attempt) }
            else {
                TabView(selection: $store.tab) {
                    Tab("Home", systemImage: "house", value: AppTab.home) { NavigationStack { HomeTab() } }
                    Tab("Practice", systemImage: "target", value: AppTab.practice) { NavigationStack { PracticeTab() } }
                    Tab("Progress", systemImage: "chart.line.uptrend.xyaxis", value: AppTab.progress) {
                        NavigationStack { ProgressTab { store.tab = .practice } }
                    }
                    Tab("Settings", systemImage: "gearshape", value: AppTab.settings) { NavigationStack { SettingsTab() } }
                }
                .tabViewStyle(.sidebarAdaptable)
            }
        }
        .alert("Your session has ended", isPresented: Binding(get: { store.sessionEnded }, set: { store.sessionEnded = $0 })) {
            Button("Delete drafts on this device", role: .destructive) { Task { await store.afterSessionEnded(deleteDrafts: true) } }
            Button("Keep drafts", role: .cancel) { Task { await store.afterSessionEnded(deleteDrafts: false) } }
        } message: {
            Text("The history on the server can no longer be opened from this device, so it was not deleted. Drafts on this device are kept.")
        }
        // A guest session starts only after the choice, so signing in at once leaves no empty guest behind.
        .task(id: store.choosing) {
            if store.choosing { store.tab = .home }
            if !store.choosing && store.history == nil { await store.loadHome() }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { store.flushWriting() }
        }
    }
}

/// A section, a letter or a result. The timer stays in the title bar, so it is visible while scrolling.
struct AttemptScreen: View {
    @Environment(Store.self) private var store
    @Environment(\.horizontalSizeClass) private var size
    @Environment(\.dynamicTypeSize) private var textSize
    @FocusState private var writingLetter: Bool
    @State private var leaving = false
    @State private var showingAssignment = false
    @State private var resumesWriting = false
    let attempt: Attempt

    private var open: Block? {
        guard attempt.result == nil, let block = attempt.block,
              block.isOpen(soundChecked: store.draft?.soundChecked == true) else { return nil }
        return block
    }

    var body: some View {
        if size != .regular, let open, open.isReading {
            ReadingView(attempt: attempt, block: open, answers: store.submission.answers).id(attempt.step)
        } else {
            page
        }
    }

    private var page: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let result = attempt.result { ResultView(attempt: attempt, result: result) }
                    else if let block = attempt.block {
                        BlockView(attempt: attempt, block: block, writingLetter: $writingLetter, showAssignment: showAssignment)
                    }
                }
                // Two columns on iPad need the width; a single column stays readable.
                .frame(maxWidth: size == .regular ? 1100 : 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .background { Color.page.ignoresSafeArea() }
            .errorBanner()
            .safeAreaInset(edge: .bottom, spacing: 0) {
                // Follow the system keyboard's safe area during focus transitions.
                if writingLetter && open?.writing != nil {
                    writingControls
                } else if let items = open?.parts.flatMap(\.items), !items.isEmpty {
                    SectionSubmission(items: items).id(attempt.step)
                        .frame(maxWidth: 1100)
                        .padding(.horizontal, 20).padding(.vertical, 8)
                        .frame(maxWidth: .infinity)
                        .background(.regularMaterial)
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { AttemptToolbar(attempt: attempt, leaving: $leaving) }
            .confirmationDialog(LeaveChoice.question, isPresented: $leaving, titleVisibility: .visible) { LeaveChoice() }
            .sheet(isPresented: $showingAssignment, onDismiss: {
                writingLetter = resumesWriting
                resumesWriting = false
            }) {
                if let task = open?.writing { assignment(task) }
            }
            // A submitted letter can be accepted while its assignment is open. The sheet would stay, but empty.
            .onChange(of: open?.writing == nil ? nil : attempt.step) {
                resumesWriting = false
                showingAssignment = false
            }
        }
    }

    private var writingControls: some View {
        HStack(spacing: 8) {
            LetterWordCount().layoutPriority(1)
            Spacer(minLength: 0)
            if size != .regular || textSize.isAccessibilitySize {
                Button(action: showAssignment) {
                    Label("View assignment", systemImage: "doc.text")
                        .labelStyle(.iconOnly)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
            }
            Button { writingLetter = false } label: {
                Text("Done").fontWeight(.semibold)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
        }
        // Like the system bars, it stops growing before the count takes the width of the buttons. The count under the letter keeps growing.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .padding(.horizontal, 16)
        .padding(.vertical, 4)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("letter-editing-controls")
        // Cover the scrolled content behind the translucent keyboard and its rounded corners, or down to the screen edge with a hardware keyboard.
        .background { Color.page.ignoresSafeArea(edges: .bottom).accessibilityHidden(true) }
        .overlay(alignment: .top) { Divider().accessibilityHidden(true) }
    }

    private func showAssignment() {
        resumesWriting = writingLetter
        writingLetter = false
        showingAssignment = true
    }

    private func assignment(_ task: Block.Task) -> some View {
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

struct AttemptToolbar: ToolbarContent {
    @Environment(Store.self) private var store
    let attempt: Attempt
    @Binding var leaving: Bool

    var body: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button(attempt.result == nil ? "Leave" : "Close") {
                if attempt.deadline != nil && attempt.result == nil { leaving = true } else { Task { await store.leave() } }
            }
        }
        ToolbarItem(placement: .principal) {
            if attempt.result == nil, let deadline = attempt.deadline.flatMap(parseDate) { Countdown(deadline: deadline) }
            else { Text(attempt.label).font(.headline) }
        }
        if store.busy { ToolbarItem(placement: .primaryAction) { ProgressView() } }
    }
}

private struct LeaveChoice: View {
    static let question: LocalizedStringKey = "Your answers are saved, but the timer keeps running."
    @Environment(Store.self) private var store

    var body: some View {
        Button("Leave the section") { Task { await store.leave() } }
        Button("Stay", role: .cancel) {}
    }
}

extension View {
    /// The same question as an alert, for a sheet that has no Leave button to point at.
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
}
