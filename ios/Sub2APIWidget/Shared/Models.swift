import Foundation

/// 与 `docs/API.md` 对应的最小响应模型。
struct GroupsPayload: Decodable {
    let groups: [GroupInfo]
}

struct GroupInfo: Decodable, Hashable {
    let id: Int
    let name: String
    let platform: String?

    var displayName: String { name }
}

struct AccountPayload: Decodable {
    let group: GroupInfo?
    let accounts: [AccountInfo]
}

struct AccountInfo: Decodable, Identifiable {
    let id: Int?
    let name: String
    let short: String?
    let platform: String?
    let h5: WindowInfo?
    let d7: WindowInfo?
    let quota: QuotaInfo?
    let quotaSnapshotAt: String?

    private enum CodingKeys: String, CodingKey {
        case id, name, short, platform, h5, d7, quota
        case quotaSnapshotAt = "quota_snapshot_at"
    }

    var key: String { id.map(String.init) ?? "\(name)|\(short ?? "")" }

    var displayName: String {
        let value = (short ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return value.isEmpty ? name : value
    }

    var isGrok: Bool {
        let lower = (platform ?? "").lowercased()
        return lower.contains("grok") || lower.contains("xai")
    }

    /// 收起态只输出真正要展示的额度条，最多两行。
    var lines: [QuotaLine] {
        if isGrok {
            if let weekly = quota?.windows.first(where: { $0.weekMinutes > 0 }) {
                return [QuotaLine(label: QuotaLine.label(minutes: weekly.windowMinutes),
                                  percent: weekly.usedPercent, stale: quota?.stale ?? false)]
            }
            return []
        }
        let h5Window = quota?.windows.first { $0.key == "5h" || $0.key == "session" }
        let d7Window = quota?.windows.first { $0.key == "7d" || $0.key == "weekly" }
        let h5Value = h5?.value ?? h5Window?.usedPercent
        let d7Value = d7?.value ?? d7Window?.usedPercent
        let stale = (quota?.stale ?? false) || (h5?.stale ?? false) || (d7?.stale ?? false)
        var result: [QuotaLine] = []
        if let value = h5Value {
            result.append(QuotaLine(label: QuotaLine.label(minutes: h5?.windowMinutes ?? h5Window?.windowMinutes),
                                    percent: value, stale: stale))
        }
        if let value = d7Value {
            result.append(QuotaLine(label: QuotaLine.label(minutes: d7?.windowMinutes ?? d7Window?.windowMinutes),
                                    percent: value, stale: stale))
        }
        return result
    }
}

struct WindowInfo: Decodable {
    let value: Double?
    let stale: Bool
    let windowMinutes: Int?

    private enum CodingKeys: String, CodingKey {
        case value = "used_percent"
        case stale
        case windowMinutes = "window_minutes"
    }
}

struct QuotaWindowInfo: Decodable {
    let key: String
    let label: String?
    let usedPercent: Double?
    let windowMinutes: Int?

    private enum CodingKeys: String, CodingKey {
        case key, label
        case usedPercent = "used_percent"
        case windowMinutes = "window_minutes"
    }

    var weekMinutes: Int {
        (windowMinutes ?? 0) >= 10080 ? windowMinutes ?? 0 : 0
    }
}

struct QuotaInfo: Decodable {
    let available: Bool?
    let stale: Bool?
    let windows: [QuotaWindowInfo]?

    private enum CodingKeys: String, CodingKey {
        case available, stale, windows
    }
}

struct QuotaLine: Identifiable {
    let id = UUID()
    let label: String
    let percent: Double?
    let stale: Bool

    static func label(minutes: Int?) -> String {
        guard let minutes, minutes > 0 else { return "额度" }
        if minutes % 1440 == 0 { return "\(minutes / 1440) 天" }
        if minutes % 60 == 0 { return "\(minutes / 60) 小时" }
        return "\(minutes) 分钟"
    }
}
