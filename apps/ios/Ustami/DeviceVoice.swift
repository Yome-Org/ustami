import AVFoundation

/// Reads a German text with a voice of the device when the server has no recording. Nothing is sent anywhere.
@MainActor class DeviceVoice: NSObject, AVSpeechSynthesizerDelegate {
    private lazy var synthesizer: AVSpeechSynthesizer = {
        let synthesizer = AVSpeechSynthesizer()
        synthesizer.delegate = self
        return synthesizer
    }()
    private var current: AVSpeechUtterance?
    private var route: NSObjectProtocol?

    /// A better voice that the learner has downloaded in the iOS settings comes before the one that is always there.
    private static var voice: AVSpeechSynthesisVoice? {
        AVSpeechSynthesisVoice.speechVoices().filter { $0.language == "de-DE" && $0.quality != .default && !$0.voiceTraits.contains(.isPersonalVoice) }
            .max { $0.quality.rawValue < $1.quality.rawValue } ?? AVSpeechSynthesisVoice(language: "de-DE")
    }

    /// False if the device has no German voice or does not let the app play.
    func speak(_ text: String) -> Bool {
        stop()
        guard let voice = Self.voice else { return false }
        let session = AVAudioSession.sharedInstance()
        do {
            // The playback category is audible in silent mode too.
            try session.setCategory(.playback, mode: .spokenAudio)
            try session.setActive(true)
        } catch { return false }
        // The headphones were disconnected: the rest must not sound aloud.
        route = NotificationCenter.default.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            let lost = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt) == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue
            MainActor.assumeIsolated { if lost { self?.stop() } }
        }
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = voice
        current = utterance
        synthesizer.speak(utterance)
        return true
    }

    func stop() {
        guard current != nil else { return }
        synthesizer.stopSpeaking(at: .immediate)
        finish()
    }

    private func finish() {
        current = nil
        if let route { NotificationCenter.default.removeObserver(route) }
        route = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let ended = ObjectIdentifier(utterance)
        Task { @MainActor in if let current = self.current, ObjectIdentifier(current) == ended { self.finish() } }
    }
}
