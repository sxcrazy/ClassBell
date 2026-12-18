import Foundation
import BellHTML

struct Cell {
    let row: Int, col: Int, height: Int, width: Int
    let text: String
}

private typealias Node = UnsafeMutablePointer<xmlNode>

enum WebTable {
    static func decode(_ data: Data) throws -> [Cell] {
        guard data.count <= 4 * 1024 * 1024 else { throw Problem("文件超过 4 MB。") }
        let gb = String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(
            CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)))
        guard let html = String(data: data, encoding: .utf8) ?? String(data: data, encoding: gb),
              let doc = html.withCString({ bellParse($0, Int32(html.utf8.count)) }) else {
            throw Problem("没有读到课表，请重新复制链接。")
        }
        defer { xmlFreeDoc(doc) }
        var grid: [Cell]?
        var seen = 0
        func walk(_ start: Node?, depth: Int, table: inout [[Cell]]) throws {
            var ptr = start
            while let n = ptr {
                ptr = n.pointee.next
                seen += 1
                guard seen < 100000, depth < 96 else { throw Problem("课表网页过于复杂。") }
                let tag = String(cString: bellTag(n))
                switch tag {
                case "script", "style": continue
                case "table":
                    var nested = [[Cell]]()
                    try walk(n.pointee.children, depth: depth+1, table: &nested)
                    if nested.contains(where: { row in
                        row.contains { $0.text.compactText == "节次" } &&
                        row.contains { ["星期一","周一"].contains($0.text.compactText) }
                    }) {
                        guard grid == nil else { throw Problem("发现多张课表，请选择个人课表。") }
                        var occupied = [Int:Int]()
                        var cells = [Cell]()
                        for (r,row) in nested.enumerated() {
                            var col = 0
                            for cell in row {
                                while occupied[col, default: 0] > r { col += 1 }
                                guard col + cell.width <= 256, cell.width > 0, cell.height > 0 else {
                                    throw Problem("表格跨度异常。")
                                }
                                for c in col..<(col+cell.width) { occupied[c] = r + cell.height }
                                cells.append(Cell(row: r, col: col, height: cell.height, width: cell.width, text: cell.text))
                                col += cell.width
                            }
                        }
                        grid = cells
                    }
                case "tr":
                    table.append([])
                    try walk(n.pointee.children, depth: depth+1, table: &table)
                case "td", "th":
                    guard !table.isEmpty else { continue }
                    var text = ""
                    func collect(_ child: Node?, _ level: Int) throws {
                        var current = child
                        while let item = current {
                            current = item.pointee.next
                            guard level < 96, text.utf8.count <= 32000 else { throw Problem("单元格过大。") }
                            switch String(cString: bellTag(item)) {
                            case "br": text += "\n"
                            case "script", "style": break
                            case "":
                                if let value = bellText(item) {
                                    let piece = String(cString: value)
                                    if !piece.trimmed.isEmpty { text += piece }
                                }
                            default: try collect(item.pointee.children, level+1)
                            }
                        }
                    }
                    // Nested layout cells must not leak their text into the timetable.
                    if hasTable(n.pointee.children, depth: depth) {
                        var nested = [[Cell]]()
                        try walk(n.pointee.children, depth: depth+1, table: &nested)
                    } else { try collect(n.pointee.children, depth+1) }
                    table[table.count-1].append(Cell(row: 0, col: 0, height: Int(bellSpan(n,"rowspan")),
                                                      width: Int(bellSpan(n,"colspan")), text: text.trimmed))
                default: try walk(n.pointee.children, depth: depth+1, table: &table)
                }
            }
        }
        var empty = [[Cell]]()
        try walk(xmlDocGetRootElement(doc), depth: 0, table: &empty)
        guard let grid else { throw Problem("链接已失效、需要登录或表格格式不同。请重新复制，或选择原始 .xls 文件。") }
        return grid
    }

    private static func hasTable(_ start: Node?, depth: Int) -> Bool {
        guard depth < 96 else { return false }
        var ptr = start
        while let n = ptr {
            if String(cString: bellTag(n)) == "table" || hasTable(n.pointee.children, depth: depth+1) { return true }
            ptr = n.pointee.next
        }
        return false
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var compactText: String { filter { !$0.isWhitespace && $0 != "\u{200b}" && $0 != "\u{feff}" } }
}

struct Report {
    struct Item {
        let name: String, room: String
        let day: Int, slot: Int
    }
    var entries: [Int:Item] = [:]
    var last: Int { entries.values.map(\.slot).max() ?? 1 }
    var lastWeek: Int { (entries.keys.max() ?? 1000) / 1000 }

    static func weeks(_ raw: String) throws -> Set<Int> {
        let clean = raw.compactText.replacingOccurrences(of: "[周第]", with: "", options: .regularExpression)
            .replacingOccurrences(of: "[，、;；]", with: ",", options: .regularExpression)
            .replacingOccurrences(of: "[～~至—–－]", with: "-", options: .regularExpression)
        var output = Set<Int>()
        let invalid = Problem("周次格式不支持，请核对单双周和周数（1–32）。")
        for part in clean.components(separatedBy: ",") {
            let pattern = #"\A([0-9]{1,2})(?:-([0-9]{1,2}))?(?:[（(]([单双])[）)]|([单双]))?\z"#
            let parts = matches(pattern, in: part)
            guard let m = parts.first, let a = Int(m[1]) else { throw invalid }
            let b = Int(m[2]) ?? a
            guard a > 0, a <= b, b <= 32 else { throw invalid }
            let parity = m[3]+m[4]
            for w in a...b where parity.isEmpty || (w % 2 == 1 ? "单" : "双") == parity { output.insert(w) }
        }
        guard !output.isEmpty else { throw invalid }
        return output
    }

    static func matches(_ pattern: String, in text: String) -> [[String]] {
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [] }
        let s = text as NSString
        return regex.matches(in: text, range: NSRange(location: 0, length: s.length)).map { match in
            (0..<match.numberOfRanges).map { i in
                let r = match.range(at: i)
                return r.location == NSNotFound ? "" : s.substring(with: r)
            }
        }
    }

    init(_ cells: [Cell]) throws {
        let invalid = Problem("未识别出完整的星期和节次，原课表未改动。")
        guard let header = cells.first(where: { $0.text.compactText == "节次" }) else { throw invalid }
        var days = [Int:Int](), periods = [Int:Int]()
        let labels = ["一","二","三","四","五","六","日"]
        for c in cells {
            let value = c.text.compactText.replacingOccurrences(of:"天", with:"日")
            if c.row == header.row, let day = labels.firstIndex(where: { value == "周"+$0 || value == "星期"+$0 }) {
                days[c.col] = day + 1
            } else if c.row > header.row, c.col == header.col,
                      let index = Int(value.trimmingCharacters(in: CharacterSet(charactersIn: "第节"))) {
                guard (1...20).contains(index) else { throw invalid }
                periods[c.row] = index
            }
        }
        guard Set(1...5).isSubset(of: Set(days.values)), days.count == Set(days.values).count,
              periods.values.contains(1), periods.count == Set(periods.values).count else { throw invalid }
        for c in cells {
            guard let day = days[c.col], let slot = periods[c.row], !c.text.trimmed.isEmpty else { continue }
            guard c.height >= 1, c.width == 1, slot+c.height <= 21, c.text.utf8.count <= 32000,
                  periods[c.row+c.height-1] == slot+c.height-1 else { throw invalid }
            let text = c.text.replacingOccurrences(of:"\r\n",with:"\n").replacingOccurrences(of:"\r",with:"\n")
                .replacingOccurrences(of: #"\n[ \t]*\n+"#, with:"\n\n", options:.regularExpression)
            for block in text.components(separatedBy:"\n\n") where !block.trimmed.isEmpty {
                let pieces = block.components(separatedBy: CharacterSet(charactersIn: "【】[]"))
                guard pieces.count == 3, block.contains("【") || block.contains("[") else { throw Problem("第 \(slot) 节周次不清晰，请核对原始报表。") }
                let lines = pieces[0].split(separator:"\n").map { String($0).trimmed }.filter { !$0.isEmpty }
                guard !lines.isEmpty else { throw invalid }
                let campus = lines.indices.dropFirst().first { lines[$0].hasSuffix("校区") }
                let name = lines.prefix(campus ?? max(1,lines.count-2)).joined()
                let room = pieces[2].compactText
                guard name.count <= 100, room.count <= 200 else { throw invalid }
                for week in try Self.weeks(pieces[1]) {
                    for period in slot..<(slot+c.height) {
                        let key = week*1000 + day*100 + period
                        if let old = entries[key], old.name != name || old.room != room {
                            throw Problem("第 \(week) 周第 \(period) 节有课程冲突，原课表未改动。")
                        }
                        entries[key] = Item(name:name, room:room, day:day, slot:period)
                    }
                }
            }
        }
        guard !entries.isEmpty else { throw Problem("没有读到带周次的课程。") }
    }

    func expand(_ original: Plan, monday: Date) throws -> Plan {
        var plan = original
        plan.monday = Beijing.monday(monday)
        plan.lessons = entries.map { key,item in
            Lesson(name:item.name, room:item.room,
                   date:Beijing.add((key/1000-1)*7 + item.day-1, to:Beijing.monday(monday)),
                   first:item.slot, last:item.slot, imported:true)
        }
        return try plan.checked()
    }
}
