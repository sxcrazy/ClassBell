import Foundation

struct Problem: LocalizedError {
    let message: String
    init(_ text: String) { message = text }
    var errorDescription: String? { message }
}

enum Beijing {
    static let zone = TimeZone(identifier: "Asia/Shanghai")!
    static let calendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        c.firstWeekday = 2
        return c
    }()
    static func day(_ date: Date) -> Date { calendar.startOfDay(for: date) }
    static func add(_ days: Int, to date: Date) -> Date {
        calendar.date(byAdding: .day, value: days, to: date)!
    }
    static func monday(_ date: Date, week: Int = 1) -> Date {
        let weekday = (calendar.component(.weekday, from: date) + 5) % 7
        return add(-weekday - (week - 1) * 7, to: day(date))
    }
    static func label(_ date: Date, _ format: String = "M月d日 EEE") -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.calendar = calendar
        f.timeZone = zone
        f.dateFormat = format
        return f.string(from: date)
    }
    static func clock(_ minutes: Int) -> String {
        String(format: "%02d:%02d", minutes / 60, minutes % 60)
    }
    static func time(_ minutes: Int, on date: Date) -> Date {
        day(date).addingTimeInterval(TimeInterval(minutes * 60))
    }
}

struct Period: Codable, Equatable {
    var start: Int
    var end: Int
}

struct Hours: Codable, Equatable {
    var duration = 45, rest = 10
    var starts = [510, 840, 1140]
    var counts = [4, 4, 0]
    var custom: [Period]?
    static let names = ["上午", "下午", "晚上"]
    func periods() throws -> [Period] {
        guard starts.count == 3, counts.count == 3, (1...180).contains(duration),
              (0...60).contains(rest), counts.allSatisfy({ (0...20).contains($0) }),
              starts.allSatisfy({ (0..<1440).contains($0) }),
              (1...20).contains(counts.reduce(0,+)) else { throw Problem("请设置 1 到 20 节课。") }
        var rows: [Period] = []
        for g in counts.indices {
            for i in 0..<counts[g] {
                let t = starts[g] + i * (duration + rest)
                rows.append(Period(start: t, end: t + duration))
            }
        }
        if let custom {
            guard custom.count == rows.count else { throw Problem("请重新生成作息。") }
            rows = custom
        }
        var previous = 0
        for (i, row) in rows.enumerated() {
            guard row.start >= previous, row.end > row.start, row.end < 1440 else {
                throw Problem("第 \(i+1) 节时间重叠或超出当天，请调整。")
            }
            previous = row.end
        }
        return rows
    }
}

struct Lesson: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    var room: String
    var date: Date
    var first: Int
    var last: Int
    var muted = false
    var imported = false
    var span: String { first == last ? "第 \(first) 节" : "第 \(first)–\(last) 节" }
    var place: String { room.isEmpty ? "地点待确认" : room }
    func start(_ times: [Period]) -> Date { Beijing.time(times[first-1].start, on: date) }
    func end(_ times: [Period]) -> Date { Beijing.time(times[last-1].end, on: date) }
    func time(_ times: [Period]) -> String {
        Beijing.clock(times[first-1].start) + "–" + Beijing.clock(times[last-1].end)
    }
}

struct Reminder {
    let id: String
    let date: Date
    let title: String
    let body: String
}

struct Plan: Codable, Equatable {
    var hours = Hours()
    var lessons: [Lesson] = []
    var monday: Date?
    var lead = 15
    var enabled = false
    var details = true
    var times: [Period] { (try? hours.periods()) ?? [] }

    // Validate as one transaction, including collisions across repeated dates.
    func checked() throws -> Plan {
        let slots = try hours.periods()
        guard (0...180).contains(lead), lessons.count <= 4480 else { throw Problem("请检查提醒时间或课表大小。") }
        var result = self
        result.lessons = []
        var ids = Set<UUID>()
        for var entry in lessons.sorted(by: { ($0.date,$0.first) < ($1.date,$1.first) }) {
            guard !entry.name.isEmpty, entry.name.count <= 100, entry.room.count <= 200,
                  entry.first > 0, entry.first <= entry.last, entry.last <= slots.count,
                  entry.date == Beijing.day(entry.date), ids.insert(entry.id).inserted else {
                throw Problem("请检查课程名称、地点和节次。作息需要涵盖第 \(entry.last) 节。")
            }
            if let prev = result.lessons.last, prev.date == entry.date, prev.last >= entry.first {
                throw Problem("\(Beijing.label(entry.date)) 第 \(entry.first) 节与「\(prev.name)」冲突。")
            }
            if !entry.imported { result.lessons.append(entry); continue }
            // Split across long breaks and combine adjacent imported periods after each time edit.
            for index in entry.first...entry.last {
                if let last = result.lessons.last, last.imported, last.date == entry.date,
                   last.last + 1 == index, last.name == entry.name, last.room == entry.room,
                   last.muted == entry.muted, slots[index-1].start - slots[index-2].end < 30 {
                    result.lessons[result.lessons.count-1].last = index
                } else {
                    var piece = entry
                    piece.first = index
                    piece.last = index
                    result.lessons.append(piece)
                    entry.id = UUID()
                }
            }
        }
        return result
    }

    func editing(_ lesson: Lesson, count: Int = 1, interval: Int = 1) throws -> Plan {
        guard (1...32).contains(count), [1,2].contains(interval) else { throw Problem("请检查重复次数。") }
        var draft = self
        draft.lessons.removeAll { $0.id == lesson.id }
        for i in 0..<count {
            var row = lesson
            if i > 0 { row.id = UUID() }
            row.imported = false
            row.date = Beijing.add(i * interval * 7, to: Beijing.day(lesson.date))
            row.name = row.name.trimmingCharacters(in: .whitespacesAndNewlines)
            row.room = row.room.trimmingCharacters(in: .whitespacesAndNewlines)
            draft.lessons.append(row)
        }
        return try draft.checked()
    }

    func reminders(now: Date) -> [Reminder] {
        guard enabled else { return [] }
        let periods = times
        return lessons.compactMap { lesson in
            let fire = lesson.start(periods).addingTimeInterval(-Double(lead * 60))
            guard !lesson.muted, fire > now else { return nil }
            return Reminder(id: "class." + lesson.id.uuidString, date: fire,
                            title: details ? lesson.place + " · " + lesson.name : "上课提醒",
                            body: lesson.time(periods) + "  ·  " + lesson.span)
        }
    }
}
