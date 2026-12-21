import AVFoundation
import Observation
import UIKit

/// Проигрывает только файлы, которые уже лежат на устройстве. Сеть на прослушивание не влияет.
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
                // Наушники отключили: останавливаемся, чтобы ученик ничего не пропустил.
                if lost { self?.pause() }
                self?.readRoute()
            }
        })
    }

    /// Категория playback звучит и при включённом беззвучном режиме.
    func prepare() throws {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playback, mode: .spokenAudio)
        try session.setActive(true)
        readRoute()
    }

    func play(_ file: URL, name: String, from start: Double = 0) throws {
        stop()
        try prepare()
        let next = try AVAudioPlayer(contentsOf: file)
        next.delegate = self
        next.currentTime = min(start, max(0, next.duration - 0.1))
        guard next.play() else { throw CocoaError(.fileReadCorruptFile) }
        player = next
        current = name
        duration = next.duration
        time = next.currentTime
        playing = true
        // Запись идёт несколько минут с паузами, экран за это время не должен погаснуть.
        UIApplication.shared.isIdleTimerDisabled = true
        timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
    }

    func resume() {
        guard let player, !playing else { return }
        try? prepare()
        playing = player.play()
        UIApplication.shared.isIdleTimerDisabled = playing
    }

    func pause() {
        guard playing, let player, let current else { return }
        player.pause()
        playing = false
        time = player.currentTime
        saved(current, time)
        UIApplication.shared.isIdleTimerDisabled = false
    }

    func stop() {
        pause()
        timer?.invalidate()
        timer = nil
        player = nil
        current = nil
        time = 0
        duration = 0
    }

    func readRoute() {
        let session = AVAudioSession.sharedInstance()
        volume = session.outputVolume
        output = session.currentRoute.outputs.first?.portName ?? ""
    }

    private func tick() {
        guard let player, playing, let current else { return }
        time = player.currentTime
        saved(current, time)
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in
            guard player === self.player, let name = self.current else { return }
            self.playing = false
            self.stop()
            if flag { self.finished(name) }
        }
    }
}
