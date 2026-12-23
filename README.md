# 三国台词插件（Android）

把日常白话一键改写成 **94 版央视《三国演义》通用台词风格** 的 Android 辅助工具（Android 8.0+，微信/QQ/任意 App 输入法直接原地替换，无需复制粘贴）。

> 示例：  
> `你是谁啊，在干嘛呢` → `阁下究竟是何人？在此作甚？`  
> `你怎么还没来，我等你半天了` → `你怎的还未到？我已候你半日了！`

## 核心特性（v2.5）

- **单一通用老三国风格，防对话跑偏**：`SanguoRewriter` 使用 `<原文>` 标签隔离输入、严格禁止模型“回答/反问/接话”及代入特定角色自称，搭配对照示例与低温度参数（`temperature = 0.5`），确保同立场、同人称忠实改写。
- **全 App 一键自动浮现「三国」按钮**：开启无障碍服务后，只要打开输入法，键盘上沿自动出现可横向拖动的朱红金边「三国」按钮（自动避开密码框、系统界面与插件配置框）。
- **免复制粘贴，直接原地替换**：
  - 支持无障碍读写的 App（如 QQ、笔记等）：点击「三国」后直接读取草稿并通过 `ACTION_SET_TEXT` 原地替换。
  - 屏蔽无障碍控件树的 App（如微信 8.0.81）：通过 Android 13+ 官方公开 API `AccessibilityService.SoftKeyboardController.switchToInputMethod` 无缝桥接内置 `SanguoImeService`，直接走标准 `InputConnection` 读取原文、改写、原地替换并自动切回原输入法（0 伪装、0 复制粘贴）。
- **多入口兼容**：同时保留插件首页直转、系统纯文本分享（`ACTION_SEND`）与长按选词菜单（`ACTION_PROCESS_TEXT`）。
- **开放模型接口**：支持 DeepSeek、硅基流动、豆包等任意兼容 OpenAI Chat Completions 格式的接口。

## 快速使用

1. 前往 [Releases](https://github.com/wyjwyj114514-png/sanguo-plugin-android/releases) 下载最新 `sanguo-plugin-v2.5-debug.apk` 并安装（Android 8.0+；直接覆盖升级无需卸载旧版）。
2. 打开「三国台词插件」，填写 API 接口地址、API Key 和模型名称（默认 DeepSeek `deepseek-flash`），点击 **保存配置**。
3. 点击 **开启「三国」键盘按钮** → 在系统无障碍设置中启用「三国台词 · 键盘按钮」。
4. 点击 **启用「三国台词」换词键盘** → 启用「三国台词 · 快捷换词键盘」（**保持你常用的搜狗/百度/微信输入法为默认即可**）。
5. 回到微信、QQ 或任意聊天/笔记输入框，打完白话直接点击键盘上沿的红色 **三国** 按钮，不到 1 秒即可原地替换（不会自动发送消息）。

### 小米 / 澎湃 OS（HyperOS）保活建议

- 若无障碍服务灰掉或提示受限设置：进入「应用信息 → 右上角菜单 → 允许受限设置」。
- 在多任务界面将「三国台词插件」**下拉加锁**，并将省电策略设为 **无限制**，避免上滑清理后台时杀掉无障碍服务。

## 隐私与安全说明

- 无障碍服务仅订阅窗口、焦点与点击变化事件（**不监听 `typeViewTextChanged` 打字内容**），不会记录或上传你的聊天历史。
- API Key 仅保存在本机 `SharedPreferences` 中，不经过任何第三方中转服务器；仅在你主动点击「三国」或转换按钮时，才向你自己配置的接口发送当前草稿文本。
- 不修改任何第三方输入法安装包，不使用任何系统无障碍类名伪装。

## 自行编译

### 方式一：GitHub Actions 自动打包

如需启用云端自动构建，在仓库中添加 `.github/workflows/build-apk.yml`（使用 JDK 17 + Gradle 8.7 执行 `gradle assembleDebug --no-daemon` 并上传 `app/build/outputs/apk/debug/app-debug.apk`）。

### 方式二：本地构建

环境要求：JDK 17 / 21、Android SDK 34（`build-tools 34.0.0`）、Gradle 8.7。

```bash
# 配置 local.properties 指定你的 Android SDK 路径，例如：
# sdk.dir=/path/to/Android/Sdk
gradle assembleDebug --no-daemon
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 许可证

[MIT License](LICENSE)
