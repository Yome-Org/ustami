import Foundation
import OSLog
import Security

struct APIError: LocalizedError {
    let status: Int
    let code: String
    let retryAt: Date?

    var errorDescription: String? {
        switch code {
        case "session_expired", "session_required": String(localized: "Your session has ended. Open the section again.")
        case "ai_unavailable": String(localized: "Feedback and text recognition are switched off right now. Your letter is saved.")
        case "ai_busy": String(localized: "There are many requests right now. Try again in a minute, your letter is saved.")
        case "ai_in_progress": String(localized: "This request is already running. Check the result in a few seconds.")
        case "ai_failed": String(localized: "That did not work. Your letter is saved, and you can try again.")
        case "ai_daily_budget_exhausted": String(localized: "The shared daily AI limit is used up\(until). Your letter is saved, and you can keep writing.")
        case "ai_learner_limit": String(localized: "You have used all your AI requests for today\(until). You can keep writing new letters.")
        case "rate_limited": String(localized: "Too many requests\(until).")
        case "no_readable_letter": String(localized: "The text in the photo could not be read. Take another one in good light.")
        case "invalid_photo", "photo_too_large": String(localized: "This photo does not work. Choose another one.")
        case "content_unavailable": String(localized: "This task is no longer available. Start a new one.")
        case "not_found": String(localized: "This attempt was not found.")
        case "writing_too_long": String(localized: "The letter is longer than 5000 characters. Shorten it.")
        case "empty_writing": String(localized: "The letter is empty. Write something before you submit it.")
        case "invalid_email": String(localized: "This does not look like an email address.")
        case "code_invalid": String(localized: "This code is wrong. Check the email and try again.")
        case "code_expired": String(localized: "This code no longer works. Ask for a new one.")
        case "code_already_sent": String(localized: "A code is already on its way. You can ask for another one in a minute.")
        case "mail_unavailable", "mail_failed", "mail_daily_limit": String(localized: "The email could not be sent. Try again later, you can practise without a profile until then.")
        case _ where status >= 500: String(localized: "The service is temporarily unavailable. Try again in a moment.")
        default: String(localized: "The server answered with code \(status).")
        }
    }
    /// The same refusals on the phrase screens, where no letter waits.
    var phraseMessage: String {
        switch code {
        case "session_expired", "session_required": String(localized: "Your session has ended. Open the deck again.")
        case "ai_unavailable": String(localized: "New cards are switched off right now. You can keep studying.")
        case "ai_busy": String(localized: "There are many requests right now. Try again in a minute.")
        case "ai_in_progress": String(localized: "These cards are already being written. Try again in a few seconds.")
        case "ai_failed": String(localized: "The cards were not written. Your phrases are still here, try again.")
        case "ai_daily_budget_exhausted", "ai_phrase_budget_exhausted": String(localized: "The shared daily limit for new cards is used up\(until). You can keep studying.")
        case "ai_learner_limit": String(localized: "You have used all your requests for new cards today\(until). You can keep studying.")
        case "too_many_cards": String(localized: "You have reached the largest number of cards. Delete some to add new ones.")
        case "too_many_decks": String(localized: "You have reached the largest number of decks. Delete one to add another.")
        case "invalid_parent": String(localized: "The deck cannot be placed there.")
        case "invalid_card": String(localized: "Something is missing. A card needs a phrase, a meaning and a translation of every example, and the gap has to be in the first example once.")
        case "not_found": String(localized: "This deck or card no longer exists.")
        case "session_changed": String(localized: "Your session has ended. Open the deck again.")
        case "invalid_package": String(localized: "This is not an Anki file that Ustami can read. Export the deck from Anki again as an .apkg file.")
        case "unsupported_package": String(localized: "This file comes from a newer Anki. Export it again and turn on the support of older Anki versions.")
        case "media_full": String(localized: "There is not enough space for the pictures and sounds. Delete imported decks you don't need, or export without media.")
        case "unsupported_sound": String(localized: "This device cannot play this kind of sound.")
        case "import_busy": String(localized: "There are many requests right now. Try again in a minute.")
        case _ where status == 413: String(localized: "This file is too large. Export the decks one by one or without media.")
        case let code where code.hasPrefix("speech_"): String(localized: "The recording is not available right now.")
        default: errorDescription ?? ""
        }
    }
    private var until: String {
        guard let retryAt else { return "" }
        let sameDay = Calendar.current.isDateInToday(retryAt)
        let time = retryAt.formatted(date: .omitted, time: .shortened)
        return sameDay ? String(localized: ". It resets today at \(time)") : String(localized: ". It resets tomorrow at \(time)")
    }
}

struct API {
    let base: URL
    var session = URLSession.shared

    func request(_ path: String, method: String = "GET", token: String = "", data: Data? = nil,
                 contentType: String = "application/json", timeout: TimeInterval = 20) async throws -> Data {
        var request = try prepare(path, method: method, token: token, contentType: contentType, timeout: timeout)
        request.httpBody = data
        let (body, response) = try await session.data(for: request)
        try check(response, body)
        return body
    }
    /// Sends a file without reading it into memory.
    func upload(_ path: String, file: URL, token: String) async throws -> Data {
        // The server answers only once everything is saved.
        let request = try prepare(path, method: "POST", token: token, contentType: "application/octet-stream", timeout: 600)
        let (body, response) = try await session.upload(for: request, fromFile: file)
        try check(response, body)
        return body
    }
    /// Loads into a temporary file, which the caller moves or deletes.
    func download(_ path: String, token: String) async throws -> URL {
        let (file, response) = try await session.download(for: try prepare(path, token: token, timeout: 600))
        do { try check(response, (try? Data(contentsOf: file, options: .mappedIfSafe)) ?? Data()) } catch { try? FileManager.default.removeItem(at: file); throw error }
        return file
    }

    private func prepare(_ path: String, method: String = "GET", token: String, contentType: String = "application/json", timeout: TimeInterval) throws -> URLRequest {
        guard let url = URL(string: path, relativeTo: base)?.absoluteURL else { throw URLError(.badURL) }
        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.httpMethod = method
        request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        // The server sends labels, explanations and feedback in the language the app is shown in.
        request.setValue(Bundle.main.preferredLocalizations.first ?? "en", forHTTPHeaderField: "Accept-Language")
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        return request
    }

    private func check(_ response: URLResponse, _ body: Data) throws {
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard 200..<300 ~= http.statusCode else {
            struct Refusal: Decodable { let code: String?; let retry_at: String? }
            let refusal = try? JSONDecoder().decode(Refusal.self, from: body)
            throw APIError(status: http.statusCode, code: refusal?.code ?? "", retryAt: refusal?.retry_at.flatMap(parseDate))
        }
    }
}

func parseDate(_ raw: String) -> Date? {
    let formatter = ISO8601DateFormatter()
    if let date = formatter.date(from: raw) { return date }
    formatter.formatOptions.insert(.withFractionalSeconds)
    if let date = formatter.date(from: raw) { return date }
    // Java leaves out zero seconds: 2026-12-22T00:00Z.
    let short = DateFormatter()
    short.locale = Locale(identifier: "en_US_POSIX")
    short.dateFormat = "yyyy-MM-dd'T'HH:mmXXXXX"
    return short.date(from: raw)
}

/// The learner token in the keychain. A backup does not carry it to another device.
enum TokenStore {
    private static let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "org.ustami.app", kSecAttrAccount: "learner"]

    static func load() -> String {
        var lookup = query
        lookup[kSecReturnData] = true
        var found: CFTypeRef?
        if SecItemCopyMatching(lookup as CFDictionary, &found) == errSecSuccess, let data = found as? Data {
            return String(decoding: data, as: UTF8.self)
        }
        // Earlier versions kept the token in user defaults.
        guard let old = UserDefaults.standard.string(forKey: "learnerToken"), !old.isEmpty else { return "" }
        if save(old) { UserDefaults.standard.removeObject(forKey: "learnerToken") }
        return old
    }

    @discardableResult static func save(_ token: String) -> Bool {
        SecItemDelete(query as CFDictionary)
        guard !token.isEmpty else { return true }
        var item = query
        item[kSecValueData] = Data(token.utf8)
        item[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(item as CFDictionary, nil)
        // Without a saved token the next launch opens a new empty history. This happens in unsigned builds.
        if status != errSecSuccess { Logger(subsystem: "org.ustami.app", category: "session").error("Keychain save failed: \(status)") }
        return status == errSecSuccess
    }
}
