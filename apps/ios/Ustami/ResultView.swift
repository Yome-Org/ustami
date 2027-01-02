import SwiftUI

struct ResultView: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false
    @State private var asking = false
    @State private var deleting = false
    let attempt: Attempt
    let result: ExamResult

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(result.sections.isEmpty ? "Letter submitted" : "Result").font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
            if result.overdue == true { Text("Submitted after the time ran out").foregroundStyle(Color.studyWarning) }
            if let written = result.written { WrittenScoreView(score: written, letterSubmitted: attempt.writing != nil, review: attempt.review) }
            else if !result.sections.isEmpty { AnswerSummary(sections: result.sections) }
            if let changes = result.level_changes { LevelChanges(changes: changes) }
            // A mock goes on with its letter, so its long review comes last. Elsewhere the review leads to the next step.
            if attempt.mode == "mock" { next; answers } else { answers; next }
            Divider()
            Button(role: .destructive) { deleting = true } label: {
                Label("Delete this attempt", systemImage: "trash").foregroundStyle(Color.studySecondary)
                    .frame(minHeight: 44)
            }.font(.footnote)
        }
        .disabled(store.busy)
        .deleteAttemptDialog(isPresented: $deleting) { Task { await store.delete(attempt.id) } }
        .task(id: attempt.id) { await store.markViewed(attempt.id) }
        .alert("Send the letter to OpenAI?", isPresented: $asking) {
            Button("Send") { consent = true; Task { await store.review() } }
            Button("Don't send", role: .cancel) {}
        } message: { Text(AiConsent.letter) }
    }

    @ViewBuilder private var answers: some View {
        if !result.sections.isEmpty {
            Text("Your answers").font(.title2.bold()).accessibilityAddTraits(.isHeader)
            ForEach(Array(result.sections.enumerated()), id: \.offset) { _, section in SectionReview(section: section) }
        }
    }

    /// One main action. A letter also offers a new one without practice, as a secondary action.
    @ViewBuilder private var next: some View {
        if let writing = attempt.writing { letter(writing) }
        switch attempt.nextStep(offered: store.openExam?.modes ?? []) {
        case .feedback:
            Button("Get feedback on the letter") { if consent { Task { await store.review() } } else { asking = true } }.mainButton()
            if store.busy { Text("Feedback usually takes up to a minute.").font(.footnote).foregroundStyle(Color.studySecondary) }
            newLetter(parent: attempt.id).buttonStyle(.bordered).controlSize(.large)
        case .practice:
            Button(attempt.skill.map { String(localized: "Practise: \($0.label)") } ?? String(localized: "Short practice")) {
                Task { await store.start("drill", parent: attempt.id) }
            }.mainButton()
            newLetter(parent: attempt.id).buttonStyle(.bordered).controlSize(.large)
        case .newLetter(let parent):
            newLetter(parent: parent).mainButton()
            if attempt.practice != nil { exercise(attempt.skill?.id).buttonStyle(.bordered).controlSize(.large) }
        case .firstLetter: Button("Write a letter") { Task { await store.start("schreiben") } }.mainButton()
        case .exercise(let skill):
            exercise(skill).mainButton()
        case .mistakes:
            // Everything may be corrected by now. Then practice goes on with new questions.
            if store.mistakes > 0 { Button("Practise mistakes again") { Task { await store.start("drill", practice: "mistakes") } }.mainButton() }
            else { Button("Start mixed practice") { Task { await store.start("drill") } }.mainButton() }
        case nil: EmptyView()
        }
    }

    private func exercise(_ skill: String?) -> some View {
        Button("New exercise: \(attempt.label)") { Task { await store.start(attempt.mode, skill: skill) } }
    }

    private func newLetter(parent: String) -> some View {
        Button("Write a new letter") { Task { await store.start("schreiben", parent: parent) } }
    }

    @ViewBuilder private func letter(_ writing: Letter) -> some View {
        DisclosureGroup("Your letter") {
            VStack(alignment: .leading, spacing: 12) {
                if let prompt = writing.prompt { TaskText(prompt: prompt, points: writing.points).foregroundStyle(Color.studySecondary) }
                Text(writing.letter).textSelection(.enabled)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        if let review = attempt.review { ReviewView(review: review) }
    }
}

/// What a finished attempt leads to: the only main action of its result.
enum NextStep: Equatable {
    /// The submitted letter has no feedback yet.
    case feedback
    /// The feedback is there, and its skill can be practised.
    case practice
    /// Practice after a letter is checked in a new one.
    case newLetter(parent: String)
    /// The mock ended without a letter.
    case firstLetter
    /// Another exercise of the same section or skill.
    case exercise(skill: String?)
    /// The learner's own mistakes again, while there are any.
    case mistakes
}

extension Attempt {
    /// Nil when the exam no longer offers the exercise.
    func nextStep(offered modes: [Named]) -> NextStep? {
        if writing != nil { return review == nil ? .feedback : .practice }
        if let parent { return .newLetter(parent: parent) }
        switch mode {
        case "mock": return .firstLetter
        case "drill" where practice == "mistakes": return .mistakes
        case "drill": return .exercise(skill: skill?.id)
        default: return modes.contains { $0.id == mode || $0.parts?.contains { $0.id == mode } == true } ? .exercise(skill: nil) : nil
        }
    }
}

extension Answer {
    enum Outcome { case correct, wrong, unanswered }
    var outcome: Outcome { passed ? .correct : selected == nil ? .unanswered : .wrong }
}

/// The score of a section or a drill: how many answers are correct, and what the rest are.
private struct AnswerSummary: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown = 0.0
    let sections: [SectionResult]

    var body: some View {
        let answers = sections.flatMap(\.answers)
        let score = sections.map(\.score).reduce(0, +), total = sections.map(\.total).reduce(0, +)
        let corrected = answers.count { $0.repeated == true && $0.passed }
        VStack(alignment: .leading, spacing: 8) {
            Text("Correct answers").font(.subheadline).foregroundStyle(Color.studySecondary)
            CountingScore(value: shown, total: total).font(.largeTitle.bold().monospacedDigit()).accessibilityLabel("\(score) of \(total)")
                .onAppear { withAnimation(reduceMotion ? nil : .easeOut(duration: 0.7)) { shown = Double(score) } }
            ForEach([Answer.Outcome.wrong, .unanswered], id: \.self) { outcome in
                let count = answers.count { $0.outcome == outcome }
                if count > 0 {
                    Label(outcome == .wrong ? String(localized: "Mistakes: \(count)") : String(localized: "Not answered: \(count)"), systemImage: outcome.symbol)
                        .foregroundStyle(outcome.color)
                }
            }
            if corrected > 0 { Label("Earlier mistakes corrected: \(corrected)", systemImage: "checkmark.circle.fill").foregroundStyle(Color.brandText) }
        }
        .card()
        .accessibilityElement(children: .combine)
    }
}

/// The score counts up to its value.
private struct CountingScore: View, Animatable {
    var value: Double
    let total: Int
    nonisolated var animatableData: Double { get { value } set { value = newValue } }

    var body: some View { Text("\(Int(value.rounded())) of \(total)") }
}

/// Skills that moved to another level with this round.
private struct LevelChanges: View {
    let changes: [LevelChange]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(changes) { change in
                // The levels sort by their names.
                Label { Text(verbatim: "\(change.label): \(change.from)\u{A0}→\u{A0}\(change.to)") } icon: { Image(systemName: change.to > change.from ? "arrow.up.circle.fill" : "arrow.down.circle.fill") }
                    .font(.headline)
                    .foregroundStyle(change.to > change.from ? Color.brandText : .primary)
                    .accessibilityLabel("\(change.label): level \(change.to) instead of \(change.from)")
            }
            Text("The app adapts the level to your answers.").font(.footnote).foregroundStyle(Color.studySecondary)
        }.card()
    }
}

/// One part of the exam. What went wrong is in sight, and correct answers open on demand.
private struct SectionReview: View {
    @State private var reading = false
    @State private var listening = false
    let section: SectionResult

    var body: some View {
        let correct = section.answers.filter { $0.outcome == .correct }
        let missed = section.answers.filter { $0.outcome != .correct }
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(.headline).accessibilityAddTraits(.isHeader)
            if section.passage != nil {
                Button { reading = true } label: { Label("Read text", systemImage: "doc.text") }
                    .buttonStyle(.bordered).controlSize(.large)
                    // A mock has several texts, so the button names its part.
                    .accessibilityValue(section.label)
                    .sheet(isPresented: $reading) { SourceText(section: section) }
            }
            if let recording = section.recording {
                Button { listening = true } label: { Label(section.transcript == nil ? "Recording" : "Recording and transcript", systemImage: "headphones") }
                    .buttonStyle(.bordered).controlSize(.large)
                    .accessibilityValue(section.label)
                    .sheet(isPresented: $listening) { RecordingReview(section: section, path: recording) }
            }
            rows(missed)
            if !correct.isEmpty {
                if !missed.isEmpty { Divider() }
                DisclosureGroup {
                    VStack(alignment: .leading, spacing: 12) { rows(correct) }.padding(.top, 12)
                } label: { Text("Correct answers: \(correct.count)").multilineTextAlignment(.leading) }
            }
        }.card()
    }

    private var title: String {
        let answers = "\(section.label) · \(section.score)/\(section.total)"
        guard let points = section.points, let max = section.max_points else { return answers }
        return answers + " · " + String(localized: "\(Points.text(points)) of \(Points.text(max)) points")
    }

    private func rows(_ answers: [Answer]) -> some View {
        ForEach(Array(answers.enumerated()), id: \.offset) { index, answer in
            if index > 0 { Divider() }
            VStack(alignment: .leading, spacing: 4) {
                Text(answer.prompt).font(.headline)
                Label(answer.selected.map { String(localized: "Your answer: \($0)") } ?? String(localized: "Not answered"), systemImage: answer.outcome.symbol)
                    .foregroundStyle(answer.outcome.color)
                if !answer.passed { Text("Correct answer: \(answer.correct)") }
                if answer.passed && answer.repeated == true { Text("Earlier mistake, now correct").font(.subheadline.weight(.medium)).foregroundStyle(Color.brandText) }
                Text(answer.explanation).foregroundStyle(Color.studySecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
        }
    }
}

/// The text of a part over its answers. Closing it returns to the same mistake.
private struct SourceText: View {
    @Environment(\.dismiss) private var dismiss
    let section: SectionResult

    var body: some View {
        NavigationStack {
            ReadingPassage(part: section.source, title: section.label, credit: section.credit)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } } }
        }
    }
}

private extension Answer.Outcome {
    var symbol: String {
        switch self {
        case .correct: "checkmark.circle"
        case .wrong: "xmark.circle"
        case .unanswered: "circle.dashed"
        }
    }
    var color: Color {
        switch self {
        case .correct: .brandText
        case .wrong: .studyError
        case .unanswered: .studyWarning
        }
    }
}

enum Points {
    /// Points of a part can be halves: 17.5 of 25.
    static func text(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0...1))) }

    /// What the pass mark still needs from Schreiben.
    static func verdict(pass: Double, needed: Double, of writing: Double, letterSubmitted: Bool) -> String {
        let pass = text(pass)
        if needed <= 0 { return String(localized: "You have reached the pass mark of \(pass) points even without Schreiben.") }
        if !letterSubmitted { return String(localized: "The letter was not submitted, so the pass mark of \(pass) points is not reached.") }
        if needed > writing { return String(localized: "The pass mark is \(pass) points. Even full points in Schreiben would not reach it.") }
        return String(localized: "The pass mark is \(pass) points. Schreiben needs at least \(text(needed)) of \(text(writing)).")
    }
}

/// Points of the written exam by the telc scheme. Until the feedback estimates those of the letter, the pass mark is shown as what Schreiben still needs.
/// A mock can end without a letter: then nothing is left to add, and only the key-scored points decide.
struct WrittenScoreView: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let score: WrittenScore
    let letterSubmitted: Bool
    let review: Review?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Written exam").font(.title2.bold())
            ForEach(Array(score.subtests.enumerated()), id: \.offset) { _, subtest in
                row(subtest.label, String(localized: "\(Points.text(subtest.points)) of \(Points.text(subtest.max_points)) points"))
            }
            row("Schreiben", review?.score.map { String(localized: "about \(Points.text($0.points)) of \(Points.text($0.max_points)) points") } ?? (letterSubmitted ? String(localized: "not scored, up to \(Points.text(score.writing_max_points))") : String(localized: "not submitted")))
            Divider()
            row(String(localized: "Scored by key"), String(localized: "\(Points.text(score.points)) of \(Points.text(score.max_points)) points")).bold()
            if let letter = review?.score {
                let total = score.points + letter.points
                row(String(localized: "Estimated total"), String(localized: "\(Points.text(total)) of \(Points.text(score.max_points + letter.max_points)) points")).bold()
                Text(total >= score.pass_points ? "That reaches the pass mark of \(Points.text(score.pass_points)) points."
                     : "The pass mark is \(Points.text(score.pass_points)) points, so \(Points.text(score.pass_points - total)) are missing.").padding(.top, 4)
            } else {
                Text(Points.verdict(pass: score.pass_points, needed: score.writing_needed, of: score.writing_max_points, letterSubmitted: letterSubmitted)).padding(.top, 4)
            }
            Text(note).font(.footnote).foregroundStyle(Color.studySecondary)
        }
        .padding(UstamiDesign.spacing)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary, in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
        .accessibilityElement(children: .combine)
    }

    private var note: LocalizedStringKey {
        if review?.score != nil { return "Points follow the telc scheme, and those of the letter are estimated by the app. Sprechen is not in the app yet." }
        // Feedback from before the grades stays without points.
        return letterSubmitted && review == nil ? "Points follow the telc scheme. Feedback on the letter also estimates its points. Sprechen is not in the app yet."
            : "Points follow the telc scheme. Sprechen is not in the app yet."
    }

    @ViewBuilder private func row(_ label: String, _ value: String) -> some View {
        if textSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: label)
                Text(verbatim: value).monospacedDigit()
            }
        } else {
            HStack(alignment: .firstTextBaseline) {
                Text(verbatim: label)
                Spacer()
                Text(verbatim: value).monospacedDigit()
            }
        }
    }
}

/// The criteria of the exam with their grades and what each grade is based on.
private struct LetterScoreView: View {
    let score: Review.Score

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text("Estimated points").font(.subheadline).foregroundStyle(Color.studySecondary)
                Text("\(Points.text(score.points)) of \(Points.text(score.max_points)) points").font(.title2.bold().monospacedDigit())
            }.accessibilityElement(children: .combine)
            ForEach(score.criteria) { criterion in
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(criterion.label).font(.headline)
                        Spacer(minLength: 12)
                        Text(verbatim: "\(criterion.grade) · \(Points.text(criterion.points))/\(Points.text(criterion.max_points))").monospacedDigit()
                    }
                    if let reason = criterion.reason { Text(reason) }
                    if let quote = criterion.quote { Text(verbatim: "“\(quote)”").italic().foregroundStyle(Color.studySecondary) }
                }.accessibilityElement(children: .combine)
            }
            Text("Estimated by the app with the criteria of the exam. At telc two raters decide.").font(.footnote).foregroundStyle(Color.studySecondary)
        }.card()
    }
}

struct ReviewView: View {
    @Environment(\.horizontalSizeClass) private var size
    @Environment(\.dynamicTypeSize) private var textSize
    let review: Review

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Feedback").font(.title2.bold()).accessibilityAddTraits(.isHeader)
            Text(review.summary).textSelection(.enabled)
            if let score = review.score { LetterScoreView(score: score) }
            // On iPad the task points and the mistakes sit side by side.
            if size == .regular && !textSize.isAccessibilitySize {
                HStack(alignment: .top, spacing: 32) {
                    VStack(alignment: .leading, spacing: 12) { focus; points }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack(alignment: .leading, spacing: 12) { errors }.frame(maxWidth: .infinity, alignment: .leading)
                }
            } else {
                focus
                points
                errors
            }
            Text("This feedback was written by AI. It is a study hint, not an exam grade.").font(.footnote).foregroundStyle(Color.studySecondary)
        }
    }

    @ViewBuilder private var focus: some View {
        if let focus = review.focus {
            VStack(alignment: .leading, spacing: 4) {
                Label(status(focus), systemImage: focus.status == "correct" ? "checkmark.circle" : focus.status == "repeated" ? "arrow.uturn.left.circle" : "questionmark.circle")
                    .font(.headline)
                if let quote = focus.quote { Text(verbatim: "“\(quote)”").italic() }
                Text(focus.comment)
            }.card()
        }
    }

    @ViewBuilder private var points: some View {
        if !review.points.isEmpty {
            Text("Task points").font(.headline)
            ForEach(Array(review.points.enumerated()), id: \.offset) { _, point in
                let unconfirmed = point.status == "unconfirmed"
                Label {
                    VStack(alignment: .leading) {
                        Text(point.point)
                        if unconfirmed { Text("The AI found no exact quote. Check this point again.").font(.footnote).foregroundStyle(Color.studySecondary) }
                    }
                } icon: { Image(systemName: point.covered ? "checkmark.circle" : unconfirmed ? "questionmark.circle" : "xmark.circle") }
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(point.point) \(point.covered ? String(localized: "Covered") : unconfirmed ? String(localized: "Could not be confirmed, check this point again") : String(localized: "Not covered"))")
            }
        }
    }

    @ViewBuilder private var errors: some View {
        if !review.errors.isEmpty {
            Text("What to fix").font(.headline)
            ForEach(Array(review.errors.enumerated()), id: \.offset) { _, error in
                VStack(alignment: .leading, spacing: 4) {
                    if let label = error.label { Text(label).font(.footnote).foregroundStyle(Color.studySecondary) }
                    Text(error.quote).strikethrough().accessibilityLabel("Before: \(error.quote)")
                    Text(error.correction).bold().accessibilityLabel("After: \(error.correction)")
                    Text(error.explanation).foregroundStyle(Color.studySecondary)
                }.textSelection(.enabled)
            }
        }
    }

    private func status(_ focus: Review.Focus) -> String {
        switch focus.status {
        case "correct": String(localized: "\(focus.label): you got it right")
        case "repeated": String(localized: "\(focus.label): the mistake came back")
        default: String(localized: "\(focus.label): this letter does not show it")
        }
    }
}

extension View {
    /// Deletion cannot be undone, so it is always confirmed.
    func deleteAttemptDialog(isPresented: Binding<Bool>, delete: @escaping () -> Void) -> some View {
        confirmationDialog("Delete this attempt?", isPresented: isPresented, titleVisibility: .visible) {
            Button("Delete", role: .destructive, action: delete)
        } message: {
            Text("Its answers, letter and feedback will be deleted from the server and this device. This cannot be undone.")
        }
    }
}

/// Explicit consent before the first upload. It can be withdrawn in Settings.
enum AiConsent {
    static let key = "aiConsent"
    /// Phrases also go to another company, so they have a consent of their own.
    static let phrasesKey = "phraseConsent"
    static let phrases = String(localized: "Your words and phrases will go to OpenAI, which writes the cards. The German texts of the cards will go to Google, which reads them aloud. The app does not add your name or contacts, so do not enter personal data. You can withdraw your consent in Settings.")
    static let letter = String(localized: "Your letter and its task will go to OpenAI for feedback. The app does not add your name or contacts, but the text is sent in full, so do not include real personal data. You can withdraw your consent in Settings.")
    static let photo = String(localized: "The selected photos will go to OpenAI to recognise the text. The Ustami server does not store them. Make sure only the letter is visible. You can withdraw your consent in Settings.")
}
