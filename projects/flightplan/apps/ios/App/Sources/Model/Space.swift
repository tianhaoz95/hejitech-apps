import Foundation
import Security
import SwiftUI

/// A backend you added: your self-hosted server, or your company's. Settings live in
/// UserDefaults; the device token lives in the Keychain.
struct Space: Codable, Identifiable, Hashable {
  var id: String = UUID().uuidString
  var url: String
  var name: String
  var userName: String
  var policy: String = "side_by_side" // the server's display policy
  var colorIndex: Int = 0
  var locked: Bool = false // ask for Face ID before showing it
  var importCalendars: Bool = false
  var calendarIDs: [String] = []
  var lifeCalendarIDs: [String] = []

  var baseURL: URL { URL(string: url)! }
  var color: Color { Space.palette[colorIndex % Space.palette.count] }
  static let palette: [Color] = [.blue, .orange, .green, .pink, .teal, .indigo]
}

enum Keychain {
  private static let service = "com.hejitech.flightplan.token"

  static func set(_ token: String, for id: String) {
    let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: id]
    SecItemDelete(q as CFDictionary)
    var add = q
    add[kSecValueData as String] = Data(token.utf8)
    add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
    SecItemAdd(add as CFDictionary, nil)
  }

  static func get(_ id: String) -> String? {
    let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: id, kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
    var out: AnyObject?
    guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
    return String(data: d, encoding: .utf8)
  }

  static func delete(_ id: String) {
    let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: id]
    SecItemDelete(q as CFDictionary)
  }

  /// The Keychain outlives deleting the app: forget tokens left by an earlier install.
  static func wipeAll() {
    SecItemDelete([kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service] as CFDictionary)
  }
}

/// An item from one space, so actions go back to the server it came from.
struct InSpace<T: Identifiable & Hashable>: Identifiable, Hashable where T.ID == String {
  var space: String
  var item: T
  var id: String { "\(space)/\(item.id)" }
}
