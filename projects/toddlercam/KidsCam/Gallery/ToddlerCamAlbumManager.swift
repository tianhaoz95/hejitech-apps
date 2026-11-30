import Foundation
import UIKit
import Photos
import AVFoundation

public struct SessionGalleryItem: Identifiable {
    public enum Kind {
        case photo(CapturedDualPhoto)
        case video(URL)
    }

    public let id: UUID
    public let timestamp: Date
    public let kind: Kind

    public init(id: UUID = UUID(), timestamp: Date = Date(), kind: Kind) {
        self.id = id
        self.timestamp = timestamp
        self.kind = kind
    }
}

public final class ToddlerCamAlbumManager: ObservableObject {
    public static let shared = ToddlerCamAlbumManager()
    public static let albumTitle = "ToddlerCam"

    @Published public private(set) var albumAssets: [PHAsset] = []
    @Published public private(set) var sessionItems: [SessionGalleryItem] = []
    @Published public private(set) var isLoading: Bool = false

    private let imageManager = PHCachingImageManager()

    private init() {}

    // MARK: - Session Cache (instant UI even with .addOnly permission)

    public func recordSessionPhoto(_ photo: CapturedDualPhoto) {
        DispatchQueue.main.async {
            self.sessionItems.insert(
                SessionGalleryItem(id: photo.id, timestamp: photo.timestamp, kind: .photo(photo)),
                at: 0
            )
        }
    }

    public func recordSessionVideo(url: URL) {
        DispatchQueue.main.async {
            self.sessionItems.insert(
                SessionGalleryItem(timestamp: Date(), kind: .video(url)),
                at: 0
            )
        }
    }

    public func removeSessionItem(id: UUID) {
        DispatchQueue.main.async {
            self.sessionItems.removeAll { $0.id == id }
        }
    }

    // MARK: - Saving to "ToddlerCam" Album

    public func savePhoto(_ image: UIImage, timestamp: Date = Date(), extraOriginals: [UIImage] = []) {
        let imagesToSave = [image] + extraOriginals
        let readWriteStatus = PHPhotoLibrary.authorizationStatus(for: .readWrite)

        if readWriteStatus == .authorized || readWriteStatus == .limited {
            saveImagesToAlbum(imagesToSave, timestamp: timestamp)
            return
        }

        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else { return }
            PHPhotoLibrary.shared().performChanges({
                for img in imagesToSave {
                    let req = PHAssetChangeRequest.creationRequestForAsset(from: img)
                    req.creationDate = timestamp
                }
            }, completionHandler: { _, error in
                if let error = error {
                    print("[ToddlerCamAlbumManager] Photo save error: \(error)")
                }
            })
        }
    }

    public func saveVideo(at url: URL) {
        let readWriteStatus = PHPhotoLibrary.authorizationStatus(for: .readWrite)

        if readWriteStatus == .authorized || readWriteStatus == .limited {
            saveVideoToAlbum(url: url)
            return
        }

        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
            guard status == .authorized || status == .limited else { return }
            PHPhotoLibrary.shared().performChanges({
                let req = PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: url)
                req?.creationDate = Date()
            }, completionHandler: { _, error in
                if let error = error {
                    print("[ToddlerCamAlbumManager] Video save error: \(error)")
                }
            })
        }
    }

    private func saveImagesToAlbum(_ images: [UIImage], timestamp: Date) {
        fetchOrCreateAlbum { [weak self] collection in
            PHPhotoLibrary.shared().performChanges({
                var placeholders: [PHObjectPlaceholder] = []
                for img in images {
                    let req = PHAssetChangeRequest.creationRequestForAsset(from: img)
                    req.creationDate = timestamp
                    if let placeholder = req.placeholderForCreatedAsset {
                        placeholders.append(placeholder)
                    }
                }
                if let album = collection, let albumChange = PHAssetCollectionChangeRequest(for: album) {
                    albumChange.addAssets(placeholders as NSArray)
                }
            }, completionHandler: { [weak self] success, error in
                if let error = error {
                    print("[ToddlerCamAlbumManager] Album photo save error: \(error)")
                } else if success {
                    self?.refreshAlbumAssets()
                }
            })
        }
    }

    private func saveVideoToAlbum(url: URL) {
        fetchOrCreateAlbum { [weak self] collection in
            PHPhotoLibrary.shared().performChanges({
                guard let req = PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: url) else { return }
                req.creationDate = Date()
                if let album = collection,
                   let placeholder = req.placeholderForCreatedAsset,
                   let albumChange = PHAssetCollectionChangeRequest(for: album) {
                    albumChange.addAssets([placeholder] as NSArray)
                }
            }, completionHandler: { [weak self] success, error in
                if let error = error {
                    print("[ToddlerCamAlbumManager] Album video save error: \(error)")
                } else if success {
                    self?.refreshAlbumAssets()
                }
            })
        }
    }

    // MARK: - Album Lookup & Loading

    private func existingAlbum() -> PHAssetCollection? {
        let options = PHFetchOptions()
        options.predicate = NSPredicate(format: "title = %@", Self.albumTitle)
        return PHAssetCollection.fetchAssetCollections(with: .album, subtype: .any, options: options).firstObject
    }

    private func fetchOrCreateAlbum(completion: @escaping (PHAssetCollection?) -> Void) {
        if let album = existingAlbum() {
            completion(album)
            return
        }

        var placeholder: PHObjectPlaceholder?
        PHPhotoLibrary.shared().performChanges({
            let request = PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: Self.albumTitle)
            placeholder = request.placeholderForCreatedAssetCollection
        }, completionHandler: { success, _ in
            if success, let id = placeholder?.localIdentifier {
                let fetched = PHAssetCollection.fetchAssetCollections(withLocalIdentifiers: [id], options: nil).firstObject
                completion(fetched)
            } else {
                completion(nil)
            }
        })
    }

    public func requestAccessAndRefresh() {
        DispatchQueue.main.async {
            self.isLoading = true
        }
        PHPhotoLibrary.requestAuthorization(for: .readWrite) { [weak self] status in
            guard let self = self else { return }
            if status == .authorized || status == .limited {
                self.refreshAlbumAssets()
            } else {
                DispatchQueue.main.async {
                    self.isLoading = false
                }
            }
        }
    }

    public func refreshAlbumAssets() {
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self = self else { return }
            guard let album = self.existingAlbum() else {
                DispatchQueue.main.async {
                    self.albumAssets = []
                    self.isLoading = false
                }
                return
            }

            let options = PHFetchOptions()
            options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
            let result = PHAsset.fetchAssets(in: album, options: options)
            var loaded: [PHAsset] = []
            loaded.reserveCapacity(result.count)
            result.enumerateObjects { asset, _, _ in
                loaded.append(asset)
            }

            DispatchQueue.main.async {
                self.albumAssets = loaded
                self.isLoading = false
            }
        }
    }

    public func loadThumbnail(for asset: PHAsset, targetSize: CGSize, completion: @escaping (UIImage?) -> Void) {
        let options = PHImageRequestOptions()
        options.deliveryMode = .opportunistic
        options.resizeMode = .fast
        options.isNetworkAccessAllowed = true
        imageManager.requestImage(
            for: asset,
            targetSize: targetSize,
            contentMode: .aspectFill,
            options: options
        ) { image, _ in
            completion(image)
        }
    }

    public func loadFullImage(for asset: PHAsset, completion: @escaping (UIImage?) -> Void) {
        let options = PHImageRequestOptions()
        options.deliveryMode = .highQualityFormat
        options.isNetworkAccessAllowed = true
        imageManager.requestImage(
            for: asset,
            targetSize: PHImageManagerMaximumSize,
            contentMode: .aspectFit,
            options: options
        ) { image, _ in
            completion(image)
        }
    }

    public func loadVideoAsset(for asset: PHAsset, completion: @escaping (AVAsset?) -> Void) {
        let options = PHVideoRequestOptions()
        options.isNetworkAccessAllowed = true
        options.deliveryMode = .automatic
        imageManager.requestAVAsset(forVideo: asset, options: options) { avAsset, _, _ in
            DispatchQueue.main.async {
                completion(avAsset)
            }
        }
    }

    public func deleteAsset(_ asset: PHAsset, completion: @escaping (Bool) -> Void) {
        PHPhotoLibrary.shared().performChanges({
            PHAssetChangeRequest.deleteAssets([asset] as NSArray)
        }, completionHandler: { [weak self] success, error in
            if let error = error {
                print("[ToddlerCamAlbumManager] Delete error: \(error)")
            }
            if success {
                self?.refreshAlbumAssets()
            }
            DispatchQueue.main.async {
                completion(success)
            }
        })
    }
}
