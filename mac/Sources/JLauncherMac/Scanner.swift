import AppKit
import AVFoundation
import LockdownCore
import SwiftUI

/// The built-in camera, read for a QR code with a pairing link.
final class Scanner: NSObject, ObservableObject, AVCaptureVideoDataOutputSampleBufferDelegate {
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "jlauncher.scanner")
    private var onLink: (@MainActor (String, String) -> Void)?
    private var frame = 0
    private var found = false

    enum Problem { case denied, noCamera }

    deinit { if session.isRunning { session.stopRunning() } }

    /// Asks for the camera if it hasn't been, then starts it; `done` gets a problem if it can't
    @MainActor
    func start(onLink: @escaping @MainActor (String, String) -> Void, done: @escaping @MainActor (Problem?) -> Void) {
        self.onLink = onLink
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: done(begin())
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { ok in
                // Not if it was cancelled while the question was up
                Task { @MainActor in if self.onLink != nil { done(ok ? self.begin() : .denied) } }
            }
        default: done(.denied)
        }
    }

    @MainActor
    private func begin() -> Problem? {
        let device = AVCaptureDevice.DiscoverySession(deviceTypes: [.builtInWideAngleCamera], mediaType: .video, position: .unspecified).devices.first
            ?? AVCaptureDevice.default(for: .video)
        guard let device, let input = try? AVCaptureDeviceInput(device: device) else { return .noCamera }
        found = false
        session.beginConfiguration()
        session.sessionPreset = .high
        session.inputs.forEach(session.removeInput)
        session.outputs.forEach(session.removeOutput)
        let output = AVCaptureVideoDataOutput()
        output.alwaysDiscardsLateVideoFrames = true
        output.setSampleBufferDelegate(self, queue: queue)
        guard session.canAddInput(input), session.canAddOutput(output) else { session.commitConfiguration(); return .noCamera }
        session.addInput(input)
        session.addOutput(output)
        session.commitConfiguration()
        let session = session
        queue.async { session.startRunning() }
        return nil
    }

    func stop() {
        onLink = nil
        let session = session
        queue.async { if session.isRunning { session.stopRunning() } }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        frame += 1
        guard !found, frame % 3 == 0, let buffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        guard let link = QRCodes.read(buffer).lazy.compactMap(PairingLink.read).first else { return }
        found = true
        Task { @MainActor in
            let onLink = self.onLink
            self.stop()
            onLink?(link.url, link.key)
        }
    }
}

/// What the camera sees
struct CameraPreview: NSViewRepresentable {
    let session: AVCaptureSession

    func makeNSView(context: Context) -> NSView {
        let view = NSView()
        view.wantsLayer = true
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        view.layer = layer
        return view
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
}
