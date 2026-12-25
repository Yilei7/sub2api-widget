import Foundation
import WidgetKit

struct QuotaEntry: TimelineEntry {
    let date: Date
    let groupId: Int?
    let groupName: String
    let accounts: [AccountInfo]
    let updatedAt: Date?
    let widgetError: String?
    let isStale: Bool
}

struct Provider: AppIntentTimelineProvider {
    typealias Entry = QuotaEntry
    typealias Intent = SelectGroupIntent

    /// 没有配置时展示的占位数据。
    private var placeholderEntry: QuotaEntry {
        QuotaEntry(date: Date(), groupId: nil, groupName: "限额小组件",
                   accounts: [
                       AccountInfo(id: 1, name: "示例账号", short: "示例账号", platform: "openai",
                                   h5: WindowInfo(value: 12, stale: false, windowMinutes: 300),
                                   d7: WindowInfo(value: 46, stale: false, windowMinutes: 10080),
                                   quota: nil, quotaSnapshotAt: nil),
                       AccountInfo(id: 2, name: "Grok 示例", short: "Grok 示例", platform: "grok",
                                   h5: nil, d7: nil, quota: nil, quotaSnapshotAt: nil)
                   ],
                   updatedAt: Date(), widgetError: nil, isStale: false)
    }

    func placeholder(in context: Context) -> QuotaEntry {
        placeholderEntry
    }

    func snapshot(for configuration: SelectGroupIntent, in context: Context) async -> QuotaEntry {
        if context.isPreview { return placeholderEntry }
        return await load(for: configuration)
    }

    func timeline(for configuration: SelectGroupIntent, in context: Context) async -> Timeline<QuotaEntry> {
        let entry = await load(for: configuration)
        // iOS 不保证 30 分钟严格刷新；这里给出最早刷新时间，由系统决定实际频率。
        let next = Date().addingTimeInterval(30 * 60)
        return Timeline(entries: [entry], policy: .after(next))
    }

    private func load(for configuration: SelectGroupIntent) async -> QuotaEntry {
        guard let groupId = configuration.group?.id else {
            return QuotaEntry(date: Date(), groupId: nil, groupName: "限额小组件", accounts: [],
                              updatedAt: nil, widgetError: "长按组件 → 编辑小组件，选择要显示的分组", isStale: false)
        }
        let fallbackName = configuration.group?.name ?? "分组 \(groupId)"
        do {
            let payload = try await WidgetAPI.fetchAccounts(groupId: groupId)
            if let data = try? JSONEncoder().encode(payload) {
                SharedStore.saveCache(groupId: groupId, data: data)
            }
            return QuotaEntry(date: Date(), groupId: groupId,
                              groupName: payload.group?.name ?? fallbackName,
                              accounts: payload.accounts, updatedAt: Date(),
                              widgetError: nil, isStale: false)
        } catch {
            if let cached = SharedStore.readCache(groupId: groupId) {
                return QuotaEntry(date: Date(), groupId: groupId,
                                  groupName: cached.payload.group?.name ?? fallbackName,
                                  accounts: cached.payload.accounts, updatedAt: cached.updatedAt,
                                  widgetError: (error as? LocalizedError)?.errorDescription ?? "刷新失败",
                                  isStale: true)
            }
            return QuotaEntry(date: Date(), groupId: groupId, groupName: fallbackName, accounts: [],
                              updatedAt: nil,
                              widgetError: (error as? LocalizedError)?.errorDescription ?? "刷新失败",
                              isStale: false)
        }
    }
}
