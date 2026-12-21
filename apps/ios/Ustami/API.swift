import Foundation
import OSLog
import Security

struct APIError: LocalizedError {
    let status: Int
    let code: String
    let retryAt: Date?

    var errorDescription: String? {
        switch code {
        case "session_expired", "session_required": "Сессия закончилась. Открой раздел ещё раз."
        case "ai_unavailable": "Разбор и распознавание сейчас отключены. Письмо сохранено."
        case "ai_busy": "Сейчас много запросов. Попробуй через минуту, письмо сохранено."
        case "ai_in_progress": "Этот запрос уже выполняется. Проверь результат через несколько секунд."
        case "ai_failed": "Не получилось. Письмо сохранено, можно попробовать ещё раз."
        case "ai_daily_budget_exhausted": "Общий дневной лимит AI закончился\(until). Письмо сохранено, писать можно дальше."
        case "ai_learner_limit": "На сегодня твои AI-запросы закончились\(until). Писать новые письма можно дальше."
        case "rate_limited": "Слишком много запросов\(until)."
        case "no_readable_letter": "Текст на фото не удалось прочитать. Сделай снимок при хорошем освещении."
        case "invalid_photo", "photo_too_large": "Это фото не подходит. Выбери другое."
        case "content_unavailable": "Это задание больше недоступно. Начни новое."
        case "not_found": "Работа не найдена."
        case "writing_too_long": "Письмо длиннее 5000 знаков. Сократи его."
        case "empty_writing": "Письмо пустое. Напиши текст перед сдачей."
        default: "Сервер ответил кодом \(status)."
        }
    }
    private var until: String {
        guard let retryAt else { return "" }
        let sameDay = Calendar.current.isDateInToday(retryAt)
        return ". Обновление \(sameDay ? "сегодня" : "завтра") в \(retryAt.formatted(date: .omitted, time: .shortened))"
    }
}

struct API {
    let base: URL
    var session = URLSession.shared

    func request(_ path: String, method: String = "GET", token: String = "", data: Data? = nil,
                 contentType: String = "application/json", timeout: TimeInterval = 20) async throws -> Data {
        guard let url = URL(string: path, relativeTo: base)?.absoluteURL else { throw URLError(.badURL) }
        var request = URLRequest(url: url, timeoutInterval: timeout)
        request.httpMethod = method
        request.httpBody = data
        request.setValue(contentType, forHTTPHeaderField: "Content-Type")
        if !token.isEmpty { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        let (body, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard 200..<300 ~= http.statusCode else {
            struct Refusal: Decodable { let code: String?; let retry_at: String? }
            let refusal = try? JSONDecoder().decode(Refusal.self, from: body)
            throw APIError(status: http.statusCode, code: refusal?.code ?? "", retryAt: refusal?.retry_at.flatMap(parseDate))
        }
        return body
    }
}

func parseDate(_ raw: String) -> Date? {
    let formatter = ISO8601DateFormatter()
    if let date = formatter.date(from: raw) { return date }
    formatter.formatOptions.insert(.withFractionalSeconds)
    if let date = formatter.date(from: raw) { return date }
    // Java опускает нулевые секунды: 2026-12-22T00:00Z.
    let short = DateFormatter()
    short.locale = Locale(identifier: "en_US_POSIX")
    short.dateFormat = "yyyy-MM-dd'T'HH:mmXXXXX"
    return short.date(from: raw)
}

/// Токен ученика в связке ключей. Из резервной копии на другое устройство он не переносится.
enum TokenStore {
    private static let query: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "org.ustami.app", kSecAttrAccount: "learner"]

    static func load() -> String {
        var lookup = query
        lookup[kSecReturnData] = true
        var found: CFTypeRef?
        if SecItemCopyMatching(lookup as CFDictionary, &found) == errSecSuccess, let data = found as? Data {
            return String(decoding: data, as: UTF8.self)
        }
        // Прежние версии хранили токен в настройках.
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
        // Без сохранённого токена после перезапуска откроется новая пустая история. Так бывает в сборке без подписи.
        if status != errSecSuccess { Logger(subsystem: "org.ustami.app", category: "session").error("Keychain save failed: \(status)") }
        return status == errSecSuccess
    }
}
