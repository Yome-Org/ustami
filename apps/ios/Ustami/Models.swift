import Foundation
import SwiftData

struct Catalog: Decodable { let exams: [Exam] }
struct Exam: Decodable, Identifiable {
    let id: String
    let title: String
    let level: String?
    let sound_check: String?
    let modes: [Named]
    let skills: [Named]
    /// Levels with exercises. Nil or empty on a server that has none, and then a skill has one fixed drill.
    let levels: [String]?
}
struct Named: Decodable, Identifiable, Equatable {
    let id: String
    let label: String
    /// The parts of a section, each with its own practice. Everything else has none, and neither does an older server.
    var parts: [Named]? = nil
}

struct History: Decodable {
    /// Nil for a guest.
    let profile: Profile?
    var attempts: [Entry]
    let skills: [SkillState]
    /// Questions answered wrongly and not yet corrected.
    let mistakes: [MistakeCount]?
    /// The level of every skill with exercises. Empty until the learner has said where to start. An older server sends none.
    var levels: [SkillLevel]?
    /// The bars of every exam. An older server sends none.
    var progress: [ExamProgress]? = nil
}
/// How far the learner is in one exam. The server calculates it from the saved attempts.
struct ExamProgress: Decodable {
    let exam: String
    let sections: [SectionBar]
    /// Nil until every part has a result.
    let points: PointsEstimate?
    let skills: [SkillBar]
    /// The letters, with the criteria as parts. An older server sends neither this nor the readiness.
    let writing: SectionBar?
    let readiness: Readiness?

    /// Percent and points are nil until every part and the letter are measured.
    struct Readiness: Decodable {
        let percent: Int?
        let estimate: Bool
        let measured: Int
        let parts: Int
        let points: Int?
        let key_points: Int?
        let writing_points: Int?
        let pass_points: Int
        let full_points: Int
        /// Why the bar stops short of its end although the points are there.
        let missing: String?
    }

    struct SectionBar: Decodable, Identifiable {
        let id: String
        let label: String
        /// Nil until it is measured, here and below.
        let percent: Int?
        /// From few results, or from the learner's own choice of a level.
        let estimate: Bool
        let parts: [PartBar]
    }
    struct PartBar: Decodable, Identifiable {
        let id: String
        let label: String
        let percent: Int?
        let estimate: Bool
        /// What the bar is made of, the newest first.
        let results: [Result]
    }
    struct Result: Decodable {
        let attempt: String
        let submitted_at: String
        let mock: Bool
        let score: Int
        let total: Int
    }
    struct PointsEstimate: Decodable {
        let points: Double
        let max_points: Double
        let writing_max_points: Double
        let pass_points: Double
        let writing_needed: Double
        let estimate: Bool
    }
    struct SkillBar: Decodable, Identifiable {
        let id: String
        let label: String
        let level: String?
        let percent: Int?
        let estimate: Bool
        /// Right ones among the latest answers on this level.
        let right: Int
        let answers: Int
    }
}
struct SkillLevel: Decodable {
    let exam: String
    let skill: String
    var level: String
}
struct MistakeCount: Decodable {
    let exam: String
    let count: Int
}
struct Profile: Decodable { let email: String }
struct LoginCode: Decodable, Hashable {
    let id: String
    let email: String
    let resend_at: String
}
struct Entry: Decodable, Identifiable {
    let id: String
    let exam: String?
    let mode: String
    let label: String
    let started_at: String
    let submitted_at: String?
    let score: Int
    let total: Int
    let reviewed: Bool
    let outcomes: [Outcome]?
}
/// What an attempt changed for one skill: found, repeated, practised or fixed.
struct Outcome: Decodable {
    let kind: String
    let skill: String
    let label: String
    let examples: [Example]

    struct Example: Decodable {
        let quote: String
        let correction: String?
    }
}
struct SkillState: Decodable, Identifiable {
    let id: String
    let exam: String?
    let label: String
    let errors: Int
    let letters: Int
    let last_check: String?
    /// open, practised or fixed, and since when.
    let state: String?
    let since: String?
}

struct Attempt: Decodable, Identifiable {
    let id: String
    let exam: String?
    let mode: String
    let label: String
    let step: Int
    let parent: String?
    let deadline: String?
    let block: Block?
    let result: ExamResult?
    let writing: Letter?
    let review: Review?
    let skill: Named?
    /// A drill made of exercises: skill, mixed or mistakes.
    let practice: String?
}
struct Block: Decodable {
    let label: String
    let minutes: Int
    let ready: Bool
    let audio_once: Bool
    let audio: [String]
    let repeated: [String]?
    let writing: Task?
    let parts: [Part]
    /// Only in short practice, which has no parts.
    let exercises: [Exercise]?

    func isOpen(soundChecked: Bool) -> Bool {
        ready && (audio.isEmpty || soundChecked)
    }

    struct Task: Decodable {
        let prompt: String
        let points: [String]
    }
}
struct Part: Decodable {
    let label: String
    let instruction: String?
    let passage: String?
    let audio: String?
    /// Source and licence of the passage or recording. Older attempts have it only in the instruction.
    let credit: String?
    let items: [Item]

    /// The instruction without the credit. The server still appends the credit for clients released before the field.
    var task: String? {
        guard let instruction, let credit, instruction.hasSuffix(credit) else { return instruction }
        let rest = instruction.dropLast(credit.count).trimmingCharacters(in: .whitespacesAndNewlines)
        return rest.isEmpty ? nil : rest
    }
}
struct Item: Decodable, Identifiable {
    let id: String
    let prompt: String
    let options: [String]
}
/// A question of short practice. It comes with its solution, so the answer is explained at once and without a connection.
struct Exercise: Decodable, Identifiable {
    let id: String
    /// choice, input, fix or order.
    let format: String
    let section: String
    let level: String?
    let prompt: String
    let ending: String?
    let context: String?
    let hint: String?
    let options: [String]
    let accept: [String]
    let solution: String
    let explanation: String
    let note: String?

    func accepts(_ text: String) -> Bool { accept.contains { Self.normalized($0) == Self.normalized(text) } }

    /// The server compares answers by the same rules: case, punctuation and the spelling of umlauts do not matter.
    static func normalized(_ text: String) -> String {
        var plain = text.precomposedStringWithCanonicalMapping.lowercased()
        for (letter, spelling) in [("ß", "ss"), ("ä", "ae"), ("ö", "oe"), ("ü", "ue")] { plain = plain.replacingOccurrences(of: letter, with: spelling) }
        return plain.map { $0.isLetter || $0.isNumber || $0 == "-" ? $0 : " " }.split(separator: " ").map { String($0) }.joined(separator: " ")
    }
}
struct ExamResult: Decodable {
    let sections: [SectionResult]
    let overdue: Bool?
    let written: WrittenScore?
    /// Skills that short practice moved to another level.
    let level_changes: [LevelChange]?
}
struct LevelChange: Decodable, Identifiable {
    let skill: String
    let label: String
    let from: String
    let to: String

    var id: String { skill }
}
struct SectionResult: Decodable {
    let label: String
    let score: Int
    let total: Int
    let points: Double?
    let max_points: Double?
    /// The text the questions were about. Hören and drills have none, older servers do not send it.
    let passage: String?
    /// The recording of a Hören part, and what is said in it. An older server sends neither.
    let recording: String?
    let transcript: [HeardText]?
    /// Source and licence of the text or recording.
    let credit: String?
    let answers: [Answer]

    /// The text as a part without questions, so the result shows it in the same print as the section.
    var source: Part { Part(label: label, instruction: nil, passage: passage, audio: nil, credit: credit, items: []) }
}
/// One text of a recording. The narrator announces its item number, unless all items are about one conversation.
struct HeardText: Decodable {
    let number: Int?
    let text: String

    /// A turn or paragraph. A name before a colon is the speaker, the interviewer's questions start with a dash.
    struct Line: Equatable {
        let speaker: String?
        let words: String
    }
    var lines: [Line] {
        text.split(whereSeparator: \.isNewline).map { line in
            guard let match = line.firstMatch(of: #/^([^:.,!?–]{1,40}): /#) else { return Line(speaker: nil, words: String(line)) }
            return Line(speaker: String(match.1), words: String(line[match.range.upperBound...]))
        }
    }
}
/// telc points of the written exam in a mock. They leave out Schreiben, which gets its points with the feedback, so the server says how many of its points the pass mark needs.
struct WrittenScore: Decodable {
    struct Subtest: Decodable {
        let label: String
        let points: Double
        let max_points: Double
    }
    let subtests: [Subtest]
    let points: Double
    let max_points: Double
    let writing_max_points: Double
    let pass_points: Double
    let writing_needed: Double
}
struct Answer: Decodable {
    let prompt: String
    let selected: String?
    let correct: String
    let passed: Bool
    let explanation: String
    /// The learner got this question wrong before. Only short practice tells it.
    var repeated: Bool? = nil
}
struct Letter: Decodable {
    let prompt: String?
    let points: [String]
    let letter: String
}
struct Review: Decodable {
    let summary: String
    let points: [Point]
    let errors: [Mistake]
    let focus: Focus?
    /// Feedback from before the grades has none.
    let score: Score?

    struct Score: Decodable {
        let points: Double
        let max_points: Double
        let criteria: [Criterion]
    }
    struct Criterion: Decodable, Identifiable {
        let id: String
        let label: String
        let grade: String
        let points: Double
        let max_points: Double
        let reason: String?
        let quote: String?
    }
    struct Point: Decodable {
        let point: String
        let covered: Bool
        /// Reviews made before this field existed only know covered and not covered.
        let status: String?
        let quote: String?
    }
    struct Mistake: Decodable {
        let quote: String
        let correction: String
        let label: String?
        let explanation: String
    }
    struct Focus: Decodable {
        let label: String
        let status: String
        let quote: String?
        let comment: String
    }
}

struct Submission: Codable {
    var answers: [String: Int] = [:]
    var writing = ""
    /// Answers to exercises.
    var texts: [String: String] = [:]
}
extension Submission {
    /// A draft saved by an earlier version has no texts.
    init(from decoder: any Decoder) throws {
        let saved = try decoder.container(keyedBy: CodingKeys.self)
        answers = try saved.decode([String: Int].self, forKey: .answers)
        writing = try saved.decode(String.self, forKey: .writing)
        texts = try saved.decodeIfPresent([String: String].self, forKey: .texts) ?? [:]
    }
}

/// The draft on the device. Every attempt has its own, so you can leave it and come back later.
@Model final class SavedAttempt {
    var identifier = ""
    var mode = ""
    var step = 0
    var payload = Data()
    /// Recordings played to the end.
    var playedAudio: [String] = []
    /// Where playback stopped, in seconds, to continue after a call or a restart.
    var audioPositions: [String: Double] = [:]
    var soundChecked = false
    init() {}

    /// The same values outside the database.
    var copy: SavedAttempt {
        let copy = SavedAttempt()
        copy.identifier = identifier
        copy.mode = mode
        copy.step = step
        copy.payload = payload
        copy.playedAudio = playedAudio
        copy.audioPositions = audioPositions
        copy.soundChecked = soundChecked
        return copy
    }
}
