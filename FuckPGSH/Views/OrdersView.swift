import SwiftUI
import UIKit

extension OrderRecord {
    var dateText: String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "zh_CN")
        formatter.dateFormat = "M月d日 HH:mm"
        return formatter.string(from: Date(timeIntervalSince1970: time / 1000))
    }
}

struct OrdersView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                HStack {
                    Text("洗浴订单")
                        .font(.largeTitle.bold())
                    Spacer()
                    if !model.token.isEmpty {
                        Button {
                            Task { await model.updateHistory(force: true) }
                        } label: {
                            Label("刷新", systemImage: "arrow.clockwise")
                                .font(.subheadline.weight(.medium))
                        }
                        .foregroundColor(.brand)
                    }
                }
                .padding(.top, 12)

                Link(destination: URL(string: "https://h5.qiekj.com")!) {
                    HStack {
                        Image(systemName: "arrow.up.right.square")
                        Text("查看官方订单")
                        Spacer()
                    }
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(.brand)
                    .padding(.vertical, 12)
                    .padding(.horizontal, 14)
                    .background(
                        RoundedRectangle(cornerRadius: 14, style: .continuous)
                            .fill(Color.brandSoft)
                    )
                }

                if model.state.orders.isEmpty {
                    VStack(spacing: 8) {
                        Image(systemName: "list.bullet.rectangle")
                            .font(.largeTitle)
                            .foregroundColor(.secondary.opacity(0.6))
                        Text("暂无本机记录")
                            .font(.subheadline.weight(.medium))
                        Text("在本机完成的洗浴订单会显示在这里，账单以胖乖生活为准。")
                            .font(.footnote)
                            .foregroundColor(.secondary)
                            .multilineTextAlignment(.center)
                    }
                    .cardStyle(padding: 22)
                } else {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("本机记录（\(model.state.orders.count)）")
                            .font(.subheadline.weight(.semibold))
                            .foregroundColor(.secondary)
                        let orders = model.state.orders
                        ForEach(orders.indices, id: \.self) { index in
                            if index > 0 { Divider() }
                            OrderCard(order: orders[index])
                        }
                    }
                    .cardStyle()
                }

                Text("账单与支付由胖乖生活平台处理，实际金额以平台为准。")
                    .font(.caption)
                    .foregroundColor(.secondary)
                    .padding(.horizontal, 4)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 110)
        }
        .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
    }
}

struct OrderCard: View {
    @EnvironmentObject var model: AppModel
    let order: OrderRecord

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(order.device.name)
                        .font(.body.weight(.semibold))
                    if !order.device.site.isEmpty {
                        Text(order.device.site)
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }
                Spacer()
                Text(order.dateText)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }

            HStack(alignment: .firstTextBaseline) {
                Text(order.summary)
                    .font(.subheadline.weight(.medium))
                    .foregroundColor(order.amount.isEmpty ? .secondary : .brand)
                Spacer()
                if !order.orderNo.isEmpty {
                    Button {
                        Task { await model.refreshOrder(order) }
                    } label: {
                        Text("刷新")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(.brand)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Capsule().fill(Color.brandSoft))
                    }
                    .buttonStyle(.plain)
                }
            }

            if let d = order.durationText {
                Text(d)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            if !order.orderNo.isEmpty {
                Text("订单号 \(order.orderNo)")
                    .font(.caption2)
                    .foregroundColor(.secondary.opacity(0.8))
                    .textSelection(.enabled)
            }
        }
    }
}
