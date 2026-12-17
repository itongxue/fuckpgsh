import Foundation
import SwiftUI

/// 全部业务状态机：登录、设备核对、启动、轮询、账单、归档与持久化。
@MainActor
final class AppModel: ObservableObject {

    enum SheetRoute: Identifiable {
        case login
        case confirm(Ready)
        case device(Device)
        case leave(PendingOrder, unused: Bool)
        case signingHelp(String)
        case message(title: String, body: String, feedback: Bool)
        case logoutConfirm

        var id: String {
            switch self {
            case .login: return "login"
            case .confirm(let r): return "confirm-\(r.id)"
            case .device(let d): return "device-\(d.id)"
            case .leave(let o, let unused): return "leave-\(o.time)-\(unused)"
            case .signingHelp: return "signing"
            case .message(let title, _, _): return "message-\(title)"
            case .logoutConfirm: return "logout"
            }
        }
    }

    @Published var state = AppState()
    @Published var tab: Int = 0
    @Published var busyLabel: String? = nil
    @Published var toast: String? = nil
    @Published var sheet: SheetRoute? = nil
    @Published var recentError: String = ""
    @Published var checkingAccount = false
    @Published var now = Date()
    @Published var scanPresented = false
    @Published var lastSMSTime: Date? = nil
    @Published var toastToken = UUID()

    private let vault = Vault()
    private var pollTask: Task<Void, Never>?
    private var clockTask: Task<Void, Never>?
    private var queuedSN: String? = nil
    private var checkedHistory = false
    private var didBootstrap = false
    private var checkedAt: [String: Date] = [:]

    // MARK: 派生属性

    var token: String { state.session }
    var isExpired: Bool { !state.reauth.isEmpty }
    var hasPending: Bool { state.pending != nil }
    var canAttemptWash: Bool { !state.needsAlipaySetup }
    var hasQueuedScan: Bool { queuedSN != nil }

    func clearAlipayFlag() {
        saveState { $0.needsAlipaySetup = false }
    }

    var maskedPhone: String {
        if !state.maskedPhone.isEmpty { return state.maskedPhone }
        return "未登录"
    }

    var favorites: [Device] {
        state.favorites.values.sorted { $0.name < $1.name }
    }

    func isFavorite(_ id: String) -> Bool {
        state.favorites[id] != nil
    }

    // MARK: 生命周期

    init() {
        loadState()
        clockTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 500_000_000)
                guard let self, !Task.isCancelled else { return }
                self.now = Date()
            }
        }
    }

    private func loadState() {
        guard let data = vault.load(), let decoded = try? JSONDecoder().decode(AppState.self, from: data) else { return }
        state = decoded
    }

    private func persist() {
        do {
            let data = try JSONEncoder().encode(state)
            try vault.save(data)
        } catch {
            showToast((error as? Notice)?.reason ?? "本地保存失败，请先在胖乖生活核对订单")
        }
    }

    private func saveState(_ mutate: (inout AppState) -> Void) {
        var next = state
        mutate(&next)
        state = next
        persist()
    }

    func onAppear() async {
        guard !didBootstrap else { return }
        didBootstrap = true
        if !token.isEmpty && state.pending == nil {
            await checkSavedSession()
        }
        await updateHistory(force: false)
    }

    func onForeground() async {
        if let p = state.pending, p.phase == .running || p.isWaiting {
            await recover(manual: false)
        } else if !token.isEmpty && state.pending == nil {
            await updateHistory(force: false)
        }
    }

    func showToast(_ message: String) {
        toast = message
        toastToken = UUID()
    }

    func elapsed(for o: PendingOrder) -> Double {
        Rules.elapsed(
            startWall: o.time,
            startTicks: o.ticks,
            nowWall: now.timeIntervalSince1970 * 1000,
            nowTicks: ProcessInfo.processInfo.systemUptime
        )
    }

    // MARK: 会话

    private func expireSession(_ notice: Notice, previous: String) {
        guard state.session == previous else { return }
        pollTask?.cancel()
        saveState { s in
            s.session = ""
            s.reauth = notice.reason
        }
        queuedSN = nil
        recentError = ""
        checkedHistory = false
        sheet = .login
    }

    private func checkSavedSession() async {
        let previous = token
        guard !previous.isEmpty, state.pending == nil else { return }
        checkingAccount = true
        defer { checkingAccount = false }
        do {
            let list = try await Platform(token: previous).recent()
            guard previous == token, state.pending == nil, busyLabel == nil else { return }
            recentError = ""
            saveState { $0.recent = list }
            await updateHistory(force: false)
        } catch {
            guard previous == token else { return }
            if let n = error as? Notice, n.expired {
                expireSession(n, previous: previous)
            } else if state.pending == nil {
                recentError = recentFailure(error)
            }
        }
    }

    private func recentFailure(_ error: Error) -> String {
        if let n = error as? Notice { return n.reason }
        if let u = error as? URLError {
            return u.code == .timedOut ? "连接平台超时，请检查网络后重试。" : "暂时无法连接平台，请检查网络后重试。"
        }
        return "平台返回的设备数据无法读取，仍可扫码。"
    }

    // MARK: 统一错误处理

    private func handleFlowError(_ error: Error, title: String = "操作未完成") {
        if let n = error as? Notice {
            if n.expired && !token.isEmpty {
                expireSession(n, previous: token)
                return
            }
            if n.agreementRequired {
                saveState { $0.needsAlipaySetup = true }
                sheet = .signingHelp(n.reason)
                return
            }
            if state.pending != nil {
                sheet = .message(
                    title: "订单状态待核实，请勿重复启动",
                    body: n.reason + "\n请先在设备和胖乖生活核实，切勿重复启动。",
                    feedback: true
                )
            } else {
                sheet = .message(title: title, body: n.reason, feedback: true)
            }
            return
        }
        if error is NoDetailError {
            showToast("暂未查到账单，请稍后再试。")
            return
        }
        if let u = error as? URLError {
            let msg = u.code == .timedOut ? "连接平台超时，请检查网络后重试。" : "暂时无法连接平台，请检查网络后重试。"
            if state.pending != nil {
                sheet = .message(title: "订单状态待核实，请勿重复启动", body: msg + "\n请先在设备和胖乖生活核实，切勿重复启动。", feedback: true)
            } else {
                showToast(msg)
            }
            return
        }
        showToast("平台返回了无法读取的数据，请稍后再试。")
    }

    // MARK: 登录

    func presentLogin() {
        queuedSN = nil
        sheet = .login
    }

    func requestSMS(phone: String) async -> String? {
        guard Rules.isValidPhone(phone) else { return "请输入 11 位手机号" }
        if isExpired && !state.owner.isEmpty && Vault.accountKey(phone: phone) != state.owner {
            return "请使用原账号手机号登录"
        }
        if let last = lastSMSTime, Date().timeIntervalSince(last) < 60 {
            return "请稍后再试"
        }
        do {
            try await Platform().sms(phone: phone)
            lastSMSTime = Date()
            return nil
        } catch {
            if let n = error as? Notice { return n.reason }
            return "发送验证码失败，请检查网络后重试。"
        }
    }

    func smsCooldownRemaining() -> Int {
        guard let last = lastSMSTime else { return 0 }
        let remain = 60 - Int(Date().timeIntervalSince(last))
        return max(0, remain)
    }

    /// 返回错误文案；nil 表示已提交（登录结果通过 sheet/busy 状态反映）
    func performLogin(phone: String, code: String, agreed: Bool) -> String? {
        guard Rules.isValidPhone(phone) else { return "请输入 11 位手机号" }
        if isExpired && !state.owner.isEmpty && Vault.accountKey(phone: phone) != state.owner {
            return "请使用原账号手机号登录"
        }
        let needAgree = isExpired && state.owner.isEmpty && (state.pending != nil || !state.favorites.isEmpty || !state.orders.isEmpty)
        if needAgree && !agreed {
            return "请先勾选确认使用原账号恢复本机收藏与订单"
        }
        guard code.range(of: "^[0-9]{4,8}$", options: .regularExpression) != nil else {
            return "请输入 4-8 位数字验证码"
        }
        sheet = nil
        busyLabel = "正在登录"
        let wasExpired = isExpired
        let previous = token
        Task {
            do {
                var api = Platform()
                let newToken = try await api.login(phone: phone, code: code)
                busyLabel = nil
                let owner = Vault.accountKey(phone: phone)
                let masked = Rules.maskPhone(phone) ?? ""
                saveState { s in
                    s.session = newToken
                    s.owner = owner
                    s.maskedPhone = masked
                    s.reauth = ""
                    if wasExpired { s.recent = [] }
                }
                _ = previous
                tab = 0
                recentError = ""
                checkedHistory = false
                if state.pending != nil {
                    schedule(0.5)
                } else if let sn = queuedSN {
                    queuedSN = nil
                    await resolve(sn)
                } else {
                    await refresh()
                }
            } catch {
                busyLabel = nil
                if let n = error as? Notice {
                    sheet = .message(title: "登录失败", body: n.reason, feedback: true)
                } else if let u = error as? URLError {
                    let msg = u.code == .timedOut ? "连接平台超时，请检查网络后重试。" : "暂时无法连接平台，请检查网络后重试。"
                    sheet = .message(title: "登录失败", body: msg, feedback: true)
                } else {
                    sheet = .message(title: "登录失败", body: "平台返回了无法读取的数据，请稍后再试。", feedback: true)
                }
            }
        }
        return nil
    }

    // MARK: 最近设备

    func refresh() async {
        guard !token.isEmpty else {
            presentLogin()
            return
        }
        busyLabel = "正在同步最近设备"
        defer { busyLabel = nil }
        do {
            let list = try await Platform(token: token).recent()
            recentError = ""
            saveState { $0.recent = list }
        } catch {
            if let n = error as? Notice, n.expired {
                expireSession(n, previous: token)
                return
            }
            recentError = recentFailure(error)
        }
        await updateHistory(force: false)
    }

    // MARK: 扫码与设备核对

    func openScanner() {
        if !canAttemptWash {
            sheet = .signingHelp("平台提示需先完成支付宝免密支付签约。")
            return
        }
        scanPresented = true
    }

    func handleScanned(code: String) async {
        guard let sn = QRCode.serial(from: code) else {
            showToast("未识别到洗浴设备码，请扫描机器屏幕上的二维码。")
            return
        }
        if token.isEmpty {
            queuedSN = sn
            sheet = .login
            return
        }
        await resolve(sn)
    }

    func resolve(_ sn: String) async {
        guard canAttemptWash else {
            sheet = .signingHelp("平台提示需先完成支付宝免密支付签约。")
            return
        }
        busyLabel = "正在核对扫码设备"
        defer { busyLabel = nil }
        do {
            var api = Platform(token: token)
            let scanned = try await api.scan(sn: sn)
            let ready = try await api.inspect(scanned)
            presentConfirm(ready)
        } catch {
            handleFlowError(error, title: "核对设备失败")
        }
    }

    private func presentConfirm(_ ready: Ready) {
        guard state.pending == nil else {
            sheet = .message(title: "请返回首页重新选择设备", body: "当前有进行中的订单，请先处理。", feedback: false)
            return
        }
        checkedAt[ready.id] = Date()
        sheet = .confirm(ready)
    }

    func choose(_ device: Device) {
        if token.isEmpty {
            queuedSN = nil
            sheet = .login
            return
        }
        if state.pending != nil {
            tab = 0
            return
        }
        sheet = .device(device)
    }

    /// 从设备操作弹窗发起核对
    func inspectFromDeviceSheet(_ device: Device) {
        sheet = nil
        Task {
            guard canAttemptWash else {
                sheet = .signingHelp("平台提示需先完成支付宝免密支付签约。")
                return
            }
            if token.isEmpty {
                sheet = .login
                return
            }
            busyLabel = "正在读取设备信息"
            defer { busyLabel = nil }
            do {
                let api = Platform(token: token)
                let ready = try await api.inspect(device)
                presentConfirm(ready)
            } catch {
                handleFlowError(error, title: "读取设备信息失败")
            }
        }
    }

    func toggleFavorite(_ device: Device) {
        saveState { s in
            if s.favorites[device.id] != nil {
                s.favorites.removeValue(forKey: device.id)
            } else {
                s.favorites[device.id] = device
            }
        }
    }

    func startUse(_ ready: Ready) {
        guard state.pending == nil, !token.isEmpty, canAttemptWash else { return }
        if let t = checkedAt[ready.id], Date().timeIntervalSince(t) > 60 {
            sheet = .message(title: "设备核对已过期", body: "请重新核对设备后再开始用水。", feedback: false)
            return
        }
        tab = 0
        busyLabel = "正在检查设备与后付渠道"
        Task {
            do {
                var api = Platform(token: token)
                try await api.prepare(ready)
                let startMs = Date().timeIntervalSince1970 * 1000
                var pending = PendingOrder(device: ready.device, sku: ready.sku, time: startMs, phase: .starting)
                saveState { $0.pending = pending }

                busyLabel = "正在启动，请勿重复操作"
                let orderNo = try await api.unlock(sku: ready.sku)
                let runningMs = Date().timeIntervalSince1970 * 1000
                pending.orderNo = orderNo
                pending.phase = .running
                pending.time = runningMs
                pending.ticks = ProcessInfo.processInfo.systemUptime
                pending.failures = 0
                saveState { s in
                    guard s.pending?.time == startMs else { return }
                    s.pending = pending
                    var recent = [ready.device] + s.recent.filter { $0.id != ready.device.id }
                    if recent.count > 30 { recent = Array(recent.prefix(30)) }
                    s.recent = recent
                }
                busyLabel = nil
                schedule(3)
            } catch {
                busyLabel = nil
                handleFlowError(error, title: "启动失败")
            }
        }
    }

    // MARK: 轮询

    func schedule(_ delay: Double) {
        pollTask?.cancel()
        guard !token.isEmpty, let p = state.pending, p.autoPolls else { return }
        let nanos = UInt64(max(0, delay) * 1_000_000_000)
        pollTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: nanos)
            guard let self, !Task.isCancelled else { return }
            await self.pollTick()
        }
    }

    private func pollTick() async {
        guard state.pending != nil, token.isEmpty == false else { return }
        if busyLabel != nil || sheet != nil {
            schedule(3)
            return
        }
        await recover(manual: false)
    }

    func recover(manual: Bool) async {
        guard !token.isEmpty, let o = state.pending else { return }
        pollTask?.cancel()
        guard o.phase == .running else {
            if o.orderNo.isEmpty {
                showToast("启动结果未知，请在设备上确认已停止后退出")
                return
            }
            await query(o)
            return
        }
        do {
            var api = Platform(token: token)
            let status = try await api.sync(sku: o.sku)
            guard let current = state.pending, current.time == o.time else { return }
            switch Rules.sync(status: status.status, remote: status.identify, expected: o.orderNo) {
            case .wait:
                if current.failures != 0 {
                    saveState { s in s.pending?.failures = 0 }
                }
                if manual { showToast("设备仍在使用中") }
                schedule(3)
            case .settle:
                var p = stopped(current)
                p.phase = .settling
                p.ended = true
                p.zero = Rules.endedZero(status: status.status, amount: status.amount, expected: o.orderNo, identify: status.identify)
                saveState { $0.pending = p }
                await createBill(p, identify: status.identify)
            case .verify:
                var p = current
                p.phase = .unknown
                saveState { $0.pending = p }
                schedule(1)
            }
        } catch {
            guard let current = state.pending, current.time == o.time else { return }
            if let n = error as? Notice, n.expired {
                expireSession(n, previous: token)
                return
            }
            let failures = min(current.failures + 1, 5)
            saveState { $0.pending?.failures = failures }
            if manual || failures == 1 {
                showToast("暂时无法获取状态，将自动重试")
            }
            schedule(Double(min(3000 * failures, 15000)) / 1000)
        }
    }

    private func createBill(_ o: PendingOrder, identify: String) async {
        do {
            var api = Platform(token: token)
            let orderId = try await api.after(orderNo: identify)
            guard let current = state.pending, current.time == o.time else { return }
            var p = current
            p.phase = .detail
            p.orderId = orderId
            saveState { $0.pending = p }
            await query(p)
        } catch {
            guard let current = state.pending, current.time == o.time else { return }
            if let n = error as? Notice, n.expired {
                expireSession(n, previous: token)
                return
            }
            var p = current
            p.phase = .lookup
            saveState { $0.pending = p }
            schedule(0.9)
        }
    }

    func query(_ o: PendingOrder) async {
        let current = state.pending?.time == o.time
        if current { pollTask?.cancel() }
        let base = OrderRecord(
            device: o.device,
            time: o.time,
            orderNo: o.orderNo,
            orderId: o.orderId,
            status: o.status,
            amount: o.amount,
            durationMs: o.durationMs
        )
        if current && base.orderNo.isEmpty {
            await lookupFailed(o, missing: true)
            return
        }
        do {
            var api = Platform(token: token)
            let updated = try await api.detail(base)
            if let currentPending = state.pending, currentPending.time == o.time {
                if updated.amount.isEmpty,
                   ["支付待核实", "已完成 · 支付待核实", "未支付", "已支付"].contains(updated.status),
                   currentPending.checks < 2 {
                    var p = currentPending
                    p.checks += 1
                    p.status = updated.status
                    p.amount = updated.amount
                    p.orderId = updated.orderId
                    if let d = updated.durationMs { p.durationMs = d }
                    p.phase = .detail
                    saveState { $0.pending = p }
                    schedule(2.8)
                } else {
                    archive(updated, destination: 1)
                }
            } else if let idx = state.orders.firstIndex(where: { $0.time == updated.time }) {
                saveState { s in
                    if s.orders.indices.contains(idx) { s.orders[idx] = updated }
                }
            }
        } catch is NoDetailError {
            if current {
                await lookupFailed(o, missing: true)
            } else {
                showToast("暂未查到账单，请稍后再试。")
            }
        } catch {
            if let n = error as? Notice, n.expired {
                expireSession(n, previous: token)
                return
            }
            if current {
                if let n = error as? Notice {
                    showToast(n.reason)
                } else {
                    showToast("暂时无法更新账单")
                }
                if state.pending?.time == o.time {
                    schedule(3)
                }
            } else if let n = error as? Notice {
                showToast(n.reason)
            } else {
                showToast("暂时无法更新账单")
            }
        }
    }

    private func lookupFailed(_ o: PendingOrder, missing: Bool) async {
        let tries = o.checks + 1
        let ended = o.ended || [.settling, .detail, .lookup].contains(o.phase)
        let zero = o.zero && o.orderId.isEmpty
        let action = Rules.lookup(ended: ended, zero: zero, missing: missing, tries: tries)
        var next = o
        next.checks = tries
        switch action {
        case .retry:
            saveState { $0.pending = next }
            schedule(3 * Double(tries))
        case .verify:
            next.phase = .verify
            saveState { $0.pending = next }
            showToast("未能确认设备状态。请核对机器，已停止可退出本次。")
        case .noBill:
            if next.status.isEmpty { next.status = "设备已结束 · 暂无账单" }
            archive(next, destination: 0)
            showToast("设备已结束，暂未查到账单")
        case .deferToOrder:
            if next.status.isEmpty { next.status = "已结束 · 账单待核实" }
            archive(next, destination: 1)
            showToast("设备已结束，稍后可在订单页刷新")
        }
    }

    // MARK: 归档与离开

    private func stopped(_ o: PendingOrder) -> PendingOrder {
        var p = o
        if p.durationMs == nil && p.phase == .running {
            p.durationMs = elapsed(for: o)
        }
        return p
    }

    private func archive(_ record: OrderRecord, destination: Int) {
        pollTask?.cancel()
        var merged = record
        if merged.status.isEmpty { merged.status = "订单状态待核实" }
        saveState { s in
            s.pending = nil
            var orders = [merged] + s.orders.filter { $0.time != merged.time }
            orders.sort { $0.time > $1.time }
            if orders.count > 80 { orders = Array(orders.prefix(80)) }
            s.orders = orders
        }
        sheet = nil
        tab = destination
    }

    func archivePending(_ o: PendingOrder, destination: Int) {
        guard let current = state.pending, current.time == o.time else {
            sheet = nil
            return
        }
        let record = OrderRecord(
            device: o.device,
            time: o.time,
            orderNo: o.orderNo,
            orderId: o.orderId,
            status: o.status,
            amount: o.amount,
            durationMs: o.durationMs
        )
        archive(record, destination: destination)
    }

    func requestLeave(_ o: PendingOrder, unused: Bool) {
        sheet = .leave(o, unused: unused)
    }

    func confirmLeave(_ o: PendingOrder, unused: Bool) {
        guard let current = state.pending, current.time == o.time else {
            sheet = nil
            return
        }
        var p = stopped(current)
        p.phase = .archived
        p.status = unused ? "自报未用水 · 账单待核实" : "已结束 · 账单待核实"
        archivePending(p, destination: 0)
    }

    // MARK: 历史订单刷新（只读）

    func updateHistory(force: Bool) async {
        guard !checkingAccount, busyLabel == nil, !token.isEmpty, state.pending == nil else { return }
        guard !checkedHistory || force else { return }
        let candidates: [OrderRecord] = state.orders
            .filter { !$0.orderNo.isEmpty && (force || $0.amount.isEmpty || $0.durationMs == nil) }
            .prefix(force ? 8 : 3)
            .map { $0 }
        if candidates.isEmpty {
            if force { showToast("暂未查到可更新的账单") }
            return
        }
        checkedHistory = true
        let previous = token
        var updates: [OrderRecord] = []
        var expiredNotice: Notice? = nil
        var api = Platform(token: previous)
        for row in candidates {
            do {
                let updated = try await api.detail(row)
                updates.append(updated)
            } catch let n as Notice {
                if n.expired {
                    expiredNotice = n
                    break
                }
            } catch {
                continue
            }
        }
        guard token == previous else { return }
        if let e = expiredNotice, busyLabel == nil, state.pending == nil {
            expireSession(e, previous: previous)
            return
        }
        guard state.pending == nil else { return }
        if !updates.isEmpty {
            saveState { s in
                for new in updates {
                    guard let idx = s.orders.firstIndex(where: { $0.time == new.time }) else { continue }
                    let old = s.orders[idx]
                    if old.orderNo != new.orderNo { continue }
                    var merged = new
                    if !old.amount.isEmpty && new.amount.isEmpty && new.status.contains("待核实") {
                        merged.amount = old.amount
                    }
                    s.orders[idx] = merged
                }
            }
        }
        if force {
            if let e = expiredNotice {
                showToast(e.reason)
            } else if updates.isEmpty {
                showToast("暂未查到可更新的账单")
            } else {
                showToast("已更新可查询的订单")
            }
        }
    }

    func refreshOrder(_ order: OrderRecord) async {
        guard !token.isEmpty, order.orderNo.isEmpty == false else { return }
        busyLabel = "正在查询订单"
        defer { busyLabel = nil }
        do {
            var api = Platform(token: token)
            let updated = try await api.detail(order)
            guard let idx = state.orders.firstIndex(where: { $0.time == updated.time }) else { return }
            saveState { s in
                if s.orders.indices.contains(idx) { s.orders[idx] = updated }
            }
        } catch let n as Notice {
            if n.expired {
                expireSession(n, previous: token)
            } else {
                showToast(n.reason)
            }
        } catch is NoDetailError {
            showToast("暂未查到账单，请稍后再查。")
        } catch {
            showToast("暂时无法更新账单")
        }
    }

    // MARK: 退出登录

    func requestLogout() {
        guard state.pending == nil else {
            showToast("请先核实进行中的订单")
            return
        }
        sheet = .logoutConfirm
    }

    func confirmLogout() {
        pollTask?.cancel()
        vault.clear()
        state = AppState()
        queuedSN = nil
        checkedHistory = false
        recentError = ""
        tab = 0
        sheet = nil
    }

    func dismissSheet() {
        sheet = nil
        if state.pending?.phase == .running || state.pending?.autoPolls == true {
            schedule(0.3)
        }
    }
}
