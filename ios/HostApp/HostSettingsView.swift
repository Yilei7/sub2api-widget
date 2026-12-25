import SwiftUI
import WidgetKit

/// 宿主 App 的最小配置页示例：把接口地址与 Widget Token 写入 App Group。
/// 放进你的 iOS App 工程后，从设置页或首页直接打开即可。
struct HostSettingsView: View {
    @State private var url = SharedStore.accountsURL ?? ""
    @State private var token = SharedStore.token ?? ""
    @State private var savedMessage: String?

    var body: some View {
        Form {
            Section("连接设置") {
                TextField("接口地址，例如 https://your-domain.example/widget/api/accounts", text: $url)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.URL)
                SecureField("Widget Token", text: $token)
                Text("只保存在 App Group，Widget 扩展读取后直接请求只读接口。")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }

            Section {
                Button("保存并刷新组件") {
                    SharedStore.accountsURL = url.trimmingCharacters(in: .whitespacesAndNewlines)
                    SharedStore.token = token.trimmingCharacters(in: .whitespacesAndNewlines)
                    WidgetCenter.shared.reloadAllTimelines()
                    savedMessage = "已保存"
                }
                .disabled(url.isEmpty || token.isEmpty)

                if let savedMessage {
                    Text(savedMessage)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            Section("使用说明") {
                Text("回到主屏幕添加「Sub2API 限额」小组件，然后长按小组件 → 编辑小组件 → 选择分组。每个实例可以单独选择不同分组。")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
    }
}

#Preview {
    HostSettingsView()
}
