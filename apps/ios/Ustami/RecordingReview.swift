import SwiftUI

/// The recording of a finished Hören part over its answers. The transcript opens on demand: hearing the passage again
/// without reading it is the exercise, and the words settle what stays unclear.
struct RecordingReview: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize
    let section: SectionResult
    let path: String
    @State private var reading = false
    @State private var detent = PresentationDetent.medium

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let transcript = section.transcript {
                        if !reading {
                            Text("Listen first without reading. The transcript helps with what stays unclear.").foregroundStyle(Color.studySecondary)
                        }
                        Button(reading ? "Hide transcript" : "Show transcript", systemImage: "text.quote") {
                            reading.toggle()
                            if reading { detent = .large }
                        }
                        .buttonStyle(.bordered).controlSize(.large)
                        if reading { Transcript(texts: transcript) }
                    }
                    if let credit = section.credit { Text(linked(credit)).font(.footnote).foregroundStyle(Color.studySecondary) }
                }
                .frame(maxWidth: 640, alignment: .leading).padding(20).frame(maxWidth: .infinity)
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                RecordingControls(path: path)
                    .frame(maxWidth: 640).padding(.horizontal, 20).padding(.vertical, 12)
                    .frame(maxWidth: .infinity)
                    .background(.bar)
                    .overlay(alignment: .top) { Divider() }
            }
            .navigationTitle(section.label)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Close") { dismiss() } } }
        }
        .presentationDetents(textSize.isAccessibilitySize ? [.large] : [.medium, .large], selection: $detent)
        .presentationContentInteraction(.scrolls)
        // The default glass lets the answers show through the words.
        .presentationBackground(Color(.systemBackground))
    }
}

private struct Transcript: View {
    let texts: [HeardText]

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            ForEach(Array(texts.enumerated()), id: \.offset) { _, text in
                VStack(alignment: .leading, spacing: 10) {
                    // In the words of the narrator, so the heading can be found by ear.
                    if let number = text.number { Text(verbatim: "Aufgabe \(number)").font(.headline).accessibilityAddTraits(.isHeader) }
                    SelectableText(lines: text.lines)
                }
            }
        }
    }
}

/// SwiftUI text can only be copied as a whole. In a native text view the learner selects a word and looks it up or translates it.
private struct SelectableText: UIViewRepresentable {
    let lines: [HeardText.Line]

    func makeUIView(context: Context) -> UITextView {
        let view = UITextView()
        view.isEditable = false
        view.isScrollEnabled = false
        view.backgroundColor = .clear
        view.textContainerInset = .zero
        view.textContainer.lineFragmentPadding = 0
        view.accessibilityLanguage = "de"
        return view
    }

    func updateUIView(_ view: UITextView, context: Context) {
        let size = UITraitCollection(preferredContentSizeCategory: .init(context.environment.dynamicTypeSize))
        let next = text(size)
        // Setting the same text again would drop the selection while the recording plays.
        if view.attributedText != next { view.attributedText = next }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UITextView, context: Context) -> CGSize? {
        guard let width = proposal.width, width > 0, width.isFinite else { return nil }
        return CGSize(width: width, height: uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height)
    }

    private func text(_ size: UITraitCollection) -> NSAttributedString {
        let result = NSMutableAttributedString()
        func add(_ string: String, _ style: UIFont.TextStyle, bold: Bool = false, _ color: UIColor, after spacing: CGFloat) {
            let paragraph = NSMutableParagraphStyle()
            paragraph.paragraphSpacing = spacing
            paragraph.lineSpacing = 3
            var font = UIFont.preferredFont(forTextStyle: style, compatibleWith: size)
            if bold { font = .systemFont(ofSize: font.pointSize, weight: .semibold) }
            result.append(NSAttributedString(string: result.length == 0 ? string : "\n" + string,
                                             attributes: [.font: font, .foregroundColor: color, .paragraphStyle: paragraph, .languageIdentifier: "de"]))
        }
        for line in lines {
            if let speaker = line.speaker { add(speaker, .subheadline, bold: true, UIColor(Color.studySecondary), after: 0) }
            add(line.words, .body, .label, after: 10)
        }
        return result
    }
}

/// Free playback after the exam: the learner pauses, skips in either direction and moves to any place.
private struct RecordingControls: View {
    @Environment(Store.self) private var store
    let path: String
    @State private var failed = false
    @State private var attempts = 0
    @State private var scrubbing = Scrubbing()

    /// Where the finger holds the slider. The recording moves there when it is let go. A class, because the slider reports
    /// its last value and the end of the drag in one update, and plain view state keeps only the value.
    @Observable final class Scrubbing { var target: Double? }

    var body: some View {
        let player = store.player
        let ready = player.current == path
        let position = scrubbing.target ?? (ready ? player.time : 0)
        VStack(spacing: 4) {
            if failed {
                VStack(alignment: .leading, spacing: 8) {
                    Text("The recording did not download. Check your connection.")
                    Button("Download again") { failed = false; attempts += 1 }.buttonStyle(.bordered).controlSize(.large)
                }.frame(maxWidth: .infinity, alignment: .leading)
            } else {
                Slider(value: Binding(get: { position }, set: { if scrubbing.target == nil { player.seek(to: $0) } else { scrubbing.target = $0 } }),
                       in: 0...max(ready ? player.duration : 0, 1)) { Text("Position in the recording") } onEditingChanged: { editing in
                    if editing { scrubbing.target = player.time }
                    else if let target = scrubbing.target { player.seek(to: target); scrubbing.target = nil }
                }
                .accessibilityValue("\(clock(position)) of \(clock(ready ? player.duration : 0))")
                HStack {
                    Text(verbatim: clock(position))
                    Spacer()
                    if ready { Text(verbatim: clock(player.duration)) }
                }
                .font(.footnote).monospacedDigit().foregroundStyle(Color.studySecondary).accessibilityHidden(true)
                HStack(spacing: 28) {
                    Button { player.seek(to: player.time - 15) } label: { symbol("gobackward.15", .title2) }
                        .accessibilityLabel("Back 15 seconds")
                    if ready {
                        Button { if player.playing { player.pause() } else { player.resume() } } label: {
                            symbol(player.playing ? "pause.fill" : "play.fill", .largeTitle)
                        }
                        .accessibilityLabel(player.playing ? "Pause" : "Play recording")
                    } else {
                        ProgressView().frame(width: 52, height: 52).accessibilityLabel("Downloading the recording")
                    }
                    Button { player.seek(to: player.time + 15) } label: { symbol("goforward.15", .title2) }
                        .accessibilityLabel("Forward 15 seconds")
                }
            }
        }
        .disabled(!ready && !failed)
        .task(id: attempts) {
            do { try await store.openRecording(path) }
            catch is CancellationError {}
            catch let error as URLError where error.code == .cancelled {}
            catch { failed = true }
        }
        .onDisappear { store.player.stop() }
    }

    private func symbol(_ name: String, _ font: Font) -> some View {
        Image(systemName: name).font(font).frame(width: 52, height: 52).contentShape(Rectangle())
    }

    private func clock(_ seconds: Double) -> String { String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60) }
}
