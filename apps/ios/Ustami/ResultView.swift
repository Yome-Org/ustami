import SwiftUI

struct ResultView: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false
    @State private var asking = false
    @State private var deleting = false
    let attempt: Attempt
    let result: ExamResult

    /// The letter the cycle continues from: this letter or the one before the drill.
    private var source: String? { attempt.writing != nil ? attempt.id : attempt.parent }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(result.sections.isEmpty ? "Letter submitted" : "Result").font(.largeTitle.bold())
            if result.overdue == true { Text("Submitted after the time ran out").foregroundStyle(.orange) }
            ForEach(Array(result.sections.enumerated()), id: \.offset) { _, section in
                DisclosureGroup("\(section.label) · \(section.score)/\(section.total)") {
                    ForEach(Array(section.answers.enumerated()), id: \.offset) { _, answer in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(answer.prompt).font(.headline)
                            Label("Your answer: \(answer.selected ?? String(localized: "none"))", systemImage: answer.passed ? "checkmark.circle" : "xmark.circle")
                                .foregroundStyle(answer.passed ? .green : .red)
                            if !answer.passed { Text("Correct answer: \(answer.correct)") }
                            Text(answer.explanation).foregroundStyle(.secondary)
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 6)
                    }
                }
            }
            if let writing = attempt.writing { letter(writing) }
            if source != nil {
                let next = Button("Write a new letter") { Task { await store.start("schreiben", parent: source) } }
                // Until there is feedback, getting it is the main action on the screen.
                if attempt.writing != nil && attempt.review == nil { next.buttonStyle(.bordered) } else { next.mainButton() }
                Text("You can write as many letters as you like. The next topic will be different.").font(.footnote).foregroundStyle(.secondary)
            }
            Divider()
            Button("Delete this attempt", systemImage: "trash", role: .destructive) { deleting = true }.font(.footnote)
        }
        .disabled(store.busy)
        .deleteAttemptDialog(isPresented: $deleting) { Task { await store.delete(attempt.id) } }
        .task(id: attempt.id) { await store.markViewed(attempt.id) }
        .alert("Send the letter to OpenAI?", isPresented: $asking) {
            Button("Send") { consent = true; Task { await store.review() } }
            Button("Don't send", role: .cancel) {}
        } message: { Text(AiConsent.letter) }
    }

    @ViewBuilder private func letter(_ writing: Letter) -> some View {
        DisclosureGroup("Your letter") {
            VStack(alignment: .leading, spacing: 12) {
                if let prompt = writing.prompt { TaskText(prompt: prompt, points: writing.points).foregroundStyle(.secondary) }
                Text(writing.letter).textSelection(.enabled)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        if let review = attempt.review {
            ReviewView(review: review)
            Button(attempt.skill.map { String(localized: "Practise: \($0.label)") } ?? String(localized: "Short practice")) {
                Task { await store.start("drill", parent: attempt.id) }
            }.buttonStyle(.bordered)
        } else {
            Button("Get feedback on the letter") { if consent { Task { await store.review() } } else { asking = true } }.mainButton()
            if store.busy { Text("Feedback usually takes up to a minute.").font(.footnote).foregroundStyle(.secondary) }
        }
    }
}

struct ReviewView: View {
    @Environment(\.horizontalSizeClass) private var size
    let review: Review

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Feedback").font(.title2.bold())
            Text(review.summary).textSelection(.enabled)
            // On iPad the task points and the mistakes sit side by side.
            if size == .regular {
                HStack(alignment: .top, spacing: 32) {
                    VStack(alignment: .leading, spacing: 12) { focus; points }.frame(maxWidth: .infinity, alignment: .leading)
                    VStack(alignment: .leading, spacing: 12) { errors }.frame(maxWidth: .infinity, alignment: .leading)
                }
            } else {
                focus
                points
                errors
            }
            Text("This feedback was written by AI. It is a study hint, not an exam grade.").font(.footnote).foregroundStyle(.secondary)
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
                        if unconfirmed { Text("The AI found no exact quote. Check this point again.").font(.footnote).foregroundStyle(.secondary) }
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
                    if let label = error.label { Text(label).font(.footnote).foregroundStyle(.secondary) }
                    Text(error.quote).strikethrough().accessibilityLabel("Before: \(error.quote)")
                    Text(error.correction).bold().accessibilityLabel("After: \(error.correction)")
                    Text(error.explanation).foregroundStyle(.secondary)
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
    static let letter = String(localized: "Your letter and its task will go to OpenAI for feedback. The app does not add your name or contacts, but the text is sent in full, so do not include real personal data. You can withdraw your consent in Settings.")
    static let photo = String(localized: "The photo of your letter will go to OpenAI to recognise the text. The Ustami server does not store it. Make sure only the letter is in the picture. You can withdraw your consent in Settings.")
}
