import SwiftUI

extension Part {
    var isSprachbausteine: Bool {
        items.first?.id.hasPrefix("sprachbausteine-") == true || label.hasPrefix("Sprachbausteine ")
    }

    var hasWordBank: Bool {
        items.first?.id.hasPrefix("sprachbausteine-2-") == true || label == "Sprachbausteine 2"
    }
}

struct WordBankSelection {
    private var preferredGap: String?

    func target(in part: Part, answers: [String: Int]) -> Item? {
        let empty = part.items.filter { answers[$0.id] == nil }
        return empty.first { $0.id == preferredGap } ?? empty.first
    }

    mutating func focus(_ item: Item, answers: inout [String: Int]) -> Bool {
        preferredGap = item.id
        return answers.removeValue(forKey: item.id) != nil
    }

    mutating func choose(_ option: Int, in part: Part, answers: inout [String: Int]) -> Bool {
        guard let item = target(in: part, answers: answers), item.options.indices.contains(option),
              !part.items.contains(where: { answers[$0.id] == option }) else { return false }
        answers[item.id] = option
        preferredGap = part.items.drop(while: { $0.id != item.id }).dropFirst().first { answers[$0.id] == nil }?.id
        return true
    }
}

/// Keep the letter as flowing text. Only the gap markers and inserted words are links.
struct GapPassage: View {
    let passage: String
    let items: [Item]
    let answers: [String: Int]
    let activeGap: String?
    let tapGap: (Item) -> Void

    var body: some View {
        Text(letter)
            .lineSpacing(3)
            .textSelection(.enabled)
            .typesettingLanguage(Locale.Language(languageCode: .german))
            .environment(\.openURL, OpenURLAction { url in
                guard url.scheme == "ustami-gap", let index = url.host.flatMap(Int.init),
                      items.indices.contains(index) else { return .discarded }
                tapGap(items[index])
                return .handled
            })
    }

    private var letter: AttributedString {
        var result = AttributedString()
        var end = passage.startIndex
        for match in passage.matches(of: #/\[(\d+)\] ____/#) {
            guard let number = Int(match.1), items.indices.contains(number - 1) else { continue }
            let item = items[number - 1]
            let option = answers[item.id].flatMap { item.options.indices.contains($0) ? item.options[$0] : nil }
            result += AttributedString(String(passage[end..<match.range.lowerBound]))
            var gap = AttributedString(option ?? "[\(number)]\u{00a0}____")
            gap.link = URL(string: "ustami-gap://\(number - 1)")
            gap.foregroundColor = activeGap == item.id ? .brandText : (option == nil ? .studySecondary : .primary)
            if activeGap == item.id { gap.font = .body.bold() }
            if option != nil { gap.underlineStyle = .single }
            result += gap
            end = match.range.upperBound
        }
        result += AttributedString(String(passage[end...]))
        return result
    }
}

struct WordBank: View {
    @Environment(\.dynamicTypeSize) private var textSize
    @ScaledMetric(relativeTo: .body) private var columnWidth = 94.0
    private static let padding = 4.0
    let part: Part
    let answers: [String: Int]
    let activeGap: Item?
    let choose: (Int) -> Void

    /// The longest word fits its button on one line. A narrower one would be broken in the middle without a hyphen.
    static func width(of words: [String], textSize: DynamicTypeSize) -> CGFloat {
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(textSize))
        let font = UIFont.preferredFont(forTextStyle: .body, compatibleWith: traits)
        return (words.map { ($0 as NSString).size(withAttributes: [.font: font]).width }.max() ?? 0).rounded(.up) + 2 * padding
    }

    var body: some View {
        let used = Set(part.items.compactMap { answers[$0.id] })
        let options = part.items.first?.options ?? []
        VStack(alignment: .leading, spacing: 8) {
            if let activeGap, let index = part.items.firstIndex(where: { $0.id == activeGap.id }) {
                Text("Gap \(index + 1)").font(.headline).accessibilityAddTraits(.isHeader)
            } else {
                Text("All questions are answered.").font(.headline).accessibilityAddTraits(.isHeader)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: max(columnWidth, Self.width(of: options, textSize: textSize))), spacing: 8)], spacing: 8) {
                ForEach(options.indices, id: \.self) { index in
                    let isUsed = used.contains(index)
                    Button { choose(index) } label: {
                        Text(options[index])
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, Self.padding)
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .foregroundStyle(isUsed ? Color.studySecondary : Color.brandText)
                            .background(Color.card, in: RoundedRectangle(cornerRadius: 10))
                            .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(Color(.separator)))
                    }
                    .buttonStyle(.plain)
                    .disabled(isUsed || activeGap == nil)
                }
            }
        }
    }
}
