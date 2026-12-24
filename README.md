# 三国台词插件（Android）

把微信、QQ 里的日常白话，一键改成 **94 版央视《三国演义》** 的通用台词风格——点一下键盘上沿的 **三国** 按钮，不到 1 秒原地替换，不复制、不粘贴、不代发。

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-7F52FF?logo=kotlin&logoColor=white)
![Release](https://img.shields.io/badge/Release-v2.8-91271B)
![License](https://img.shields.io/badge/License-MIT-blue)

## 连点「三国」写成文章

输入白话，点一次「三国」，等文字替换完成后再点。同一份稿件每次以约两倍为目标，从台词、铺陈逐步写成古风文章。只改不发。短稿首轮保留原有规则；超过 160 个 UTF-16 单元的初稿直接按文章处理，不压缩成两句。

- 仅在运行期间记住最近一份稿件。改写的文字与上版不一致或换到另一应用时，按新稿处理。若只处理部分文字，每次需重新选中对应部分。
- 不设整篇固定字数上限。长文按标点分段，带上初稿、前后文线索，全部完成后一次回填。初稿较长时用首尾摘录。单段长度偏差过大时重试一次；分段失败或取消不回填半成品。
- 每段单独调用已配置的模型，长文耗时和请求数会增加。实际篇幅仍受模型、输入框及系统传输能力影响。

Android：点键盘上沿的「三国」，拟稿时可点「取消」。长按浮钮后松开可回退一版。

## 改写效果一览（真机实测）

| 日常白话 | 改写后（94 老三国纯正舞台腔） |
| :--- | :--- |
| `哥们，晚上7点一起吃火锅吗` | 贤弟！今宵戌时，可愿随某围炉沸鼎，痛饮一番？ |
| `等我10分钟，马上到` | 仁兄且慢，宽候一炷香工夫，某即刻快马赶至！ |
| `下午3点半开会，别忘了发PPT` | 申时二刻便要升帐议事，足下切莫忘了呈上文书！ |
| `明天早上8点半一起去喝奶茶` | 贤弟！明日辰时正，可愿随某同往，共饮一盏香茗？ |
| `我点了个外卖，20分钟到，你先吃吧` | 某已命驿卒送达膳食，约莫一炷香工夫便至，足下且先动箸，不必相候！ |
| `昨晚打游戏连输5把，气死我了` | 昨夜沙场连折五阵，直教某怒发冲冠，气煞吾也！ |
| `不好意思刚刚忘回消息了` | 万望海涵！某方才一时疏忽，竟怠慢了足下飞书！ |
| `你是谁啊，在干嘛呢` | 阁下究竟是何方神圣？眼下在此意欲何为？ |

## 为什么好用

- **像翻译，不像陪聊**：`SanguoRewriter` 通过 `<原文>` 标签隔离输入并强制“同立场、同人称”改写，搭配 12 组日常语气对照示例，问句还是问句、催促还是催促，不会答非所问或乱冒充诸葛亮/曹操/张飞。
- **纯正 94 老三国舞台腔 + 十二时辰与古风全转译**：彻底告别“今夜7点”“等10分钟”等现代钟点与数字残留——时间自动转为十二时辰/刻钟，短时长转为“一炷香/半盏茶/须臾”，数字改用汉字与古量词，并将消息、火锅、开会、PPT、外卖、打游戏等日常词顺滑融入三国军政/聚义语境，四六节奏、抑扬顿挫。
- **全 App 通用，免复制粘贴**：打开输入法自动在键盘上沿浮现可横向拖动的朱红金边 **三国** 按钮（自动避开密码框、系统界面与插件配置框）。
- **只改写，不代发**：替换后留在输入框里，确认无误再自己按发送。
- **开放模型接口**：默认适配 DeepSeek（`deepseek-flash`），也支持硅基流动、豆包等任何兼容 OpenAI Chat Completions 格式的接口。

## 工作原理

```mermaid
flowchart LR
    A["打完白话<br/>点击键盘上沿「三国」"] --> B{"当前输入框是否<br/>开放无障碍节点?"}
    B -- "是（QQ / 笔记等）" --> C["读取原文 → 调用模型改写"]
    C --> D["ACTION_SET_TEXT<br/>原地替换"]
    B -- "否（如微信 8.0.81）" --> E["SoftKeyboardController<br/>无缝切入内置 SanguoImeService"]
    E --> F["InputConnection 直读原文<br/>改写 → 原地替换 → 自动切回原输入法"]
```

- 零第三方输入法修改，零系统无障碍类名伪装。
- `SanguoBarService` 与 `SanguoImeService` 均使用 Android 官方公开接口协同工作。

## 4 步上手

1. **下载安装**：前往 [Releases](https://github.com/wyjwyj114514-png/sanguo-plugin-android/releases) 下载 `sanguo-plugin-v2.8-debug.apk` 安装（Android 8.0+，覆盖升级保留配置）。
2. **填写接口**：打开「三国台词插件」，填入你的 API 地址、API Key 和模型名，点 **保存配置**。
3. **开启两个开关**：
   - 点 **开启「三国」键盘按钮** → 在无障碍设置中启用「三国台词 · 键盘按钮」。
   - 点 **启用「三国台词」换词键盘** → 启用「三国台词 · 快捷换词键盘」（**平时默认输入法仍保持搜狗/百度/微信等常用输入法**）。
4. **直接开用**：回到微信、QQ 或其他 App，打完白话点键盘上沿红色 **三国** 按钮即可（按钮可左右拖动并自动记住位置）。

### 小米 / 澎湃 OS（HyperOS）保活建议

- 若无障碍开关显示灰置或受限：进入「应用信息 → 右上角菜单 → 允许受限设置」。
- 在多任务界面将「三国台词插件」**下拉加锁**，并将省电策略设为 **无限制**，防止上滑一键清后台杀掉服务。

## 隐私与安全

- 无障碍服务仅监听窗口、焦点与点击事件，**不订阅 `typeViewTextChanged`**，不记录或上传聊天历史。
- API Key 仅保存在本机 `SharedPreferences`，无任何第三方中转服务器；仅在你主动点击「三国」或转换按钮时，才将当前草稿发往你自配的接口。
- 密码框、系统界面与插件自身配置框自动隐藏悬浮按钮。

## 常见问题

**Q：微信里也能直接替换，不用手动粘贴吗？**  
可以。微信 `8.0.81` 屏蔽了常规无障碍控件树，插件会自动通过官方 `SoftKeyboardController.switchToInputMethod`（Android 13+）瞬时切入内置 `SanguoImeService`，走标准 `InputConnection` 直读原文、改写替换后自动切回原输入法，全程只需要点一次「三国」。

**Q：切回原输入法失败或系统版本低于 Android 13 怎么办？**  
会自动降级为快捷改写面板，或在换词键盘左上角提示切回搜狗；点击「三国」仍可完成改写并写入剪贴板兜底。

**Q：改写时把“我”变成“亮 / 孤 / 俺”了？**  
v2.8 已明确统一为通用老三国风格并禁用特定人物自称；如使用较小的自定义模型，可酌情更换为 `deepseek-flash` 等指令遵循更强的模型。

## 项目结构

```text
app/src/main/java/com/sanguo/plugin/
├── SanguoRewriter.kt        # 统一 94 老三国改写提示词与输出清洗
├── LlmClient.kt             # OpenAI 兼容 Chat Completions 请求封装
├── Endpoint.kt              # DeepSeek 默认地址与旧模型名自动迁移
├── SanguoBarService.kt      # 输入法上沿可拖动「三国」按钮与无障碍协同
├── SanguoImeService.kt      # 内置轻量换词键盘（InputConnection 原地直读直换）
├── SanguoBridge.kt          # 无障碍服务与换词键盘的进程内桥接状态
├── MainActivity.kt          # 接口配置、权限引导与测试框
└── ProcessTextActivity.kt   # 系统选中文字菜单 / 应用内转换入口
```

## 本地构建

环境要求：JDK 17 / 21、Android SDK 34（`build-tools 34.0.0`）、Gradle 8.7。

```bash
# 在项目根目录创建 local.properties，指向你的 Android SDK：
# sdk.dir=/path/to/Android/Sdk
gradle assembleDebug --no-daemon
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

> 如需在自己仓库启用 GitHub Actions 云端自动打包，请使用带 `workflow` 权限的 Token 添加 `.github/workflows/build-apk.yml`（JDK 17 + Gradle 8.7 执行 `gradle assembleDebug --no-daemon` 并上传产物）。

## 开源协议

[MIT License](LICENSE)
