import AVFoundation
import Observation
import UIKit

/// Plays only files that are already on the device. The network does not affect listening.
@MainActor @Observable final class ListeningPlayer: NSObject, AVAudioPlayerDelegate {
    private(set) var current: String?
    private(set) var playing = false
    private(set) var time = 0.0
    private(set) var duration = 0.0
    private(set) var volume: Float = 1
    private(set) var output = ""

    @ObservationIgnored var saved: (String, Double) -> Void = { _, _ in }
    @ObservationIgnored var finished: (String) -> Void = { _ in }
    @ObservationIgnored private var player: AVAudioPlayer?
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var checkpoint = 0.0
    @ObservationIgnored private var sessionActive = false
    /// A finished recording goes back to its beginning and stays ready, instead of counting as played.
    @ObservationIgnored private var rewinds = false
    @ObservationIgnored private var observers: [NSObjectProtocol] = []

    override init() {
        super.init()
        let center = NotificationCenter.default
        for name in [AVAudioSession.interruptionNotification, UIApplication.didEnterBackgroundNotification] {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                let ended = (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt) == AVAudioSession.InterruptionType.ended.rawValue
                MainActor.assumeIsolated { if !ended { self?.pause() } }
            })
        }
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            let lost = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt) == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue
            MainActor.assumeIsolated {
                // The headphones were disconnected: pause so that the learner misses nothing.
                if lost { self?.pause() }
                self?.readRoute()
            }
        })
    }

    /// The playback category is audible in silent mode too.
    private func activateSession() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playback, mode: .spokenAudio)
        try session.setActive(true)
        sessionActive = true
        readRoute()
    }

    func play(_ file: URL, name: String, from start: Double = 0) throws {
        try load(file, name: name, from: start)
        resume()
        guard playing else {
            stop()
            throw CocoaError(.fileReadCorruptFile)
        }
    }

    /// Opens a recording without playing it, so its length is known and the learner can choose where to start.
    func load(_ file: URL, name: String, from start: Double = 0, rewinds: Bool = false) throws {
        stop()
        let next = try AVAudioPlayer(contentsOf: file)
        next.delegate = self
        player = next
        current = name
        duration = next.duration
        self.rewinds = rewinds
        seek(to: start)
    }

    func seek(to position: Double) {
        guard let player else { return }
        // The very end would finish the recording at once.
        player.currentTime = min(max(0, position), max(0, player.duration - 0.1))
        time = player.currentTime
        checkpoint = time
    }

    private func startUpdates() {
        // A recording lasts several minutes with pauses, and the screen must stay on.
        UIApplication.shared.isIdleTimerDisabled = true
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
    }

    func resume() {
        guard let player, !playing else { return }
        do { try activateSession() } catch { return }
        playing = player.play()
        if playing { startUpdates() } else { stopUpdates() }
    }

    func pause() {
        guard playing, let player, let current else { return }
        player.pause()
        playing = false
        time = player.currentTime
        checkpoint = time
        saved(current, time)
        stopUpdates()
    }

    /// Ends the sound while the screen of the recording slides away. What the screen shows stays as it was until `stop()`.
    func silence() {
        if playing, let player, let current {
            player.pause()
            saved(current, player.currentTime)
        }
        stopUpdates()
        player = nil
    }

    func stop() {
        silence()
        playing = false
        current = nil
        time = 0
        duration = 0
    }

    private func stopUpdates() {
        timer?.invalidate()
        timer = nil
        UIApplication.shared.isIdleTimerDisabled = false
        if sessionActive {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
            sessionActive = false
        }
    }

    func readRoute() {
        let session = AVAudioSession.sharedInstance()
        volume = session.outputVolume
        output = session.currentRoute.outputs.first?.portName ?? ""
    }

    private func tick() {
        guard let player, playing, let current else { return }
        time = player.currentTime
        if time - checkpoint >= 5 {
            checkpoint = time
            saved(current, time)
        }
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in
            guard player === self.player, let name = self.current else { return }
            self.playing = false
            if self.rewinds {
                self.stopUpdates()
                self.seek(to: 0)
                return
            }
            self.stop()
            if flag { self.finished(name) }
        }
    }
}
