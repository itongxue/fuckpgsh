import Foundation

/// 纯规则引擎：与界面无关，方便单元测试与逐条核对。
enum Rules {

    private static let phoneRegex = try! NSRegularExpression(pattern: "^1[0-9]{10}$")

    static func isValidPhone(_ phone: String) -> Bool {
        phoneRegex.firstMatch(in: phone, range: NSRange(phone.startIndex..., in: phone)) != nil
    }

    static func maskPhone(_ phone: String) -> String? {
        guard isValidPhone(phone) else { return nil }
        return String(phone.prefix(3)) + "***" + String(phone.suffix(4))
    }

    // 最近设备过滤码 "5" 与详情里的 categoryCode 是两回事。
    // 联网水控上报 "08"，保留对 "04" 的支持。
    static func deviceProblem(category: String, bluetooth: String, payment: String) -> String? {
        if category.isEmpty { return "平台未返回设备类型，请在胖乖生活核实" }
        if !["04", "08"].contains(category) { return "该设备类型暂不支持洗浴" }
        if ["1", "true"].contains(bluetooth) { return "该设备需要蓝牙，请使用胖乖生活" }
        if !["", "0", "false"].contains(bluetooth) { return "无法确定设备连接方式，请在胖乖生活核实" }
        if !["", "after"].contains(payment) { return "当前仅支持先用后付，请在胖乖生活核实付款方式" }
        return nil
    }

    static func sync(status: String, remote: String, expected: String) -> SyncAction {
        if expected.isEmpty || (!remote.isEmpty && remote != expected) { return .verify }
        if status == "2" { return .wait }
        if ["0", "1"].contains(status) && remote == expected { return .settle }
        return .verify
    }

    static func matches(id: String, no: String, seenId: String, seenNo: String) -> Bool {
        if !id.isEmpty && !seenId.isEmpty && id != seenId { return false }
        if !no.isEmpty && !seenNo.isEmpty && no != seenNo { return false }
        return (!id.isEmpty && id == seenId) || (!no.isEmpty && no == seenNo)
    }

    private static let payPriceRegex = try! NSRegularExpression(pattern: "^[0-9]{1,8}([.][0-9]{1,2})?$")
    private static let amountRegex = try! NSRegularExpression(pattern: "^[0-9]{1,8}[.][0-9]{2}$")

    private static func fullMatch(_ regex: NSRegularExpression, _ s: String) -> Bool {
        guard let m = regex.firstMatch(in: s, range: NSRange(s.startIndex..., in: s)) else { return false }
        return m.range == NSRange(s.startIndex..., in: s)
    }

    /// 唯一可用于回执的金额是订单顶层实付金额。
    /// 设备预估价、标价、优惠都不能证明已扣款。
    static func payment(status: String, paid: Bool?, amount: String, payPrice: String = "", hasPaymentRecord: Bool = false) -> Payment {
        let confirmed = paid == true || hasPaymentRecord
        let label: String
        if ["4", "5"].contains(status) {
            label = "退款状态待核实"
        } else if (status == "0" || paid == false) && confirmed {
            label = "支付待核实"
        } else if status == "0" || paid == false {
            label = "未支付"
        } else if status == "1" {
            label = "订单已关闭"
        } else if confirmed && (status.isEmpty || status == "2" || status == "3") {
            label = "已支付"
        } else if status == "3" {
            label = "已完成 · 支付待核实"
        } else {
            label = "支付待核实"
        }

        var yuan = ""
        if fullMatch(payPriceRegex, payPrice), let value = Decimal(string: payPrice) {
            var v = value
            var rounded = Decimal()
            NSDecimalRound(&rounded, &v, 2, .plain)
            yuan = NSDecimalNumber(decimal: rounded).stringValue
            if !yuan.contains(".") { yuan += ".00" }
            // 保证两位小数
            let parts = yuan.split(separator: ".", omittingEmptySubsequences: false)
            if parts.count == 2 && parts[1].count == 1 { yuan += "0" }
        } else if fullMatch(amountRegex, amount) {
            yuan = amount
        }
        return Payment(label: label, amount: label == "已支付" ? yuan : "")
    }

    private static let serverClock: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "Asia/Shanghai")
        f.dateFormat = "yyyy-MM-dd HH:mm:ss"
        f.isLenient = false
        return f
    }()

    static func timestamp(_ value: String) -> Double? {
        guard value.count == 19 else { return nil }
        guard let date = serverClock.date(from: value) else { return nil }
        let ms = date.timeIntervalSince1970 * 1000
        return ms > 0 ? ms : nil
    }

    static func billedInterval(begin: String, end: String) -> Double? {
        guard let start = timestamp(begin), let stopped = timestamp(end) else { return nil }
        let d = stopped - start
        return (d >= 1 && d <= 86_400_000) ? d : nil
    }

    /// 墙钟差值为主，单调时钟纠偏，避免用户改时间造成时长跳变。
    static func elapsed(startWall: Double, startTicks: Double, nowWall: Double, nowTicks: Double) -> Double {
        let wall = max(0, nowWall - startWall)
        guard startTicks > 0, nowTicks > 0 else { return wall }
        let mono = max(0, (nowTicks - startTicks) * 1000)
        // 单调时钟与墙钟差距在 2 秒内时以墙钟为准（单调时钟可能不含休眠）
        if abs(wall - mono) <= 2000 { return wall }
        return mono
    }

    /// 设备结束时是否属于「零金额 / 零用量」。
    /// 原工程 Rules.kt 该函数未被完整抓取，此处按公开规则重建：
    /// 设备确认结束、状态为 0/1、identify 与订单号一致，且金额为 0 或为空。
    static func endedZero(status: String, amount: String, expected: String, identify: String) -> Bool {
        guard ["0", "1"].contains(status), identify == expected else { return false }
        let trimmed = amount.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return true }
        guard let value = Double(trimmed) else { return false }
        return value == 0
    }

    /// 账单查不到时的处置策略。
    /// 原工程 Rules.lookup 未完整抓取，此处按状态机语义重建。
    static func lookup(ended: Bool, zero: Bool, missing: Bool, tries: Int) -> LookupAction {
        if !ended { return tries >= 3 ? .verify : .retry }
        if zero && missing {
            return tries >= 2 ? .noBill : .retry
        }
        if tries >= 6 {
            return missing ? .noBill : .verify
        }
        if !missing && tries >= 2 { return .verify }
        return .retry
    }

    /// 毫秒时长格式化为 mm:ss 或 h:mm:ss
    static func clock(_ ms: Double) -> String {
        let total = Int(max(0, ms) / 1000)
        let h = total / 3600
        let m = (total % 3600) / 60
        let s = total % 60
        if h > 0 { return String(format: "%d:%02d:%02d", h, m, s) }
        return String(format: "%02d:%02d", m, s)
    }
}
