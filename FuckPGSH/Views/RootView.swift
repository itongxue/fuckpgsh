import SwiftUI

struct RootView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.scenePhase) private var scenePhase

    private var sheetBinding: Binding<AppModel.SheetRoute?> {
        Binding(
            get: { model.sheet },
            set: { newValue in
                if newValue == nil {
                    model.dismissSheet()
                } else {
                    model.sheet = newValue
                }
            }
        )
    }

    var body: some View {
        ZStack {
            TabView(selection: $model.tab) {
                HomeView()
                    .tabItem { Label("主页", systemImage: "drop.fill") }
                    .tag(0)
                OrdersView()
                    .tabItem { Label("订单", systemImage: "list.bullet.rectangle") }
                    .tag(1)
                AccountView()
                    .tabItem { Label("我的", systemImage: "person.crop.circle") }
                    .tag(2)
            }
            .tint(.brand)

            if let label = model.busyLabel {
                BusyOverlay(label: label)
            }

            if let toast = model.toast {
                VStack {
                    Spacer()
                    Text(toast)
                        .font(.subheadline.weight(.medium))
                        .foregroundColor(.white)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 12)
                        .background(
                            Capsule(style: .continuous)
                                .fill(Color.black.opacity(0.82))
                        )
                        .padding(.horizontal, 28)
                        .padding(.bottom, 96)
                        .transition(.opacity.combined(with: .move(edge: .bottom)))
                        .task(id: model.toastToken) {
                            let token = model.toastToken
                            try? await Task.sleep(nanoseconds: 3_000_000_000)
                            if model.toastToken == token {
                                model.toast = nil
                            }
                        }
                }
                .allowsHitTesting(false)
            }
        }
        .sheet(item: sheetBinding) { route in
            SheetHost(route: route)
                .environmentObject(model)
        }
        .fullScreenCover(isPresented: $model.scanPresented) {
            ScannerScreen { code in
                model.scanPresented = false
                Task { await model.handleScanned(code: code) }
            }
            .ignoresSafeArea()
        }
        .task {
            await model.onAppear()
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active {
                Task { await model.onForeground() }
            }
        }
    }
}

struct BusyOverlay: View {
    let label: String

    var body: some View {
        ZStack {
            Color.black.opacity(0.28).ignoresSafeArea()
            VStack(spacing: 14) {
                ProgressView()
                    .progressViewStyle(CircularProgressViewStyle(tint: .primary))
                    .scaleEffect(1.2)
                Text(label)
                    .font(.subheadline.weight(.medium))
                    .multilineTextAlignment(.center)
            }
            .padding(.horizontal, 26)
            .padding(.vertical, 22)
            .background(
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .fill(.regularMaterial)
            )
            .padding(40)
        }
    }
}

struct SheetHost: View {
    let route: AppModel.SheetRoute

    var body: some View {
        switch route {
        case .login:
            LoginSheet()
        case .confirm(let ready):
            ConfirmSheet(ready: ready)
        case .device(let device):
            DeviceSheet(device: device)
        case .leave(let order, let unused):
            LeaveSheet(order: order, unused: unused)
        case .signingHelp(let reason):
            SigningHelpSheet(reason: reason)
        case .message(let title, let body, let feedback):
            MessageSheet(title: title, body: body, feedback: feedback)
        case .logoutConfirm:
            LogoutSheet()
        }
    }
}
