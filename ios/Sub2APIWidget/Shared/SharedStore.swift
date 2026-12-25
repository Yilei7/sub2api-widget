import Foundation

/// 主 App 与 Widget 扩展共享的配置与缓存。
/// 需要宿主 App 与 Widget Extension 都开启同一个 App Group。
enum SharedStore {
    static let appGroup = "group.top.chanceapi.widget"

    private static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroup) ?? .standard
    }

    private enum Key {
        static let accountsURL = "sub2api.accountsURL"
        static let token = "sub2api.token"
        static func cache(groupId: Int) -> String { "sub2api.cache.\(groupId).payload" }
        static func cacheTime(groupId: Int) -> String { "sub2api.cache.\(groupId).time" }
    }

    static var accountsURL: String? {
        get { defaults.string(forKey: Key.accountsURL) }
        set { defaults.set(newValue, forKey: Key.accountsURL) }
    }

    static var token: String? {
        get { defaults.string(forKey: Key.token) }
        set { defaults.set(newValue, forKey: Key.token) }
    }

    static var isConfigured: Bool {
        !(accountsURL ?? "").isEmpty && !(token ?? "").isEmpty
    }

    static func saveCache(groupId: Int, data: Data) {
        defaults.set(data, forKey: Key.cache(groupId: groupId))
        defaults.set(Date().timeIntervalSince1970, forKey: Key.cacheTime(groupId: groupId))
    }

    static func readCache(groupId: Int) -> (payload: AccountPayload, updatedAt: Date)? {
        guard let data = defaults.data(forKey: Key.cache(groupId: groupId)),
              let payload = try? JSONDecoder().decode(AccountPayload.self, from: data) else {
            return nil
        }
        let seconds = defaults.double(forKey: Key.cacheTime(groupId: groupId))
        let updatedAt = seconds > 0 ? Date(timeIntervalSince1970: seconds) : Date()
        return (payload, updatedAt)
    }
}
