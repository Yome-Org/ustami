import SwiftUI

/// A bar in percent. Stripes mark a first estimate and a dashed outline what is not measured yet, so the colour is not the only sign.
struct StudyBar: View {
    /// From 0 to 1, nil when it is not measured.
    let share: Double?
    var estimate = false
    /// A line across the bar, such as the pass mark.
    var mark: Double?
    var height = 8.0

    var body: some View {
        GeometryReader { space in
            if let share {
                ZStack(alignment: .leading) {
                    Capsule().fill(Color(uiColor: .tertiarySystemFill))
                    Capsule().fill(Color.brandText.opacity(estimate ? 0.35 : 1))
                        .overlay { if estimate { Stripes().stroke(Color.brandText.opacity(0.55), lineWidth: 3) } }
                        .clipShape(Capsule())
                        // A little of zero stays visible, otherwise it would look like a bar that did not load.
                        .frame(width: max(height / 2, space.size.width * min(1, share)))
                    if let mark {
                        RoundedRectangle(cornerRadius: 1).fill(.primary).frame(width: 3, height: height + 8).offset(x: space.size.width * mark - 1.5)
                    }
                }
            } else {
                Capsule().strokeBorder(Color.studySecondary.opacity(0.7), style: StrokeStyle(lineWidth: 1, dash: [4, 3]))
            }
        }
        .frame(height: height)
        .accessibilityHidden(true)
    }

    private struct Stripes: Shape {
        func path(in rect: CGRect) -> Path {
            Path { path in
                for x in stride(from: rect.minX - rect.height, to: rect.maxX + rect.height, by: 8) {
                    path.move(to: CGPoint(x: x, y: rect.maxY))
                    path.addLine(to: CGPoint(x: x + rect.height / 2, y: rect.minY))
                }
            }
        }
    }
}

/// A name with its bar. The percentage moves under the name when the text is very large.
struct BarRow: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let title: String
    let percent: Int?
    let estimate: Bool
    var detail: String?
    /// A part stands under its section and is smaller.
    var part = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            if textSize.isAccessibilitySize {
                name
                value
            } else {
                HStack(alignment: .firstTextBaseline) {
                    name
                    Spacer(minLength: 12)
                    value
                }
            }
            StudyBar(share: percent.map { Double($0) / 100 }, estimate: estimate)
            if let detail { Text(detail).font(.footnote).foregroundStyle(Color.studySecondary) }
        }
        .padding(.leading, part ? 16 : 0)
        .contentShape(Rectangle())
    }

    private var name: some View { Text(title).font(part ? .subheadline : .headline).foregroundStyle(Color.primary) }
    @ViewBuilder private var value: some View {
        if let percent {
            Text(verbatim: "\(percent)%").font(part ? .subheadline : .body).monospacedDigit().foregroundStyle(Color.primary)
                .accessibilityLabel(estimate ? Text("\(percent)%, first estimate") : Text(verbatim: "\(percent)%"))
        } else { Text("Not measured yet").font(.footnote).foregroundStyle(Color.studySecondary) }
    }
}

/// How close the learner is to the written exam with a reserve, or how much is still without a result.
struct ReadinessCard: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let progress: ExamProgress
    let ready: ExamProgress.Readiness

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let percent = ready.percent, let points = ready.points, let key = ready.key_points, let letter = ready.writing_points {
                let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading)) : AnyLayout(HStackLayout(alignment: .firstTextBaseline))
                layout {
                    Text("Ready for the written exam").font(.headline)
                    if !textSize.isAccessibilitySize { Spacer(minLength: 12) }
                    Text(verbatim: "\(percent)%").font(.title.bold().monospacedDigit())
                }
                // The exact share, because the rounded one can end before a pass mark that is already reached.
                StudyBar(share: percent < 100 ? min(0.95, Double(points) / Double(ready.full_points)) : 1, estimate: ready.estimate, mark: Double(ready.pass_points) / Double(ready.full_points), height: 12).padding(.vertical, 4)
                if let missing { Text(missing).font(.subheadline) }
                Text("About \(points) points: \(key) in the tasks and \(letter) in the letter. The line is the pass mark of \(ready.pass_points). The bar is full at \(ready.full_points), so that you have a reserve. Sprechen is not included.")
                    .font(.footnote).foregroundStyle(Color.studySecondary)
            } else {
                Text("\(ready.measured) of \(ready.parts) parts measured").font(.title2.bold().monospacedDigit())
                Text("Your readiness appears when every part and the letter have a result.").font(.subheadline).foregroundStyle(Color.studySecondary)
            }
            EstimateNote(progress: progress)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }

    private var missing: LocalizedStringKey? {
        switch ready.missing {
        case nil: nil
        case "letter": "For the last step, write the letter in your next Modelltest too."
        case "feedback": "For the last step, get feedback on the letter of your latest Modelltest."
        case "failed": "For the last step, reach the pass mark in your next Modelltest."
        case "late": "For the last step, finish every section of your next Modelltest in time."
        case "old": "For the last step, take another Modelltest. The latest one is more than six weeks old."
        default: "The last step needs a passed Modelltest with new tasks."
        }
    }
}

/// Explains the stripes while any bar below has them.
private struct EstimateNote: View {
    let progress: ExamProgress

    var body: some View {
        if (progress.sections + [progress.writing].compactMap { $0 }).flatMap(\.parts).contains(where: \.estimate) || progress.skills.contains(where: \.estimate) {
            HStack(spacing: 10) {
                StudyBar(share: 1, estimate: true).frame(width: 36)
                Text("First estimate from a few results").font(.footnote).foregroundStyle(Color.studySecondary)
            }
        }
    }
}

/// The estimated points without the letter, for an exam without readiness and for a server from before it.
struct PointsCard: View {
    let progress: ExamProgress

    var body: some View {
        let parts = progress.sections.flatMap(\.parts)
        VStack(alignment: .leading, spacing: 10) {
            if let points = progress.points {
                Text("\(Points.text(points.points)) of \(Points.text(points.max_points)) points").font(.title2.bold().monospacedDigit())
                // The bar covers the whole written exam, so its end is out of reach without the letter.
                let whole = points.max_points + points.writing_max_points
                StudyBar(share: points.points / whole, estimate: points.estimate, mark: points.pass_points / whole, height: 12).padding(.vertical, 4)
                Text(Points.verdict(pass: points.pass_points, needed: points.writing_needed, of: points.writing_max_points, letterSubmitted: true)).font(.subheadline)
                Text("Estimated from your latest results, without the letter. Sprechen is not included.").font(.footnote).foregroundStyle(Color.studySecondary)
            } else {
                Text("\(parts.count { $0.percent != nil }) of \(parts.count) parts measured").font(.title2.bold().monospacedDigit())
                Text("When every part has a result, you will see how many points that makes.").font(.subheadline).foregroundStyle(Color.studySecondary)
            }
            EstimateNote(progress: progress)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

/// The results behind the bar of a section or of one part, and practice of exactly that.
struct ResultsSheet: View {
    struct Bar: Identifiable {
        let exam: String
        let id: String
        let label: String
        let parts: [ExamProgress.PartBar]
        /// The parts are the criteria of the letter, and practice starts a new one.
        var letters = false
    }
    @Environment(\.dismiss) private var dismiss
    let bar: Bar
    let practise: () -> Void

    var body: some View {
        NavigationStack {
            List {
                ForEach(bar.parts) { part in
                    Section {
                        if part.results.isEmpty { Text("Not measured yet").foregroundStyle(Color.studySecondary) }
                        ForEach(part.results, id: \.attempt) { result in
                            LabeledContent {
                                Text(verbatim: "\(result.score)/\(result.total)").monospacedDigit()
                            } label: {
                                Text(formatted(result.submitted_at))
                                if result.mock { Text("Modelltest, counts twice") }
                            }
                        }
                    } header: { if bar.parts.count > 1 { Text(part.label) } }
                }
                Section {} footer: {
                    Text(bar.letters ? "A bar shows the last three letters with points. Only the first letter on a task counts." : "A bar shows the last three results with new tasks. Familiar tasks do not count.")
                        .foregroundStyle(Color.studySecondary)
                }
            }
            .navigationTitle(bar.label).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } } }
            .safeAreaInset(edge: .bottom) {
                Button { practise(); dismiss() } label: { Text("Practise").frame(maxWidth: .infinity) }.mainButton().padding(16)
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}
