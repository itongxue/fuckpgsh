import SwiftUI
import AVFoundation
import UIKit

private enum ScannerStatus {
    case checking, denied, ready
}

struct ScannerScreen: View {
    let onFound: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var status: ScannerStatus = .checking

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            switch status {
            case .checking:
                ProgressView()
                    .progressViewStyle(CircularProgressViewStyle(tint: .white))
            case .denied:
                VStack(spacing: 14) {
                    Image(systemName: "camera.fill")
                        .font(.system(size: 40))
                        .foregroundColor(.white.opacity(0.8))
                    Text("需要相机权限才能扫描设备二维码")
                        .font(.headline)
                        .foregroundColor(.white)
                    Text("请到 设置 > FuckPGSH 中允许使用相机。")
                        .font(.footnote)
                        .foregroundColor(.white.opacity(0.7))
                    Button("去设置") {
                        if let url = URL(string: UIApplication.openSettingsURLString) {
                            UIApplication.shared.open(url)
                        }
                    }
                    .buttonStyle(PrimaryButtonStyle())
                    .padding(.horizontal, 40)
                    .padding(.top, 6)
                }
                .padding(24)
            case .ready:
                QRScannerRepresentable { code in
                    onFound(code)
                }
                .ignoresSafeArea()
            }

            VStack {
                HStack {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.headline.weight(.semibold))
                            .foregroundColor(.white)
                            .frame(width: 42, height: 42)
                            .background(Circle().fill(Color.black.opacity(0.5)))
                    }
                    Spacer()
                }
                .padding(.horizontal, 20)
                .padding(.top, 12)

                Spacer()

                if status == .ready {
                    VStack(spacing: 8) {
                        Text("对准机器屏幕上的二维码")
                            .font(.subheadline.weight(.medium))
                            .foregroundColor(.white)
                        Text("仅识别 h5.qiekj.com 的洗浴设备码")
                            .font(.caption)
                            .foregroundColor(.white.opacity(0.7))
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .background(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .fill(Color.black.opacity(0.55))
                    )
                    .padding(.bottom, 48)
                }
            }
        }
        .onAppear {
            checkPermission()
        }
    }

    private func checkPermission() {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            status = .ready
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { granted in
                DispatchQueue.main.async {
                    status = granted ? .ready : .denied
                }
            }
        default:
            status = .denied
        }
    }
}

// MARK: - AVFoundation 扫码视图

final class PreviewView: UIView {
    override class var layerClass: AnyClass {
        AVCaptureVideoPreviewLayer.self
    }

    var previewLayer: AVCaptureVideoPreviewLayer? {
        layer as? AVCaptureVideoPreviewLayer
    }
}

struct QRScannerRepresentable: UIViewRepresentable {
    let onFound: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onFound: onFound)
    }

    func makeUIView(context: Context) -> PreviewView {
        let view = PreviewView()
        view.backgroundColor = .black
        context.coordinator.configure(view)
        return view
    }

    func updateUIView(_ uiView: PreviewView, context: Context) {}

    static func dismantleUIView(_ uiView: PreviewView, coordinator: Coordinator) {
        coordinator.stop()
    }

    final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate {
        private let session = AVCaptureSession()
        private let sessionQueue = DispatchQueue(label: "cn.dmtx.fuckpgsh.scanner")
        private var finished = false
        private let onFound: (String) -> Void
        private weak var previewView: PreviewView?

        init(onFound: @escaping (String) -> Void) {
            self.onFound = onFound
            super.init()
        }

        func configure(_ view: PreviewView) {
            previewView = view
            guard let device = AVCaptureDevice.default(for: .video),
                  let input = try? AVCaptureDeviceInput(device: device),
                  session.canAddInput(input)
            else { return }

            session.beginConfiguration()
            session.addInput(input)

            let output = AVCaptureMetadataOutput()
            if session.canAddOutput(output) {
                session.addOutput(output)
                output.setMetadataObjectsDelegate(self, queue: DispatchQueue.main)
                if output.availableMetadataObjectTypes.contains(.qr) {
                    output.metadataObjectTypes = [.qr]
                }
            }
            session.commitConfiguration()

            if let layer = view.previewLayer {
                layer.session = session
                layer.videoGravity = .resizeAspectFill
            }

            sessionQueue.async { [weak self] in
                guard let self else { return }
                if !self.session.isRunning {
                    self.session.startRunning()
                }
            }
        }

        func stop() {
            sessionQueue.async { [weak self] in
                guard let self else { return }
                if self.session.isRunning {
                    self.session.stopRunning()
                }
            }
        }

        func metadataOutput(
            _ output: AVCaptureMetadataOutput,
            didOutput metadataObjects: [AVMetadataObject],
            from connection: AVCaptureConnection
        ) {
            guard !finished else { return }
            guard let code = metadataObjects.first as? AVMetadataMachineReadableCodeObject,
                  let raw = code.stringValue
            else { return }
            finished = true
            onFound(raw)
        }
    }
}
