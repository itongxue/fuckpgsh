import SwiftUI
import UIKit

// MARK: - 登录

struct LoginSheet: View {
    @EnvironmentObject var model: AppModel
    @State private var phone = ""
    @State private var code = ""
    @State private var agreed = false
    @State private var error: String? = nil
    @State private var sending = false

    private var needAgree: Bool {
        model.isExpired && model.state.owner.isEmpty
            && (model.state.pending != nil || !model.state.favorites.isEmpty || !model.state.orders.isEmpty)
    }

    private var subtitle: String {
        var parts: [String] = []
        if model.isExpired {
            parts.append("登录失效原因：\(model.state.reauth)")
            if model.state.pending != nil {
                parts.append("本机有进行中的订单，请使用原账号重新登录后核对，切勿重复启动。")
            }
        }
        if model.hasQueuedScan {
            parts.append("已识别设备码，登录后将自动继续核对设备。")
        }
        if parts.isEmpty {
            parts.append("使用胖乖生活账号登录，验证码由平台发送。登录凭证仅加密保存在本机。")
        }
        return parts.joined(separator: "\n")
    }

    private var remaining: Int {
        model.smsCooldownRemaining()
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(model.isExpired ? "重新登录" : "手机号登录")
                    .font(.title2.bold())

                Text(subtitle)
                    .font(.footnote)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)

                TextField("手机号", text: $phone)
                    .keyboardType(.numberPad)
                    .textContentType(.telephoneNumber)
                    .padding(14)
                    .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(UIColor.tertiarySystemFill)))

                HStack(spacing: 10) {
                    TextField("验证码", text: $code)
                        .keyboardType(.numberPad)
                        .textContentType(.oneTimeCode)
                        .padding(14)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color(UIColor.tertiarySystemFill)))
                    Button {
                        sendCode()
                    } label: {
                        Text(remaining > 0 ? "\(remaining) 秒" : (sending ? "发送中…" : "获取验证码"))
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor((remaining > 0 || sending) ? .secondary : .brand)
                            .frame(width: 96)
                            .padding(.vertical, 14)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.brandSoft))
                    }
                    .buttonStyle(.plain)
                    .disabled(remaining > 0 || sending)
                }

                if needAgree {
                    Button {
                        agreed.toggle()
                    } label: {
                        HStack(alignment: .top, spacing: 8) {
                            Image(systemName: agreed ? "checkmark.square.fill" : "square")
                                .foregroundColor(agreed ? .brand : .secondary)
                            Text("确认使用原账号恢复本机收藏与订单")
                                .font(.footnote)
                                .foregroundColor(.primary)
                                .multilineTextAlignment(.leading)
                            Spacer()
                        }
                    }
                    .buttonStyle(.plain)
                }

                if let error {
                    Text(error)
                        .font(.footnote)
                        .foregroundColor(.danger)
                        .fixedSize(horizontal: false, vertical: true)
                }

                Button("登录") {
                    error = model.performLogin(phone: phone, code: code, agreed: agreed)
                }
                .buttonStyle(PrimaryButtonStyle())
                .padding(.top, 4)

                Button("取消") {
                    model.dismissSheet()
                }
                .buttonStyle(SecondaryButtonStyle(color: .secondary))
            }
            .padding(20)
            .padding(.top, 6)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func sendCode() {
        error = nil
        sending = true
        Task { @MainActor in
            let err = await model.requestSMS(phone: phone)
            sending = false
            error = err
        }
    }
}

// MARK: - 设备确认

struct ConfirmSheet: View {
    @EnvironmentObject var model: AppModel
    let ready: Ready

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("核对设备")
                    .font(.title2.bold())
                Text("请确认你正在设备现场，并核对以下信息：")
                    .font(.footnote)
                    .foregroundColor(.secondary)

                VStack(alignment: .leading, spacing: 10) {
                    InfoRow(label: "设备", value: ready.device.name)
                    if !ready.device.site.isEmpty {
                        Divider()
                        InfoRow(label: "位置", value: ready.device.site)
                    }
                }
                .cardStyle()

                VStack(alignment: .leading, spacing: 8) {
                    Bullet(text: "开始后会触发免密扣款，费用由胖乖生活平台按实际用水结算。")
                    Bullet(text: "结束洗浴请在设备上长按结束键，本应用只同步状态与账单。")
                    Bullet(text: "核对结果 60 秒内有效，超时需重新核对。")
                }

                Button {
                    model.sheet = nil
                    model.startUse(ready)
                } label: {
                    Label("确认并开始计费用水", systemImage: "drop.circle.fill")
                }
                .buttonStyle(PrimaryButtonStyle())

                Button(model.isFavorite(ready.device.id) ? "取消收藏" : "收藏设备") {
                    model.toggleFavorite(ready.device)
                }
                .buttonStyle(SecondaryButtonStyle())

                Button("查看支付宝签约") {
                    model.sheet = .signingHelp("先用后付需在胖乖生活/支付宝中完成免密支付签约。")
                }
                .buttonStyle(SecondaryButtonStyle(color: .secondary))

                Button("取消") {
                    model.dismissSheet()
                }
                .buttonStyle(SecondaryButtonStyle(color: .secondary))
            }
            .padding(20)
            .padding(.top, 6)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }
}

struct Bullet: View {
    let text: String

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Text("•")
                .font(.subheadline)
                .foregroundColor(.brand)
            Text(text)
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
    }
}

// MARK: - 设备操作

struct DeviceSheet: View {
    @EnvironmentObject var model: AppModel
    let device: Device

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(device.name)
                .font(.title2.bold())
            if !device.site.isEmpty {
                Text(device.site)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
            }
            Text("核对设备信息后可确认是否开始用水。")
                .font(.footnote)
                .foregroundColor(.secondary)

            Button {
                model.inspectFromDeviceSheet(device)
            } label: {
                Label("核对设备", systemImage: "checkmark.shield")
            }
            .buttonStyle(PrimaryButtonStyle())
            .padding(.top, 4)

            Button(model.isFavorite(device.id) ? "取消收藏" : "收藏设备") {
                model.toggleFavorite(device)
            }
            .buttonStyle(SecondaryButtonStyle())

            Button("取消") {
                model.dismissSheet()
            }
            .buttonStyle(SecondaryButtonStyle(color: .secondary))

            Spacer(minLength: 0)
        }
        .padding(20)
        .padding(.top, 10)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - 离开本次确认

struct LeaveSheet: View {
    @EnvironmentObject var model: AppModel
    let order: PendingOrder
    let unused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("退出本次核对？")
                .font(.title2.bold())
            Text("退出只会结束本机计时与状态同步，不会关闭设备，也不会停止平台计费。")
                .font(.subheadline)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            Text("请先在设备上确认已停止。退出后账单状态会标记为「\(unused ? "自报未用水 · 账单待核实" : "已结束 · 账单待核实")」，稍后可在订单页刷新。")
                .font(.footnote)
                .foregroundColor(.warning)
                .fixedSize(horizontal: false, vertical: true)

            Button("设备已停止，返回首页") {
                model.confirmLeave(order, unused: unused)
            }
            .buttonStyle(PrimaryButtonStyle())
            .padding(.top, 4)

            Button("继续查看") {
                model.dismissSheet()
            }
            .buttonStyle(SecondaryButtonStyle(color: .secondary))

            Spacer(minLength: 0)
        }
        .padding(20)
        .padding(.top, 10)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - 签约帮助

struct SigningHelpSheet: View {
    @EnvironmentObject var model: AppModel
    let reason: String

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("支付宝免密支付签约")
                    .font(.title2.bold())
                Text(reason)
                    .font(.subheadline)
                    .foregroundColor(.warning)
                    .fixedSize(horizontal: false, vertical: true)

                VStack(alignment: .leading, spacing: 8) {
                    Bullet(text: "打开官方「胖乖生活」App，进入洗浴/先用后付相关页面。")
                    Bullet(text: "按提示在支付宝完成免密支付签约。")
                    Bullet(text: "回到本应用，点击首页的「扫码洗浴」重新核对设备。")
                    Bullet(text: "本应用不修改计费规则，不代收任何费用。")
                }

                if model.state.needsAlipaySetup {
                    Button("我已签约，重新尝试") {
                        model.clearAlipayFlag()
                        model.dismissSheet()
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.top, 4)
                }

                Button("知道了") {
                    model.dismissSheet()
                }
                .buttonStyle(SecondaryButtonStyle(color: .secondary))
            }
            .padding(20)
            .padding(.top, 6)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - 通用提示

struct MessageSheet: View {
    @EnvironmentObject var model: AppModel
    let title: String
    let body: String
    let feedback: Bool

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(title)
                    .font(.title3.bold())
                    .fixedSize(horizontal: false, vertical: true)
                Text(body)
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                    .fixedSize(horizontal: false, vertical: true)

                Button("知道了") {
                    model.dismissSheet()
                }
                .buttonStyle(PrimaryButtonStyle())
                .padding(.top, 4)

                if feedback {
                    Link(destination: URL(string: "mailto:jianphp@163.com?subject=FuckPGSH%20iOS%20%E9%97%AE%E9%A2%98%E5%8F%8D%E9%A6%88")!) {
                        Text("反馈问题")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(SecondaryButtonStyle(color: .secondary))
                    Text("反馈时请注明应用版本、出错步骤。请勿在反馈中附带登录凭证。")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            .padding(20)
            .padding(.top, 6)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - 退出登录

struct LogoutSheet: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("退出登录？")
                .font(.title2.bold())
            Text("退出将清除本机的登录凭证、最近设备、收藏和订单记录。平台上的账号与订单不受影响。")
                .font(.subheadline)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)

            Button("清除并退出") {
                model.confirmLogout()
            }
            .buttonStyle(PrimaryButtonStyle(color: .danger))
            .padding(.top, 4)

            Button("取消") {
                model.dismissSheet()
            }
            .buttonStyle(SecondaryButtonStyle(color: .secondary))

            Spacer(minLength: 0)
        }
        .padding(20)
        .padding(.top, 10)
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}
