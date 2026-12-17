import Foundation

// MARK: - 基础数据模型

struct Device: Codable, Hashable, Identifiable {
    let id: String
    let name: String
    let site: String

    init(id: String, name: String, site: String = "") {
        self.id = id
        self.name = name
        self.site = site
    }
}

struct Ready: Identifiable, Hashable {
    let device: Device
    let sku: String
    let imei: String
    var id: String { device.id + "|" + sku }
}

// MARK: - 错误

/// 只携带本地文案与短数字状态码，不透传平台原文。
struct Notice: Error, LocalizedError {
    let reason: String
    var expired: Bool = false
    var agreementRequired: Bool = false

    var errorDescription: String? { reason }
    init(_ reason: String, expired: Bool = false, agreementRequired: Bool = false) {
        self.reason = reason
        self.expired = expired
        self.agreementRequired = agreementRequired
    }
}

struct NoDetailError: Error {}

// MARK: - 订单阶段

enum Phase: String, Codable {
    case starting, running, settling, detail, lookup, unknown, verify, archived
}

struct PendingOrder: Codable, Identifiable {
    var device: Device
    var sku: String
    /// 订单起始时间（毫秒时间戳），本机同一订单的标识
    var time: Double
    var phase: Phase
    var orderNo: String = ""
    /// 单调时钟锚点（秒，ProcessInfo.systemUptime）
    var ticks: Double = 0
    var failures: Int = 0
    var durationMs: Double? = nil
    var ended: Bool = false
    var zero: Bool = false
    var orderId: String = ""
    var checks: Int = 0
    var status: String = ""
    var amount: String = ""

    var id: Double { time }

    var isWaiting: Bool { phase == .detail || phase == .settling || phase == .lookup }
    var isRunning: Bool { phase == .running }
    /// 这些阶段允许自动调度轮询
    var autoPolls: Bool {
        [.running, .settling, .detail, .lookup, .unknown].contains(phase)
    }
}

struct OrderRecord: Codable, Identifiable, Hashable {
    var device: Device
    var time: Double
    var orderNo: String = ""
    var orderId: String = ""
    var status: String = ""
    var amount: String = ""
    var durationMs: Double? = nil
    var orderStatusRaw: String = ""

    var id: Double { time }

    var summary: String {
        if amount.isEmpty { return status.isEmpty ? "订单状态待核实" : status }
        return status + " 实付 ¥" + amount
    }

    var durationText: String? {
        guard let d = durationMs else { return nil }
        return "解锁时长 " + Rules.clock(d)
    }
}

// MARK: - 持久化状态

struct AppState: Codable {
    var session: String = ""
    var owner: String = ""
    var maskedPhone: String = ""
    var reauth: String = ""
    var needsAlipaySetup: Bool = false
    var pending: PendingOrder? = nil
    var recent: [Device] = []
    var orders: [OrderRecord] = []
    var favorites: [String: Device] = [:]
}

// MARK: - 平台返回

enum SyncAction {
    case wait
    case settle
    case verify
}

struct Payment {
    let label: String
    let amount: String
}

enum LookupAction {
    case retry, verify, noBill, deferToOrder
}
