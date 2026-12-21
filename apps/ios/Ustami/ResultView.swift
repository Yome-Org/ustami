import SwiftUI

struct ResultView: View {
    @Environment(Store.self) private var store
    @AppStorage(AiConsent.key) private var consent = false
    @State private var asking = false
    let attempt: Attempt
    let result: ExamResult

    /// Письмо, с которого продолжается цикл: само письмо или то, после которого была тренировка.
    private var source: String? { attempt.writing != nil ? attempt.id : attempt.parent }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(result.sections.isEmpty ? "Письмо сдано" : "Результат").font(.largeTitle.bold())
            if result.overdue == true { Text("Сдано после окончания времени").foregroundStyle(.orange) }
            ForEach(Array(result.sections.enumerated()), id: \.offset) { _, section in
                DisclosureGroup("\(section.label) · \(section.score)/\(section.total)") {
                    ForEach(Array(section.answers.enumerated()), id: \.offset) { _, answer in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(answer.prompt).font(.headline)
                            Label("Твой ответ: \(answer.selected ?? "нет")", systemImage: answer.passed ? "checkmark.circle" : "xmark.circle")
                                .foregroundStyle(answer.passed ? .green : .red)
                            if !answer.passed { Text("Правильно: \(answer.correct)") }
                            Text(answer.explanation).foregroundStyle(.secondary)
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 6)
                    }
                }
            }
            if let writing = attempt.writing { letter(writing) }
            if source != nil {
                let next = Button("Написать новое письмо") { Task { await store.start("schreiben", parent: source) } }
                // Пока разбора нет, главное действие на экране — получить его.
                if attempt.writing != nil && attempt.review == nil { next.buttonStyle(.bordered) } else { next.mainButton() }
                Text("Писем может быть сколько угодно. Следующая тема будет другой.").font(.footnote).foregroundStyle(.secondary)
            }
        }
        .disabled(store.busy)
        .task(id: attempt.id) { await store.markViewed(attempt.id) }
        .alert("Отправить письмо в OpenAI?", isPresented: $asking) {
            Button("Отправить") { consent = true; Task { await store.review() } }
            Button("Не отправлять", role: .cancel) {}
        } message: { Text(AiConsent.letter) }
    }

    @ViewBuilder private func letter(_ writing: Letter) -> some View {
        DisclosureGroup("Твоё письмо") {
            VStack(alignment: .leading, spacing: 12) {
                if let prompt = writing.prompt { TaskText(prompt: prompt, points: writing.points).foregroundStyle(.secondary) }
                Text(writing.letter).textSelection(.enabled)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }
        if let review = attempt.review {
            ReviewView(review: review)
            Button(attempt.skill.map { "Потренировать: \($0.label)" } ?? "Короткая тренировка") {
                Task { await store.start("drill", parent: attempt.id) }
            }.buttonStyle(.bordered)
        } else {
            Button("Получить разбор письма") { if consent { Task { await store.review() } } else { asking = true } }.mainButton()
            if store.busy { Text("Разбор обычно занимает до минуты.").font(.footnote).foregroundStyle(.secondary) }
        }
    }
}

struct ReviewView: View {
    let review: Review

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Разбор").font(.title2.bold())
            Text(review.summary).textSelection(.enabled)
            if let focus = review.focus {
                VStack(alignment: .leading, spacing: 4) {
                    Label(status(focus), systemImage: focus.status == "correct" ? "checkmark.circle" : focus.status == "repeated" ? "arrow.uturn.left.circle" : "questionmark.circle")
                        .font(.headline)
                    if let quote = focus.quote { Text("«\(quote)»").italic() }
                    Text(focus.comment)
                }.padding(12).frame(maxWidth: .infinity, alignment: .leading).background(.quaternary, in: RoundedRectangle(cornerRadius: 10))
            }
            if !review.points.isEmpty {
                Text("Пункты задания").font(.headline)
                ForEach(Array(review.points.enumerated()), id: \.offset) { _, point in
                    let unconfirmed = point.status == "unconfirmed"
                    Label {
                        VStack(alignment: .leading) {
                            Text(point.point)
                            if unconfirmed { Text("AI не нашёл точную цитату. Проверь этот пункт ещё раз.").font(.footnote).foregroundStyle(.secondary) }
                        }
                    } icon: { Image(systemName: point.covered ? "checkmark.circle" : unconfirmed ? "questionmark.circle" : "xmark.circle") }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(point.point) \(point.covered ? "Раскрыто" : unconfirmed ? "Не удалось подтвердить, проверь этот пункт ещё раз" : "Не раскрыто")")
                }
            }
            if !review.errors.isEmpty {
                Text("Что исправить").font(.headline)
                ForEach(Array(review.errors.enumerated()), id: \.offset) { _, error in
                    VStack(alignment: .leading, spacing: 4) {
                        if let label = error.label { Text(label).font(.footnote).foregroundStyle(.secondary) }
                        Text(error.quote).strikethrough().accessibilityLabel("Было: \(error.quote)")
                        Text(error.correction).bold().accessibilityLabel("Стало: \(error.correction)")
                        Text(error.explanation).foregroundStyle(.secondary)
                    }.textSelection(.enabled)
                }
            }
            Text("Разбор составил AI. Это учебная подсказка, а не оценка экзамена.").font(.footnote).foregroundStyle(.secondary)
        }
    }

    private func status(_ focus: Review.Focus) -> String {
        switch focus.status {
        case "correct": "\(focus.label): получилось"
        case "repeated": "\(focus.label): ошибка повторилась"
        default: "\(focus.label): в этом письме не проверить"
        }
    }
}

/// Явное согласие до первой отправки. Отозвать его можно на главном экране.
enum AiConsent {
    static let key = "aiConsent"
    static let letter = "Текст письма и задание уйдут в OpenAI, чтобы получить разбор. Приложение не добавляет к нему имя и контакты, но сам текст уходит целиком, поэтому не пиши в нём настоящие личные данные. Согласие можно отозвать на главном экране."
    static let photo = "Фото письма уйдёт в OpenAI, чтобы распознать текст. На сервере Ustami фото не сохраняется. Проверь, что в кадре только письмо. Согласие можно отозвать на главном экране."
}
