import SwiftUI
import WidgetKit

struct Sub2APIWidget: Widget {
    let kind = "Sub2APIQuotaWidget"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: kind, intent: SelectGroupIntent.self, provider: Provider()) { entry in
            QuotaWidgetView(entry: entry)
                .containerBackground(for: .widget) {
                    WidgetBackground()
                }
        }
        .configurationDisplayName("Sub2API 限额")
        .description("按分组查看多个账号的额度，每个组件可单独选择分组。")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

private struct WidgetBackground: View {
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        if colorScheme == .dark {
            LinearGradient(
                colors: [
                    Color(.sRGB, red: 0.129, green: 0.137, blue: 0.161, opacity: 1),
                    Color(.sRGB, red: 0.090, green: 0.098, blue: 0.118, opacity: 1)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        } else {
            LinearGradient(
                colors: [
                    Color(.sRGB, red: 0.976, green: 0.984, blue: 1.0, opacity: 1),
                    Color(.sRGB, red: 0.929, green: 0.949, blue: 0.988, opacity: 1)
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        }
    }
}
