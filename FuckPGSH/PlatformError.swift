import Foundation

/// 只把本地描述与短数字状态码送到界面。
/// 服务端原文可能携带账号、设备编号或订单号。
enum PlatformError {

    private static let emptyHistoryMessages: Set<String> = [
        "暂无使用记录", "暂无最近使用记录", "暂无历史使用记录",
        "没有使用记录", "还没有使用记录", "暂无最近设备", "暂无历史设备", "暂无最近使用设备"
    ]

    static func emptyHistoryResponse(path: String, http: Int, code: String, messages: [String]) -> Bool {
        if path != "goods/latestUsed" || !(200...299).contains(http) || ["401", "403", "429", "2128"].contains(code) {
            return false
        }
        return !messages.isEmpty && messages.allSatisfy { msg in
            let trimmed = msg.trimmingCharacters(in: .whitespacesAndNewlines)
                .trimmingCharacters(in: CharacterSet(charactersIn: "。！!"))
            return emptyHistoryMessages.contains(trimmed)
        }
    }

    static let stages: [String: String] = [
        "common/sms/sendCode": "发送验证码",
        "user/reg": "登录",
        "goods/latestUsed": "同步最近设备",
        "goods/scan/v2": "识别设备码",
        "goods/normal/skus": "查询计费规格",
        "goods/normal/details": "读取设备信息",
        "userIntegral/checkUserIsRisk": "核对账号",
        "payChannelRoute/addUserAfterPayChannel": "核对后付渠道",
        "orderRisk/isCheckLocation": "核对位置要求",
        "goods/water/unlock": "启动设备",
        "goods/water/sync": "同步设备状态",
        "order/afterPay/creating": "生成账单",
        "order/detail": "查询账单"
    ]

    private static let loginMarkers: [String] = [
        "未登录", "未登陆", "重新登录", "重新登陆", "登录已过期",
        "登录过期", "登录失效", "登录已失效", "登录状态失效", "登录状态已失效", "登录超时",
        "登录信息失效", "登录信息已失效", "登录凭证已过期", "token失效", "token过期",
        "token已过期", "token无效", "tokenexpired", "invalidtoken", "notloggedin"
    ]

    private static let agreementStages: Set<String> = [
        "goods/normal/skus", "payChannelRoute/addUserAfterPayChannel", "goods/water/unlock"
    ]

    private static let agreementHints: [String] = [
        "未签约支付宝", "支付宝未签约", "未与支付宝签约", "请先完成支付宝签约",
        "请先签约支付宝", "尚未开通支付宝免密支付", "请先开通支付宝免密支付",
        "未开通支付宝免密支付", "支付宝免密协议已失效"
    ]

    static func check(path: String, authenticated: Bool, http: Int, code: String = "", message: String = "") throws {
        let accepted = (200...299).contains(http)
        if accepted && ["0", "200"].contains(code) { return }
        let stage = stages[path] ?? "平台请求"
        let number: String
        if !accepted {
            number = "HTTP \(http)"
        } else if code.range(of: "^-?[0-9]{1,7}$", options: .regularExpression) != nil {
            number = "错误码 \(code)"
        } else {
            number = "未返回有效错误码"
        }
        let hint = message.lowercased().filter { !$0.isWhitespace }

        func reject(_ reason: String, expired: Bool = false) throws -> Never {
            throw Notice("\(stage)失败（\(number)）\n\(reason)", expired: expired)
        }

        if http == 429 || code == "429" || hint.contains("频繁") {
            try reject("操作过于频繁，请稍后再试。")
        }
        if http >= 500 {
            try reject("平台服务暂时不可用，请稍后再查。")
        }
        if code == "2128" || hint.contains("有未支付订单") {
            try reject("有未支付订单，请先在胖乖生活处理。")
        }
        if authenticated && (http == 401 || code == "401" || loginMarkers.contains(where: { hint.contains($0) })) {
            try reject("登录已失效，请使用原账号重新登录。", expired: true)
        }
        if !accepted {
            try reject("平台未接受请求，请在胖乖生活核实。")
        }
        if path == "order/detail" && code == "100000" {
            throw NoDetailError()
        }
        if !authenticated {
            try reject("请核对手机号和验证码，或稍后再试。")
        }
        if agreementStages.contains(path) && agreementHints.contains(where: { hint.contains($0) }) {
            throw Notice("\(stage)失败（\(number)）\n请在胖乖生活确认或开通支付宝免密支付。", agreementRequired: true)
        }
        if hint.contains("二维码") && ["过期", "无效", "失效"].contains(where: { hint.contains($0) }) {
            try reject("设备码已失效，请重新扫描机器屏幕上的二维码。")
        }
        if hint.contains("设备离线") || hint.contains("设备不在线") {
            try reject("设备离线，请在机器上确认联网状态。")
        }
        if hint.contains("使用中") || hint.contains("占用") {
            try reject("设备可能正在使用，请在现场确认。")
        }
        try reject("平台未接受请求，请在胖乖生活核实。")
    }
}
