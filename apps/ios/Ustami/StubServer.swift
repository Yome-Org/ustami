#if DEBUG
import Foundation

/// Server answers for UI tests. The --ui-test launch argument turns it on, and it is not part of a release.
final class StubServer: URLProtocol {
    static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubServer.self]
        return URLSession(configuration: configuration)
    }()
    nonisolated(unsafe) private static var begun = false
    nonisolated(unsafe) private static var deleted = false
    nonisolated(unsafe) private static var signedIn = false
    nonisolated(unsafe) private static var reported = false
    nonisolated(unsafe) private static var level: String?
    /// The next history does not load. The --guest-history-fails launch argument turns it on after signing out.
    nonisolated(unsafe) private static var historyFails = false

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        let path = request.url?.path ?? ""
        var status = 200
        // URLSession hands the body to a protocol as a stream.
        let body = request.httpBodyStream.map { stream in
            stream.open()
            defer { stream.close() }
            var bytes = [UInt8](repeating: 0, count: 1024)
            let count = stream.read(&bytes, maxLength: bytes.count)
            return String(decoding: bytes.prefix(max(0, count)), as: UTF8.self)
        } ?? ""
        if request.httpMethod == "PUT", path == "/api/attempts/draft/blocks/0", !body.contains("Hallo Nora, vielen Dank.") {
            client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet))
            return
        }
        let data: Data = switch (request.httpMethod ?? "GET", path) {
        // Deleting the whole history fails, so the scenario sees where the error appears.
        case ("POST", "/api/login/codes"):
            Data(#"{"id":"code","email":"learner@example.org","expires_at":"2099-01-01T10:15:00Z","resend_at":"\#(Date.now.addingTimeInterval(60).ISO8601Format())"}"#.utf8)
        case ("POST", "/api/login") where !body.contains("482913"): { status = 400; return Data(#"{"code":"code_invalid"}"#.utf8) }()
        case ("POST", "/api/login"): { Self.signedIn = true; return Data(#"{"token":"profile","email":"learner@example.org"}"#.utf8) }()
        case ("DELETE", "/api/sessions/current"): {
            Self.signedIn = false
            Self.historyFails = ProcessInfo.processInfo.arguments.contains("--guest-history-fails")
            return Data()
        }()
        case ("DELETE", "/api/sessions/others"): { status = 204; return Data() }()
        case ("GET", "/api/attempts") where Self.historyFails: { status = 503; Self.historyFails = false; return Data() }()
        case ("GET", "/api/attempts") where Self.signedIn: Data(Self.journey.utf8)
        // The first report fails, so the scenario sees that the text stays.
        case ("POST", "/api/reports"): { status = Self.reported ? 204 : 502; Self.reported = true; return Data() }()
        case ("PUT", "/api/levels") where body.contains("C2"): { status = 503; return Data() }()
        case ("PUT", "/api/levels"): { Self.level = ["A1", "A2", "B1", "B2", "C1"].first { body.contains($0) } ?? Self.level; return Data("{\"levels\":\(Self.levels)}".utf8) }()
        case ("DELETE", "/api/attempts"): { status = 503; return Data() }()
        case ("DELETE", _): { Self.deleted = true; return Data() }()
        case (_, "/api/sessions"): Data(#"{"token":"stub"}"#.utf8)
        case (_, "/api/catalog"): Data(Self.catalog.utf8)
        case ("GET", "/api/decks"): Data(#"{"decks":[]}"#.utf8)
        case ("GET", "/api/attempts"): Data((Self.deleted ? #"{"attempts":[],"skills":[]}"# : Self.history).utf8)
        case (_, "/api/attempts/letter"), (_, "/api/attempts/letter/feedback"): Data(Self.letter.utf8)
        case ("POST", "/api/attempts") where request.url?.query?.contains("mode=schreiben") == true: Data(Self.writing.utf8)
        case ("PUT", "/api/attempts/draft/blocks/0"): Data(Self.writingResult.utf8)
        case ("POST", "/api/attempts") where request.url?.query?.contains("mode=lesen") == true: Data(Self.reading.utf8)
        case ("POST", "/api/attempts") where request.url?.query?.contains("mode=drill") == true: Data(Self.training.utf8)
        case ("PUT", "/api/attempts/training/blocks/0"): Data(Self.trainingResult.utf8)
        case ("PUT", "/api/attempts/reading/blocks/0"): Data(Self.readingResult.utf8)
        case ("PUT", "/api/attempts/hearing/blocks/1"): Data(Self.listeningResult.utf8)
        case (_, let path) where path.hasPrefix("/api/audio/"): Self.silence
        case (_, let path) where path.hasSuffix("/begin"): { Self.begun = true; return Data(Self.listening(ready: true).utf8) }()
        default: Data(Self.listening(ready: Self.begun).utf8)
        }
        client?.urlProtocol(self, didReceive: HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    private static let catalog = #"""
    {"exams":[{"id":"telc-b1","title":"telc Deutsch B1","sound_check":"/api/audio/telc-b1/check.m4a",
    "modes":[{"id":"mock","label":"Modelltest"},{"id":"lesen","label":"Lesen"},{"id":"sprachbausteine","label":"Sprachbausteine"},{"id":"hoeren","label":"Hören"},{"id":"schreiben","label":"Schreiben"}],
    "skills":[{"id":"verb_order","label":"Word order"}],"levels":["A1","A2","B1","B2","C1","C2"]}]}
    """#
    /// Empty until the learner has said where to start.
    private static var levels: String { level.map { #"[{"exam":"telc-b1","skill":"verb_order","level":"\#($0)"}]"# } ?? "[]" }
    private static var history: String { #"""
    {"attempts":[{"id":"letter","mode":"schreiben","label":"Schreiben","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T10:30:00Z","score":0,"total":0,"reviewed":true}],
    "skills":[{"id":"verb_order","label":"Word order","errors":2,"letters":1,"last_check":"correct"}],"mistakes":[{"exam":"telc-b1","count":3}],"levels":\#(levels)}
    """# }
    /// The history of a profile: a mistake found in a mock, practised and fixed, and another one still open.
    private static let journey = #"""
    {"profile":{"email":"learner@example.org"},
    "attempts":[
    {"id":"m2","mode":"mock","label":"Modelltest","started_at":"2026-02-03T10:00:00Z","submitted_at":"2026-02-03T12:30:00Z","score":43,"total":60,"reviewed":true,
     "outcomes":[{"kind":"fixed","skill":"verb_order","label":"Word order","count":0,"examples":[{"quote":"weil ich Zeit habe","correction":null}]},{"kind":"found","skill":"cases","label":"Cases and endings","count":1,"examples":[{"quote":"mit der Bus","correction":"mit dem Bus"}]}]},
    {"id":"d1","mode":"drill","label":"Word order","started_at":"2026-01-12T10:00:00Z","submitted_at":"2026-01-12T10:05:00Z","score":5,"total":6,"reviewed":false,
     "outcomes":[{"kind":"practised","skill":"verb_order","label":"Word order","count":0,"examples":[]}]},
    {"id":"m1","mode":"mock","label":"Modelltest","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T12:30:00Z","score":36,"total":60,"reviewed":true,
     "outcomes":[{"kind":"found","skill":"verb_order","label":"Word order","count":1,"examples":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss"}]}]}],
    "skills":[{"id":"verb_order","label":"Word order","errors":1,"letters":1,"last_check":"correct","state":"fixed","since":"2026-02-03T12:30:00Z"},
    {"id":"cases","label":"Cases and endings","errors":1,"letters":1,"last_check":null,"state":"open","since":"2026-02-03T12:30:00Z"}]}
    """#
    private static let letter = #"""
    {"id":"letter","mode":"schreiben","label":"Schreiben","step":0,"deadline":null,"block":null,"result":{"sections":[],"overdue":false},
    "writing":{"prompt":"Nora schreibt dir.","points":["Bedanke dich."],"letter":"Liebe Nora, danke, weil ich muss arbeiten."},
    "review":{"summary":"The letter is clear.","points":[{"point":"Bedanke dich.","covered":true,"quote":null},{"point":"Schlag einen Termin vor.","covered":false,"quote":null,"status":"unconfirmed"}],
    "errors":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss","label":"Word order","explanation":"After weil the verb goes last."}],
    "focus":{"label":"Word order","status":"repeated","quote":"weil ich muss arbeiten","comment":"Try again."}},
    "skill":{"id":"verb_order","label":"Word order"}}
    """#
    private static let training = #"""
    {"id":"training","mode":"drill","label":"Mixed practice","step":0,"deadline":null,"result":null,"practice":"mixed","level":null,
    "block":{"label":"Mixed practice","minutes":0,"ready":true,"audio_once":false,"audio":[],"writing":null,"parts":[],"exercises":[
    {"id":"t1","format":"choice","section":"Cases and endings","level":"A2","prompt":"Ich fahre mit … Bus.","ending":null,"context":null,"hint":null,"options":["der","dem","den"],
     "accept":["dem"],"solution":"Ich fahre mit dem Bus.","explanation":"Mit always takes the dative.","note":"mit + Dativ"},
    {"id":"t2","format":"fix","section":"Tenses","level":"B1","prompt":"Gestern bin ich gearbeitet.","ending":null,"context":null,"hint":null,"options":["habe","hatte","war"],
     "accept":["Gestern habe ich gearbeitet."],"solution":"Gestern habe ich gearbeitet.","explanation":"Arbeiten forms the perfect with haben.","note":null},
    {"id":"t3","format":"input","section":"Tenses","level":"B1","prompt":"Letztes Jahr … wir in Köln.","ending":null,"context":null,"hint":"sein","options":[],
     "accept":["waren"],"solution":"Letztes Jahr waren wir in Köln.","explanation":"The past tense of sein is war.","note":null},
    {"id":"t4","format":"order","section":"Word order","level":"B1","prompt":"Ich bleibe zu Hause,","ending":".","context":null,"hint":null,"options":["bin","weil","krank","ich"],
     "accept":["weil ich krank bin"],"solution":"Ich bleibe zu Hause, weil ich krank bin.","explanation":"After weil the verb goes last.","note":null}]}}
    """#
    private static let trainingResult = #"""
    {"id":"training","mode":"drill","label":"Mixed practice","step":0,"deadline":null,"block":null,"practice":"mixed","level":null,
    "result":{"overdue":false,"level_changes":[{"skill":"verb_order","label":"Word order","from":"B1","to":"B2"}],"sections":[{"label":"Cases and endings","score":0,"total":1,"answers":[
    {"prompt":"Ich fahre mit … Bus.","selected":"der","correct":"dem","passed":false,"explanation":"Mit always takes the dative."}]},
    {"label":"Word order","score":3,"total":3,"answers":[
    {"prompt":"Ich bleibe zu Hause, …","selected":"Ich bleibe zu Hause, weil ich krank bin.","correct":"Ich bleibe zu Hause, weil ich krank bin.","passed":true,"repeated":true,"explanation":"After weil the verb goes last."}]}]}}
    """#
    private static let writing = #"""
    {"id":"draft","mode":"schreiben","label":"Schreiben","step":0,"deadline":null,"result":null,
    "block":{"label":"Schreiben","minutes":0,"ready":true,"audio_once":false,"audio":[],"parts":[],
    "writing":{"prompt":"Nora schreibt dir.","points":["Bedanke dich.","Schlag einen Termin vor."]}}}
    """#
    private static let writingResult = #"""
    {"id":"draft","mode":"schreiben","label":"Schreiben","step":0,"deadline":null,"block":null,
    "result":{"sections":[],"overdue":false}}
    """#
    private static let readingOptions = [
        "Die neue Stadtbibliothek bleibt während der Renovierung am Wochenende geöffnet",
        "Neuer Fahrplan für die Busse",
        "Sportverein sucht Mitglieder",
        "Mehr Platz für Bücher in der Innenstadt",
        "Stadt testet Busse ohne Fahrer",
    ]
    private static let readingText = #""passage":"A. Die Bibliothek ist am Samstag und am Sonntag geöffnet.\n\nB. Die Busse fahren ab Montag öfter.","credit":"Source: Ustami test fixture""#
    private static let adsText = #""passage":"A · Fahrradwerkstatt am Markt. Wir reparieren platte Reifen, auch am Samstag.\nB · Bücherflohmarkt im Park. Romane und Kinderbücher, Sonntag ab 10 Uhr.\nC · Ein Zimmer für den Sommer. Möbliert, frei von Juli bis September.\nD · Französisch für die Reise. Vier Abende für Anfänger, Material inklusive.\nE · Nachbarn helfen. Wir gießen Ihre Blumen, wenn Sie verreisen.\nF · Frühstück im Hof. Sonntags bis 13 Uhr, bitte reservieren.""#
    private static let reading = #"""
    {"id":"reading","mode":"lesen","label":"Lesen","step":0,"deadline":null,"result":null,
    "block":{"label":"Lesen","minutes":0,"ready":true,"audio_once":false,"audio":[],"writing":null,
    "parts":[{"label":"Lesen 1",\#(readingText),"items":[
        {"id":"lesen-1-1","prompt":"Welche Überschrift passt zu Text A?","options":\#(optionsJSON)},
        {"id":"lesen-1-2","prompt":"Welche Überschrift passt zu Text B?","options":\#(optionsJSON)}
    ]},{"label":"Lesen 3","instruction":"Lesen Sie die Situationen und finden Sie die passende Anzeige. Wenn keine passt, wählen Sie „Keine Anzeige“.",
    \#(adsText),"items":[
        {"id":"lesen-3-1","prompt":"Ihr Fahrrad hat am Samstag einen platten Reifen.","options":["A","B","C","D","E","F","Keine Anzeige"]},
        {"id":"lesen-3-2","prompt":"Sie suchen einen Spanischkurs für Anfänger.","options":["A","B","C","D","E","F","Keine Anzeige"]}
    ]}]}}
    """#
    private static var optionsJSON: String {
        String(decoding: try! JSONEncoder().encode(readingOptions), as: UTF8.self)
    }
    private static let readingResult = #"""
    {"id":"reading","mode":"lesen","label":"Lesen","step":0,"deadline":null,"block":null,
    "result":{"sections":[{"label":"Lesen 1","score":1,"total":2,\#(readingText),"answers":[
        {"prompt":"Welche Überschrift passt zu Text A?","selected":"\#(readingOptions[0])","correct":"\#(readingOptions[0])","passed":true,"explanation":"The library is open on Saturday and Sunday."},
        {"prompt":"Welche Überschrift passt zu Text B?","selected":null,"correct":"\#(readingOptions[1])","passed":false,"explanation":"The buses run more often from Monday."}
    ]},{"label":"Lesen 3","score":1,"total":2,\#(adsText),"answers":[
        {"prompt":"Ihr Fahrrad hat am Samstag einen platten Reifen.","selected":null,"correct":"A","passed":false,"explanation":"The workshop repairs flat tyres on Saturdays too."},
        {"prompt":"Sie suchen einen Spanischkurs für Anfänger.","selected":"Keine Anzeige","correct":"Keine Anzeige","passed":true,"explanation":"The only language course teaches French."}
    ]}],"overdue":false}}
    """#
    private static let listeningDeadline = ISO8601DateFormatter().string(from: .now.addingTimeInterval(30 * 60))

    private static func listening(ready: Bool) -> String { #"""
    {"id":"hearing","mode":"mock","label":"Modelltest","step":1,"deadline":\#(ready ? "\"\(listeningDeadline)\"" : "null"),"result":null,
    "block":{"label":"Hören","minutes":30,"ready":\#(ready),"audio_once":true,"repeated":["Hören 1"],"audio":["/api/audio/telc-b1/hoeren-1.m4a"],"writing":null,
    "parts":\#(ready ? #"[{"label":"Hören 1","instruction":null,"passage":null,"audio":"/api/audio/telc-b1/hoeren-1.m4a","credit":"Audio: Example archive, CC BY 4.0. Original: https://example.org/archive","items":[{"id":"h1","prompt":"Es regnet.","options":["Richtig","Falsch"]}]}]"# : "[]")}}
    """# }

    private static let listeningResult = #"""
    {"id":"hearing","mode":"mock","label":"Modelltest","step":1,"deadline":null,"block":null,
    "result":{"sections":[{"label":"Hören 1","score":0,"total":1,"recording":"/api/audio/telc-b1/hoeren-1.m4a","credit":"Audio: Example archive, CC BY 4.0. Original: https://example.org/archive",
    "transcript":[{"number":41,"text":"– Wie ist das Wetter heute?\nEva: Es regnet schon den ganzen Tag."}],
    "answers":[{"prompt":"41. Es regnet.","selected":"Falsch","correct":"Richtig","passed":false,"explanation":"Eva says it has been raining all day."}]}],"overdue":false}}
    """#

    /// Two seconds of silence as a WAV file.
    static let silence: Data = {
        let rate: UInt32 = 8_000, size: UInt32 = rate * 2 * 2
        var data = Data("RIFF".utf8)
        func add<T: FixedWidthInteger>(_ value: T) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        add(36 + size); data.append(Data("WAVEfmt ".utf8)); add(UInt32(16)); add(UInt16(1)); add(UInt16(1)); add(rate); add(rate * 2); add(UInt16(2)); add(UInt16(16))
        data.append(Data("data".utf8)); add(size); data.append(Data(count: Int(size)))
        return data
    }()
}
#endif
