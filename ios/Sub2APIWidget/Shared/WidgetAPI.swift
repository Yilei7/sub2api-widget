import Foundation

enum WidgetAPIError: LocalizedError {
    case unconfigured
    case invalidURL
    case unauthorized
    case server(Int)
    case network
    case decoding

    var errorDescription: String? {
        switch self {
        case .unconfigured: return "请先在 App 里配置接口地址和 Token"
        case .invalidURL: return "接口地址无效"
        case .unauthorized: return "鉴权失败，请检查 Token"
        case .server(let code): return "服务异常（HTTP \(code)）"
        case .network: return "网络异常"
        case .decoding: return "数据格式异常"
        }
    }
}

/// 与 Android 客户端共用同一套只读接口：
/// - `GET <accounts>?token=...&group_id=<id>`
/// - `GET <groups>?token=...`（由 accounts 地址同源替换最后一段路径得到）
enum WidgetAPI {
    static func fetchAccounts(groupId: Int) async throws -> AccountPayload {
        guard let url = buildAccountsURL(groupId: groupId) else {
            throw SharedStore.isConfigured ? WidgetAPIError.invalidURL : WidgetAPIError.unconfigured
        }
        let data = try await request(url)
        do {
            return try JSONDecoder().decode(AccountPayload.self, from: data)
        } catch {
            throw WidgetAPIError.decoding
        }
    }

    static func fetchGroups() async throws -> [GroupInfo] {
        guard let url = buildGroupsURL() else {
            throw SharedStore.isConfigured ? WidgetAPIError.invalidURL : WidgetAPIError.unconfigured
        }
        let data = try await request(url)
        do {
            return try JSONDecoder().decode(GroupsPayload.self, from: data).groups
        } catch {
            throw WidgetAPIError.decoding
        }
    }

    private static func request(_ url: URL) async throws -> Data {
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 20
        let session = URLSession(configuration: config)
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { throw WidgetAPIError.network }
            if http.statusCode == 401 || http.statusCode == 403 { throw WidgetAPIError.unauthorized }
            guard (200..<300).contains(http.statusCode) else { throw WidgetAPIError.server(http.statusCode) }
            return data
        } catch let error as WidgetAPIError {
            throw error
        } catch is DecodingError {
            throw WidgetAPIError.decoding
        } catch {
            throw WidgetAPIError.network
        }
    }

    private static func buildAccountsURL(groupId: Int) -> URL? {
        guard let base = SharedStore.accountsURL?.trimmingCharacters(in: .whitespacesAndNewlines),
              let token = SharedStore.token?.trimmingCharacters(in: .whitespacesAndNewlines),
              !base.isEmpty, !token.isEmpty,
              var components = URLComponents(string: stripParams(base)) else { return nil }
        var items = components.queryItems ?? []
        items.removeAll { $0.name == "token" || $0.name == "group_id" }
        items.append(URLQueryItem(name: "token", value: token))
        items.append(URLQueryItem(name: "group_id", value: String(groupId)))
        components.queryItems = items
        return components.url
    }

    private static func buildGroupsURL() -> URL? {
        guard let base = SharedStore.accountsURL?.trimmingCharacters(in: .whitespacesAndNewlines),
              let token = SharedStore.token?.trimmingCharacters(in: .whitespacesAndNewlines),
              !base.isEmpty, !token.isEmpty,
              var components = URLComponents(string: stripParams(base)) else { return nil }
        var path = components.path
        while path.hasSuffix("/") { path.removeLast() }
        if let slash = path.lastIndex(of: "/") {
            path = String(path[..<slash]) + "/groups"
        } else {
            path = "/groups"
        }
        components.path = path
        var items = components.queryItems ?? []
        items.removeAll { $0.name == "token" || $0.name == "group_id" }
        items.append(URLQueryItem(name: "token", value: token))
        components.queryItems = items
        return components.url
    }

    private static func stripParams(_ url: String) -> String {
        guard var components = URLComponents(string: url) else { return url }
        let kept = (components.queryItems ?? []).filter { $0.name != "token" && $0.name != "group_id" }
        components.queryItems = kept.isEmpty ? nil : kept
        return components.string ?? url
    }
}
