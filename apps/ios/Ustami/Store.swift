import Foundation
import Observation
import SwiftData

/// Whose history the saved key opens, as far as this device knows.
enum Learner { case guest, profile, unknown }

@MainActor @Observable final class Store {
    var catalog: Catalog?
    var history: History? { didSet { historyVersion += 1 } }
    /// The last request for the history failed, so a list loaded earlier may be out of date.
    private(set) var historyOutdated = false
    /// The open attempt. Its screen lies over the tabs while this is set.
    var attempt: Attempt? { didSet { if let attempt { shown = attempt } } }
    /// What the screen of the attempt shows. It outlives `attempt` until the screen has slid away, so the screen never goes blank.
    private(set) var shown: Attempt?
    /// An attempt is loading and will slide over the tabs.
    private(set) var opening = false
    var submission = Submission()
    var busy = false
    var error: String?
    /// The tab on the screen, and the tab where the action behind `error` was started. The learner can leave a tab before its action fails.
    var tab = AppTab.home
    private(set) var errorTab = AppTab.home
    /// The session ended before a deletion. The old history is out of reach, and local drafts wait for the learner's decision.
    var sessionEnded = false
    /// The choice between a profile and guest mode is on screen: on the first launch, after signing out and after an ended session.
    private(set) var choosing = false
    /// The session of a profile ended, so the choice explains why it is back.
    private(set) var profileEnded = false
    /// How many recordings of the current block are on the device.
    var downloaded = 0
    var downloadFailed = false
    let player = ListeningPlayer()
    /// Decks and cards of saved phrases.
    @ObservationIgnored private(set) lazy var phrases = PhraseBook(store: self)

    @ObservationIgnored let context: ModelContext
    @ObservationIgnored private let testing: Bool
    @ObservationIgnored private var token: String
    private let address: String
    @ObservationIgnored private let session: URLSession?

    init(context: ModelContext, address: String, testing: Bool, session: URLSession? = nil, save: @escaping (ModelContext) throws -> Void = { try $0.save() }) {
        self.context = context
        self.address = address
        self.testing = testing
        self.session = session
        self.save = save
        token = testing ? "" : TokenStore.load()
        hasProfile = !testing && UserDefaults.standard.bool(forKey: Self.profileKey)
        isGuest = !testing && UserDefaults.standard.bool(forKey: Self.guestKey)
        chosenExam = testing ? nil : UserDefaults.standard.string(forKey: Self.examKey)
        // Learners who used the app before profiles existed already have a history and are not asked.
        choosing = testing ? ProcessInfo.processInfo.arguments.contains("--welcome") : token.isEmpty && !isGuest
        player.saved = { [weak self] name, time in self?.edit { $0.audioPositions[name] = time } }
        player.finished = { [weak self] name in
            self?.edit {
                $0.audioPositions[name] = nil
                if !$0.playedAudio.contains(name) { $0.playedAudio.append(name) }
            }
        }
        if !testing { Self.pruneRecordings(in: Self.recordingsDirectory, keepingDraftsIn: context) }
    }

    /// The exam that Home, Practice and Progress show: the chosen one, otherwise the one of the latest attempt, so a profile
    /// opens on a new device where the learner works. The first exam of the catalog is the default.
    var exam: Exam? {
        let exams = catalog?.exams ?? []
        return exams.first { $0.id == chosenExam } ?? exams.first { $0.id == history?.attempts.first?.exam } ?? exams.first
    }
    /// Known without the catalog too, so a history that loaded alone still shows one exam and starts tasks for it.
    var examID: String? { exam?.id ?? chosenExam ?? history?.attempts.first?.exam }
    /// The exam of the open attempt. The tabs can move to another one meanwhile, when a newer attempt arrives from another device.
    var openExam: Exam? {
        guard let id = attempt?.exam else { return exam }
        return catalog?.exams.first { $0.id == id }
    }
    private var chosenExam: String?
    func choose(exam: String?) {
        chosenExam = exam
        if !testing { UserDefaults.standard.set(exam, forKey: Self.examKey) }
    }
    /// Short practice belongs to the exam of the open attempt, otherwise to the one on the tabs.
    private var practiceExam: String? { attempt?.exam ?? examID }
    var mistakes: Int { history?.mistakes?.first { $0.exam == practiceExam }?.count ?? 0 }
    /// The level of each skill in short practice. The server keeps it, so it is the same on every device of a profile.
    /// The bars of the exam on the screen. Nil on a server that has none.
    var progress: ExamProgress? { history?.progress?.first { $0.exam == examID } }
    var levels: [String: String] {
        Dictionary((history?.levels ?? []).filter { $0.exam == practiceExam }.map { ($0.skill, $0.level) }) { first, _ in first }
    }
    /// New questions need a level. Before the first ones the learner says once where to start, and this practice waits for it.
    var waiting: WaitingPractice?
    private(set) var draft: SavedAttempt?
    @ObservationIgnored private let save: (ModelContext) throws -> Void
    @ObservationIgnored private var writingSaveTask: Task<Void, Never>?
    @ObservationIgnored private var writingNeedsSave = false
    /// The identifier requested on this visit, cleared as soon as the app goes to the background or work may have been sent.
    @ObservationIgnored private var justStarted: String?
    /// Tells a list that was requested before a later change or a later request from the current one. Every request for the list raises it.
    @ObservationIgnored private var historyVersion = 0

    // MARK: Profile

    private static let guestKey = "continuesAsGuest"
    private static let profileKey = "hasProfile"
    private static let examKey = "exam"
    /// Remembered on the device: an ended session of a profile asks to sign in again instead of starting an empty guest history.
    /// Known without the history, unlike `email`.
    private(set) var hasProfile: Bool
    /// The learner chose to continue without a profile.
    private var isGuest: Bool
    var email: String? { history?.profile?.email }
    /// The key survives a reinstallation, the marks do not. Learners from before profiles have a key without a mark too.
    var learner: Learner {
        if history != nil { return email == nil ? .guest : .profile }
        if hasProfile { return .profile }
        return isGuest || token.isEmpty ? .guest : .unknown
    }

    func continueAsGuest() {
        remember(profile: false, guest: true)
        loadLater = busy
    }

    /// The first load of a new session could not start, because something of the earlier one was still running.
    @ObservationIgnored private var loadLater = false

    func requestCode(_ email: String) async throws -> LoginCode {
        guard let api else { throw URLError(.badURL) }
        let data = try await api.request("/api/login/codes", method: "POST", data: try JSONEncoder().encode(["email": email]))
        return try JSONDecoder().decode(LoginCode.self, from: data)
    }

    /// Opens the profile. What this device did as a guest joins it on the server, so drafts keep their attempts.
    func signIn(_ request: LoginCode, code: String) async throws {
        guard let api else { throw URLError(.badURL) }
        struct Token: Decodable { let token: String }
        // An answer that is still waiting counts before the cards join the profile, if the server can be reached.
        try? await phrases.deliver()
        let data = try await api.request("/api/login", method: "POST", token: token, data: try JSONEncoder().encode(["id": request.id, "code": code]))
        use(try JSONDecoder().decode(Token.self, from: data).token)
        history = nil
        phrases.forget(joined: true)
        remember(profile: true, guest: false)
        if busy { loadLater = true } else { await loadHome() }
        // Otherwise it goes out now, with the same id. If this fails too, it waits for the decks to load.
        try? await phrases.deliver()
    }

    /// The history stays in the profile. This device forgets the key, the drafts and the consent, whoever uses it next.
    func signOut() async {
        await perform { api in
            let known = self.token
            // Without a connection the key is still forgotten here, and nobody else has it.
            _ = try? await api.request("/api/sessions/current", method: "DELETE", token: known, timeout: 5)
            if !self.replaced(known) { self.forgetLearner() }
        }
    }

    /// Ends the access of every other device. True when the server has confirmed it.
    func signOutOtherDevices() async -> Bool {
        var done = false
        await perform { api in
            done = try await self.withCurrentSession { try await api.request("/api/sessions/others", method: "DELETE", token: $0) }
        }
        return done
    }

    /// Deletes the address and the whole history on the server, then everything on this device.
    func deleteProfile() async {
        await perform { api in
            guard try await self.withCurrentSession({ try await api.request("/api/profile", method: "DELETE", token: $0) }) else { return }
            self.forgetLearner()
        }
    }

    private func forgetLearner() {
        endings += 1
        try? discard(nil)
        use("")
        history = nil
        error = nil
        report = ReportDraft()
        phrases.forget()
        UserDefaults.standard.removeObject(forKey: AiConsent.key)
        UserDefaults.standard.removeObject(forKey: AiConsent.phrasesKey)
        choose(exam: nil)
        remember(profile: false, guest: false)
    }

    /// The history still belongs to the profile, so the learner signs in again. Drafts wait on this device.
    private func endProfile() {
        endings += 1
        close()
        use("")
        history = nil
        phrases.forget()
        remember(profile: false, guest: false)
        profileEnded = true
    }

    private func remember(profile: Bool, guest: Bool) {
        hasProfile = profile
        isGuest = guest
        profileEnded = false
        choosing = !profile && !guest
        guard !testing else { return }
        UserDefaults.standard.set(profile, forKey: Self.profileKey)
        UserDefaults.standard.set(guest, forKey: Self.guestKey)
    }

    private func use(_ next: String) {
        token = next
        if !testing { TokenStore.save(next) }
    }

    // MARK: Support

    /// An unsent problem report. The settings screen goes away while an attempt is open, so the draft lives here.
    var report = ReportDraft()

    /// Works without a session: a report is not connected to the history, and a learner whose session has ended can still write.
    func sendReport(_ message: String, email: String) async throws {
        guard let api else { throw URLError(.badURL) }
        _ = try await api.request("/api/reports", method: "POST", data: try JSONEncoder().encode([
            "message": message, "email": email, "platform": "ios", "version": ReportContext.version,
            "system": ReportContext.system, "device": ReportContext.device]))
    }

    // MARK: Home screen

    /// The catalog and the history load together, and what arrives is kept even if the other one fails.
    func loadHome() async {
        await perform { api in
            self.historyVersion += 1
            async let catalog = api.request("/api/catalog")
            var failed: (any Error)?
            do {
                // A guest who signs in meanwhile needs the list of the profile.
                var used = "", loaded = Data()
                repeat {
                    loaded = try await self.authorized(api) { used = $0; return try await api.request(Self.historyPath, token: $0) }
                } while used != self.token
                self.history = try JSONDecoder().decode(History.self, from: loaded)
                self.historyOutdated = false
                // The key survives a reinstallation in the Keychain, the mark of a profile does not.
                if self.email != nil && !self.hasProfile { self.remember(profile: true, guest: false) }
            } catch {
                self.historyOutdated = true
                // The session of a profile ended. The next choice loads everything again, so it does not wait for the catalog.
                if error is CancellationError { throw error }
                failed = error
            }
            do { self.catalog = try JSONDecoder().decode(Catalog.self, from: try await catalog) }
            catch { failed = failed ?? error }
            if let failed { throw failed }
        }
    }

    /// Without the parameter the server lists only telc B1, for the apps released before the choice of an exam.
    private static let historyPath = "/api/attempts?all_exams=true"

    /// A task started from a result belongs to the exam of that result.
    func start(_ mode: String, parent: String? = nil, skill: String? = nil, exam: String? = nil, practice: String? = nil) async {
        guard !busy else { return }
        let exam = exam ?? practiceExam
        if mode == "drill", practice == nil, let levels = history?.levels, !levels.contains(where: { $0.exam == exam }),
           catalog?.exams.first(where: { $0.id == exam })?.levels?.isEmpty == false {
            waiting = WaitingPractice(exam: exam, parent: parent, skill: skill)
            return
        }
        let result = attempt?.id
        opening = attempt == nil
        defer { opening = false }
        await perform { api in
            let id = UUID().uuidString.lowercased()
            self.justStarted = id
            var path = "/api/attempts?mode=\(mode)&id=\(id)&discardable=true"
            if let exam { path += "&exam=\(exam)" }
            if let parent { path += "&parent=\(parent)" }
            if let skill { path += "&skill=\(skill)" }
            if mode == "drill" { path += "&practice=\(practice ?? "new")" }
            let answer: Result<Data, any Error>
            do { answer = .success(try await self.authorized(api) { try await api.request(path, method: "POST", token: $0) }) }
            catch let ended as CancellationError { throw ended }
            catch { answer = .failure(error) }
            guard self.attempt?.id == result else {
                // The learner closed the result meanwhile. The new attempt was never on the screen, but it may exist even if the answer is lost.
                if self.justStarted == id { await self.discardUntouched(id) }
                do { try await self.reloadHistory(api) } catch { _ = try answer.get() }
                return
            }
            try self.show(try answer.get())
        }
    }

    /// Sets the level all skills of the exam start from. Returns whether the server has taken it.
    func choose(level: String, exam: String? = nil) async -> Bool {
        opening = attempt == nil
        defer { opening = false }
        var taken = false
        await perform { api in
            guard let exam = exam ?? self.practiceExam else { return }
            struct Reply: Decodable { let levels: [SkillLevel] }
            let body = try JSONEncoder().encode(["exam": exam, "level": level])
            let data = try await self.authorized(api) { try await api.request("/api/levels", method: "PUT", token: $0, data: body) }
            // A list requested before this change would bring the old levels back.
            self.historyVersion += 1
            let others = (self.history?.levels ?? []).filter { $0.exam != exam }
            self.history?.levels = try others + JSONDecoder().decode(Reply.self, from: data).levels
            taken = true
        }
        return taken
    }

    func open(_ id: String) async {
        guard !busy else { return }
        opening = attempt == nil
        defer { opening = false }
        await perform { api in
            let begun = self.endings
            let answer = try await api.request("/api/attempts/\(id)", token: self.token)
            guard begun == self.endings else { throw CancellationError() }
            try self.show(answer)
        }
    }

    /// Leaves without submitting. The answers stay in the draft, and the attempt is listed as unfinished.
    /// A section opened by accident leaves nothing behind.
    func leave() async {
        guard flushWriting() else { return }
        // Ending the sound saves the position of a recording, and a recording that was started counts as work.
        player.silence()
        let untouched = attempt.flatMap { $0.id == justStarted && draft.map(isUntouched) == true ? $0.id : nil }
        if let untouched { history?.attempts.removeAll { $0.id == untouched } } else { listOpenAttempt() }
        close()
        error = nil
        if let untouched { await discardUntouched(untouched) }
        do { try await refreshHistory() }
        catch let failure as URLError where failure.code != .cancelled {
            // The learner may already be in the next attempt, which reports its own errors.
            guard attempt == nil, !busy else { return }
            errorTab = tab
            error = String(localized: "No connection to the server. Your answers are saved on this device.")
        } catch let failure as APIError where failure.status == 401 { await loadHome() }
        catch {}
    }

    /// The tabs show the attempt in its new state as soon as its screen slides away. Otherwise the cards would move after that.
    private func listOpenAttempt() {
        guard let attempt, history != nil else { return }
        let index = history?.attempts.firstIndex { $0.id == attempt.id }
        let known = index.flatMap { history?.attempts[$0] }
        guard known?.submitted_at == nil else { return }
        let now = Date.now.formatted(.iso8601)
        let sections = attempt.result?.sections ?? []
        let entry = Entry(id: attempt.id, exam: attempt.exam ?? known?.exam ?? examID, mode: attempt.mode, label: attempt.label, started_at: known?.started_at ?? now,
                          submitted_at: attempt.result == nil ? nil : now, score: sections.reduce(0) { $0 + $1.score },
                          total: sections.reduce(0) { $0 + $1.total }, reviewed: attempt.review != nil, outcomes: known?.outcomes)
        if let index { history?.attempts[index] = entry } else { history?.attempts.insert(entry, at: 0) }
    }

    /// Brings the list up to date without blocking the screen. An answer or a failure that is older than a later change or request is dropped.
    private func refreshHistory() async throws {
        guard let api else { return }
        historyVersion += 1
        let version = historyVersion
        do {
            let data = try await api.request(Self.historyPath, token: token)
            guard version == historyVersion else { return }
            history = try JSONDecoder().decode(History.self, from: data)
            historyOutdated = false
        } catch {
            guard version == historyVersion else { return }
            historyOutdated = true
            throw error
        }
    }

    /// While the app is in the background, the learner may continue the attempt on another device. Its draft is unknown here.
    func enterBackground() { justStarted = nil }

    /// Whether the draft holds no answer, letter text, submitted block or started recording. The sound check is not work.
    func isUntouched(_ draft: SavedAttempt) -> Bool {
        let saved = (try? JSONDecoder().decode(Submission.self, from: draft.payload)) ?? Submission()
        return draft.step == 0 && saved.answers.isEmpty && saved.writing.isEmpty && saved.texts.isEmpty
            && (draft.playedAudio + draft.audioPositions.keys).allSatisfy { $0 == openExam?.sound_check }
    }

    /// The server can refuse if the attempt was reopened or received work elsewhere. There is no delayed retry.
    private func discardUntouched(_ id: String) async {
        guard let api else { return }
        guard (try? await api.request("/api/attempts/\(id)/untouched", method: "DELETE", token: token, timeout: 5)) != nil else { return }
        try? discard(id)
    }

    // MARK: Deleting data

    /// Deletes the attempt on the server, then its draft and recordings on this device.
    func delete(_ id: String) async {
        await perform { api in
            guard try await self.withCurrentSession({
                let answer = try await api.request("/api/attempts/\(id)", method: "DELETE", token: $0)
                // The draft of a deleted attempt goes in any case, also if another session has begun meanwhile.
                self.history?.attempts.removeAll { $0.id == id }
                try self.discard(id)
                return answer
            }) else { return }
            try await self.reloadHistory(api)
        }
    }

    /// Clears the whole history on the server and every draft on this device. The session stays.
    func deleteHistory() async {
        await perform { api in
            guard try await self.withCurrentSession({ try await api.request("/api/attempts", method: "DELETE", token: $0) }) else { return }
            self.phrases.forget()
            try self.discard(nil)
            try await self.reloadHistory(api)
        }
    }

    /// After an ended session: optionally removes the drafts on this device, then opens a new empty history.
    /// The old attempt stays closed in either case: with the new guest it could not be opened or deleted.
    func afterSessionEnded(deleteDrafts: Bool) async {
        sessionEnded = false
        if deleteDrafts { try? discard(nil) } else { close() }
        await loadHome()
    }

    /// Deleting never starts a new guest. A new session would answer 204 for its empty history,
    /// and the old history would look deleted while it is still on the server.
    private func withCurrentSession(_ action: (String) async throws -> Data) async throws -> Bool {
        let known = token
        do {
            guard !known.isEmpty else { throw APIError(status: 401, code: "session_required", retryAt: nil) }
            _ = try await action(known)
            guard !replaced(known) else { throw CancellationError() }
            return true
        } catch let failure as APIError where failure.status == 401 {
            // Signing in ends the session of the guest, so this says nothing about the one that is here now.
            guard token == known else { throw CancellationError() }
            if hasProfile { endProfile(); return false }
            endings += 1
            // The list belongs to the ended session. Keeping it would offer to delete it again as another guest.
            history = nil
            phrases.forget()
            sessionEnded = true
            return false
        }
    }

    /// Another session has begun since the request with the key `used`. A late answer must not clear what belongs to it.
    /// If the session has only ended, nobody has gone on yet, and what the learner asked for is completed here.
    private func replaced(_ used: String) -> Bool { token != used && !choosing }

    /// Removes local traces of one attempt, or of all of them when [id] is nil.
    private func discard(_ id: String?) throws {
        if id == nil || attempt?.id == id { close() }
        for saved in try context.fetch(FetchDescriptor<SavedAttempt>()) where id == nil || saved.identifier == id { context.delete(saved) }
        try save(context)
        try? FileManager.default.removeItem(at: id.map { Self.recordingsDirectory.appending(path: $0) } ?? Self.recordingsDirectory)
    }

    /// Closes the open attempt. Its draft stays on the device. The screen slides away with the last answers on it,
    /// so they are cleared afterwards, and until then it holds a copy of the draft, which may be deleted meanwhile.
    private func close() {
        writingSaveTask?.cancel()
        writingSaveTask = nil
        writingNeedsSave = false
        player.silence()
        forgetFinishedRecordings()
        // A new attempt may be on its way while the result it was started from closes.
        if attempt?.id == justStarted { justStarted = nil }
        attempt = nil
        draft = draft?.copy
    }

    /// The screen of the closed attempt is gone.
    func forgetShown() {
        guard attempt == nil else { return }
        player.stop()
        shown = nil
        draft = nil
        submission = Submission()
    }

    private func reloadHistory(_ api: API) async throws {
        historyVersion += 1
        var loaded = false
        defer { historyOutdated = !loaded }
        // Nothing is requested before the choice that follows an ended profile, and a late answer belongs to nobody here.
        let used = token
        guard !profileEnded else { throw CancellationError() }
        let answer = try await api.request(Self.historyPath, token: used)
        guard used == token else { throw CancellationError() }
        history = try JSONDecoder().decode(History.self, from: answer)
        loaded = true
    }

    // MARK: Working on a task

    @discardableResult
    func persist() -> Bool {
        edit { [submission, attempt] in
            $0.payload = (try? JSONEncoder().encode(submission)) ?? $0.payload
            $0.step = attempt?.step ?? $0.step
        }
    }

    func updateWriting(_ text: String) {
        guard attempt != nil, draft != nil, !busy, submission.writing != text else { return }
        submission.writing = text
        writingNeedsSave = true
        // Checkpoint during continuous typing as well as after a short burst of edits.
        guard writingSaveTask == nil else { return }
        writingSaveTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(500))
            guard !Task.isCancelled else { return }
            self?.writingSaveTask = nil
            self?.flushWriting()
        }
    }

    @discardableResult
    func flushWriting() -> Bool {
        writingSaveTask?.cancel()
        writingSaveTask = nil
        guard writingNeedsSave else { return true }
        writingNeedsSave = !persist()
        return !writingNeedsSave
    }

    func confirmSound() { edit { $0.soundChecked = true } }

    func begin() async {
        guard let attempt else { return }
        // The timer may run on the server even if its answer does not arrive.
        justStarted = nil
        await update(attempt) { api in
            try await api.request("/api/attempts/\(attempt.id)/blocks/\(attempt.step)/begin", method: "POST", token: self.token)
        }
    }

    func submit() async {
        guard !busy, let attempt else { return }
        // The server can accept the letter even if a local checkpoint fails.
        flushWriting()
        justStarted = nil
        await update(attempt) { api in
            let data = try await api.request("/api/attempts/\(attempt.id)/blocks/\(attempt.step)", method: "PUT", token: self.token,
                                             data: try JSONEncoder().encode(self.submission))
            if self.attempt?.id == attempt.id { self.player.stop() }
            return data
        }
        await refreshAfterResult()
    }

    /// Shows the open attempt as the server returns it. The learner can leave during the request, and then the attempt stays closed.
    /// The list requested on leaving may be older than the server's work, even if its answer is lost, so it is loaded again.
    private func update(_ open: Attempt, _ request: @escaping (API) async throws -> Data?) async {
        await perform { api in
            let answer: Result<Data?, any Error>
            do { answer = .success(try await request(api)) } catch { answer = .failure(error) }
            guard self.attempt?.id == open.id else {
                // A list that does not load is marked as outdated.
                try? await self.reloadHistory(api)
                // A submitted attempt no longer needs its draft. If the answer to the submission is lost, the list confirms it.
                let next = try? answer.get().map { try JSONDecoder().decode(Attempt.self, from: $0) }
                let listed = self.history?.attempts.first { $0.id == open.id }
                if open.result == nil, next?.result != nil || listed?.submitted_at != nil { try? self.discard(open.id) }
                else { _ = try answer.get() }
                return
            }
            if let data = try answer.get() { try self.show(data) }
        }
    }

    /// The tabs under a result learn about it while it is read, so nothing moves on them afterwards.
    private func refreshAfterResult() async {
        guard attempt?.result != nil, error == nil else { return }
        try? await refreshHistory()
    }

    func markViewed(_ id: String) async {
        guard let api else { return }
        _ = try? await api.request("/api/attempts/\(id)/view", method: "POST", token: token)
    }

    func review() async {
        guard let attempt else { return }
        await update(attempt) { api in
            _ = try await api.request("/api/attempts/\(attempt.id)/feedback", method: "POST", token: self.token, timeout: 90)
            guard self.attempt?.id == attempt.id else { return nil }
            return try await api.request("/api/attempts/\(attempt.id)", token: self.token)
        }
        await refreshAfterResult()
    }

    func transcribe(_ photos: [Data]) async throws -> String {
        guard let api, let attempt else { throw URLError(.badURL) }
        justStarted = nil
        struct Transcription: Decodable { let text: String }
        let body: Data
        let contentType: String
        if photos.count == 1, let photo = photos.first {
            body = photo
            contentType = "image/jpeg"
        } else {
            let encoder = JSONEncoder()
            encoder.outputFormatting = .withoutEscapingSlashes
            body = try encoder.encode(["photos": photos])
            contentType = "application/json"
        }
        let data = try await api.request("/api/attempts/\(attempt.id)/transcription", method: "POST", token: token, data: body,
                                         contentType: contentType, timeout: 90)
        return try JSONDecoder().decode(Transcription.self, from: data).text
    }

    // MARK: Hören recordings

    private static let recordingsDirectory = URL.cachesDirectory.appending(path: "hoeren")

    /// Downloads all recordings of the block in advance. After that, listening does not depend on the network.
    func downloadAudio() async {
        guard let attempt, let block = attempt.block, let api else { return }
        downloaded = 0
        downloadFailed = false
        do {
            for path in block.audio + [openExam?.sound_check].compactMap({ $0 }) {
                _ = try await download(path, attempt: attempt.id, api)
                downloaded += 1
            }
        } catch is CancellationError {} catch { downloadFailed = true }
    }

    private func download(_ path: String, attempt: String, _ api: API) async throws -> URL {
        let file = audioFile(path, attempt: attempt)
        if !FileManager.default.fileExists(atPath: file.path) {
            let recording = try await api.request(path, timeout: 60)
            guard !Task.isCancelled, self.attempt?.id == attempt else { throw CancellationError() }
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try recording.write(to: file, options: .atomic)
        }
        return file
    }

    /// Prepares a recording of the finished attempt. Right after the submission it is still on the device, later it is downloaded again.
    func openRecording(_ path: String) async throws {
        guard let id = attempt?.id, let api else { throw URLError(.badURL) }
        let file = try await download(path, attempt: id, api)
        guard !Task.isCancelled, attempt?.id == id else { throw CancellationError() }
        do { try player.load(file, name: path, rewinds: true) }
        catch {
            // A damaged file would fail every time.
            try? FileManager.default.removeItem(at: file)
            throw error
        }
    }

    /// The recordings of a finished attempt stay on the device only while its result is open.
    private func forgetFinishedRecordings() {
        guard let attempt, attempt.result != nil else { return }
        try? FileManager.default.removeItem(at: Self.recordingsDirectory.appending(path: attempt.id))
    }

    /// An app quit can leave a result open. On the next launch, keep only the recordings of saved drafts.
    static func pruneRecordings(in directory: URL, keepingDraftsIn context: ModelContext) {
        let files = FileManager.default
        guard let entries = try? files.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil),
              let drafts = try? context.fetch(FetchDescriptor<SavedAttempt>()) else { return }
        let identifiers = Set(drafts.map(\.identifier))
        for entry in entries where !identifiers.contains(entry.lastPathComponent) {
            try? files.removeItem(at: entry)
        }
    }

    var audioReady: Bool {
        guard let attempt, let block = attempt.block else { return false }
        return block.audio.allSatisfy { FileManager.default.fileExists(atPath: audioFile($0, attempt: attempt.id).path) }
    }

    func playSample() {
        guard let attempt, let sample = openExam?.sound_check else { return }
        play(sample, attempt: attempt.id, from: 0)
    }

    func play(_ path: String) {
        guard let attempt else { return }
        play(path, attempt: attempt.id, from: draft?.audioPositions[path] ?? 0)
    }

    func restart(_ path: String) {
        guard let attempt else { return }
        play(path, attempt: attempt.id, from: 0)
    }

    private func play(_ path: String, attempt: String, from start: Double) {
        error = nil
        do { try player.play(audioFile(path, attempt: attempt), name: path, from: start) }
        catch { self.error = String(localized: "The recording did not open. It does not count as played, try again."); Task { await downloadAudio() } }
    }

    private func audioFile(_ path: String, attempt: String) -> URL {
        Self.recordingsDirectory.appending(path: "\(attempt)/\(path.split(separator: "/").last ?? "audio")")
    }

    // MARK: Shared

    private var api: API? {
        guard let url = URL(string: address), let scheme = url.scheme, ["http", "https"].contains(scheme), url.host != nil else { return nil }
        if let session { return API(base: url, session: session) }
        #if DEBUG
        if testing { return API(base: url, session: StubServer.session) }
        #endif
        return API(base: url)
    }

    private func perform(_ action: @escaping (API) async throws -> Void) async {
        guard !busy else { return }
        errorTab = tab
        guard let api else { error = String(localized: "The server address is not set."); return }
        busy = true
        error = nil
        do { try await action(api) }
        catch is CancellationError {}
        catch let failure as URLError where failure.code != .cancelled {
            error = writingNeedsSave ? String(localized: "No connection to the server. Try again.")
                : String(localized: "No connection to the server. Your answers are saved on this device.")
        } catch let failure as URLError where failure.code == .cancelled {}
        catch { self.error = error.localizedDescription }
        busy = false
        if loadLater {
            loadLater = false
            if !choosing { await loadHome() }
        }
    }

    /// A request of the phrase screens. They have their own loading state and errors, and the session is the same.
    func call(_ path: String, method: String = "GET", data: Data? = nil, timeout: TimeInterval = 20) async throws -> Data {
        guard let api else { throw URLError(.badURL) }
        if method == "DELETE" {
            guard try await withCurrentSession({ try await api.request(path, method: method, token: $0) }) else { throw CancellationError() }
            return Data()
        }
        return try await authorized(api) { try await api.request(path, method: method, token: $0, data: data, timeout: timeout) }
    }

    func upload(_ path: String, file: URL) async throws -> Data {
        guard let api else { throw URLError(.badURL) }
        return try await authorized(api) { try await api.upload(path, file: file, token: $0) }
    }
    func download(_ path: String) async throws -> URL {
        guard let api else { throw URLError(.badURL) }
        return try await authorized(api) { try await api.download(path, token: $0) }
    }

    /// Counts the sessions that have ended here. What was asked for in an earlier one must not reach the next.
    @ObservationIgnored private var endings = 0

    /// A request with a session. If the server no longer knows the guest, a new one is requested once. The end of a profile
    /// leads to the choice between a profile and guest mode, and until then nothing starts a session.
    private func authorized<Answer>(_ api: API, _ action: (String) async throws -> Answer) async throws -> Answer {
        guard !profileEnded else { throw CancellationError() }
        let begun = endings
        func check() throws { if begun != endings { throw CancellationError() } }
        if token.isEmpty { try await renew(api) }
        let used = token
        let answer: Answer
        do { answer = try await action(used) }
        catch let failure as APIError where failure.status == 401 {
            try check()
            // A guest who has signed in meanwhile, or a renewed one, goes on with the new key.
            if token == used {
                if hasProfile { endProfile(); throw CancellationError() }
                try await renew(api)
            }
            answer = try await action(token)
        }
        try check()
        return answer
    }

    /// The history and the decks may ask at the same time. They share one new guest, or the work of one of them would be lost.
    /// Whoever has signed in meanwhile keeps their session.
    @ObservationIgnored private var renewal: Task<Void, any Error>?

    private func renew(_ api: API) async throws {
        if let renewal { return try await renewal.value }
        let (used, begun) = (token, endings)
        let task = Task {
            struct Token: Decodable { let token: String }
            let guest = try JSONDecoder().decode(Token.self, from: try await api.request("/api/sessions", method: "POST")).token
            guard begun == endings else { throw CancellationError() }
            guard token == used else { return }
            use(guest)
            // A new guest starts with an empty history, even if loading it fails.
            history = nil
            phrases.forget(renewed: true)
        }
        renewal = task
        defer { renewal = nil }
        try await task.value
    }

    private func show(_ data: Data) throws {
        let next = try JSONDecoder().decode(Attempt.self, from: data)
        let id = next.id
        let known = try context.fetch(FetchDescriptor<SavedAttempt>(predicate: #Predicate { $0.identifier == id })).first
        if next.result != nil {
            // The result is already on the server. If cleanup fails, opening the result again retries it.
            if let known {
                context.delete(known)
                do { try save(context) } catch { context.rollback() }
            }
            draft = nil
            submission = Submission()
        } else {
            let saved = known ?? SavedAttempt()
            if known == nil { saved.identifier = id; saved.mode = next.mode; saved.step = next.step; context.insert(saved) }
            if saved.step != next.step { saved.step = next.step; saved.payload = Data(); saved.soundChecked = false }
            do { try save(context) } catch { context.rollback(); throw error }
            submission = (try? JSONDecoder().decode(Submission.self, from: saved.payload)) ?? Submission()
            draft = saved
        }
        writingNeedsSave = false
        if attempt?.id != id { forgetFinishedRecordings() }
        // The screen of the closed attempt may still be sliding away with its recording.
        if attempt == nil { player.stop() }
        attempt = next
    }

    @discardableResult
    private func edit(_ change: (SavedAttempt) -> Void) -> Bool {
        guard let draft else { return false }
        change(draft)
        do {
            try save(context)
            return true
        } catch {
            self.error = String(localized: "The draft could not be saved: \(error.localizedDescription)")
            return false
        }
    }
}
