import Foundation

enum CalendarExport {
    // Each VEVENT has a stable ID. Export operates entirely on the device.
    static func data(_ plan: Plan, now: Date) throws -> Data {
        let utc = DateFormatter()
        utc.locale = Locale(identifier:"en_US_POSIX")
        utc.timeZone = TimeZone(secondsFromGMT:0)
        utc.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
        var result = ""
        func line(_ text: String) {
            var length = 0
            for scalar in text.unicodeScalars {
                let bytes = String(scalar).utf8.count
                if length+bytes > 75 { result += "\r\n "; length = 1 }
                result.unicodeScalars.append(scalar)
                length += bytes
            }
            result += "\r\n"
        }
        func clean(_ value: String) -> String {
            value.components(separatedBy:.controlCharacters).joined(separator:" ")
                .replacingOccurrences(of:"\\",with:"\\\\")
                .replacingOccurrences(of:";",with:"\\;")
                .replacingOccurrences(of:",",with:"\\,")
        }
        line("BEGIN:VCALENDAR")
        line("VERSION:2.0")
        line("PRODID:-//ClassBell//iOS//ZH")
        let times = plan.times
        var written = false
        for item in plan.lessons where !item.muted {
            let start = item.start(times)
            guard start.addingTimeInterval(-Double(plan.lead*60)) > now else { continue }
            let title = clean(item.place+" · "+item.name)
            written = true
            line("BEGIN:VEVENT")
            line("UID:\(item.id.uuidString)@classbell.local")
            line("DTSTAMP:"+utc.string(from:now))
            line("DTSTART:"+utc.string(from:start))
            line("DTEND:"+utc.string(from:item.end(times)))
            line("SUMMARY:"+title)
            line("LOCATION:"+clean(item.room))
            line("BEGIN:VALARM")
            line("ACTION:DISPLAY")
            line(plan.lead == 0 ? "TRIGGER:PT0S" : "TRIGGER:-PT\(plan.lead)M")
            line("DESCRIPTION:"+title)
            line("END:VALARM")
            line("END:VEVENT")
        }
        guard written else { throw Problem("没有可导出的待提醒课程。") }
        line("END:VCALENDAR")
        return Data(result.utf8)
    }
}
