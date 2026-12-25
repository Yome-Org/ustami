import SwiftUI

enum UstamiDesign {
    static let spacing = 16.0
    static let radius = 14.0
}

extension Color {
    static let brand = Color(red: 11 / 255, green: 96 / 255, blue: 73 / 255)
    static let brandText = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 150 / 255, green: 216 / 255, blue: 183 / 255, alpha: 1)
        : UIColor(red: 11 / 255, green: 96 / 255, blue: 73 / 255, alpha: 1) })
    static let noticeBackground = Color(UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 22 / 255, green: 76 / 255, blue: 57 / 255, alpha: 1)
        : UIColor(red: 220 / 255, green: 235 / 255, blue: 225 / 255, alpha: 1) })
}

extension Color {
    /// Screens use the grouped system background, cards and fields sit one level above it.
    static let page = Color(UIColor.systemGroupedBackground)
    static let card = Color(UIColor.secondarySystemGroupedBackground)
    static let studySecondary = Color(UIColor { traits in
        if traits.accessibilityContrast == .high { return .label }
        return traits.userInterfaceStyle == .dark
            ? UIColor(red: 188 / 255, green: 188 / 255, blue: 194 / 255, alpha: 1)
            : UIColor(red: 86 / 255, green: 86 / 255, blue: 92 / 255, alpha: 1)
    })
    static let studyError = Color(UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 255 / 255, green: 158 / 255, blue: 159 / 255, alpha: 1)
            : UIColor(red: 159 / 255, green: 30 / 255, blue: 37 / 255, alpha: 1)
    })
    static let studyWarning = Color(UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor(red: 255 / 255, green: 192 / 255, blue: 130 / 255, alpha: 1)
            : UIColor(red: 123 / 255, green: 66 / 255, blue: 14 / 255, alpha: 1)
    })
}

extension View {
    func mainButton() -> some View { buttonStyle(.borderedProminent).tint(.brand).controlSize(.large) }

    /// A surface for one topic on a screen: what to continue, the mock, a section.
    /// `fill` stretches it to the tallest card in its grid row.
    func card(fill: Bool = false) -> some View {
        padding(UstamiDesign.spacing)
            .frame(maxWidth: .infinity, maxHeight: fill ? .infinity : nil, alignment: .topLeading)
            .background(Color.card, in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
    }
}

/// The symbol of an exam section, so sections can be told apart at a glance.
func sectionSymbol(_ mode: String) -> String {
    switch mode {
    case "mock": "timer"
    case "lesen": "book"
    case "sprachbausteine": "puzzlepiece"
    case "schreiben": "pencil.line"
    case "drill": "dumbbell"
    case let id where id.hasPrefix("hoeren"): "headphones"
    default: "square.grid.2x2"
    }
}

/// Plain text with its web addresses turned into links, for credits and licences.
func linked(_ text: String) -> AttributedString {
    var result = AttributedString(text)
    guard let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) else { return result }
    for match in detector.matches(in: text, range: NSRange(text.startIndex..., in: text)) {
        guard let url = match.url, let found = Range(match.range, in: text), let range = Range(found, in: result) else { continue }
        result[range].link = url
    }
    return result
}

/// The source and licence of a passage or recording. Learners rarely need it, so it opens on demand.
struct CreditButton: View {
    let credit: String
    @State private var shown = false

    var body: some View {
        Button { shown = true } label: {
            Image(systemName: "info.circle").imageScale(.large)
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(Rectangle())
        }
            .accessibilityLabel("Source and licence")
            .popover(isPresented: $shown) {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Source and licence").font(.headline)
                    Text(linked(credit)).font(.footnote).textSelection(.enabled)
                }
                .padding()
                .frame(idealWidth: 340)
                .presentationCompactAdaptation(.popover)
            }
    }
}

struct StudyNotice: View {
    let message: String
    var error = false

    var body: some View {
        Label(message, systemImage: error ? "exclamationmark.circle" : "info.circle")
            .font(.subheadline)
            .foregroundStyle(error ? Color.studyError : Color.primary)
            .padding(UstamiDesign.spacing)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(error ? Color.red.opacity(0.10) : .noticeBackground,
                        in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
    }
}

#if DEBUG
struct DesignGallery: View {
    var body: some View {
        VStack(alignment: .leading, spacing: UstamiDesign.spacing) {
            Button("Start Modelltest") {}.mainButton()
            Button("Check the sound") {}.buttonStyle(.bordered).tint(.brandText).controlSize(.large)
            Button("Submit section") {}.mainButton().disabled(true)
            StudyNotice(message: "The timer starts after you tap “Start”.")
            StudyNotice(message: "The recordings did not download. Check your connection and try again.", error: true)
        }
        .padding(20)
        .frame(width: 350)
        .background(Color(red: 242 / 255, green: 245 / 255, blue: 238 / 255))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("component-gallery")
        .dynamicTypeSize(.large)
    }
}
#endif
