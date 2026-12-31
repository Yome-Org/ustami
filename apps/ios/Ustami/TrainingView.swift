import SwiftUI

/// Short practice: one question at a time, and every answer is explained at once. The first answer counts.
struct TrainingView: View {
    @Environment(Store.self) private var store
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var leaving = false
    /// The answered question whose explanation is on screen.
    @State private var explained: String?
    @State private var response: String?
    let attempt: Attempt
    let exercises: [Exercise]

    private var current: Exercise? {
        exercises.first { $0.id == explained } ?? exercises.first { store.submission.texts[$0.id] == nil }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    TrainingProgress(done: exercises.count { store.submission.texts[$0.id] != nil }, total: exercises.count)
                    if let current {
                        ExerciseView(exercise: current, answered: store.submission.texts[current.id], response: $response).id(current.id)
                        if explained != nil, let text = store.submission.texts[current.id] {
                            AnswerExplanation(exercise: current, passed: current.accepts(text)).transition(.move(edge: .bottom).combined(with: .opacity))
                        }
                    } else {
                        Text("All questions are answered.").font(.headline)
                    }
                }
                .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .haptics(trigger: explained) { _, id in
                guard let exercise = exercises.first(where: { $0.id == id }), let text = store.submission.texts[exercise.id] else { return nil }
                return exercise.accepts(text) ? .success : .error
            }
            .background { Color.page.ignoresSafeArea() }
            .errorBanner()
            .safeAreaInset(edge: .bottom, spacing: 0) {
                action.frame(maxWidth: 640).padding(.horizontal, 20).padding(.vertical, 8).frame(maxWidth: .infinity).background(.regularMaterial)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { AttemptToolbar(attempt: attempt, leaving: $leaving) }
        }
    }

    @ViewBuilder private var action: some View {
        let last = !exercises.contains { store.submission.texts[$0.id] == nil }
        if explained == nil, let current {
            Button { check(current) } label: { Text("Check").frame(maxWidth: .infinity) }
                .mainButton().disabled(response == nil || store.busy)
        } else if last {
            Button { Task { await store.submit() } } label: { Text("See the result").frame(maxWidth: .infinity) }
                .mainButton().disabled(store.busy)
        } else {
            Button { explained = nil; response = nil } label: { Text("Continue").frame(maxWidth: .infinity) }.mainButton()
        }
    }

    private func check(_ exercise: Exercise) {
        guard let response else { return }
        withAnimation(reduceMotion ? nil : .snappy) {
            store.submission.texts[exercise.id] = response
            explained = exercise.id
        }
        store.persist()
        let passed = exercise.accepts(response)
        AccessibilityNotification.Announcement(passed ? String(localized: "Correct") : String(localized: "Correct answer: \(exercise.solution)")).post()
    }
}

private struct TrainingProgress: View {
    let done: Int
    let total: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Answered: \(done) of \(total)").font(.footnote.monospacedDigit()).foregroundStyle(Color.studySecondary)
            ProgressView(value: Double(done), total: Double(max(total, 1))).tint(.brandText).accessibilityHidden(true)
        }
    }
}

/// What was right and why. The symbol and the words tell it, not only the colour.
struct AnswerExplanation: View {
    let exercise: Exercise
    let passed: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(passed ? "Correct" : "Not quite", systemImage: passed ? "checkmark.circle.fill" : "xmark.circle.fill")
                .font(.headline).foregroundStyle(passed ? Color.brandText : .studyError)
            Text(exercise.solution).font(.body.weight(.semibold)).environment(\.locale, Locale(identifier: "de"))
            if let note = exercise.note { Text(note).font(.subheadline.weight(.medium)) }
            Text(exercise.explanation).font(.subheadline).foregroundStyle(Color.studySecondary)
        }
        .card()
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("answer-explanation")
    }
}

/// One question in any of the four formats. `response` is the text the server checks, or nil while the answer is incomplete.
struct ExerciseView: View {
    let exercise: Exercise
    let answered: String?
    @Binding var response: String?

    var body: some View {
        // A wrong answer must not keep the colour of a right one next to its explanation.
        let failed = answered.map { !exercise.accepts($0) } ?? false
        VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 4) {
                Text(verbatim: [exercise.section, exercise.level].compactMap(\.self).joined(separator: " · ")).font(.footnote).foregroundStyle(Color.studySecondary)
                Text(task).font(.headline).accessibilityAddTraits(.isHeader)
            }
            if let context = exercise.context { Text(context).foregroundStyle(Color.studySecondary) }
            switch exercise.format {
            case "input": TypedAnswer(exercise: exercise, answered: answered, response: $response)
            case "fix": CorrectedAnswer(exercise: exercise, answered: answered != nil, response: $response)
            case "order": OrderedAnswer(exercise: exercise, answered: answered != nil, failed: failed, response: $response)
            default: ChosenAnswer(exercise: exercise, answered: answered, response: $response)
            }
        }
        // Disabling would fade the answer the explanation is about.
        .allowsHitTesting(answered == nil)
    }

    private var task: LocalizedStringKey {
        switch exercise.format {
        case "input": "Type the missing word"
        case "fix": "One word is wrong. Tap it and choose a better one"
        case "order": "Tap the parts in the right order"
        default: "Choose what fits"
        }
    }
}

private struct ChosenAnswer: View {
    let exercise: Exercise
    let answered: String?
    @Binding var response: String?

    var body: some View {
        Text(exercise.prompt).font(.title3)
        VStack(spacing: 10) {
            ForEach(exercise.options, id: \.self) { option in
                let chosen = (answered ?? response) == option
                let right = answered != nil && exercise.accepts(option)
                Button { response = option } label: {
                    Label(option, systemImage: right ? "checkmark.circle.fill" : chosen ? answered == nil ? "largecircle.fill.circle" : "xmark.circle.fill" : "circle")
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).multilineTextAlignment(.leading)
                        .foregroundStyle(right || chosen && answered == nil ? Color.brandText : chosen ? .studyError : .primary)
                }
                .buttonStyle(.bordered).tint(right || chosen && answered == nil ? .brandText : chosen ? .studyError : .secondary).accessibilityAddTraits(chosen ? .isSelected : [])
            }
        }
        .haptics(trigger: response) { _, new in new == nil ? nil : .selection }
    }
}

struct TypedAnswer: View {
    let exercise: Exercise
    let answered: String?
    @Binding var response: String?
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        Text(exercise.prompt).font(.title3)
        VStack(alignment: .leading, spacing: 6) {
            TextField("Your answer", text: typed)
                // Keyboard suggestions would give the answer away.
                .autocorrectionDisabled().textInputAutocapitalization(.never)
                .focused($focused)
                .font(.title3).padding(12)
                .background(Color.card, in: RoundedRectangle(cornerRadius: 10))
                .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(focused ? Color.brandText : Color(.separator)))
            if let hint = exercise.hint { Text("Base form: \(hint)").font(.footnote).foregroundStyle(Color.studySecondary) }
        }
        .onAppear { focused = true }
        // The keyboard makes room for the explanation.
        .onChange(of: answered) { focused = false }
        .disabled(answered != nil)
    }

    /// The server takes up to 500 UTF-16 units. A longer answer could not be changed after Check and would block the round.
    nonisolated static func fitting(_ value: String) -> String {
        var short = String(value.prefix(500))
        while short.utf16.count > 500 { short.removeLast() }
        return short
    }

    /// The field shows exactly what is checked: a letter that arrives after Check changes nothing.
    private var typed: Binding<String> {
        Binding { answered ?? text } set: { value in
            guard answered == nil else { return }
            let value = Self.fitting(value)
            text = value
            response = value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : value
        }
    }
}

private struct CorrectedAnswer: View {
    let exercise: Exercise
    let answered: Bool
    @Binding var response: String?
    @State private var word: Int?
    @State private var replacement: String?

    var body: some View {
        let words = Self.words(exercise.prompt)
        let solution = Self.words(exercise.solution)
        // After the answer the right word takes the place of the wrong one, whatever the learner chose.
        let mistake = answered ? zip(words, solution).enumerated().first { $1.0 != $1.1 }?.offset : nil
        FlowLayout {
            ForEach(words.indices, id: \.self) { index in
                PartButton(text: words[index], correction: index == mistake ? solution[index] : nil, chosen: word == index || index == mistake,
                           wrong: answered && index != mistake, answered: answered) { word = index; update(words) }
            }
        }
        .haptics(trigger: word) { _, _ in .selection }
        Text("Replace it with").font(.subheadline).foregroundStyle(Color.studySecondary)
        FlowLayout {
            ForEach(exercise.options, id: \.self) { option in
                let right = mistake.map { Exercise.normalized(solution[$0]) == Exercise.normalized(option) } ?? false
                PartButton(text: option, chosen: replacement == option || right, wrong: answered && !right, answered: answered) { replacement = option; update(words) }
            }
        }
        .haptics(trigger: replacement) { _, _ in .selection }
    }

    private static func words(_ text: String) -> [String] { text.split(separator: " ").map(String.init) }

    private func update(_ words: [String]) {
        guard let word, let replacement else { return }
        response = words.indices.map { $0 == word ? replacement : words[$0] }.joined(separator: " ")
    }
}

private struct OrderedAnswer: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var parts
    let exercise: Exercise
    let answered: Bool
    let failed: Bool
    @Binding var response: String?
    /// Positions in `options`: two parts may have the same text.
    @State private var placed: [Int] = []

    var body: some View {
        FlowLayout {
            Text(exercise.prompt).font(.title3).frame(minHeight: 44)
            ForEach(placed, id: \.self) { index in
                PartButton(text: exercise.options[index], chosen: !failed, answered: answered) { place(placed.filter { $0 != index }) }
                    .matchedGeometryEffect(id: index, in: parts)
            }
            let ending = exercise.ending ?? ""
            // An ellipsis already ends with a full stop.
            let rest = placed.count == exercise.options.count ? ending : ending == "." ? "…" : "…" + ending
            if !rest.isEmpty { Text(rest).font(.title3).frame(minHeight: 44) }
        }
        .haptics(trigger: placed) { _, _ in .selection }
        if placed.count < exercise.options.count {
            Divider()
            FlowLayout {
                ForEach(exercise.options.indices.filter { !placed.contains($0) }, id: \.self) { index in
                    PartButton(text: exercise.options[index], chosen: false, answered: answered) { place(placed + [index]) }
                        .matchedGeometryEffect(id: index, in: parts)
                }
            }
        }
    }

    /// The part flies to its new place.
    private func place(_ next: [Int]) {
        withAnimation(reduceMotion ? nil : .snappy(duration: 0.25)) { placed = next }
        response = next.count == exercise.options.count ? next.map { exercise.options[$0] }.joined(separator: " ") : nil
    }
}

private struct PartButton: View {
    let text: String
    /// The right word for this place, shown next to the wrong one.
    var correction: String?
    let chosen: Bool
    var wrong = false
    let answered: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            if let correction {
                HStack(spacing: 6) {
                    Text(text).strikethrough().foregroundStyle(Color.studySecondary)
                    Text(correction)
                }
            } else { Text(text) }
        }.buttonStyle(PartStyle(chosen: chosen, wrong: wrong, raised: !answered)).accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

/// Only a word that can be tapped has a shadow. It sinks under the finger.
private struct PartStyle: ButtonStyle {
    let chosen: Bool
    let wrong: Bool
    let raised: Bool

    func makeBody(configuration: Configuration) -> some View {
        let accent = wrong ? Color.studyError : .brandText
        let shape = RoundedRectangle(cornerRadius: 10)
        let lifted = raised && !configuration.isPressed
        configuration.label.font(.title3).padding(.horizontal, 12).padding(.vertical, 8).frame(minWidth: 44, minHeight: 44)
            .foregroundStyle(chosen ? accent : .primary)
            .background { shape.fill(chosen ? wrong ? accent.opacity(0.12) : .noticeBackground : .card).shadow(color: .black.opacity(lifted ? 0.16 : 0), radius: 1.5, y: 1.5) }
            .overlay(shape.strokeBorder(chosen ? accent : Color(.separator)))
            .contentShape(Rectangle())
            .offset(y: raised && configuration.isPressed ? 1.5 : 0)
    }
}

/// Words that wrap like a line of text.
struct FlowLayout: Layout {
    var spacing = 8.0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let placed = places(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: placed.map(\.maxX).max() ?? 0, height: placed.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, places(subviews, width: bounds.width)) {
            view.place(at: CGPoint(x: bounds.minX + place.minX, y: bounds.minY + place.minY), proposal: ProposedViewSize(place.size))
        }
    }

    private func places(_ subviews: Subviews, width: Double) -> [CGRect] {
        var x = 0.0, y = 0.0, height = 0.0
        return subviews.map { view in
            // A long part wraps inside its button instead of leaving the screen.
            let size = view.sizeThatFits(ProposedViewSize(width: width.isFinite ? width : nil, height: nil))
            if x > 0, x + size.width > width { x = 0; y += height + spacing; height = 0 }
            defer { x += size.width + spacing; height = max(height, size.height) }
            return CGRect(origin: CGPoint(x: x, y: y), size: size)
        }
    }
}

/// A round of new questions that waits for the learner's level.
struct WaitingPractice: Identifiable {
    let id = UUID()
    let parent: String?
    let skill: String?
}

/// Where to start. The app asks before the first practice, and Settings offers it again.
struct LevelSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let first: Bool
    let choose: (String) -> Void

    var body: some View {
        let levels = store.exam?.levels ?? []
        NavigationStack {
            List {
                Section {
                    ForEach(levels, id: \.self) { level in
                        option(level) {
                            Text(verbatim: level).font(.headline)
                            Text(about(level)).font(.subheadline).foregroundStyle(Color.studySecondary)
                        }
                    }
                } header: {
                    Text(first ? "This question comes only once. After that the app adapts each skill to your answers."
                        : "All skills start from this level again. After that the app adapts each of them to your answers.")
                        .font(.subheadline).foregroundStyle(Color.studySecondary).textCase(nil).padding(.bottom, 8)
                }
                if first, let lowest = levels.first {
                    Section {
                        option(lowest) {
                            Text("I don't know").font(.headline)
                            Text("We start with \(lowest), and right answers take you higher").font(.subheadline).foregroundStyle(Color.studySecondary)
                        }
                    }
                }
            }
            .navigationTitle(first ? "Your level of German" : "Start from another level").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
        }
        .presentationDragIndicator(.visible)
    }

    private func option(_ level: String, @ViewBuilder text: () -> some View) -> some View {
        Button { choose(level); dismiss() } label: {
            VStack(alignment: .leading, spacing: 2, content: text).frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }

    private func about(_ level: String) -> LocalizedStringKey {
        switch level {
        case "A1": "First words and very simple sentences"
        case "A2": "Everyday topics in simple sentences"
        case "B1": "Conversations on familiar topics, the level of the exam"
        case "B2": "Longer texts and discussions"
        case "C1": "Almost everything, demanding texts too"
        default: "Practically everything, without effort"
        }
    }
}
