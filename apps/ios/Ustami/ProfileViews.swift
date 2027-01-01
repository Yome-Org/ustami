import SwiftUI

/// The first screen: a profile or guest mode. Both keep the history, a profile also opens it on another device.
struct WelcomeView: View {
    @Environment(Store.self) private var store
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var signingIn = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(verbatim: "Ustami").font(.system(.largeTitle, design: .serif).bold()).foregroundStyle(Color.brandText).accessibilityAddTraits(.isHeader)
                    Text("Prepare for telc Deutsch B1").font(.title3).foregroundStyle(Color.studySecondary)
                }
                if store.profileEnded { StudyNotice(message: String(localized: "Your session has ended. Sign in again to see your history.")) }
                BenefitRow(symbol: "chart.line.uptrend.xyaxis", title: "See how you improve", detail: "Mocks, mistakes and what you have already fixed, in one history.")
                BenefitRow(symbol: "ipad.and.iphone", title: "Continue on any device", detail: "With a profile your progress opens on a new phone too.")
                BenefitRow(symbol: "envelope", title: "No password", detail: "We send a code to your email. The address is used only to sign you in.")
                // Pinned to the bottom, the largest text would cover everything above it.
                if textSize.isAccessibilitySize { choices }
            }
            .padding(.horizontal, 24).padding(.vertical, 48)
            .frame(maxWidth: 520, alignment: .leading).frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(Color.page)
        .safeAreaInset(edge: .bottom) {
            if !textSize.isAccessibilitySize {
                choices
                    .padding(.horizontal, 24).padding(.vertical, 16)
                    .frame(maxWidth: 520).frame(maxWidth: .infinity)
                    .background(Color.page)
            }
        }
        .sheet(isPresented: $signingIn) { SignInSheet() }
    }

    private var choices: some View {
        VStack(spacing: 12) {
            Button { signingIn = true } label: { Text("Continue with email").frame(maxWidth: .infinity) }.mainButton()
            Button { store.continueAsGuest() } label: { Text("Continue without a profile").frame(maxWidth: .infinity) }.controlSize(.large)
            Text("Your progress is saved either way. You can create a profile later in Settings.")
                .font(.footnote).foregroundStyle(Color.studySecondary).multilineTextAlignment(.center)
        }
    }
}

/// The offer to keep the guest history in a profile, as a row in Progress and Settings.
struct ProfileInvite: View {
    var body: some View {
        StudyRow(symbol: "person.crop.circle") {
            Text("Sign in or create a profile").foregroundStyle(.primary)
            Text("Your progress will open on your other devices too").font(.footnote).foregroundStyle(Color.studySecondary)
        } trailing: { RowChevron() }
    }
}

/// Two steps in one sheet: the email address, then the code from the email. Signing in and creating a profile are the same.
struct SignInSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var email = ""
    @State private var sent: LoginCode?
    @State private var steps: [LoginCode] = []
    @State private var busy = false
    @State private var error: String?
    @FocusState private var typing: Bool

    var body: some View {
        NavigationStack(path: $steps) {
            step("Your email", detail: Text("We will send you a six-digit code. If you have no profile yet, it will be created.")) {
                TextField("Email", text: $email, prompt: Text(verbatim: "name@example.com"))
                    .textContentType(.emailAddress).keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never).autocorrectionDisabled()
                    .submitLabel(.continue).focused($typing)
                    .accessibilityLabel("Email")
                    .onSubmit { Task { await send() } }
                    .card()
                if let error { problem(error) }
                Button { Task { await send() } } label: { progress("Send code") }.mainButton().disabled(busy || !email.contains("@"))
                Link("Privacy policy", destination: Privacy.policy).font(.footnote)
            }
            .onAppear { typing = true; error = nil }
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .navigationDestination(for: LoginCode.self) { _ in
                if let sent { CodeStep(sent: sent, resend: resend, done: { dismiss() }) }
            }
        }
        .presentationDragIndicator(.visible)
        .interactiveDismissDisabled(busy)
    }

    private func send() async {
        let address = email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !busy, !address.isEmpty else { return }
        // After a step back the code from a moment ago is still good.
        if let sent, sent.email == address, let next = parseDate(sent.resend_at), next > .now { steps = [sent]; return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            let code = try await store.requestCode(address)
            sent = code
            steps = [code]
        } catch { self.error = loginProblem(error) }
    }

    private func resend() async throws { sent = try await store.requestCode(sent?.email ?? email) }

    private func progress(_ title: LocalizedStringKey) -> some View {
        // As an overlay the indicator does not change the height of the button.
        Text(title).opacity(busy ? 0 : 1).overlay { if busy { ProgressView() } }.frame(maxWidth: .infinity)
    }
}

private struct CodeStep: View {
    @Environment(Store.self) private var store
    let sent: LoginCode
    let resend: () async throws -> Void
    let done: () -> Void
    @State private var code = ""
    @State private var busy = false
    @State private var error: String?
    @State private var success = false

    var body: some View {
        step("Enter the code", detail: Text("We sent it to \(sent.email). It may take a minute, check the spam folder too.")) {
            // The field stays enabled while the code is checked, otherwise the keyboard would close.
            CodeField(code: $code, invalid: error != nil)
            if let error { problem(error) }
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let wait = Int((parseDate(sent.resend_at) ?? .distantPast).timeIntervalSince(context.date).rounded(.up))
                if busy { ProgressView() }
                else if wait > 0 { Text("You can ask for a new code in \(wait) s").font(.footnote).foregroundStyle(Color.studySecondary).monospacedDigit() }
                else { Button("Send a new code") { Task { await again() } } }
            }
        }
        .haptics(trigger: success) { _, _ in .success }
        .haptics(trigger: error) { _, new in new == nil ? nil : .error }
        .onChange(of: code) { _, value in
            if value.count == CodeField.length { Task { await enter(value) } } else if !value.isEmpty { error = nil }
        }
    }

    private func enter(_ value: String) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            try await store.signIn(sent, code: value)
            success = true
            done()
        } catch {
            self.error = loginProblem(error)
            code = ""
        }
    }

    private func again() async {
        busy = true
        error = nil
        code = ""
        defer { busy = false }
        do { try await resend() } catch { self.error = loginProblem(error) }
    }
}

/// How one skill developed: the mistakes with their corrections, the practice and the letters that proved it.
struct SkillSheet: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    let skill: SkillState
    var bar: ExamProgress.SkillBar?
    let practise: () -> Void

    var body: some View {
        let steps = store.journey(of: skill)
        NavigationStack {
            List {
                Section {
                    if let bar, let level = bar.level {
                        BarRow(title: String(localized: "Level \(level)"), percent: bar.percent, estimate: bar.estimate,
                               detail: bar.answers > 0 ? String(localized: "Right answers on this level: \(bar.right) of the last \(bar.answers)") : nil)
                    }
                    // A skill that no letter has touched has only its practice.
                    if skill.errors > 0 || skill.last_check != nil { Text(skillProgress(skill)) }
                } footer: {
                    if bar != nil { Text("Practice alone does not fill the bar. The rest comes from a letter that uses this skill correctly.").foregroundStyle(Color.studySecondary) }
                }
                ForEach(Array(steps.enumerated()), id: \.offset) { _, step in
                    Section(formatted(step.entry.submitted_at ?? step.entry.started_at)) {
                        VStack(alignment: .leading, spacing: 10) {
                            Label(title(step.outcome.kind), systemImage: symbol(step.outcome.kind)).font(.headline)
                                .foregroundStyle(["fixed", "practised"].contains(step.outcome.kind) ? Color.brandText : .studyWarning)
                            ForEach(Array(step.outcome.examples.enumerated()), id: \.offset) { _, example in
                                VStack(alignment: .leading, spacing: 2) {
                                    if let correction = example.correction {
                                        Text(example.quote).strikethrough().foregroundStyle(Color.studySecondary).accessibilityLabel("Before: \(example.quote)")
                                        Text(correction).accessibilityLabel("After: \(correction)")
                                    } else { Text(verbatim: "“\(example.quote)”").italic() }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(skill.label).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } } }
            .safeAreaInset(edge: .bottom) {
                Button { practise(); dismiss() } label: { Text("Practise").frame(maxWidth: .infinity) }
                    .mainButton().padding(16)
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func title(_ kind: String) -> LocalizedStringKey {
        switch kind {
        case "fixed": "Used correctly"
        case "practised": "Practised"
        case "repeated": "The mistake came back"
        default: "First mistake"
        }
    }
    private func symbol(_ kind: String) -> String { OutcomeLabel.symbol(kind) }
}

/// A step of a short flow: a large title, one sentence and the control.
private func step(_ title: LocalizedStringKey, detail: Text, @ViewBuilder content: () -> some View) -> some View {
    ScrollView {
        VStack(alignment: .leading, spacing: 20) {
            VStack(alignment: .leading, spacing: 8) {
                Text(title).font(.largeTitle.bold()).accessibilityAddTraits(.isHeader)
                detail.foregroundStyle(Color.studySecondary)
            }
            content()
        }
        .padding(24).frame(maxWidth: 520, alignment: .leading).frame(maxWidth: .infinity)
    }
    .scrollBounceBehavior(.basedOnSize)
    .background(Color.page)
    .navigationBarTitleDisplayMode(.inline)
}

private func problem(_ message: String) -> some View {
    Label(message, systemImage: "exclamationmark.circle").font(.subheadline).foregroundStyle(Color.studyError).accessibilityIdentifier("login-error")
}

private func loginProblem(_ error: Error) -> String {
    error is URLError ? String(localized: "No connection to the server. Try again.") : error.localizedDescription
}
