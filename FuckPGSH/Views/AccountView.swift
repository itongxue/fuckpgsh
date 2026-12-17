import SwiftUI
import UIKit

struct AccountView: View {
    @EnvironmentObject var model: AppModel
    private let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("我的")
                        .font(.largeTitle.bold())
                        .padding(.top, 12)

                    accountCard
                    alipayCard
                    favoriteSection
                    aboutSection

                    if !model.token.isEmpty {
                        Button("退出登录 / 清除本机记录") {
                            model.requestLogout()
                        }
                        .buttonStyle(SecondaryButtonStyle(color: .danger))
                        .padding(.top, 4)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 110)
            }
            .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
        }
    }

    // MARK: 登录状态

    private var accountCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("账号")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(.secondary)

            HStack(spacing: 12) {
                ZStack {
                    Circle()
                        .fill(Color.brandSoft)
                        .frame(width: 46, height: 46)
                    Image(systemName: model.token.isEmpty ? "person.crop.circle.badge.questionmark" : "person.fill")
                        .foregroundColor(.brand)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(model.token.isEmpty ? "未登录" : model.maskedPhone)
                        .font(.body.weight(.semibold))
                    if model.isExpired {
                        Text("登录已失效：\(model.state.reauth)")
                            .font(.caption)
                            .foregroundColor(.warning)
                            .lineLimit(3)
                    } else {
                        Text("登录凭证仅加密保存在本机。")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Spacer()
            }

            Button(model.token.isEmpty ? "手机号登录" : "重新登录") {
                model.presentLogin()
            }
            .buttonStyle(SecondaryButtonStyle())
        }
        .cardStyle()
    }

    // MARK: 支付宝免密

    private var alipayCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("支付宝免密支付")
                .font(.subheadline.weight(.semibold))
                .foregroundColor(.secondary)
            HStack(spacing: 8) {
                Image(systemName: model.state.needsAlipaySetup ? "exclamationmark.triangle.fill" : "checkmark.seal.fill")
                    .foregroundColor(model.state.needsAlipaySetup ? .warning : .positive)
                Text(model.state.needsAlipaySetup ? "平台提示尚未完成签约" : "当前仅支持先用后付")
                    .font(.subheadline)
            }
            Button("查看签约指引") {
                model.sheet = .signingHelp("本应用不修改计费规则，先用后付需在胖乖生活/支付宝完成免密签约。")
            }
            .buttonStyle(SecondaryButtonStyle())
            if model.state.needsAlipaySetup {
                Button("已完成签约，重新尝试") {
                    model.clearAlipayFlag()
                }
                .buttonStyle(SecondaryButtonStyle(color: .positive))
            }
        }
        .cardStyle()
    }

    // MARK: 收藏设备

    private var favoriteSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "收藏设备")
            VStack(alignment: .leading, spacing: 12) {
                if model.favorites.isEmpty {
                    Text("在设备操作中点击星标即可收藏常用设备。")
                        .font(.footnote)
                        .foregroundColor(.secondary)
                } else {
                    let favorites = model.favorites
                    ForEach(favorites.indices, id: \.self) { index in
                        if index > 0 { Divider() }
                        DeviceRow(device: favorites[index]) {
                            model.choose(favorites[index])
                        }
                    }
                }
            }
            .cardStyle()
        }
    }

    // MARK: 关于

    private var aboutSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: "关于")
            VStack(alignment: .leading, spacing: 12) {
                InfoRow(label: "版本", value: version)
                Divider()
                Link(destination: URL(string: "https://github.com/itongxue/fuckpgsh")!) {
                    HStack {
                        Text("项目源码（GitHub）")
                            .font(.subheadline)
                            .foregroundColor(.primary)
                        Spacer()
                        Image(systemName: "arrow.up.right")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Divider()
                Link(destination: URL(string: "mailto:jianphp@163.com")!) {
                    HStack {
                        Text("问题反馈")
                            .font(.subheadline)
                            .foregroundColor(.primary)
                        Spacer()
                        Text("jianphp@163.com")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Divider()
                NavigationLink {
                    AboutDetailView(version: version)
                } label: {
                    HStack {
                        Text("关于 FuckPGSH 与开源许可")
                            .font(.subheadline)
                            .foregroundColor(.primary)
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
            }
            .cardStyle()
        }
    }
}

struct AboutDetailView: View {
    let version: String

    private let paragraphs: [String] = [
        "我只是想洗个澡。\n打开、扫码、洗澡，就这么简单。",
        "本应用是 FuckPGSH 的 iOS 移植版，使用 Swift + SwiftUI 开发，永久免费、无广告。",
        "本项目为个人开发的非官方第三方客户端，与胖乖生活及其运营方无任何隶属关系。",
        "本应用不提供免费用水服务，不修改原有计费规则，所有费用及支付均由原平台处理。设备服务、计费和订单均由胖乖生活平台处理。",
        "因平台接口变更、网络异常等原因，可能出现功能失效或数据异常，请自行评估使用风险，实际账单以原平台为准。",
        "登录凭证仅加密保存在本机（系统钥匙串）。平台明确提示登录失效时，应用会移除旧凭证并提示重新登录；网络异常和限流不会清除凭证。",
        "原 Android 版与本次 iOS 移植源码采用 MIT 许可。原 Android 版使用 ZXing Core 3.5.3、Kotlin 标准库 2.2.10、JetBrains Annotations 13.0（Apache License 2.0）；iOS 版二维码扫描使用系统 AVFoundation，不再包含上述组件。",
        "设备流程参考 qiekj-android 与 Jianxi 两个开源项目。",
        "原版作者：大毛同学（Android 版）。"
    ]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack(spacing: 14) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(LinearGradient(colors: [.brand, .brandDeep], startPoint: .topLeading, endPoint: .bottomTrailing))
                            .frame(width: 64, height: 64)
                        Image(systemName: "drop.fill")
                            .font(.title)
                            .foregroundColor(.white)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text("FuckPGSH")
                            .font(.title2.bold())
                        Text("版本 \(version)")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                .padding(.top, 8)

                VStack(alignment: .leading, spacing: 14) {
                    ForEach(paragraphs.indices, id: \.self) { index in
                        Text(paragraphs[index])
                            .font(.subheadline)
                            .foregroundColor(.primary)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .cardStyle(padding: 18)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 40)
        }
        .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
        .navigationTitle("关于 FuckPGSH")
        .navigationBarTitleDisplayMode(.inline)
    }
}
