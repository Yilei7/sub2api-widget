import AppIntents
import WidgetKit

/// 组件配置项：每个 Widget 实例单独选择要显示的分组。
struct SelectGroupIntent: WidgetConfigurationIntent {
    static var title: LocalizedStringResource { "选择分组" }
    static var description: IntentDescription { IntentDescription("选择这个组件要显示的 Sub2API 分组。") }

    @Parameter(title: "分组")
    var group: GroupEntity?
}

struct GroupEntity: AppEntity {
    static var typeDisplayRepresentation: TypeDisplayRepresentation { "Sub2API 分组" }
    static var defaultQuery = GroupQuery()

    let id: Int
    let name: String

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)")
    }
}

struct GroupQuery: EntityQuery {
    func entities(for identifiers: [Int]) async throws -> [GroupEntity] {
        let all = (try? await WidgetAPI.fetchGroups()) ?? []
        let byId = Dictionary(uniqueKeysWithValues: all.map { ($0.id, $0) })
        return identifiers.compactMap { id in
            byId[id].map { GroupEntity(id: $0.id, name: $0.name) }
        }
    }

    func suggestedEntities() async throws -> [GroupEntity] {
        let groups = (try? await WidgetAPI.fetchGroups()) ?? []
        return groups.map { GroupEntity(id: $0.id, name: $0.name) }
    }

    func defaultResult() async -> GroupEntity? {
        try? await suggestedEntities().first
    }
}
