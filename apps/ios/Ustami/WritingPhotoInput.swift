import ImageIO
import PhotosUI
import SwiftUI
import UIKit

struct WritingPhotoInput: View {
    @Binding var letter: String
    let recognize: ([Data]) async throws -> String
    @State private var selection: [PhotosPickerItem] = []
    @State private var camera = false
    @State private var photos: [Data] = []
    @State private var transcription: String?
    @State private var importing = false
    @State private var recognizing = false
    @State private var error: String?
    @State private var asking = false
    @AppStorage(AiConsent.key) private var consent = false
    @Environment(\.dynamicTypeSize) private var textSize
    private let maxPhotos = 2
    private var busy: Bool { importing || recognizing }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(alignment: .top))
            if photos.count < maxPhotos {
                layout {
                    if UIImagePickerController.isSourceTypeAvailable(.camera) {
                        Button("Take a photo") { camera = true }
                    }
                    PhotosPicker("Choose photos", selection: $selection, maxSelectionCount: maxPhotos - photos.count,
                                 selectionBehavior: .ordered, matching: .images)
                }.buttonStyle(.bordered).controlSize(.large).disabled(busy)
            }
            if !photos.isEmpty {
                layout {
                    ForEach(photos.indices, id: \.self) { index in
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Page \(index + 1)").font(.subheadline.weight(.semibold))
                            if let image = UIImage(data: photos[index]) {
                                Image(uiImage: image).resizable().scaledToFit().frame(maxHeight: 140)
                                    .accessibilityHidden(true)
                            }
                            Button("Remove", systemImage: "xmark") {
                                var remaining = photos
                                remaining.remove(at: index)
                                updatePhotos(remaining)
                            }
                            .accessibilityLabel("Remove page \(index + 1)")
                        }.frame(maxWidth: .infinity, alignment: .leading)
                    }
                }.disabled(busy)
                if photos.count == maxPhotos {
                    Button("Swap pages", systemImage: "arrow.left.arrow.right") {
                        updatePhotos(photos.reversed())
                    }.buttonStyle(.bordered).disabled(busy)
                }
                Text("The selected photos will be sent to OpenAI for recognition.").font(.footnote)
                Button("Recognise text") { if consent { startRecognition() } else { asking = true } }.disabled(busy)
            }
            if importing { ProgressView() }
            if recognizing { ProgressView("Recognising the letter") }
            if let error { Text(error).foregroundStyle(Color.studyError) }
            if let transcription {
                Text("Check the recognised text before you submit the letter.").font(.footnote)
                Text(transcription).textSelection(.enabled)
                Button(letter.isEmpty ? "Insert into the letter" : "Replace the draft with this text") {
                    letter = transcription
                    updatePhotos([])
                }.mainButton().disabled(busy)
                Button("Keep the draft") { updatePhotos([]) }.disabled(busy)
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
                updatePhotos(photos + [jpeg])
            }
            .ignoresSafeArea()
        }
        .alert("Send photos to OpenAI?", isPresented: $asking) {
            Button("Send") { consent = true; startRecognition() }
            Button("Don't send", role: .cancel) {}
        } message: { Text(AiConsent.photo) }
        .task(id: selection) {
            guard !selection.isEmpty else { return }
            importing = true
            defer {
                importing = false
                selection = []
            }
            do {
                var imported: [Data] = []
                for item in selection {
                    let data = try await item.loadTransferable(type: Data.self)
                    try Task.checkCancellation()
                    guard let data, let source = CGImageSourceCreateWithData(data as CFData, nil),
                          let bitmap = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                            kCGImageSourceCreateThumbnailFromImageAlways: true,
                            kCGImageSourceCreateThumbnailWithTransform: true,
                            kCGImageSourceThumbnailMaxPixelSize: 2048,
                          ] as CFDictionary),
                          let jpeg = UIImage(cgImage: bitmap).jpegData(compressionQuality: 0.85) else {
                        error = String(localized: "The photo could not be opened.")
                        return
                    }
                    imported.append(jpeg)
                }
                updatePhotos(photos + imported)
            } catch is CancellationError {} catch {
                self.error = String(localized: "The photo could not be opened.")
            }
        }
    }

    private func updatePhotos(_ pages: [Data]) {
        photos = pages
        transcription = nil
        error = nil
    }

    private func startRecognition() {
        guard !busy, !photos.isEmpty else { return }
        let pages = photos
        recognizing = true
        error = nil
        transcription = nil
        Task {
            defer { recognizing = false }
            do { transcription = try await recognize(pages) }
            catch { self.error = error.localizedDescription }
        }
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
