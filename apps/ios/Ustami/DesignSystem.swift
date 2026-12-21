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

extension View {
    func mainButton() -> some View { buttonStyle(.borderedProminent).tint(.brand).controlSize(.large) }
}

struct StudyNotice: View {
    let message: String
    var error = false

    var body: some View {
        Label(message, systemImage: error ? "exclamationmark.circle" : "info.circle")
            .font(.subheadline)
            .foregroundStyle(error ? Color.red : Color.primary)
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
