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
    "modes":[{"id":"mock","label":"Modelltest"},{"id":"lesen","label":"Lesen","parts":[{"id":"lesen-1","label":"Lesen 1"},{"id":"lesen-2","label":"Lesen 2"},{"id":"lesen-3","label":"Lesen 3"}]},
    {"id":"sprachbausteine","label":"Sprachbausteine","parts":[{"id":"sprachbausteine-1","label":"Sprachbausteine 1"},{"id":"sprachbausteine-2","label":"Sprachbausteine 2"}]},
    {"id":"hoeren","label":"Hören","parts":[{"id":"hoeren-1","label":"Hören 1"},{"id":"hoeren-2","label":"Hören 2"},{"id":"hoeren-3","label":"Hören 3"}]},{"id":"schreiben","label":"Schreiben"}],
    "skills":[{"id":"verb_order","label":"Word order"}],"levels":["A1","A2","B1","B2","C1","C2"]}]}
    """#
    /// Empty until the learner has said where to start.
    private static var levels: String { level.map { #"[{"exam":"telc-b1","skill":"verb_order","level":"\#($0)"}]"# } ?? "[]" }
    private static var history: String { #"""
    {"attempts":[{"id":"letter","mode":"schreiben","label":"Schreiben","started_at":"2026-01-10T10:00:00Z","submitted_at":"2026-01-10T10:30:00Z","score":0,"total":0,"reviewed":true}],
    "skills":[{"id":"verb_order","label":"Word order","errors":2,"letters":1,"last_check":"correct"}],"mistakes":[{"exam":"telc-b1","count":3}],"levels":\#(levels),"progress":[\#(firstWeek)]}
    """# }
    private static func bar(_ id: String, _ label: String, _ percent: Int?, estimate: Bool = false, _ more: String) -> String {
        #"{"id":"\#(id)","label":"\#(label)","percent":\#(percent.map(String.init) ?? "null"),"estimate":\#(estimate),\#(more)}"#
    }
    private static func result(_ attempt: String, _ day: String, mock: Bool = false, _ score: Int, _ total: Int) -> String {
        #"{"attempt":"\#(attempt)","submitted_at":"\#(day)T12:30:00Z","mock":\#(mock),"score":\#(score),"total":\#(total)}"#
    }
    /// Only one part has a result, and the learner has not said where to start.
    private static let firstWeek = #"{"exam":"telc-b1","points":null,"writing":{"id":"schreiben","label":"Schreiben","percent":null,"estimate":false,"parts":[{"id":"schreiben_task","label":"Task points","percent":null,"estimate":false,"results":[]},{"id":"schreiben_design","label":"Style and connection","percent":null,"estimate":false,"results":[]},{"id":"schreiben_accuracy","label":"Grammar and spelling","percent":null,"estimate":false,"results":[]}]},"readiness":{"percent":null,"estimate":false,"measured":1,"parts":9,"points":null,"key_points":null,"writing_points":null,"pass_points":135,"full_points":155,"missing":null},"sections":["# + [
        bar("lesen", "Lesen", nil, #""parts":["# + [bar("lesen-1", "Lesen 1", 80, estimate: true, #""results":["# + result("r1", "2026-01-09", 4, 5) + "]"),
            bar("lesen-2", "Lesen 2", nil, #""results":[]"#), bar("lesen-3", "Lesen 3", nil, #""results":[]"#)].joined(separator: ",") + "]"),
        bar("sprachbausteine", "Sprachbausteine", nil, #""parts":["# + [1, 2].map { bar("sprachbausteine-\($0)", "Sprachbausteine \($0)", nil, #""results":[]"#) }.joined(separator: ",") + "]"),
        bar("hoeren", "Hören", nil, #""parts":["# + [1, 2, 3].map { bar("hoeren-\($0)", "Hören \($0)", nil, #""results":[]"#) }.joined(separator: ",") + "]"),
    ].joined(separator: ",") + #"],"skills":["# + bar("verb_order", "Word order", nil, #""level":null,"right":0,"answers":0"#) + "]}"
    /// Every part has a result: those of two mocks are enough, a mock and a later section are still an estimate.
    private static let allParts: String = {
        func part(_ id: String, _ label: String, _ percent: Int, estimate: Bool = false, _ total: Int) -> String {
            let first = estimate ? [] : [result("m1", "2026-01-10", mock: true, total * percent / 100, total)]
            return bar(id, label, percent, estimate: estimate, #""results":["# + ([result("m2", "2026-02-03", mock: true, total * percent / 100, total)] + first).joined(separator: ",") + "]")
        }
        let sections = [
            bar("lesen", "Lesen", 75, estimate: true, #""parts":["# + [part("lesen-1", "Lesen 1", 80, estimate: true, 5), part("lesen-2", "Lesen 2", 60, 5), part("lesen-3", "Lesen 3", 80, 10)].joined(separator: ",") + "]"),
            bar("sprachbausteine", "Sprachbausteine", 55, #""parts":["# + [part("sprachbausteine-1", "Sprachbausteine 1", 60, 10), part("sprachbausteine-2", "Sprachbausteine 2", 50, 10)].joined(separator: ",") + "]"),
            bar("hoeren", "Hören", 55, #""parts":["# + [part("hoeren-1", "Hören 1", 40, 5), part("hoeren-2", "Hören 2", 60, 10), part("hoeren-3", "Hören 3", 60, 5)].joined(separator: ",") + "]"),
        ]
        let skills = [bar("verb_order", "Word order", 85, #""level":"B1","right":5,"answers":10"#), bar("cases", "Cases and endings", 50, #""level":"A2","right":6,"answers":10"#),
                      bar("tenses", "Tenses and verb forms", 60, estimate: true, #""level":"B1","right":0,"answers":0"#)]
        return #"{"exam":"telc-b1","points":{"points":112,"max_points":180,"writing_max_points":45,"pass_points":135,"writing_needed":23,"estimate":true},"writing":{"id":"schreiben","label":"Schreiben","percent":60,"estimate":true,"parts":[{"id":"schreiben_task","label":"Task points","percent":100,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":15,"total":15}]},{"id":"schreiben_design","label":"Style and connection","percent":60,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":9,"total":15}]},{"id":"schreiben_accuracy","label":"Grammar and spelling","percent":20,"estimate":true,"results":[{"attempt":"m2","submitted_at":"2026-02-03T12:30:00Z","mock":true,"score":3,"total":15}]}]},"readiness":{"percent":90,"estimate":true,"measured":9,"parts":9,"points":139,"key_points":112,"writing_points":27,"pass_points":135,"full_points":155,"missing":null},"sections":["#
            + sections.joined(separator: ",") + #"],"skills":["# + skills.joined(separator: ",") + "]}"
    }()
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
    {"id":"cases","label":"Cases and endings","errors":1,"letters":1,"last_check":null,"state":"open","since":"2026-02-03T12:30:00Z"}],"progress":[\#(allParts)]}
    """#
    private static let letter = #"""
    {"id":"letter","mode":"schreiben","label":"Schreiben","step":0,"deadline":null,"block":null,"result":{"sections":[],"overdue":false},
    "writing":{"prompt":"Nora schreibt dir.","points":["Bedanke dich."],"letter":"Liebe Nora, danke, weil ich muss arbeiten."},
    "review":{"summary":"The letter is clear.","points":[{"point":"Bedanke dich.","covered":true,"quote":null},{"point":"Schlag einen Termin vor.","covered":false,"quote":null,"status":"unconfirmed"}],
    "errors":[{"quote":"weil ich muss arbeiten","correction":"weil ich arbeiten muss","label":"Word order","explanation":"After weil the verb goes last."}],
    "focus":{"label":"Word order","status":"repeated","quote":"weil ich muss arbeiten","comment":"Try again."},
    "score":{"topic":"met","points":21,"max_points":45,"criteria":[{"id":"schreiben_task","label":"Task points","grade":"B","points":9,"max_points":15,"reason":null,"quote":null},{"id":"schreiben_design","label":"Style and connection","grade":"B","points":9,"max_points":15,"reason":"Friendly and clear, but the sentences hardly connect.","quote":"Liebe Nora, danke"},{"id":"schreiben_accuracy","label":"Grammar and spelling","grade":"C","points":3,"max_points":15,"reason":"The verb is in the wrong place.","quote":"weil ich muss arbeiten"}]}},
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
