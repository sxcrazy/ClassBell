import Foundation

@main struct Checks {
    static func rejects<T>(_ block: () throws -> T) {
        do { _ = try block(); fatalError("Expected a validation error") } catch {}
    }
    static func main() throws {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let monday = Beijing.monday(now)
        precondition(Beijing.monday(Beijing.add(16,to:monday),week:3)==monday)
        var plan = Plan()
        let base = try plan.hours.periods()
        precondition(base.count==8 && base[3].end==720 && base[7].end==1050)
        plan.hours.counts[2] = 2
        precondition(plan.times[8].start==1140)
        var bad = Hours()
        bad.starts[1] = 700
        rejects { try bad.periods() }
        let weeks = try Report.weeks("1-5(单)，6–10（双）周")
        precondition(weeks == [1,3,5,6,8,10])
        rejects { try Report.weeks("2-33") }
        let html = """
        <table><tr><td>layout</td><td><table>
        <tr><th>节&nbsp;次</th><th>周一</th><th>周二</th><th>周三</th><th>周四</th><th>周五</th></tr>
        <tr><td>1</td><td rowspan=2>示例课<br>东校区<br>老师【1-4(单)周】<br>A101<br><br>实验课<br>老师【2-4(双)周】<br>B205</td></tr>
        <tr><td>2</td><td>音乐【1周】<br>琴房</td></tr>
        </table></td></tr></table>
        """
        rejects { try Source.link("http://demo.edu.cn/course") }
        rejects { try Source.link("https://demo.edu.cn@invalid.example/course") }
        rejects { try Source.link("https://localhost/course") }
        _ = try Source.link("https://demo.example.cn/report/reportJsp/showReport.jsp?rpx=demo%2Fxskb.rpx&v_type=xskb")
        let report = try Source.parse(Data(html.utf8))
        plan = try report.expand(plan,monday:monday)
        precondition(plan.lessons.count==5 && plan.lessons[0].last==2)
        precondition(plan.lessons[1].date==Beijing.add(1,to:monday) && plan.lessons[2].room=="B205")
        var custom = plan.times
        custom[0].end = custom[1].start - 30
        plan.hours.custom = custom
        plan = try plan.checked()
        precondition(plan.lessons.count==9)
        plan.hours.custom = nil
        plan = try plan.checked()
        precondition(plan.lessons.count==5)
        let lesson = Lesson(name:"阅读", room:"A", date:monday, first:4, last:5)
        plan = try plan.editing(lesson,count:3,interval:2)
        rejects { try plan.editing(Lesson(name:"冲突",room:"B",date:monday,first:5,last:6)) }
        plan.enabled = true
        plan.lessons[0].muted = true
        plan.details = false
        let requests = plan.reminders(now:monday)
        precondition(requests.count==7 && requests.first?.title=="上课提醒")
        precondition(requests.first?.date==Beijing.time(660,on:monday))
        let ics = try CalendarExport.data(plan,now:monday)
        let file = String(decoding:ics,as:UTF8.self)
        precondition(file.components(separatedBy:"BEGIN:VEVENT").count==8)
        precondition(file.contains("TRIGGER:-PT15M") && !file.contains(plan.lessons[0].id.uuidString))
        precondition(file.components(separatedBy:"\r\n").allSatisfy { $0.utf8.count <= 75 })
        let roundtrip = try JSONDecoder().decode(Plan.self,from:JSONEncoder().encode(plan)).checked()
        precondition(roundtrip==plan)
        let xls = try Data(contentsOf:URL(fileURLWithPath:CommandLine.arguments[1]))
        let cells = try Workbook.read(xls)
        precondition(cells.count==5 && cells[4].text=="A\n\n字B\n" && cells[4].height==3)
        for n in stride(from:0,to:xls.count,by:128) { rejects { try Workbook.read(xls.prefix(n)) } }
        print("PASS ClassBell: times, weeks, HTML, conflicts, reminders, persistence, BIFF8")
    }
}
