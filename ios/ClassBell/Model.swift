import SwiftUI
import UserNotifications

struct Archive: Codable {
    var plan = Plan()
    var backup: Plan?
}

@MainActor final class Model: ObservableObject {
    @Published private(set) var archive = Archive()
    @Published var problem: String?
    @Published var authorized = false
    @Published var notice = ""
    @Published var status = "正在检查通知设置…"
    @Published var selected = Beijing.day(Date())
    var plan: Plan { archive.plan }
    private let center = UNUserNotificationCenter.current()
    private let file = URL.applicationSupportDirectory.appending(path:"Schedule.json")
    private var refreshing = false
    private var needsRefresh = false
    private var readFailed = false

    init() {
        guard FileManager.default.fileExists(atPath:file.path) else { return }
        do {
            var saved = try JSONDecoder().decode(Archive.self,from:Data(contentsOf:file))
            saved.plan = try saved.plan.checked()
            saved.backup = try saved.backup?.checked()
            archive = saved
        } catch {
            readFailed = true
            problem = "暂时无法读取本机课表，已暂停写入。请解锁后重新打开课铃。"
        }
    }

    func save(_ draft: Plan, replacing: Bool = false, undo: Bool = false) throws {
        guard !readFailed else { throw Problem("请重新打开课铃后再试。") }
        let checked = try draft.checked()
        var updated = archive
        if replacing { updated.backup = plan }
        if undo { updated.backup = nil }
        updated.plan = checked
        do {
            try FileManager.default.createDirectory(at:file.deletingLastPathComponent(),withIntermediateDirectories:true)
            try JSONEncoder().encode(updated).write(to:file,options:[.atomic,.completeFileProtectionUntilFirstUserAuthentication])
        } catch { throw Problem("保存失败，请检查剩余空间。") }
        archive = updated
        refresh()
    }

    func change(_ edit: (inout Plan) -> Void) {
        var draft = plan
        edit(&draft)
        do { try save(draft) } catch { problem = error.localizedDescription }
    }

    func enable() async {
        do {
            let ok = try await center.requestAuthorization(options:[.alert,.sound])
            if ok { change { $0.enabled = true } }
            else { refresh() }
        } catch { problem = "暂时无法请求通知权限，请在系统设置里检查课铃。" }
    }

    func test() async {
        let content = UNMutableNotificationContent()
        content.title = "课铃 · 锁屏测试"
        content.body = "如果看见这条通知，请再确认是否听到提示音。"
        content.sound = .default
        do {
            try await center.add(UNNotificationRequest(identifier:"test",content:content,
                trigger:UNTimeIntervalNotificationTrigger(timeInterval:30,repeats:false)))
            notice = "请立即锁屏，等 40 秒后点亮屏幕查看。"
        } catch { notice = "测试未能安排，请检查通知权限。" }
    }

    // Sequential reconciliation prevents a stale edit from overwriting newer requests.
    func refresh() {
        guard !readFailed else { return }
        needsRefresh = true
        guard !refreshing else { return }
        refreshing = true
        Task {
            defer { refreshing = false }
            while needsRefresh {
                needsRefresh = false
                await sync()
            }
        }
    }

    private func sync() async {
        let settings = await center.notificationSettings()
        authorized = settings.authorizationStatus == .authorized
        var warnings = [String]()
        if settings.authorizationStatus == .denied { warnings.append("系统通知已关闭，请打开设置允许通知。") }
        if authorized && settings.lockScreenSetting == .disabled { warnings.append("锁屏显示已关闭。") }
        if authorized && settings.soundSetting == .disabled { warnings.append("通知声音已关闭。") }
        notice = warnings.joined()
        let all = authorized ? plan.reminders(now:Date()) : []
        let wanted = Array(all.prefix(60))
        var pending = await center.pendingNotificationRequests()
        if needsRefresh { return }
        let ids = Set(wanted.map(\.id))
        let stale = pending.map(\.identifier).filter { $0.hasPrefix("class.") && !ids.contains($0) }
        if !stale.isEmpty { center.removePendingNotificationRequests(withIdentifiers:stale) }
        var failures = 0
        for row in wanted {
            if needsRefresh { return }
            if let existing = pending.first(where: { $0.identifier == row.id }),
               existing.content.title == row.title, existing.content.body == row.body,
               let old = (existing.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate(),
               abs(old.timeIntervalSince(row.date)) < 1 { continue }
            let content = UNMutableNotificationContent()
            content.title = row.title
            content.body = row.body
            content.sound = .default
            var clock = Beijing.calendar.dateComponents([.year,.month,.day,.hour,.minute,.second],from:row.date)
            clock.timeZone = Beijing.zone
            clock.calendar = Beijing.calendar
            do {
                try await center.add(UNNotificationRequest(identifier:row.id,content:content,
                    trigger:UNCalendarNotificationTrigger(dateMatching:clock,repeats:false)))
            } catch { failures += 1 }
        }
        pending = await center.pendingNotificationRequests()
        if needsRefresh { return }
        let active = Set(pending.map(\.identifier)).intersection(ids)
        if !plan.enabled { status = "课前提醒已关闭" }
        else if !authorized { status = "等待通知权限" }
        else if failures > 0 || active.count != wanted.count {
            status = "已安排 \(active.count) 条，部分提醒未能安排，请重试。"
        } else if let last = wanted.last {
            status = "已安排 \(active.count) 条，至 \(Beijing.label(last.date))。"
            if all.count > wanted.count { status += " 还有 \(all.count-wanted.count) 条，请在此之前打开课铃补排。" }
        } else { status = "暂无待提醒课程，请核对日期、提前量与单堂静音。" }
    }
}

final class Foreground: NSObject, UNUserNotificationCenterDelegate {
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner,.list,.sound])
    }
}
