import SwiftUI

/// What the learner has typed. The store keeps it until the report is sent or the learner signs out,
/// so neither closing the form nor opening an attempt loses it.
struct ReportDraft {
    var message = ""
    var email: String?
}

/// The app and the device a report comes from. The form shows the learner exactly what is sent.
enum ReportContext {
    static let support = "support@yome.network"
    /// The same limit as on the server.
    static let maxLength = 4000

    static var version: String {
        let info = Bundle.main.infoDictionary
        return "\(info?["CFBundleShortVersionString"] as? String ?? "") (\(info?["CFBundleVersion"] as? String ?? ""))"
    }
    @MainActor static var system: String { "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion)" }
    /// The model identifier, for example iPhone18,3. The name the owner gave the device stays private.
    static var device: String {
        #if targetEnvironment(simulator)
        return ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] ?? "Simulator"
        #else
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
        #endif
    }
}

struct ReportSheet: View {
    @Environment(Store.self) private var store
    @Binding var draft: ReportDraft
    /// The settings own the state of the form, so closing it does not depend on the dismiss action of the environment.
    @Binding var isPresented: Bool
    @State private var busy = false
    @State private var error: String?
    @State private var sent = false
    @FocusState private var typing: Bool

    private var email: Binding<String> { Binding { draft.email ?? store.email ?? "" } set: { draft.email = $0; error = nil } }
    private var tooLong: Bool { draft.message.utf16.count > ReportContext.maxLength }
    private var ready: Bool { !draft.message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !tooLong && !busy }

    var body: some View {
        NavigationStack {
            Group { if sent { thanks } else { form } }
                .navigationTitle("Report a problem").navigationBarTitleDisplayMode(.inline)
        }
        .presentationDragIndicator(.visible)
        .interactiveDismissDisabled(busy)
        .haptics(trigger: sent) { _, _ in .success }
        .haptics(trigger: error) { _, new in new == nil ? nil : .error }
    }

    private var form: some View {
        Form {
            if let error {
                Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(Color.studyError).accessibilityIdentifier("report-error") }
            }
            Section {
                TextField("Describe the problem", text: $draft.message, axis: .vertical)
                    .lineLimit(5...12).focused($typing)
                    .accessibilityIdentifier("report-message")
            } header: { Text("What went wrong?") } footer: {
                if tooLong { Text("The message is longer than \(ReportContext.maxLength) characters. Shorten it.").foregroundStyle(Color.studyError) }
                else { Text("Tell us what you did and what happened instead of what you expected.").foregroundStyle(Color.studySecondary) }
            }
            Section {
                TextField("Email", text: email, prompt: Text(verbatim: "name@example.com"))
                    .textContentType(.emailAddress).keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .accessibilityLabel("Email for a reply")
            } header: { Text("Email for a reply") } footer: {
                Text("Optional. We use it only to answer you.").foregroundStyle(Color.studySecondary)
            }
            Section {
                LabeledContent("Version", value: ReportContext.version)
                LabeledContent("Device", value: "\(ReportContext.device), \(ReportContext.system)")
            } header: { Text("Sent with your message") } footer: {
                VStack(alignment: .leading, spacing: 8) {
                    Text("The language of the app is sent too. Your answers and letters are not.").foregroundStyle(Color.studySecondary)
                    Link("Or write to \(ReportContext.support)", destination: URL(string: "mailto:\(ReportContext.support)")!)
                }
                .font(.footnote)
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .disabled(busy)
        .onAppear { typing = true }
        .onChange(of: draft.message) { error = nil }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { isPresented = false }.disabled(busy) }
            ToolbarItem(placement: .confirmationAction) {
                if busy { ProgressView() } else { Button("Send") { Task { await send() } }.disabled(!ready) }
            }
        }
    }

    private var thanks: some View {
        ContentUnavailableView {
            Label("Thank you!", systemImage: "checkmark.circle").foregroundStyle(Color.brandText)
        } description: {
            Text(email.wrappedValue.isEmpty ? "Your report has been sent." : "Your report has been sent. We will answer by email if we have a question or a solution.")
        }
        .background(Color.page)
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { isPresented = false } } }
        .onDisappear { draft = ReportDraft() }
    }

    private func send() async {
        guard ready else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            try await store.sendReport(draft.message, email: email.wrappedValue.trimmingCharacters(in: .whitespaces))
            typing = false
            sent = true
        } catch {
            let message = problem(error)
            self.error = message
            AccessibilityNotification.Announcement(message).post()
        }
    }

    private func problem(_ error: Error) -> String {
        if error is URLError { return String(localized: "No connection to the server. Try again.") }
        guard let refusal = error as? APIError, ["invalid_email", "rate_limited"].contains(refusal.code) else {
            return String(localized: "The report could not be sent. Try again later or write to \(ReportContext.support).")
        }
        return refusal.localizedDescription
    }
}
