import ImageIO
import PhotosUI
import SwiftUI
import UIKit

struct WritingPhotoInput: View {
    @Binding var letter: String
    let recognize: (Data) async throws -> String
    @State private var selection: PhotosPickerItem?
    @State private var camera = false
    @State private var photo: Data?
    @State private var transcription: String?
    @State private var busy = false
    @State private var error: String?
    @State private var asking = false
    @AppStorage(AiConsent.key) private var consent = false
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout())
            layout {
                if UIImagePickerController.isSourceTypeAvailable(.camera) {
                    Button("Take a photo") { camera = true }
                }
                PhotosPicker("Choose a photo", selection: $selection, matching: .images)
            }.buttonStyle(.bordered).controlSize(.large).disabled(busy)
            if let photo, let image = UIImage(data: photo) {
                Image(uiImage: image).resizable().scaledToFit().frame(maxHeight: 180)
                    .accessibilityLabel("Photo of the letter")
                Text("The photo will be sent to OpenAI for recognition.").font(.footnote)
                Button("Recognise text") { if consent { Task { await run(photo) } } else { asking = true } }.disabled(busy)
            }
            if busy { ProgressView("Recognising the letter") }
            if let error { Text(error).foregroundStyle(Color.studyError) }
            if let transcription {
                Text("Compare the text with the photo before you submit the letter.").font(.footnote)
                Text(transcription).textSelection(.enabled)
                Button(letter.isEmpty ? "Insert into the letter" : "Replace the draft with this text") {
                    letter = transcription
                    self.transcription = nil
                    photo = nil
                }.mainButton()
                Button("Keep the draft") { self.transcription = nil; photo = nil }
            }
        }
        .sheet(isPresented: $camera) {
            WritingCamera { image in
                let size = image.size
                let ratio = min(1, 2048 / max(size.width, size.height))
                let target = CGSize(width: size.width * ratio, height: size.height * ratio)
                let format = UIGraphicsImageRendererFormat()
                format.scale = 1
                let jpeg = UIGraphicsImageRenderer(size: target, format: format).jpegData(withCompressionQuality: 0.85) { _ in
                    image.draw(in: CGRect(origin: .zero, size: target))
                }
                select(jpeg)
            }
            .ignoresSafeArea()
        }
        .alert("Send the photo to OpenAI?", isPresented: $asking) {
            Button("Send") { consent = true; if let photo { Task { await run(photo) } } }
            Button("Don't send", role: .cancel) {}
        } message: { Text(AiConsent.photo) }
        .task(id: selection) {
            guard let selection else { return }
            do {
                let data = try await selection.loadTransferable(type: Data.self)
                try Task.checkCancellation()
                guard let data, let source = CGImageSourceCreateWithData(data as CFData, nil),
                      let bitmap = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                        kCGImageSourceCreateThumbnailFromImageAlways: true,
                        kCGImageSourceCreateThumbnailWithTransform: true,
                        kCGImageSourceThumbnailMaxPixelSize: 2048,
                      ] as CFDictionary) else { select(nil); return }
                select(UIImage(cgImage: bitmap).jpegData(compressionQuality: 0.85))
            } catch is CancellationError {} catch { select(nil) }
        }
    }

    private func select(_ data: Data?) {
        photo = data
        transcription = nil
        error = data == nil ? String(localized: "The photo could not be opened.") : nil
    }

    private func run(_ jpeg: Data) async {
        busy = true
        error = nil
        transcription = nil
        defer { busy = false }
        do { transcription = try await recognize(jpeg) }
        catch { self.error = error.localizedDescription }
    }
}

private struct WritingCamera: UIViewControllerRepresentable {
    @Environment(\.dismiss) private var dismiss
    let captured: (UIImage) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(parent: self) }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.delegate = context.coordinator
        return picker
    }
    func updateUIViewController(_ controller: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: WritingCamera
        init(parent: WritingCamera) { self.parent = parent }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { parent.dismiss() }
        func imagePickerController(_ picker: UIImagePickerController,
                                   didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let image = info[.originalImage] as? UIImage { parent.captured(image) }
            parent.dismiss()
        }
    }
}
