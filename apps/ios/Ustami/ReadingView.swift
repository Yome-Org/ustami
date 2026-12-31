import SwiftUI

extension Block {
    /// Every part asks about a text of its own, as in Lesen and Sprachbausteine.
    var isReading: Bool { !parts.isEmpty && writing == nil && parts.allSatisfy { $0.passage != nil && $0.audio == nil } }
}

/// Lesen and Sprachbausteine on iPhone, one part at a time. The text is the screen, and its questions lie in a native sheet
/// that leaves the text free to scroll, so the learner answers with the text in sight.
struct ReadingView: View {
    @Environment(Store.self) private var store
    @Environment(\.verticalSizeClass) private var height
    let attempt: Attempt
    let block: Block
    @State private var index: Int
    @State private var leaving = false
    @State private var detent = PresentationDetent.medium
    @State private var panelTop: CGFloat?
    @State private var textBottom: CGFloat = 0

    private static let collapsed = PresentationDetent.height(76)

    /// A continued section opens at the first part that still has a question to answer.
    init(attempt: Attempt, block: Block, answers: [String: Int]) {
        self.attempt = attempt
        self.block = block
        _index = State(initialValue: block.parts.firstIndex { $0.items.contains { answers[$0.id] == nil } } ?? 0)
    }

    var body: some View {
        if height == .compact {
            // In landscape a sheet would cover the whole text.
            HStack(spacing: 0) {
                text
                Divider().ignoresSafeArea()
                questions
            }
        } else {
            text.sheet(isPresented: Binding(get: { showsQuestions }, set: { _ in })) {
                questions
                    .onGeometryChange(for: CGFloat.self) { geometry in
                        geometry.frame(in: .global).minY
                    } action: { if store.attempt != nil { panelTop = $0 } }
                    .presentationDetents([Self.collapsed, .medium, .custom(BelowTitleBar.self)], selection: $detent)
                    .presentationBackgroundInteraction(.enabled)
                    // Scrolling the questions keeps the size of the panel, the grabber changes it.
                    .presentationContentInteraction(.scrolls)
                    .presentationDragIndicator(.visible)
                    // The default glass lets the lines of the text show through between the questions.
                    .presentationBackground(.thickMaterial)
                    .interactiveDismissDisabled()
            }
        }
    }

    /// The panel gives way to the next section or the result. When the attempt closes, it leaves together with the screen.
    private var showsQuestions: Bool {
        guard let current = store.attempt else { return true }
        return current.id == attempt.id && current.step == attempt.step && current.result == nil
    }

    private var text: some View {
        NavigationStack {
            ReadingText(part: block.parts[index], repeated: block.repeated ?? [], deadline: attempt.deadline)
                .id(index)
                // The text can scroll above the panel at every height.
                .contentMargins(.bottom, covered, for: .scrollContent)
                .onGeometryChange(for: CGFloat.self) { geometry in
                    geometry.frame(in: .global).maxY
                } action: { if store.attempt != nil { textBottom = $0 } }
                .background(Color.page)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { AttemptToolbar(attempt: attempt, leaving: $leaving) }
        }
    }

    private var questions: some View {
        ReadingQuestions(block: block, mock: attempt.mode == "mock", index: $index)
            // The sheet is on top, so only the sheet can present the question about leaving.
            .leaveAlert(isPresented: $leaving)
    }

    private var covered: CGFloat {
        guard height != .compact, let panelTop else { return 0 }
        return max(0, textBottom - panelTop)
    }

    /// Leave room to scroll and read above the panel, including at accessibility text sizes.
    private struct BelowTitleBar: CustomPresentationDetent {
        static func height(in context: Context) -> CGFloat? {
            context.maxDetentValue - (context.dynamicTypeSize.isAccessibilitySize ? 152 : 104)
        }
    }
}

private struct ReadingText: View {
    let part: Part
    let repeated: [String]
    let deadline: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text(part.label).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                TimeUpNote(deadline: deadline)
                RepeatedNote(labels: repeated)
                if let instruction = part.task { Text(instruction).foregroundStyle(Color.studySecondary) }
                ReadingMaterial(part: part)
                // A popover cannot open under the panel, so the source follows the text.
                if let credit = part.credit { Text(linked(credit)).font(.footnote).foregroundStyle(Color.studySecondary) }
            }
            .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
        }
    }
}

private struct ReadingQuestions: View {
    @Environment(Store.self) private var store
    let block: Block
    let mock: Bool
    @Binding var index: Int

    var body: some View {
        let part = block.parts[index]
        let items = block.parts.flatMap(\.items)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    PartAnswers(part: part, inPanel: true)
                    if index + 1 < block.parts.count {
                        Button("Next: \(block.parts[index + 1].label)") { index += 1 }.mainButton()
                    } else {
                        SectionSubmission(items: items, mock: mock)
                    }
                }
                .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
            }
            .id(index)
            .errorBanner()
            .navigationTitle(part.label)
            .navigationBarTitleDisplayMode(.inline)
            // The parts can be answered in any order, as on paper.
            .toolbarTitleMenu {
                // A picker would drop the second line.
                ForEach(block.parts.indices, id: \.self) { other in
                    let part = block.parts[other]
                    Toggle(isOn: Binding(get: { index == other }, set: { _ in index = other })) {
                        Text(part.label)
                        Text("Answered: \(answered(part.items)) of \(part.items.count)")
                    }
                }
            }
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Text(verbatim: "\(answered(items))/\(items.count)")
                        .font(.subheadline).monospacedDigit().foregroundStyle(Color.studySecondary).fixedSize()
                        .accessibilityLabel("Answered: \(answered(items)) of \(items.count)")
                }
            }
        }
    }

    private func answered(_ items: [Item]) -> Int { items.count { store.submission.answers[$0.id] != nil } }
}
