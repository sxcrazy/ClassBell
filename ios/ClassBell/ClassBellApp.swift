import SwiftUI
import UserNotifications

@main struct ClassBellApp: App {
    @Environment(\.scenePhase) private var phase
    @StateObject private var model = Model()
    private let foreground = Foreground()

    init() {
        UNUserNotificationCenter.current().delegate = foreground
    }

    var body: some Scene {
        WindowGroup {
            Home()
                .environmentObject(model)
                .environment(\.locale,Locale(identifier:"zh_CN"))
                .environment(\.calendar,Beijing.calendar)
                .environment(\.timeZone,Beijing.zone)
                .tint(.spruce)
                .onAppear { model.refresh() }
                .onChange(of:phase) { _, value in
                    if value == .active { model.refresh() }
                }
        }
    }
}

extension Color {
    static let spruce = Color(red:0.06,green:0.46,blue:0.39)
    static let forest = Color(red:0.065,green:0.29,blue:0.26)
    static let amber = Color(red:1,green:0.86,blue:0.58)
}

enum Page: Identifiable {
    case course(Lesson?), hours, imports, alerts
    var id: String {
        switch self {
        case .course(let item): return item?.id.uuidString ?? "new"
        case .hours: return "hours"
        case .imports: return "imports"
        case .alerts: return "alerts"
        }
    }
}

struct Home: View {
    @EnvironmentObject private var model: Model
    @State private var page: Page?
    @State private var undo = false
    @State private var today = Beijing.day(Date())
    @Environment(\.scenePhase) private var phase
    private var plan: Plan { model.plan }
    private var date: Date { model.selected }
    private var days: [Date] {
        (0..<7).map { Beijing.add($0,to:Beijing.monday(date)) }
    }
    private var weekLabel: String {
        if let monday = plan.monday, let d = Beijing.calendar.dateComponents([.day],from:monday,to:date).day, (0..<224).contains(d) {
            return "第 \(d/7+1) 周 · " + Beijing.label(date,"M 月")
        }
        return Beijing.label(date,"yyyy 年 M 月")
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment:.leading,spacing:18) {
                    if plan.lessons.isEmpty { welcome }
                    else {
                        TimelineView(.everyMinute) { context in nextCard(now:context.date) }
                        Button { page = .alerts } label: {
                            Label(model.plan.enabled ? model.status : "开启课前提醒  ›",systemImage:plan.enabled && model.authorized ? "bell.badge" : "bell.slash")
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth:.infinity,alignment:.leading).padding(13)
                                .background(Color.spruce.opacity(0.10),in:RoundedRectangle(cornerRadius:16))
                        }
                    }
                    calendar
                    HStack {
                        Text(Beijing.label(date)).font(.headline)
                        Spacer()
                        Button { page = .course(nil) } label: { Label("添加",systemImage:"plus") }
                            .buttonStyle(.bordered)
                    }
                    let rows = plan.lessons.filter { $0.date == date }
                    if rows.isEmpty {
                        Label("这天没有安排课程",systemImage:"leaf")
                            .foregroundStyle(.secondary).frame(maxWidth:.infinity).padding()
                    }
                    ForEach(rows) { lesson in
                        Button { page = .course(lesson) } label: { LessonRow(item:lesson,times:plan.times) }
                            .buttonStyle(.plain)
                    }
                    Text("北京时间  ·  课表保存在本机").font(.caption).foregroundStyle(.secondary)
                        .frame(maxWidth:.infinity)
                }
                .frame(maxWidth:620).padding()
            }
            .background(Color(uiColor:.systemGroupedBackground))
            .navigationTitle("课铃")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement:.topBarLeading) {
                    Button("导入") { page = .imports }
                }
                ToolbarItem(placement:.topBarTrailing) {
                    Menu {
                        Button("设置作息",systemImage:"clock") { page = .hours }
                        Button("提醒与锁屏测试",systemImage:"bell") { page = .alerts }
                        if model.archive.backup != nil {
                            Button("撤销上次导入",systemImage:"arrow.uturn.backward") { undo = true }
                        }
                    } label: { Image(systemName:"gearshape").accessibilityLabel("设置") }
                }
            }
            .sheet(item:$page) { choice in
                switch choice {
                case .imports: ImportView()
                case .hours: HourEditor(hours:plan.hours) { hours in
                    var draft = plan
                    draft.hours = hours
                    try model.save(draft)
                }
                case .alerts: AlertSettings()
                case .course(let existing): LessonEditor(existing:existing, date:date)
                }
            }
            .confirmationDialog("恢复上次导入前的课表和设置？导入后的修改会丢失。",isPresented:$undo,titleVisibility:.visible) {
                Button("确认恢复",role:.destructive) {
                    if let backup = model.archive.backup {
                        do { try model.save(backup,undo:true) } catch { model.problem = error.localizedDescription }
                    }
                }
            }
            .alert("课铃",isPresented:Binding(get:{ model.problem != nil },set:{ if !$0 { model.problem = nil } })) {
                Button("知道了") {}
            } message: { Text(model.problem ?? "") }
            .onChange(of:phase) { _, value in if value == .active { updateDay(Date()) } }
            .onReceive(Timer.publish(every:60,on:.main,in:.common).autoconnect()) { updateDay($0) }
            #if DEBUG
            .task {
                if ProcessInfo.processInfo.arguments.contains("-smoke") {
                    let marker = URL.documentsDirectory.appending(path:"ready")
                    try? Data("ClassBell".utf8).write(to:marker)
                }
            }
            #endif
        }
    }

    private func updateDay(_ now: Date) {
        let current = Beijing.day(now)
        if current != today {
            if date == today { model.selected = current }
            today = current
            model.refresh()
        }
    }

    private var welcome: some View {
        VStack(alignment:.leading,spacing:14) {
            Label("欢迎使用课铃",systemImage:"bell.fill").font(.title2.bold()).foregroundStyle(.white)
            Text("导入课表，核对作息，再开启提醒。").foregroundStyle(.white.opacity(0.9))
            Button("从学习通导入") { page = .imports }
                .buttonStyle(.borderedProminent).tint(.amber).foregroundStyle(Color.forest)
            HStack {
                Button("手动添加") { page = .course(nil) }
                Spacer()
                Button("设置作息") { page = .hours }
            }.foregroundStyle(.white)
        }.padding(22).background(Color.forest,in:RoundedRectangle(cornerRadius:24))
    }

    @ViewBuilder private func nextCard(now: Date) -> some View {
        let times = plan.times
        if let lesson = plan.lessons.first(where:{ $0.end(times)>now }) {
            Button { model.selected = lesson.date } label: {
                VStack(alignment:.leading,spacing:10) {
                    HStack {
                        Text(lesson.start(times)<=now ? "正在上课" : "下一堂")
                            .font(.caption.bold()).padding(7).background(.white.opacity(0.17),in:Capsule())
                        Text(Beijing.label(lesson.date)).font(.subheadline)
                        Spacer()
                        Image(systemName:"bell.badge.fill").foregroundStyle(Color.amber)
                    }
                    Text(lesson.name).font(.title2.bold())
                    Text(lesson.place).font(.title.bold()).foregroundStyle(Color.amber)
                    Text(lesson.time(times)+"  ·  "+lesson.span).font(.subheadline.monospacedDigit())
                }
                .multilineTextAlignment(.leading).foregroundStyle(.white)
                .padding(22).background(Color.forest,in:RoundedRectangle(cornerRadius:24))
            }.buttonStyle(.plain)
        } else {
            Text("本机课表中的课程已结束，点「导入」更新课表。").foregroundStyle(.secondary)
        }
    }

    private var calendar: some View {
        VStack(spacing:12) {
            HStack {
                Text(weekLabel).font(.headline)
                Spacer()
                Button("今天") { model.selected = today }
                Button { model.selected = Beijing.add(-7,to:date) } label: {
                    Image(systemName:"chevron.left").frame(width:36,height:40)
                }.accessibilityLabel("上一周")
                Button { model.selected = Beijing.add(7,to:date) } label: {
                    Image(systemName:"chevron.right").frame(width:36,height:40)
                }.accessibilityLabel("下一周")
            }
            HStack(spacing:3) {
                ForEach(days,id:\.self) { day in
                    Button { model.selected = day } label: {
                        VStack(spacing:7) {
                            Text(day == today ? "今" : String(Beijing.label(day,"EEE").suffix(1))).font(.caption)
                            Text(Beijing.label(day,"d")).font(.headline.monospacedDigit())
                            Circle().frame(width:5,height:5).opacity(plan.lessons.contains { $0.date == day } ? 1:0)
                        }.frame(maxWidth:.infinity).padding(.vertical,10)
                            .foregroundStyle(day == date ? Color.white : Color.primary)
                            .background(day == date ? Color.forest : .clear,in:RoundedRectangle(cornerRadius:15))
                    }.accessibilityLabel(Beijing.label(day))
                }
            }.padding(5).background(Color(uiColor:.secondarySystemGroupedBackground),in:RoundedRectangle(cornerRadius:20))
        }
    }
}

struct LessonRow: View {
    let item: Lesson
    let times: [Period]
    var body: some View {
        HStack(spacing:14) {
            VStack(spacing:6) {
                Text(Beijing.clock(times[item.first-1].start)).font(.headline)
                Text(Beijing.clock(times[item.last-1].end)).font(.caption).foregroundStyle(.secondary)
            }.monospacedDigit()
            Capsule().fill(Color.spruce).frame(width:4)
            VStack(alignment:.leading,spacing:5) {
                Text(item.name).font(.headline)
                Text(item.place).foregroundStyle(Color.spruce)
                Text(item.span).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Image(systemName:item.muted ? "bell.slash" : "chevron.right").foregroundStyle(.secondary)
        }.padding().background(Color(uiColor:.secondarySystemGroupedBackground),in:RoundedRectangle(cornerRadius:20))
    }
}
