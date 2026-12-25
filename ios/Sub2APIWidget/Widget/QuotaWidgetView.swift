import SwiftUI
import WidgetKit

struct QuotaWidgetView: View {
    let entry: QuotaEntry

    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme

    private var isDark: Bool { colorScheme == .dark }

    private var maxRows: Int {
        switch family {
        case .systemSmall: return 2
        case .systemMedium: return 4
        default: return 8
        }
    }

    private var columns: [GridItem] {
        let count = family == .systemLarge && entry.accounts.count > 4 ? 2 : 1
        return Array(repeating: GridItem(.flexible(), spacing: 6, alignment: .top), count: count)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            header
            if let message = entry.widgetError, entry.accounts.isEmpty {
                Spacer(minLength: 0)
                Text(message)
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                Spacer(minLength: 0)
            } else if entry.accounts.isEmpty {
                Spacer(minLength: 0)
                Text("暂无账号数据")
                    .font(.system(size: 11))
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity)
                Spacer(minLength: 0)
            } else {
                LazyVGrid(columns: columns, alignment: .leading, spacing: 6) {
                    ForEach(entry.accounts.prefix(maxRows)) { account in
                        AccountCard(account: account, isDark: isDark, compact: family == .systemSmall)
                    }
                }
                if family == .systemLarge { Spacer(minLength: 0) }
            }
            if entry.accounts.count > maxRows {
                Text("还有 \(entry.accounts.count - maxRows) 个账号，打开 App 查看全部")
                    .font(.system(size: 9))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetURL(deepLink)
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) {
            Text(entry.groupName)
                .font(.system(size: 13, weight: .semibold))
                .lineLimit(1)
            Spacer(minLength: 0)
            if let updated = entry.updatedAt {
                Text(entry.isStale ? "离线 \(Self.timeText(updated))" : "更新于 \(Self.timeText(updated))")
                    .font(.system(size: 9))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
        }
    }

    private var deepLink: URL? {
        guard let groupId = entry.groupId else { return URL(string: "sub2apiwidget://home") }
        return URL(string: "sub2apiwidget://group/\(groupId)")
    }

    private static func timeText(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.dateFormat = Calendar.current.isDateInToday(date) ? "HH:mm" : "MM-dd HH:mm"
        return formatter.string(from: date)
    }
}

private struct AccountCard: View {
    let account: AccountInfo
    let isDark: Bool
    let compact: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: compact ? 3 : 4) {
            HStack(spacing: 4) {
                Circle()
                    .fill(Self.platformColor(account))
                    .frame(width: 5, height: 5)
                Text(account.displayName)
                    .font(.system(size: compact ? 11 : 12, weight: .semibold))
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            if account.lines.isEmpty {
                Text("暂无额度数据")
                    .font(.system(size: 9))
                    .foregroundStyle(.secondary)
            } else {
                ForEach(account.lines) { line in
                    QuotaLineView(line: line, isDark: isDark, compact: compact)
                }
            }
        }
        .padding(.horizontal, 8)
        .padding(.vertical, compact ? 6 : 7)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(isDark ? Color.white.opacity(0.08) : Color.white.opacity(0.92))
        )
    }

    private static func platformColor(_ account: AccountInfo) -> Color {
        let platform = (account.platform ?? "").lowercased()
        if account.isGrok { return Color(red: 0.545, green: 0.361, blue: 0.965) }
        if platform.contains("anthropic") || platform.contains("claude") { return Color(red: 0.851, green: 0.467, blue: 0.341) }
        if platform.contains("openai") || platform.contains("codex") || platform.contains("gpt") { return Color(red: 0.071, green: 0.647, blue: 0.580) }
        if platform.contains("kimi") || platform.contains("moonshot") { return Color(red: 0.388, green: 0.400, blue: 0.945) }
        if platform.contains("zhipu") || platform.contains("glm") { return Color(red: 0.145, green: 0.388, blue: 0.922) }
        if platform.contains("deepseek") { return Color(red: 0.302, green: 0.420, blue: 0.996) }
        if platform.contains("gemini") || platform.contains("google") { return Color(red: 0.259, green: 0.522, blue: 0.957) }
        return Color(red: 0.580, green: 0.639, blue: 0.722)
    }
}

private struct QuotaLineView: View {
    let line: QuotaLine
    let isDark: Bool
    let compact: Bool

    private var fraction: CGFloat {
        guard !line.stale, let percent = line.percent else { return 0 }
        return CGFloat(min(max(percent, 0), 100) / 100)
    }

    private var color: Color {
        guard !line.stale, let percent = line.percent else { return .gray.opacity(0.35) }
        if percent >= 90 { return Color(red: 0.937, green: 0.267, blue: 0.267) }
        if percent >= 70 { return Color(red: 0.961, green: 0.620, blue: 0.043) }
        return Color(red: 0.086, green: 0.639, blue: 0.290)
    }

    private var percentText: String {
        guard !line.stale, let percent = line.percent else { return "—" }
        return "\(Int(percent.rounded()))%"
    }

    var body: some View {
        HStack(spacing: 5) {
            Text(line.label)
                .font(.system(size: 9))
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .frame(width: compact ? 26 : 30, alignment: .leading)
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(isDark ? Color.white.opacity(0.14) : Color.black.opacity(0.08))
                    Capsule().fill(color).frame(width: geo.size.width * fraction)
                }
            }
            .frame(height: 5)
            Text(percentText)
                .font(.system(size: 10, weight: .semibold))
                .monospacedDigit()
                .foregroundStyle(.primary)
                .frame(width: 30, alignment: .trailing)
        }
    }
}
