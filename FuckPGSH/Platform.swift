import Foundation
import CoreFoundation

// MARK: - JSON 取值扩展（对齐 Kotlin 的 field/need 语义）

extension Dictionary where Key == String, Value == Any {

    func field(_ key: String) -> String {
        guard let raw = self[key], !(raw is NSNull) else { return "" }
        if let s = raw as? String {
            return s.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let n = raw as? NSNumber {
            if CFGetTypeID(n) == CFBooleanGetTypeID() {
                return n.boolValue ? "true" : "false"
            }
            return n.stringValue
        }
        return String(describing: raw).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    func need(_ key: String) throws -> String {
        let v = field(key)
        if v.isEmpty { throw Notice("平台缺少必要信息，请在胖乖生活核对") }
        return v
    }

    func boolValue(_ key: String) -> Bool? {
        guard let raw = self[key], !(raw is NSNull) else { return nil }
        if let b = raw as? Bool { return b }
        if let n = raw as? NSNumber { return n.boolValue }
        if let s = raw as? String {
            if ["1", "true"].contains(s.lowercased()) { return true }
            if ["0", "false"].contains(s.lowercased()) { return false }
        }
        return nil
    }
}

struct SyncStatus {
    let status: String
    let identify: String
    let amount: String
}

// MARK: - 平台接口（与 Service.kt 中 Platform 对齐）

struct Platform {
    var token: String = ""

    private static let base = "https://userapi.qiekj.com/"

    private func formEncode(_ s: String) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._*")
        let encoded = s.addingPercentEncoding(withAllowedCharacters: allowed) ?? s
        return encoded.replacingOccurrences(of: " ", with: "+")
    }

    /// POST application/x-www-form-urlencoded，返回 data 字段（可能是字典、数组、布尔或 NSNull）
    private func post(_ path: String, _ params: [(String, String)]) async throws -> Any {
        var form = params
        if !token.isEmpty { form.append(("token", token)) }
        let bodyString = form.map { formEncode($0.0) + "=" + formEncode($0.1) }.joined(separator: "&")
        let body = Data(bodyString.utf8)

        guard let url = URL(string: Platform.base + path) else {
            throw Notice("平台请求失败\n地址无效")
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 12)
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.httpBody = body
        request.setValue("application/x-www-form-urlencoded;charset=UTF-8", forHTTPHeaderField: "Content-Type")
        request.setValue(String(Int64(Date().timeIntervalSince1970 * 1000)), forHTTPHeaderField: "timestamp")
        request.setValue("1.59.3", forHTTPHeaderField: "Version")
        request.setValue(token.isEmpty ? "android_app" : "channel", forHTTPHeaderField: "channel")
        request.setValue("Apple", forHTTPHeaderField: "phoneBrand")
        if !token.isEmpty {
            request.setValue(token, forHTTPHeaderField: "token")
            request.setValue(token, forHTTPHeaderField: "Authorization")
        }

        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 12
        config.httpAdditionalHeaders = ["Accept": "application/json"]
        let session = URLSession(configuration: config)

        let (data, response) = try await session.data(for: request)

        let http = (response as? HTTPURLResponse)?.statusCode ?? 0
        let authenticated = !token.isEmpty
        if !(200...299).contains(http) {
            try PlatformError.check(path: path, authenticated: authenticated, http: http)
        }

        guard let obj = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw Notice("\(PlatformError.stages[path] ?? "平台请求")失败（HTTP \(http)）\n平台返回了无法读取的数据。")
        }
        let code = obj.field("code")
        let messages = [obj.field("msg"), obj.field("message")].filter { !$0.isEmpty }
        if !["0", "200"].contains(code),
           PlatformError.emptyHistoryResponse(path: path, http: http, code: code, messages: messages) {
            return [Any]()
        }
        try PlatformError.check(path: path, authenticated: authenticated, http: http, code: code, message: messages.joined(separator: " "))
        return obj["data"] ?? NSNull()
    }

    // MARK: 业务接口

    func sms(phone: String) async throws {
        _ = try await post("common/sms/sendCode", [("phone", phone), ("template", "reg")])
    }

    func login(phone: String, code: String) async throws -> String {
        let data = try await post("user/reg", [("channel", "android_app"), ("phone", phone), ("verify", code)])
        guard let dict = data as? [String: Any] else {
            throw Notice("登录失败\n平台缺少必要信息，请在胖乖生活核对")
        }
        return try dict.need("token")
    }

    func recent() async throws -> [Device] {
        let data = try await post("goods/latestUsed", [("categoryCode", "5")])
        return try Platform.parseRecentDevices(data)
    }

    func scan(sn: String) async throws -> Device {
        let data = try await post("goods/scan/v2", [("SN", sn)])
        guard let info = data as? [String: Any] else {
            throw Notice("识别设备码失败\n平台返回了无法识别的数据。")
        }
        let jump = info.field("jumpToAlipayFlag2")
        if ["1", "true"].contains(jump) {
            throw Notice("请使用支付宝扫描该设备")
        }
        return Device(id: try info.need("id"), name: info.field("goodsName"), site: info.field("shopName"))
    }

    func inspect(_ d: Device) async throws -> Ready {
        let rawSkus = try await post("goods/normal/skus", [("goodsId", d.id)])
        let skus = (rawSkus as? [Any])?.compactMap { $0 as? [String: Any] } ?? []
        guard skus.count == 1, let sku = skus.first else {
            throw Notice("没有唯一计费规格，请在胖乖生活选择")
        }
        if ["false", "0"].contains(sku.field("scanAvailable")) {
            throw Notice("设备暂不可用")
        }
        let rawDetail = try await post("goods/normal/details", [("goodsId", d.id)])
        guard let o = rawDetail as? [String: Any] else {
            throw Notice("读取设备信息失败\n平台返回了无法识别的数据。")
        }
        let returnedId = o.field("goodsId")
        if !returnedId.isEmpty && returnedId != d.id {
            throw Notice("设备编号不一致")
        }
        if let problem = Rules.deviceProblem(category: o.field("categoryCode"), bluetooth: o.field("isBluetooth"), payment: o.field("payment")) {
            throw Notice(problem)
        }
        var name = o.field("name")
        if name.isEmpty { name = o.field("goodsName") }
        if name.isEmpty { name = d.name }
        if name.isEmpty { throw Notice("无法核对设备名称") }
        var site = o.field("shopName")
        if site.isEmpty { site = d.site }
        return Ready(device: Device(id: d.id, name: name, site: site), sku: try sku.need("skuId"), imei: try o.need("imei"))
    }

    func prepare(_ r: Ready) async throws {
        let risk = try await post("userIntegral/checkUserIsRisk", [])
        if let b = risk as? Bool, b == true {
            throw Notice("请先在官方应用核对账号")
        }
        if let dict = risk as? [String: Any], dict.boolValue("risk") == true {
            throw Notice("请先在官方应用核对账号")
        }
        _ = try await post("payChannelRoute/addUserAfterPayChannel", [("method", "15")])
        // 位置校验：与 qiekj-android 相同的调用，不是详情过滤器
        let location = try await post("orderRisk/isCheckLocation", [("categoryCode", "04"), ("imei", r.imei)])
        if location is NSNull { return }
        if let b = location as? Bool, b == false { return }
        let text = Platform.stringify(location)
        if ["", "0", "false", "{}"].contains(text) { return }
        throw Notice("无法确认位置校验结果，请在胖乖生活操作")
    }

    func unlock(sku: String) async throws -> String {
        let data = try await post("goods/water/unlock", [("skuId", sku), ("promotions", "[]")])
        guard let dict = data as? [String: Any] else {
            throw Notice("启动设备失败\n平台缺少必要信息，请在胖乖生活核对")
        }
        return try dict.need("orderNo")
    }

    func sync(sku: String) async throws -> SyncStatus {
        let data = try await post("goods/water/sync", [("skuId", sku)])
        guard let dict = data as? [String: Any] else {
            throw Notice("同步设备状态失败\n平台返回了无法识别的数据。")
        }
        return SyncStatus(status: dict.field("workStatus"), identify: dict.field("identify"), amount: dict.field("amount"))
    }

    func after(orderNo: String) async throws -> String {
        let data = try await post("order/afterPay/creating", [("orderNo", orderNo)])
        guard let dict = data as? [String: Any] else {
            throw Notice("生成账单失败\n平台缺少必要信息，请在胖乖生活核对")
        }
        return try dict.need("orderId")
    }

    /// 查询账单详情并合并到订单记录（对应 Kotlin 的 Platform.detail）
    func detail(_ order: OrderRecord) async throws -> OrderRecord {
        let id = order.orderId
        let no = try Platform.require(order.orderNo, "平台缺少必要信息，请在胖乖生活核对")
        let params: [(String, String)] = id.isEmpty ? [("orderNo", no)] : [("orderId", id)]
        let raw = try await post("order/detail", params)
        guard let info = raw as? [String: Any], !info.isEmpty else {
            throw NoDetailError()
        }
        var returned = info.field("id")
        if returned.isEmpty { returned = info.field("orderId") }
        if !Rules.matches(id: id, no: no, seenId: returned, seenNo: info.field("orderNo")) {
            throw Notice("订单信息未匹配，请在胖乖生活核对")
        }
        let payTime = Rules.timestamp(info.field("payTime"))
        let start = Rules.timestamp(info.field("beginTime"))
        let hasRecord = payTime != nil
            && (start == nil || payTime! >= start!)
            && (!info.field("payTypeName").isEmpty || !info.field("payType").isEmpty)
        let payment = Rules.payment(
            status: info.field("orderStatus"),
            paid: info.boolValue("paid"),
            amount: info.field("actualPayAmount"),
            payPrice: info.field("payPrice"),
            hasPaymentRecord: hasRecord
        )
        var next = order
        next.status = payment.label
        next.amount = payment.amount
        next.orderStatusRaw = info.field("orderStatus")
        if !returned.isEmpty { next.orderId = returned }
        if let duration = Rules.billedInterval(begin: info.field("beginTime"), end: info.field("finishTime")) {
            next.durationMs = duration
        }
        return next
    }

    // MARK: 解析辅助

    static func require(_ value: String, _ message: String) throws -> String {
        if value.isEmpty { throw Notice(message) }
        return value
    }

    static func stringify(_ value: Any) -> String {
        if value is NSNull { return "" }
        if let s = value as? String { return s }
        if let n = value as? NSNumber {
            if CFGetTypeID(n) == CFBooleanGetTypeID() { return n.boolValue ? "true" : "false" }
            return n.stringValue
        }
        if JSONSerialization.isValidJSONObject(value),
           let data = try? JSONSerialization.data(withJSONObject: value, options: []),
           let text = String(data: data, encoding: .utf8) {
            return text
        }
        return String(describing: value)
    }

    static func parseRecentDevices(_ data: Any) throws -> [Device] {
        if data is NSNull { return [] }
        if let s = data as? String, s.isEmpty { return [] }
        if let dict = data as? [String: Any], dict.isEmpty { return [] }
        guard let records = data as? [Any] else {
            throw Notice("同步最近设备失败，平台返回了无法识别的设备列表。")
        }
        var devices: [Device] = []
        var seen = Set<String>()
        for item in records {
            guard let row = item as? [String: Any] else { continue }
            var id = row.field("goodsId")
            if id.isEmpty { id = row.field("id") }
            if id.isEmpty { continue }
            var name = row.field("goodsName")
            if name.isEmpty { name = "淋浴设备" }
            let device = Device(id: id, name: name, site: row.field("shopName"))
            if seen.insert(id).inserted { devices.append(device) }
        }
        if devices.isEmpty && !records.isEmpty {
            throw Notice("同步最近设备失败，平台返回的设备缺少编号。")
        }
        return devices
    }
}
