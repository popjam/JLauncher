#if canImport(Vision)
import CoreImage
import CoreVideo
import Vision

/// Reads QR codes with Vision: the Mac's pairing scanner, and the checks, which read a generated one.
public enum QRCodes {
    /// The text of each QR code in a camera frame
    public static func read(_ buffer: CVPixelBuffer) -> [String] {
        run(VNImageRequestHandler(cvPixelBuffer: buffer, options: [:]))
    }

    public static func read(_ image: CGImage) -> [String] {
        run(VNImageRequestHandler(cgImage: image, options: [:]))
    }

    private static func run(_ handler: VNImageRequestHandler) -> [String] {
        let request = VNDetectBarcodesRequest()
        request.symbologies = [.qr]
        guard (try? handler.perform([request])) != nil else { return [] }
        return (request.results ?? []).compactMap(\.payloadStringValue)
    }

    /// `text` as a QR code image, `scale` pixels to a module, with a white border
    public static func make(_ text: String, scale: CGFloat = 8) -> CGImage? {
        guard let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        filter.setValue(Data(text.utf8), forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")
        guard let code = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: scale, y: scale)) else { return nil }
        let framed = code.transformed(by: CGAffineTransform(translationX: scale * 4, y: scale * 4))
            .composited(over: CIImage(color: .white).cropped(to: code.extent.insetBy(dx: -scale * 4, dy: -scale * 4).offsetBy(dx: scale * 4, dy: scale * 4)))
        return CIContext().createCGImage(framed, from: framed.extent)
    }
}
#endif
