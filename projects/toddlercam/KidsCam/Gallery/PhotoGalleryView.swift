import SwiftUI
import AVKit
import Photos

private enum SelectedGalleryEntry: Identifiable {
    case photoAsset(PHAsset)
    case sessionItem(SessionGalleryItem)

    var id: String {
        switch self {
        case .photoAsset(let asset):
            return "asset-\(asset.localIdentifier)"
        case .sessionItem(let item):
            return "session-\(item.id.uuidString)"
        }
    }
}

public struct PhotoGalleryView: View {
    @ObservedObject var cameraManager = DualCameraManager.shared
    @ObservedObject var albumManager = ToddlerCamAlbumManager.shared
    @Environment(\.presentationMode) var presentationMode

    @State private var selectedEntry: SelectedGalleryEntry?

    private let columns = [
        GridItem(.adaptive(minimum: 150, maximum: 220), spacing: 12)
    ]

    public init() {}

    public var body: some View {
        NavigationView {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if !albumManager.albumAssets.isEmpty {
                        sectionHeader(
                            icon: "photo.on.rectangle.angled",
                            color: .orange,
                            title: "ToddlerCam Album (\(albumManager.albumAssets.count))"
                        )

                        LazyVGrid(columns: columns, spacing: 12) {
                            ForEach(albumManager.albumAssets, id: \.localIdentifier) { asset in
                                AlbumAssetTile(asset: asset)
                                    .onTapGesture {
                                        selectedEntry = .photoAsset(asset)
                                    }
                            }
                        }
                        .padding(.horizontal, 16)
                    } else if !albumManager.sessionItems.isEmpty {
                        sectionHeader(
                            icon: "camera.fill",
                            color: .orange,
                            title: "This Session (\(albumManager.sessionItems.count))"
                        )

                        LazyVGrid(columns: columns, spacing: 12) {
                            ForEach(albumManager.sessionItems) { item in
                                SessionItemTile(item: item)
                                    .onTapGesture {
                                        selectedEntry = .sessionItem(item)
                                    }
                            }
                        }
                        .padding(.horizontal, 16)
                    } else if albumManager.isLoading {
                        HStack {
                            Spacer()
                            ProgressView("Loading ToddlerCam Album...")
                                .padding(.vertical, 40)
                            Spacer()
                        }
                    } else {
                        emptyStateView
                    }

                    // Info card
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Toddler Gallery Tips")
                            .font(.system(size: 16, weight: .bold, design: .rounded))
                            .padding(.horizontal, 20)

                        HStack(spacing: 14) {
                            Image(systemName: "photo.stack.fill")
                                .font(.system(size: 30))
                                .foregroundColor(.orange)

                            VStack(alignment: .leading, spacing: 2) {
                                Text("Dedicated \"ToddlerCam\" Album")
                                    .font(.system(size: 15, weight: .bold, design: .rounded))
                                Text("All photos and dual-camera videos are saved automatically into your Photos library's ToddlerCam album. Tap any tile to view, share, or delete.")
                                    .font(.system(size: 13, weight: .regular, design: .rounded))
                                    .foregroundColor(.secondary)
                            }
                        }
                        .padding(16)
                        .background(Color(UIColor.secondarySystemBackground))
                        .cornerRadius(16)
                        .padding(.horizontal, 20)
                    }
                }
                .padding(.vertical, 16)
            }
            .navigationTitle("Toddler Memories")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Done") {
                        presentationMode.wrappedValue.dismiss()
                    }
                    .font(.system(size: 16, weight: .bold))
                }
            }
            .onAppear {
                albumManager.requestAccessAndRefresh()
            }
            .sheet(item: $selectedEntry) { entry in
                GalleryDetailView(entry: entry)
            }
        }
    }

    private func sectionHeader(icon: String, color: Color, title: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon)
                .foregroundColor(color)
            Text(title)
                .font(.system(size: 18, weight: .bold, design: .rounded))
        }
        .padding(.horizontal, 20)
    }

    private var emptyStateView: some View {
        VStack(spacing: 12) {
            Image(systemName: "camera.viewfinder")
                .font(.system(size: 48))
                .foregroundColor(.orange.opacity(0.8))
            Text("No Memories Yet")
                .font(.system(size: 18, weight: .bold, design: .rounded))
            Text("Snap a dual-camera photo or record a video and it will appear here in your ToddlerCam album.")
                .font(.system(size: 14, design: .rounded))
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 48)
    }
}

// MARK: - Grid Tiles

private struct AlbumAssetTile: View {
    let asset: PHAsset
    @State private var thumbnail: UIImage?

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            Group {
                if let img = thumbnail {
                    Image(uiImage: img)
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                } else {
                    Color(UIColor.secondarySystemBackground)
                        .overlay(ProgressView())
                }
            }
            .frame(height: 200)
            .frame(maxWidth: .infinity)
            .clipped()
            .cornerRadius(16)
            .shadow(color: Color.black.opacity(0.12), radius: 5, x: 0, y: 2)

            if asset.mediaType == .video {
                HStack(spacing: 4) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 10, weight: .bold))
                    Text(formatDuration(asset.duration))
                        .font(.system(size: 11, weight: .bold, design: .monospaced))
                }
                .foregroundColor(.white)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(Color.black.opacity(0.7))
                .cornerRadius(10)
                .padding(8)
            }
        }
        .onAppear {
            ToddlerCamAlbumManager.shared.loadThumbnail(
                for: asset,
                targetSize: CGSize(width: 400, height: 500)
            ) { img in
                self.thumbnail = img
            }
        }
    }

    private func formatDuration(_ duration: TimeInterval) -> String {
        let total = max(0, Int(duration.rounded()))
        return String(format: "%d:%02d", total / 60, total % 60)
    }
}

private struct SessionItemTile: View {
    let item: SessionGalleryItem
    @State private var videoThumb: UIImage?

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            Group {
                switch item.kind {
                case .photo(let photo):
                    Image(uiImage: photo.compositeImage)
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                case .video:
                    if let thumb = videoThumb {
                        Image(uiImage: thumb)
                            .resizable()
                            .aspectRatio(contentMode: .fill)
                    } else {
                        Color.black.opacity(0.85)
                            .overlay(
                                Image(systemName: "video.fill")
                                    .font(.system(size: 32))
                                    .foregroundColor(.white.opacity(0.8))
                            )
                    }
                }
            }
            .frame(height: 200)
            .frame(maxWidth: .infinity)
            .clipped()
            .cornerRadius(16)
            .shadow(color: Color.black.opacity(0.12), radius: 5, x: 0, y: 2)

            if case .video = item.kind {
                HStack(spacing: 4) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 10, weight: .bold))
                    Text("VIDEO")
                        .font(.system(size: 10, weight: .bold, design: .rounded))
                }
                .foregroundColor(.white)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(Color.black.opacity(0.7))
                .cornerRadius(10)
                .padding(8)
            }
        }
        .onAppear {
            if case .video(let url) = item.kind {
                loadVideoThumbnail(url: url)
            }
        }
    }

    private func loadVideoThumbnail(url: URL) {
        DispatchQueue.global(qos: .userInitiated).async {
            let asset = AVURLAsset(url: url)
            let generator = AVAssetImageGenerator(asset: asset)
            generator.appliesPreferredTrackTransform = true
            if let cg = try? generator.copyCGImage(at: .zero, actualTime: nil) {
                let img = UIImage(cgImage: cg)
                DispatchQueue.main.async {
                    self.videoThumb = img
                }
            }
        }
    }
}

// MARK: - Full-Screen Detail Sheet

private struct GalleryDetailView: View {
    let entry: SelectedGalleryEntry
    @Environment(\.dismiss) private var dismiss

    @State private var loadedImage: UIImage?
    @State private var loadedPlayer: AVPlayer?
    @State private var shareItems: [Any] = []
    @State private var showShareSheet = false

    var body: some View {
        NavigationView {
            ZStack {
                Color.black.ignoresSafeArea()

                if let player = loadedPlayer {
                    VideoPlayer(player: player)
                        .ignoresSafeArea(edges: .bottom)
                        .onAppear { player.play() }
                        .onDisappear { player.pause() }
                } else if let img = loadedImage {
                    Image(uiImage: img)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .padding()
                } else {
                    ProgressView()
                        .tint(.white)
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("Close") {
                        dismiss()
                    }
                    .foregroundColor(.white)
                }
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Button(action: {
                        if !shareItems.isEmpty {
                            showShareSheet = true
                        }
                    }) {
                        Image(systemName: "square.and.arrow.up")
                            .foregroundColor(.white)
                    }
                    .disabled(shareItems.isEmpty)

                    Button(role: .destructive, action: deleteCurrentItem) {
                        Image(systemName: "trash")
                            .foregroundColor(.red)
                    }
                }
            }
            .onAppear(perform: loadMedia)
            .sheet(isPresented: $showShareSheet) {
                ShareSheet(activityItems: shareItems)
            }
        }
    }

    private func loadMedia() {
        switch entry {
        case .photoAsset(let asset):
            if asset.mediaType == .video {
                ToddlerCamAlbumManager.shared.loadVideoAsset(for: asset) { avAsset in
                    if let avAsset = avAsset {
                        self.loadedPlayer = AVPlayer(playerItem: AVPlayerItem(asset: avAsset))
                        if let urlAsset = avAsset as? AVURLAsset {
                            self.shareItems = [urlAsset.url]
                        }
                    }
                }
            } else {
                ToddlerCamAlbumManager.shared.loadFullImage(for: asset) { img in
                    if let img = img {
                        self.loadedImage = img
                        self.shareItems = [img]
                    }
                }
            }
        case .sessionItem(let item):
            switch item.kind {
            case .photo(let photo):
                self.loadedImage = photo.compositeImage
                self.shareItems = [photo.compositeImage]
            case .video(let url):
                self.loadedPlayer = AVPlayer(url: url)
                self.shareItems = [url]
            }
        }
    }

    private func deleteCurrentItem() {
        switch entry {
        case .photoAsset(let asset):
            ToddlerCamAlbumManager.shared.deleteAsset(asset) { success in
                if success {
                    dismiss()
                }
            }
        case .sessionItem(let item):
            ToddlerCamAlbumManager.shared.removeSessionItem(id: item.id)
            dismiss()
        }
    }
}

public struct ShareSheet: UIViewControllerRepresentable {
    public let activityItems: [Any]

    public func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: activityItems, applicationActivities: nil)
    }

    public func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
