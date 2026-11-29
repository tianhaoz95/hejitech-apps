// swift-tools-version:6.0
// nolid: one binary (the CLI, the root daemon, the MCP server, the Claude Code hook and the
// Bluetooth phone link) plus NolidKit, the protocol, job rules, encryption and Bluetooth framing it
// shares with the iPhone app (apps/ios links NolidKit from this package).
import PackageDescription
import Foundation

// The binary carries its own Info.plist (bundle id + Bluetooth usage string): macOS asks for
// Bluetooth permission per executable, and a CLI with no Info.plist is killed on first use.
let infoPlist = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
  .appendingPathComponent("Sources/nolid/Info.plist").path

let package = Package(
  name: "nolid",
  platforms: [.macOS(.v14), .iOS(.v18)],
  products: [
    .executable(name: "nolid", targets: ["nolid"]),
    .library(name: "NolidKit", targets: ["NolidKit"]),
  ],
  targets: [
    .target(name: "NolidKit", swiftSettings: [.swiftLanguageMode(.v5)]),
    .executableTarget(
      name: "nolid",
      dependencies: ["NolidKit"],
      exclude: ["Info.plist"],
      swiftSettings: [.swiftLanguageMode(.v5)],
      linkerSettings: [
        .unsafeFlags(["-Xlinker", "-sectcreate", "-Xlinker", "__TEXT", "-Xlinker", "__info_plist", "-Xlinker", infoPlist])
      ]
    ),
    .testTarget(name: "NolidKitTests", dependencies: ["NolidKit"], swiftSettings: [.swiftLanguageMode(.v5)]),
  ]
)
