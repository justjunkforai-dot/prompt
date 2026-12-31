import AVFoundation
import SwiftUI
import VisionKit

/// The scanner for paper that comes with iOS. All pages become one PDF in the open folder.
struct ScanView: View {
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss

    /// Not on a Mac and not in the simulator.
    static var isPossible: Bool { VNDocumentCameraViewController.isSupported }

    var body: some View {
        ScanCamera { [library] result in
            dismiss()
            switch result {
            case .success(let paper): if let paper { library.save(paper) }
            case .failure(let error):
                let isForbidden = AVCaptureDevice.authorizationStatus(for: .video) == .denied
                // The question can only open once the camera has closed.
                Task {
                    try? await Task.sleep(nanoseconds: 700_000_000)
                    library.failure = isForbidden ? "Transformer isn't allowed to use the camera. You can change that in Settings → Transformer." : error.localizedDescription
                }
            }
        }
        .ignoresSafeArea()
    }
}

/// The scanned pages. They're taken out one at a time, because all of them at once are too large for the memory.
@MainActor
final class Paper {
    let count: Int
    private let page: (Int) -> UIImage

    init(count: Int, page: @escaping (Int) -> UIImage) { (self.count, self.page) = (count, page) }
    func picture(_ n: Int) -> UIImage { page(n) }
}

private struct ScanCamera: UIViewControllerRepresentable {
    /// Nil: closed without scanning anything.
    let done: @MainActor (Result<Paper?, Error>) -> Void

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let camera = VNDocumentCameraViewController()
        camera.delegate = context.coordinator
        return camera
    }
    func updateUIViewController(_ camera: VNDocumentCameraViewController, context: Context) {}
    func makeCoordinator() -> Listener { Listener(done) }

    final class Listener: NSObject, VNDocumentCameraViewControllerDelegate {
        private let done: @MainActor (Result<Paper?, Error>) -> Void
        init(_ done: @escaping @MainActor (Result<Paper?, Error>) -> Void) { self.done = done }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            MainActor.assumeIsolated {
                let paper = Paper(count: scan.pageCount, page: { scan.imageOfPage(at: $0) })
                done(.success(paper.count > 0 ? paper : nil))
            }
        }
        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            MainActor.assumeIsolated { done(.success(nil)) }
        }
        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) {
            MainActor.assumeIsolated { done(.failure(error)) }
        }
    }
}
