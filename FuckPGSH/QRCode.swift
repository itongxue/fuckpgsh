import Foundation

/// 设备二维码解析。
/// 只认 https://h5.qiekj.com/skip?SN=<15位数字>，与 Android 版 Codes.serial 一致。
enum QRCode {
    private static let snRegex = try! NSRegularExpression(pattern: "^SN=([0-9]{15})$")

    static func serial(from raw: String) -> String? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let comps = URLComponents(string: trimmed),
              let scheme = comps.scheme?.lowercased(), scheme == "https",
              comps.host == "h5.qiekj.com",
              comps.path == "/skip",
              comps.fragment == nil,
              let query = comps.percentEncodedQuery
        else { return nil }
        let range = NSRange(query.startIndex..., in: query)
        guard let match = snRegex.firstMatch(in: query, range: range),
              let group = Range(match.range(at: 1), in: query)
        else { return nil }
        return String(query[group])
    }

    /// 判断一段文本是不是本应用的设备码
    static func isDeviceCode(_ raw: String) -> Bool {
        serial(from: raw) != nil
    }
}
