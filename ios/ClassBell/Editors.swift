import SwiftUI
import UniformTypeIdentifiers

struct MinuteField: View {
    let label: String
    @Binding var minutes: Int
    var body: some View {
        DatePicker(label,selection:Binding(get:{
            Beijing.time(minutes,on:Date())
        },set:{ value in
            minutes = Beijing.calendar.component(.hour,from:value)*60 + Beijing.calendar.component(.minute,from:value)
        }),displayedComponents:.hourAndMinute)
    }
}

struct HourEditor: View {
    @Environment(\.dismiss) private var dismiss
    @State private var draft: Hours
    @State private var error = ""
    @State private var reset = false
    let save: (Hours) throws -> Void
    init(hours: Hours, save: @escaping (Hours) throws -> Void) {
        _draft = State(initialValue:hours)
        self.save = save
    }
    var body: some View {
        NavigationStack {
            Form {
                if draft.custom == nil {
                    Section("每节课") {
                        Stepper("上课 \(draft.duration) 分钟",value:$draft.duration,in:1...180)
                        Stepper("课间 \(draft.rest) 分钟",value:$draft.rest,in:0...60)
                    }
                    ForEach(0..<3,id:\.self) { index in
                        Section(Hours.names[index]) {
                            if draft.counts[index] == 0 {
                                Button(index==2 ? "＋ 添加晚课或晚自习" : "＋ 添加课程时段") {
                                    draft.counts[index] = index==2 ? 2 : 4
                                }
                            } else {
                                MinuteField(label:"第一节开始",minutes:$draft.starts[index])
                                Stepper("共 \(draft.counts[index]) 节",value:$draft.counts[index],in:0...20)
                            }
                        }
                    }
                    if let rows = try? draft.periods() {
                        Section("全天 \(rows.count) 节 · 北京时间") {
                            ForEach(rows.indices,id:\.self) { i in
                                LabeledContent("第 \(i+1) 节",value:Beijing.clock(rows[i].start)+" – "+Beijing.clock(rows[i].end))
                            }
                            Button("逐节微调大课间和上下课时间") { draft.custom = rows }
                        }
                    } else {
                        Text("节次重叠或数量不合适，点保存查看原因。").foregroundStyle(.orange)
                    }
                } else {
                    Button("返回快速设置") { reset = true }
                    ForEach((draft.custom ?? []).indices,id:\.self) { i in
                        Section("第 \(i+1) 节") {
                            MinuteField(label:"上课",minutes:minute(i,\.start))
                            MinuteField(label:"下课",minutes:minute(i,\.end))
                        }
                    }
                }
            }
            .navigationTitle("设置作息").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement:.cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement:.confirmationAction) {
                    Button("保存") {
                        do { _ = try draft.periods(); try save(draft); dismiss() }
                        catch { self.error = error.localizedDescription }
                    }
                }
            }
            .confirmationDialog("放弃逐节微调并按原规则生成？",isPresented:$reset,titleVisibility:.visible) {
                Button("重新生成",role:.destructive) { draft.custom = nil }
            }
            .issue($error)
        }
    }
    private func minute(_ i: Int,_ key: WritableKeyPath<Period,Int>) -> Binding<Int> {
        Binding(get:{ draft.custom?[i][keyPath:key] ?? 0 },set:{ draft.custom?[i][keyPath:key] = $0 })
    }
}

extension View {
    func issue(_ text: Binding<String>) -> some View {
        alert("请检查",isPresented:Binding(get:{ !text.wrappedValue.isEmpty },set:{ if !$0 { text.wrappedValue = "" } })) {
            Button("知道了") {}
        } message: { Text(text.wrappedValue) }
    }
}

struct LessonEditor: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var lesson: Lesson
    @State private var interval = 0
    @State private var count = 16
    @State private var error = ""
    @State private var deleting = false
    let existing: Bool
    init(existing: Lesson?, date: Date) {
        self.existing = existing != nil
        _lesson = State(initialValue:existing ?? Lesson(name:"",room:"",date:date,first:1,last:1))
    }
    var body: some View {
        NavigationStack {
            Form {
                Section("课程") {
                    TextField("课程名",text:$lesson.name)
                    TextField("教室或地点",text:$lesson.room)
                    DatePicker("上课日期",selection:$lesson.date,displayedComponents:.date)
                    Picker("从第几节",selection:$lesson.first) {
                        ForEach(1...model.plan.times.count,id:\.self) { i in Text("第 \(i) 节").tag(i) }
                    }.onChange(of:lesson.first) { _, n in lesson.last = max(n,lesson.last) }
                    Picker("到第几节",selection:$lesson.last) {
                        ForEach(lesson.first...model.plan.times.count,id:\.self) { i in Text("第 \(i) 节").tag(i) }
                    }
                    Text(lesson.time(model.plan.times)).foregroundStyle(.secondary)
                }
                if !existing {
                    Section("重复") {
                        Picker("频率",selection:$interval) {
                            Text("仅一次").tag(0)
                            Text("每周").tag(1)
                            Text("每两周").tag(2)
                        }.pickerStyle(.segmented)
                        if interval > 0 {
                            Stepper("共 \(count) 次",value:$count,in:2...32)
                            Text("最后一次  " + Beijing.label(Beijing.add((count-1)*7*interval,to:lesson.date),"yyyy 年 M 月 d 日"))
                        }
                    }
                }
                Toggle("不提醒这堂课",isOn:$lesson.muted)
                if existing { Button("删除这堂课",role:.destructive) { deleting = true } }
            }
            .navigationTitle(existing ? "修改这堂课" : "添加课程").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement:.cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement:.confirmationAction) {
                    Button("保存") {
                        do {
                            let plan = try model.plan.editing(lesson,count:interval==0 ? 1:count,interval:max(interval,1))
                            try model.save(plan)
                            model.selected = Beijing.day(lesson.date)
                            dismiss()
                        } catch { self.error = error.localizedDescription }
                    }.disabled(lesson.name.trimmed.isEmpty)
                }
            }
            .confirmationDialog("只删除这一次的课程和提醒？",isPresented:$deleting,titleVisibility:.visible) {
                Button("确认删除",role:.destructive) {
                    var draft = model.plan
                    draft.lessons.removeAll { $0.id == lesson.id }
                    do { try model.save(draft); dismiss() } catch { self.error = error.localizedDescription }
                }
            }
            .issue($error)
        }
    }
}

private struct CalendarDocument: FileDocument {
    static let type = UTType(filenameExtension:"ics") ?? .plainText
    static var readableContentTypes: [UTType] { [type] }
    let data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents:data) }
}

struct AlertSettings: View {
    @State private var document: CalendarDocument?
    @State private var exporting = false
    @State private var error = ""
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Label(model.status,systemImage:"bell.badge")
                    if !model.notice.isEmpty { Text(model.notice).font(.callout).foregroundStyle(.secondary) }
                    if model.authorized {
                        Toggle("课前提醒",isOn:Binding(get:{model.plan.enabled},set:{ value in model.change { $0.enabled = value } }))
                    } else {
                        Button("开启课前提醒") { Task { await model.enable() } }
                    }
                    Picker("提醒时间",selection:Binding(get:{model.plan.lead},set:{ value in model.change { $0.lead = value } })) {
                        ForEach([0,5,10,15,20,30,45,60],id:\.self) { n in Text(n==0 ? "上课时" : "提前 \(n) 分钟").tag(n) }
                    }
                    Toggle("通知显示课程与教室",isOn:Binding(get:{model.plan.details},set:{ value in model.change { $0.details = value } }))
                } footer: {
                    Text("开启详情后，旁人可能在锁屏看到教室。课铃一次最多安排最近 60 条提醒，每次打开自动补排。")
                }
                Section("锁屏自检") {
                    if model.authorized { Button("30 秒后测试") { Task { await model.test() } } }
                    Button("检查系统通知设置") {
                        if let url = URL(string:UIApplication.openNotificationSettingsURLString) { openURL(url) }
                    }
                    Text("没声音时检查静音和专注模式。锁屏不显示时检查「锁定屏幕」和「显示预览」。").font(.footnote)
                    Button("重新检查并安排提醒") { model.refresh() }
                }
                Section {
                    Button("导出后续课程到日历（.ics）") {
                        do {
                            document = CalendarDocument(data:try CalendarExport.data(model.plan,now:Date()))
                            exporting = true
                        } catch { self.error = error.localizedDescription }
                    }
                } footer: {
                    Text("保存后请自行导入日历并核对提醒。文件包含课程和地点，不受总开关限制。重复导入可能重复提醒。")
                }
            }
            .fileExporter(isPresented:$exporting,document:document,contentType:CalendarDocument.type,defaultFilename:"课铃") { result in
                if case .failure = result { error = "未能保存日历，请重新选择位置。" }
                document = nil
            }
            .issue($error)
            .navigationTitle("提醒").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement:.confirmationAction) { Button("完成") { dismiss() } } }
            .onAppear { model.refresh() }
        }
    }
}
