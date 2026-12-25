import NaturalLanguage
import SwiftUI

enum ReadingPrint {
    case headlines, classifieds, plain
}

extension Part {
    var readingPrint: ReadingPrint {
        // Exam items carry the part type. The original snapshots also kept the German part label.
        let itemID = items.first?.id ?? ""
        if itemID.hasPrefix("lesen-1-") || label == "Lesen 1" { return .headlines }
        if itemID.hasPrefix("lesen-3-") || label == "Lesen 3" { return .classifieds }
        return .plain
    }
}

struct ReadingMaterial: View {
    @Environment(\.dynamicTypeSize) private var textSize
    @ScaledMetric(relativeTo: .body) private var cardWidth = 154.0
    let part: Part

    var body: some View {
        if let passage = part.passage {
            if part.readingPrint == .classifieds,
               let ads = ClassifiedAd.parse(passage, options: part.items.first?.options) {
                let column = textSize.isAccessibilitySize ? GridItem.Size.flexible() : .adaptive(minimum: cardWidth)
                LazyVGrid(columns: [GridItem(column, spacing: 12, alignment: .top)], alignment: .leading, spacing: 14) {
                    ForEach(Array(ads.enumerated()), id: \.element.id) { index, ad in
                        ClassifiedCard(ad: ad, design: ClassifiedCard.Design.allCases[index % ClassifiedCard.Design.allCases.count])
                    }
                }
                .typesettingLanguage(Locale.Language(languageCode: .german))
                .textSelection(.enabled)
            } else {
                Text(passage).textSelection(.enabled).lineSpacing(3)
            }
        }
    }
}

struct PrintedHeadline: View {
    let text: String
    let index: Int

    private var font: Font {
        switch index % 6 {
        case 0: .system(.title3).weight(.black)
        case 1: .system(.title3).weight(.bold).italic()
        case 2: .system(.title2, design: .serif).weight(.semibold)
        case 3: .system(.title2).weight(.heavy).width(.condensed)
        case 4: .system(.headline).weight(.bold).width(.condensed)
        default: .system(.title3, design: .serif).weight(.semibold).italic()
        }
    }

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(verbatim: UnicodeScalar(97 + index).map(String.init) ?? "")
                .font(.subheadline.monospaced().weight(.semibold))
                .foregroundStyle(Color.studySecondary)
            Text(text)
                .font(font)
                .tracking(index % 6 == 4 ? 0.65 : 0)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .background(Color.printPaper)
        }
    }
}

struct ClassifiedAd: Identifiable {
    let id: String
    let headline: String
    let details: String

    /// A result has the text without the questions, so there the ads only have to be lettered in order.
    static func parse(_ passage: String, options: [String]?) -> [Self]? {
        let lines = passage.split(whereSeparator: \.isNewline)
        let tokenizer = NLTokenizer(unit: .sentence)
        tokenizer.setLanguage(.german)
        let ads: [Self] = lines.compactMap { line in
            guard let divider = line.range(of: " · ") else { return nil }
            let id = String(line[..<divider.lowerBound])
            let text = String(line[divider.upperBound...]).trimmingCharacters(in: .whitespaces)
            guard !text.isEmpty else { return nil }
            tokenizer.string = text
            let first = tokenizer.tokens(for: text.startIndex..<text.endIndex).first
            let end = first?.upperBound ?? text.endIndex
            return Self(id: id,
                        headline: String(text[..<end]).trimmingCharacters(in: .whitespaces),
                        details: String(text[end...]).trimmingCharacters(in: .whitespaces))
        }
        // A legacy passage or a different format stays readable as a whole.
        let letters = options?.filter { $0 != "Keine Anzeige" } ?? "ABCDEFGHIJKLMNOPQRSTUVWXYZ".prefix(ads.count).map(String.init)
        guard !ads.isEmpty, ads.count == lines.count, ads.map(\.id) == letters else { return nil }
        return ads
    }
}

private struct ClassifiedCard: View {
    enum Design: CaseIterable {
        case reverse, centered, ruled, serif

        var titleFont: Font {
            switch self {
            case .reverse: .system(.headline).weight(.black).width(.condensed)
            case .centered: .system(.title3, design: .serif).weight(.semibold)
            case .ruled: .system(.headline).weight(.heavy)
            case .serif: .system(.headline, design: .serif).weight(.bold).italic()
            }
        }
    }

    let ad: ClassifiedAd
    let design: Design

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(ad.id)
                .font(.caption.monospaced().weight(.bold))
                .foregroundStyle(Color.studySecondary)
            VStack(spacing: 0) {
                Text(ad.headline)
                    .font(design.titleFont)
                    .foregroundStyle(design == .reverse ? Color.printPaper : Color.primary)
                    .multilineTextAlignment(design == .centered ? .center : .leading)
                    .frame(maxWidth: .infinity, alignment: design == .centered ? .center : .leading)
                    .padding(9)
                    .background(design == .reverse ? Color.printInk : .clear)
                if !ad.details.isEmpty {
                    if design == .ruled {
                        Rectangle().fill(Color.printInk).frame(height: 1).padding(.horizontal, 9)
                    }
                    Text(ad.details)
                        .font(.subheadline)
                        .multilineTextAlignment(design == .centered ? .center : .leading)
                        .frame(maxWidth: .infinity, alignment: design == .centered ? .center : .leading)
                        .padding(.horizontal, 9)
                        .padding(.bottom, 9)
                        .padding(.top, design == .reverse || design == .ruled ? 7 : 0)
                }
            }
            .background(Color.printPaper)
            .overlay(Rectangle().strokeBorder(Color.printInk.opacity(design == .centered ? 0.35 : 0.8), lineWidth: 1))
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("lesen-ad-\(ad.id)")
    }
}

private extension Color {
    static let printPaper = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.16, green: 0.16, blue: 0.15, alpha: 1)
        : UIColor(red: 0.96, green: 0.95, blue: 0.92, alpha: 1) })
    static let printInk = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0.92, green: 0.91, blue: 0.87, alpha: 1)
        : UIColor(red: 0.16, green: 0.16, blue: 0.14, alpha: 1) })
}
