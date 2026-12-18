import SwiftUI
import UniformTypeIdentifiers

struct ImportView: View {
    @EnvironmentObject private var model: Model
    @Environment(\.dismiss) private var dismiss
    @State private var report: Report?
    @State private var hours = Hours()
    @State private var link = ""
    @State private var filePicker = false
    @State private var adjust = false
    @State private var replace = false
    @State private var alerts = false
    @State private var busy = false
    @State private var error = ""
    @State private var monday: Date?
    @State private var selectedWeek = 1
    @State private var draft: Plan?
    @State private var failure = ""
    @State private var task: Task<Void,Never>?

    var body: some View {
        NavigationStack {
            Form {
                if let report {
                    preview(report)
                } else {
                    Section("第 1 步 · 导入自己的课表") {
                        Text("学习通 → 我的课表 → 右上角「下载」→ 复制链接")
                        SecureField("长按粘贴个人链接",text:$link)
                            .keyboardType(.URL).autocorrectionDisabled().textInputAutocapitalization(.never)
                        PasteButton(payloadType:String.self) { values in
                            if let text = values.first { link = text }
                        }
                        if let host = try? Source.link(link).host {
                            Text("将从 \(host) 读取课表").font(.caption)
                        }
                        Button("读取课表") {
                            let value = link
                            link = ""
                            load { try await SchoolDownload.fetch(Source.link(value)) }
                        }.disabled(link.trimmed.isEmpty)
                    }
                    Section {
                        Button("选择原始 Excel 文件（.xls）") { filePicker = true }
                        Text("个人链接只用于本次读取。需要登录或链接过期时，可以导入文件，也可以回首页手动添加。")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                    if busy { ProgressView("正在读取课表…") }
                }
            }
            .disabled(busy)
            .navigationTitle("导入课表").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement:.cancellationAction) {
                    Button("取消") { task?.cancel(); dismiss() }
                }
            }
            .fileImporter(isPresented:$filePicker,allowedContentTypes:[UTType(filenameExtension:"xls") ?? .data]) { result in
                if case .success(let url) = result { load { try await SchoolDownload.local(url) } }
                else { error = "未能打开文件，请重新选择。" }
            }
            .sheet(isPresented:$adjust) {
                HourEditor(hours:hours) { updated in
                    if let report, try updated.periods().count < report.last {
                        throw Problem("课表用到了第 \(report.last) 节，请补足节数。")
                    }
                    hours = updated
                    rebuild()
                }
            }
            .sheet(isPresented:$alerts,onDismiss:{ dismiss() }) { AlertSettings() }
            .confirmationDialog("将替换本机课表及手动修改。可在设置中撤销一次。",isPresented:$replace,titleVisibility:.visible) {
                Button("替换课表",role:.destructive) { save() }
            }
            .issue($error)
        }.onDisappear { task?.cancel() }
    }

    @ViewBuilder private func preview(_ report: Report) -> some View {
        Section("第 2 步 · 确认周次和作息") {
            Menu("学习通显示本周是第几周？") {
                ForEach(1...32,id:\.self) { w in
                    Button("第 \(w) 周") {
                        monday = Beijing.monday(Date(),week:w)
                        selectedWeek = min(w,report.lastWeek)
                        rebuild()
                    }
                }
            }
            if let monday {
                DatePicker("第 1 周周一",selection:Binding(get:{monday},set:{ value in
                    self.monday = Beijing.monday(value)
                    rebuild()
                }),displayedComponents:.date)
            } else {
                Button("或手动选择第一周日期") { monday = Beijing.monday(Date()); rebuild() }
            }
            if let periods = try? hours.periods() {
                ForEach(0..<3,id:\.self) { g in
                    if hours.counts[g] > 0 {
                        let offset = hours.counts.prefix(g).reduce(0,+)
                        let start = Beijing.clock(periods[offset].start)
                        let end = Beijing.clock(periods[offset+hours.counts[g]-1].end)
                        LabeledContent(Hours.names[g]+" \(hours.counts[g]) 节",value:start+"–"+end)
                    }
                }
            }
            Button("调整作息与逐节微调") { adjust = true }
            if !failure.isEmpty { Text(failure).foregroundStyle(.orange) }
        }
        if let draft {
            Section("共 \(draft.lessons.count) 堂 · 请核对日期和地点") {
                Picker("预览",selection:$selectedWeek) {
                    ForEach(1...report.lastWeek,id:\.self) { w in Text("第 \(w) 周").tag(w) }
                }
                let first = Beijing.add((selectedWeek-1)*7,to:draft.monday!)
                let items = draft.lessons.filter { $0.date >= first && $0.date < Beijing.add(7,to:first) }
                if items.isEmpty { Text("本周没有课程") }
                ForEach(items) { row in
                    VStack(alignment:.leading,spacing:4) {
                        Text(Beijing.label(row.date)+"  "+row.time(draft.times)).font(.caption).foregroundStyle(.secondary)
                        Text(row.name+" · "+row.place)
                    }
                }
            }
            Section {
                Button("确认导入，下一步设置提醒") {
                    if model.plan.lessons.isEmpty { save() } else { replace = true }
                }.font(.headline)
            } footer: { Text("不含未标明节次的备注和实践课程。导入后调课请手动修改或重新导入。") }
        }
    }

    private func load(_ operation: @escaping () async throws -> Report) {
        busy = true
        task = Task {
            defer { busy = false }
            do {
                let result = try await operation()
                guard !Task.isCancelled else { return }
                report = result
                hours = model.plan.hours
                selectedWeek = result.entries.keys.min().map { $0/1000 } ?? 1
                rebuild()
            } catch {
                if !Task.isCancelled { self.error = (error as? Problem)?.message ?? "暂时无法读取，请检查网络或改用原始 .xls。" }
            }
        }
    }

    private func rebuild() {
        draft = nil
        failure = ""
        guard let report else { return }
        if hours.counts.reduce(0,+) < report.last {
            failure = "课表用到了第 \(report.last) 节，请调整节数或添加晚课。"
            return
        }
        guard let monday else { return }
        var base = model.plan
        base.hours = hours
        do { draft = try report.expand(base,monday:monday) }
        catch { failure = error.localizedDescription }
    }

    private func save() {
        guard let draft else { return }
        do {
            try model.save(draft,replacing:true)
            let today = Beijing.day(Date())
            model.selected = (draft.lessons.first { $0.date >= today } ?? draft.lessons.first)?.date ?? today
            alerts = true
        } catch { self.error = error.localizedDescription }
    }
}
