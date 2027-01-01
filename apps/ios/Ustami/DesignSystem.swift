import Charts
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

    /// An action that is available from the start but becomes the main one later. Both styles have the same size, so nothing moves.
    @ViewBuilder func mainButton(ready: Bool) -> some View {
        if ready { mainButton() } else { buttonStyle(.bordered).tint(.brandText).controlSize(.large) }
    }

    /// A surface for one topic on a screen: what to continue, the mock, a section.
    /// `fill` stretches it to the tallest card in its grid row.
    func card(fill: Bool = false, inset: Double = UstamiDesign.spacing) -> some View {
        padding(.vertical, UstamiDesign.spacing).padding(.horizontal, inset)
            .frame(maxWidth: .infinity, maxHeight: fill ? .infinity : nil, alignment: .topLeading)
            .background(Color.card, in: RoundedRectangle(cornerRadius: UstamiDesign.radius))
    }
}

/// Vibration belongs to the device, like the theme. The learner can turn it off in Settings.
enum Haptics { static let key = "haptics" }

extension View {
    /// The only way to vibrate in the app, so the setting covers all of it.
    func haptics<Value: Equatable>(trigger: Value, _ feedback: @escaping (Value, Value) -> SensoryFeedback?) -> some View {
        modifier(HapticFeedback(trigger: trigger, feedback: feedback))
    }
}

private struct HapticFeedback<Value: Equatable>: ViewModifier {
    @AppStorage(Haptics.key) private var enabled = true
    let trigger: Value
    let feedback: (Value, Value) -> SensoryFeedback?

    func body(content: Content) -> some View {
        content.sensoryFeedback(trigger: trigger) { old, new in enabled ? feedback(old, new) : nil }
    }
}

/// The symbol of an exam section, so sections can be told apart at a glance.
func sectionSymbol(_ mode: String) -> String {
    switch mode {
    case "mock": "timer"
    case let id where id.hasPrefix("lesen"): "book"
    case let id where id.hasPrefix("sprachbausteine"): "puzzlepiece"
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

/// A six-digit code from an email. One native field lies under the boxes, so autofill, paste, VoiceOver and the keyboard work as usual.
struct CodeField: View {
    @Binding var code: String
    var invalid = false
    /// The keyboard opens with the field. The gallery shows the field alone.
    var focuses = true
    @FocusState private var focused: Bool
    static let length = 6

    var body: some View {
        TextField("", text: $code)
            .keyboardType(.numberPad)
            .textContentType(.oneTimeCode)
            .focused($focused)
            .foregroundStyle(.clear).tint(.clear)
            .frame(maxWidth: .infinity, minHeight: 58)
            .contentShape(Rectangle())
            .accessibilityLabel("Code from the email")
            .overlay { boxes.allowsHitTesting(false).accessibilityHidden(true) }
            .frame(maxWidth: 360)
            .onChange(of: code) { _, value in
                let digits = String(value.filter { $0.isASCII && $0.isNumber }.prefix(Self.length))
                if digits != value { code = digits }
            }
            .onAppear { focused = focuses }
    }

    private var boxes: some View {
        let digits = Array(code)
        return HStack(spacing: 8) {
            ForEach(0..<Self.length, id: \.self) { index in
                let current = focused && index == min(digits.count, Self.length - 1)
                Text(verbatim: index < digits.count ? String(digits[index]) : " ")
                    .font(.title.weight(.semibold).monospacedDigit()).minimumScaleFactor(0.5)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.card, in: RoundedRectangle(cornerRadius: 10))
                    .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(invalid ? Color.studyError : current ? .brandText : Color(.separator), lineWidth: current || invalid ? 2 : 1))
            }
        }
    }
}

/// A tappable list row. At accessibility text sizes the symbol and the trailing part give their width to the text.
struct StudyRow<Content: View, Trailing: View>: View {
    @Environment(\.dynamicTypeSize) private var textSize
    /// Nil keeps its place empty, as for a part under its section.
    let symbol: String?
    @ViewBuilder let content: Content
    @ViewBuilder let trailing: Trailing

    var body: some View {
        let label = Label { VStack(alignment: .leading, spacing: 2) { content } } icon: { Image(systemName: symbol ?? "circle").foregroundStyle(Color.brandText).opacity(symbol == nil ? 0 : 1) }
        Group {
            if textSize.isAccessibilitySize { label.labelStyle(.titleOnly) }
            // LabeledContent would move the trailing part under a text of several lines.
            else { HStack(spacing: 12) { label; Spacer(minLength: 0); trailing } }
        }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
    }
}

struct RowChevron: View {
    var body: some View { Image(systemName: "chevron.right").font(.footnote).foregroundStyle(.tertiary).accessibilityHidden(true) }
}

/// One reason in a short list, with a symbol in front.
struct BenefitRow: View {
    let symbol: String
    let title: LocalizedStringKey
    let detail: LocalizedStringKey

    var body: some View {
        HStack(alignment: .top, spacing: UstamiDesign.spacing) {
            Image(systemName: symbol).font(.title2).foregroundStyle(Color.brandText).frame(minWidth: 36).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.headline)
                Text(detail).font(.subheadline).foregroundStyle(Color.studySecondary)
            }
        }.accessibilityElement(children: .combine)
    }
}

/// What a step of the learning history changed for a skill. The symbol and the words differ, not only the colour.
struct OutcomeLabel: View {
    let kind: String
    let skill: String

    var body: some View {
        Label { Text(text).foregroundStyle(.primary) } icon: { Image(systemName: Self.symbol(kind)).foregroundStyle(color) }
            .font(.footnote).labelStyle(OutcomeStyle())
    }

    private var text: String {
        switch kind {
        case "fixed": String(localized: "Fixed: \(skill)")
        case "practised": String(localized: "Practised: \(skill)")
        case "repeated": String(localized: "Again: \(skill)")
        default: String(localized: "New mistake: \(skill)")
        }
    }
    static func symbol(_ kind: String) -> String {
        switch kind {
        case "fixed": "checkmark.circle.fill"
        case "practised": "dumbbell"
        case "repeated": "arrow.uturn.left.circle"
        default: "exclamationmark.circle"
        }
    }
    private var color: Color { kind == "fixed" || kind == "practised" ? .brandText : .studyWarning }

    private struct OutcomeStyle: LabelStyle {
        func makeBody(configuration: Configuration) -> some View {
            HStack(alignment: .firstTextBaseline, spacing: 6) { configuration.icon.frame(minWidth: 18); configuration.title }
        }
    }
}

/// Results of the latest mocks as bars, the newest on the right and highlighted.
struct ScoreTrend: View {
    /// Shares from 0 to 1, the oldest first.
    let shares: [Double]

    var body: some View {
        let shown = Array(shares.suffix(8).enumerated())
        let percent = shares.map { Int(($0 * 100).rounded()) }
        VStack(alignment: .leading, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(verbatim: "\(percent.last ?? 0)%").font(.largeTitle.bold().monospacedDigit())
                if percent.count > 1 {
                    let change = percent[percent.count - 1] - percent[percent.count - 2]
                    Text(change > 0 ? String(localized: "\(change) points more than last time") : change < 0 ? String(localized: "\(-change) points less than last time") : String(localized: "The same as last time"))
                        .font(.footnote).foregroundStyle(Color.studySecondary)
                } else {
                    Text("Your first result. Take another mock to see the change.").font(.footnote).foregroundStyle(Color.studySecondary)
                }
            }.accessibilityElement(children: .combine)
            if shown.count > 1 {
                Chart(shown, id: \.offset) { index, share in
                    BarMark(x: .value("Modelltest", String(index)), y: .value("%", share * 100), width: .fixed(22))
                        .cornerRadius(5)
                        .foregroundStyle(index == shown.count - 1 ? Color.brandText : .brandText.opacity(0.3))
                        .accessibilityLabel("Modelltest").accessibilityValue(Text(verbatim: "\(Int((share * 100).rounded()))%"))
                }
                .chartXAxis(.hidden)
                .chartYScale(domain: 0...100)
                .chartYAxis { AxisMarks(values: [0, 50, 100]) { AxisGridLine(); AxisValueLabel() } }
                .frame(height: 110)
            }
        }
    }
}

#if DEBUG
/// Both galleries in one launch of the app, one after the other.
struct ComponentGalleries: View {
    @State private var progress = false

    var body: some View {
        Group { if progress { ProgressGallery() } else { DesignGallery() } }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            // Outside the layout: the button must not move a gallery by a fraction of a pixel.
            .overlay(alignment: .bottom) { Button("Next gallery") { progress = true }.disabled(progress) }
    }
}

/// The profile and progress components with fixed data, next to the actions in DesignGallery.
struct ProgressGallery: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 20) {
            BenefitRow(symbol: "chart.line.uptrend.xyaxis", title: "See how you improve", detail: "Mocks, mistakes and what you have already fixed, in one history.")
            CodeField(code: .constant("4829"), focuses: false)
            CodeField(code: .constant("482913"), invalid: true, focuses: false)
            VStack(alignment: .leading, spacing: 6) {
                ForEach(["found", "practised", "repeated", "fixed"], id: \.self) { OutcomeLabel(kind: $0, skill: "Word order") }
            }
            ScoreTrend(shares: [0.52, 0.61, 0.58, 0.72])
            VStack(alignment: .leading, spacing: 12) {
                BarRow(title: "Lesen", percent: 75, estimate: true)
                BarRow(title: "Lesen 1", percent: 60, estimate: false, part: true)
                BarRow(title: "Lesen 2", percent: nil, estimate: false, part: true)
            }
        }
        .padding(20)
        .frame(width: 350)
        .background(Color(red: 242 / 255, green: 245 / 255, blue: 238 / 255))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("progress-components")
        .dynamicTypeSize(.large)
    }
}

struct DesignGallery: View {
    var body: some View {
        VStack(alignment: .leading, spacing: UstamiDesign.spacing) {
            Button("Start Modelltest") {}.mainButton()
            Button("Check the sound") {}.buttonStyle(.bordered).tint(.brandText).controlSize(.large)
            Button("Check answers") {}.mainButton().disabled(true)
            StudyNotice(message: "The timer starts after you tap “Start”.")
            StudyNotice(message: "The recordings did not download. Check your connection and try again.", error: true)
        }
        .padding(20)
        .frame(width: 350)
        .background(Color(red: 242 / 255, green: 245 / 255, blue: 238 / 255))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("study-components")
        .dynamicTypeSize(.large)
    }
}
#endif
