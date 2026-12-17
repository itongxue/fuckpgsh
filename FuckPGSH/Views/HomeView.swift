import SwiftUI
import UIKit

struct HomeView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("FuckPGSH")
                        .font(.largeTitle.bold())
                    Text("我只是想洗个澡。")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                }
                .padding(.top, 12)

                if let pending = model.state.pending {
                    PendingPanel(order: pending)
                } else {
                    StatusCard()
                }

                recentSection
                localOrdersSection
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 110)
        }
        .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
    }

    // MARK: 最近设备

    private var recentSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "最近使用", actionTitle: model.token.isEmpty ? nil : "刷新") {
                Task { await model.refresh() }
            }
            VStack(alignment: .leading, spacing: 12) {
                if model.token.isEmpty {
                    Text("登录后可同步最近使用的设备。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                    Button("手机号登录") { model.presentLogin() }
                        .buttonStyle(SecondaryButtonStyle())
                } else {
                    if !model.recentError.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(model.recentError)
                                .font(.footnote)
                                .foregroundColor(.warning)
                            Button("重试") {
                                Task { await model.refresh() }
                            }
                            .font(.footnote.weight(.semibold))
                            .foregroundColor(.brand)
                        }
                    }
                    if model.state.recent.isEmpty {
                        if model.recentError.isEmpty {
                            Text("暂无最近设备，扫描机器屏幕上的二维码开始。")
                                .font(.footnote)
                                .foregroundColor(.secondary)
                        }
                    } else {
                        let recents = model.state.recent
                        ForEach(recents.indices, id: \.self) { index in
                            if index > 0 { Divider() }
                            DeviceRow(device: recents[index]) {
                                model.choose(recents[index])
                            }
                        }
                    }
                }
            }
            .cardStyle()
        }
        .padding(.top, 4)
    }

    // MARK: 本机订单

    private var localOrdersSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "本机最近订单", actionTitle: model.state.orders.isEmpty ? nil : "查看全部") {
                model.tab = 1
            }
            VStack(alignment: .leading, spacing: 12) {
                if model.state.orders.isEmpty {
                    Text("暂无本机订单。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                } else {
                    let recentOrders = Array(model.state.orders.prefix(3))
                    ForEach(recentOrders.indices, id: \.self) { index in
                        if index > 0 { Divider() }
                        LocalOrderRow(order: recentOrders[index])
                    }
                }
            }
            .cardStyle()
        }
    }
}

// MARK: - 状态卡片（无进行中订单时）

struct StatusCard: View {
    @EnvironmentObject var model: AppModel

    private var title: String {
        if model.isExpired { return "登录已失效" }
        if model.state.needsAlipaySetup { return "需要完成支付宝签约" }
        if model.token.isEmpty { return "扫码洗浴" }
        return "你好，\(model.maskedPhone)"
    }

    private var subtitle: String {
        if model.isExpired { return model.state.reauth }
        if model.state.needsAlipaySetup { return "平台要求先开通支付宝免密支付，完成后才能继续用水。" }
        if model.token.isEmpty { return "使用胖乖生活账号登录，扫码即可用水。" }
        return "打开、扫码、洗澡，就这么简单。"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(LinearGradient(colors: [.brand, .brandDeep], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 54, height: 54)
                    Image(systemName: "drop.fill")
                        .font(.title2)
                        .foregroundColor(.white)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(title)
                        .font(.title3.weight(.bold))
                    Text(subtitle)
                        .font(.footnote)
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }

            if model.isExpired {
                Button("重新登录") { model.presentLogin() }
                    .buttonStyle(PrimaryButtonStyle())
            } else if model.state.needsAlipaySetup {
                Button("查看签约指引") {
                    model.sheet = .signingHelp("平台提示需先完成支付宝免密支付签约。")
                }
                .buttonStyle(PrimaryButtonStyle())
                Button("已完成签约，重新尝试") {
                    model.clearAlipayFlag()
                }
                .buttonStyle(SecondaryButtonStyle())
            } else {
                Button {
                    model.openScanner()
                } label: {
                    Label("扫码洗浴", systemImage: "qrcode.viewfinder")
                }
                .buttonStyle(PrimaryButtonStyle())
                if model.token.isEmpty {
                    Button("手机号登录") { model.presentLogin() }
                        .buttonStyle(SecondaryButtonStyle())
                }
            }
        }
        .cardStyle(padding: 18)
    }
}

// MARK: - 进行中订单面板

struct PendingPanel: View {
    @EnvironmentObject var model: AppModel
    let order: PendingOrder

    private var title: String {
        if order.isRunning {
            return order.failures > 0 ? "正在重新连接" : "洗浴中"
        }
        if order.isWaiting { return "正在核对账单" }
        return "设备状态待核实"
    }

    private var hint: String {
        if order.isRunning { return "结束洗浴时，请长按设备上的结束键。" }
        if order.isWaiting { return "正在查询结算结果。账单稍后也可在订单页刷新。" }
        return "请在设备上核对是否已结束，避免重复启动。"
    }

    private var timerText: String? {
        if order.isRunning {
            return Rules.clock(model.elapsed(for: order))
        }
        if let d = order.durationMs {
            return Rules.clock(d)
        }
        return nil
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(LinearGradient(colors: [.brand, .brandDeep], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 54, height: 54)
                    Image(systemName: order.isRunning ? "drop.fill" : "hourglass")
                        .font(.title2)
                        .foregroundColor(.white)
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(title)
                        .font(.title3.weight(.bold))
                    Text(order.device.name)
                        .font(.subheadline.weight(.medium))
                        .lineLimit(2)
                    if !order.device.site.isEmpty {
                        Text(order.device.site)
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Spacer(minLength: 0)
            }

            if let timerText {
                VStack(spacing: 2) {
                    Text(timerText)
                        .font(.system(size: 42, weight: .semibold, design: .rounded))
                        .monospacedDigit()
                        .foregroundColor(.brand)
                    Text("解锁时长 · 包含暂停")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 6)
            }

            Text(hint)
                .font(.footnote)
                .foregroundColor(.secondary)
                .fixedSize(horizontal: false, vertical: true)

            if model.isExpired {
                Button("重新登录并核对") { model.presentLogin() }
                    .buttonStyle(PrimaryButtonStyle())
            } else {
                Button("刷新状态") {
                    Task { await model.recover(manual: true) }
                }
                .buttonStyle(PrimaryButtonStyle())
            }

            Button("未用水，退出本次") {
                model.requestLeave(order, unused: true)
            }
            .buttonStyle(SecondaryButtonStyle(color: .danger))

            Button("设备已结束，稍后核对账单") {
                model.requestLeave(order, unused: false)
            }
            .font(.footnote.weight(.medium))
            .foregroundColor(.secondary)
            .frame(maxWidth: .infinity)
        }
        .cardStyle(padding: 18)
    }
}

// MARK: - 行组件

struct DeviceRow: View {
    @EnvironmentObject var model: AppModel
    let device: Device
    let onTap: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onTap) {
                HStack(spacing: 12) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(Color.brandSoft)
                            .frame(width: 40, height: 40)
                        Image(systemName: "shower.fill")
                            .foregroundColor(.brand)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(device.name)
                            .font(.body.weight(.medium))
                            .foregroundColor(.primary)
                            .multilineTextAlignment(.leading)
                        if !device.site.isEmpty {
                            Text(device.site)
                                .font(.caption)
                                .foregroundColor(.secondary)
                                .multilineTextAlignment(.leading)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button {
                model.toggleFavorite(device)
            } label: {
                Image(systemName: model.isFavorite(device.id) ? "star.fill" : "star")
                    .font(.body)
                    .foregroundColor(model.isFavorite(device.id) ? .warning : .secondary)
                    .padding(6)
            }
            .buttonStyle(.plain)
        }
    }
}

struct LocalOrderRow: View {
    let order: OrderRecord

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(order.device.name)
                    .font(.subheadline.weight(.medium))
                    .lineLimit(1)
                Spacer()
                Text(order.dateText)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            Text(order.summary)
                .font(.footnote)
                .foregroundColor(order.amount.isEmpty ? .secondary : .brand)
            if let d = order.durationText {
                Text(d)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
        }
    }
}
