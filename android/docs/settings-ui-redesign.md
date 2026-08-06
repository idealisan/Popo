# iOS 风格设置页面改造设计文档

> 目标：将 Android 版 Popo 的设置页面从「单页堆叠长列表」改造为 iOS「设置」风格的**分组列表（Grouped List）+ 二级页面（push）**交互。适用模块：`android/app/src/main/java/com/popo/chat/ui/screens/SettingsScreen.kt` 及其子页面。

---

## 1. iOS 设置页交互规范（本改造必须遵循）

### 1.1 页面结构

- 采用 iOS 系统「设置」风格：分组列表（Grouped List）。
- 设置项按功能分类，每组之间留明显间距（组距 ≥ 20dp，组内卡片圆角 10~12dp）。
- 一级页面只展示核心开关和入口，复杂配置进入二级页面。
- 避免页面堆叠过多选项，保持简洁。

### 1.2 列表样式

- 每个设置项高度 44~56pt（dp）。
- 左侧显示标题，必要时增加副标题说明。
- 右侧根据类型展示：
  - 开关：Switch
  - 选择项：当前值 + 箭头（Chevron「>」）
  - 页面入口：Chevron「>」
  - 数值调整：当前状态或进度信息
- 同组设置项保持统一样式；组内项之间用细分割线（仅最后一项不显示）。

### 1.3 交互规范

- 点击整行均可触发操作，不只限定点击文字。
- 操作反馈：
  - 点击后有轻微高亮反馈（iOS 半透明白色高亮）。
  - 页面跳转使用 push 动画（右侧滑入 + 返回按钮）。
- 开关操作：即时生效，不需要额外保存按钮，状态变化立即反馈。
- 修改重要设置：需要二次确认时使用系统 Alert，提供明确操作按钮（确认/取消）。

### 1.4 导航规范

- 顶部使用 Navigation Bar（标题居中）。
- 二级页面左上角返回按钮（Chevron 左）。
- 支持系统返回手势/按键（Android 系统返回键同样关闭二级页面）。

### 1.5 控件规范

- 优先使用平台控件：Switch / Slider / AlertDialog / 文本输入。
- 不自定义类似系统控件，保证体验一致。

### 1.6 状态展示

- 设置项明确当前状态。
- 禁用状态：灰色文字 + 不可点击，必要时说明原因。
- 加载状态：使用系统 Loading，避免页面无响应。

### 1.7 文案规范

- 标题简短明确，避免长句。
- 开关标题使用「功能名称」，不使用「开启/关闭」。
  - 推荐：消息通知
  - 不推荐：开启消息通知

---

## 2. 现状分析

### 2.1 当前实现（改造前）

`SettingsScreen.kt` 为单页 `LazyColumn`，包含 5 个区块，直接平铺：

| 区块 | 内容 |
|---|---|
| PROFILE | 头像 + 昵称 + tag 展示、昵称编辑框 |
| IDENTITY | Export / Import / Reset 三个按钮横排 |
| MQTT SERVERS | 服务器列表（每行含 Switch）、Add Server 按钮 |
| DATA | 搜索框 + This chat 复选 + 导出按钮 |
| ABOUT | 版本说明文字 |

### 2.2 现状问题

1. **全部平铺在一页**，行数多、滚动长，与 iOS「少层级、少操作」原则相悖。
2. 分组之间无视觉间隔，区块标题用 `SectionLabel` 文字，无卡片化分组。
3. 危险操作（Reset、Delete server）直接可点，无二次确认。
4. 行高偏小、无点击高亮反馈、无 chevron 入口暗示。
5. 昵称编辑、服务器添加都是内嵌表单，非独立页面。

### 2.3 目标

- 一级页：仅 5 个分组卡片、每行一个清晰入口/开关，全部入口化。
- 二级页：Profile / Identity / Servers / Data / About，各自承载复杂配置。
- 视觉：分组卡片 + 分割线 + 高亮反馈 + chevron，贴近 iOS 暗色模式。

---

## 3. 页面结构设计

### 3.1 导航模型

不引入 Navigation 组件库（保持零依赖），沿用 ViewModel 持有状态的方式：

- `UiState` 新增 `settingsPage: SettingsPage?`（`null` = 一级页）。
- ViewModel 提供 `openSettingsPage(page)` / `closeSettingsPage()`。
- 二级页在 `SettingsScreen` 内按 `settingsPage` 切换渲染；系统返回键与返回按钮均调用 `closeSettingsPage()`。
- 进入二级页时顶栏左侧显示返回按钮、标题居中（iOS 风格）。

```
enum class SettingsPage { PROFILE, IDENTITY, SERVERS, DATA, ABOUT }
```

### 3.2 一级页结构（Grouped List）

每行：`Icon(可选) + 标题 + 副标题 + 右侧控件/值 + Chevron`，行高 48dp，整行可点。

| 分组 | 行 | 类型 | 右侧 |
|---|---|---|---|
| PROFILE | 头像+昵称+#tag | 入口 | `>` |
| IDENTITY | 名片信息 | 入口 | 显示 tag + `>` |
| SERVERS | MQTT 服务器 | 入口 | 显示当前服务器名 + `>` |
| DATA | 消息数据 | 入口 | 显示消息总数/占用 + `>` |
| ABOUT | 关于 Popo | 入口 | 显示版本号 + `>` |

分组卡片间距：20dp；卡片圆角 12dp；行内分割线 0.5dp（最后一行除外）。

### 3.3 二级页面

#### PROFILE（个人资料）
- 顶部大卡片：头像 + 昵称 + `#tag`。
- 「昵称」行：显示当前昵称，点击弹出 AlertDialog 内联编辑（iOS 风格文本输入）。
- 「名片标识」只读行：cardUuid、inboxUuid（等宽字体，可长按复制由系统长按菜单提供）。
- 保存即时生效（`updateNickname`），无需保存按钮。

#### IDENTITY（身份与安全）
- 「导出身份」行：点击导出 JSON（`Share.text`），带成功 toast。
- 「导入身份」行：点击弹出 AlertDialog 文本输入，粘贴 JSON 后导入。
- 「重置身份」行（红色）：点击弹出系统 Alert 二次确认（Reset / Cancel），确认后 `resetIdentity()`。

#### SERVERS（MQTT 服务器）
- 服务器列表分组卡片，每行：
  - 标题 = 服务器名；副标题 = url；右侧 Switch 表示「当前启用」。
  - 点击整行 = 切换启用（`switchServer`）。
  - 行内滑出或菜单「删除」。
- 列表底部「添加服务器」入口 → 弹出添加表单（名称 + url，校验 tcp:// ssl:// ws:// wss://）。

#### DATA（消息数据）
- 「导出当前会话」行 → 选择格式 Action Sheet（JSON / HTML / Markdown）。
- 「清空当前会话」行（红色）→ Alert 二次确认。
- 「搜索消息」行 → 搜索框 + 会话范围（当前会话/全部）→ 结果以弹窗展示。
- 「显示消息数」行：当前会话消息数（只读）。

#### ABOUT（关于）
- Logo / 名称「Popo」+ 版本号 + 一句话描述。
- 「开源与协议」说明：MQTT 5.0 / WebSocket / RSA-OAEP 等。
- 链接入口（Broker 说明）。

---

## 4. 视觉规范

沿用现有暗色主题（`Theme.kt` 的 Popo 色板），按 iOS 暗色分组表适配：

| 元素 | 值 |
|---|---|
| 页面背景 | `PopoBg` #0F172A |
| 分组卡片 | `PopoCard` #1E293B，圆角 12dp |
| 行高 | 48dp（44~56 范围内） |
| 分组间距 | 20dp |
| 组内分割线 | `PopoBorder` #334155，高度 0.5dp，距左 16dp 缩进 |
| 主标题 | `PopoText` #F8FAFC，15sp |
| 副标题 | `PopoSubText` #94A3B8，12sp |
| 开关 | Material3 `Switch` |
| 危险操作文字 | `PopoDanger` #EF4444 |
| 点击高亮 | 白色 8% 透明叠加 |
| Chevron | `PopoSubText`，使用 `KeyboardArrowRight` 图标 |

新增通用组件（`ui/components/SettingsComponents.kt`）：
- `SettingsGroup(title, content)` — 分组标题 + 卡片容器。
- `SettingsRow(title, subtitle?, value?, icon?, onClick?, trailing: @Composable?)` — 标准行。
- `SettingsSwitchRow(title, subtitle?, checked, onCheckedChange)` — 开关行。
- `SettingsNavBar(title, onBack)` — 顶栏（返回按钮 + 居中标题）。

---

## 5. 交互细节

- 整行 `clickable` + `indication`（默认 ripple 即满足高亮反馈）。
- 二级页返回：顶栏返回按钮 + `BackHandler`（Android 系统返回键）。
- 危险操作：`AlertDialog` 确认，确认按钮红色。
- 开关即时生效：`switchServer` 直接调用并连接。
- 表单类（昵称/导入/添加服务器）：`AlertDialog` + `OutlinedTextField`，确认按钮校验后执行，失败 toast。

---

## 6. 实现计划

1. **设计文档**：本文件（`android/docs/settings-ui-redesign.md`）。
2. **ViewModel 状态**：`AppViewModel.kt` 新增 `settingsPage` 字段、`SettingsPage` 枚举、`openSettingsPage/closeSettingsPage`；`resetIdentity` 等已有逻辑复用。
3. **通用组件**：新建 `ui/components/SettingsComponents.kt`。
4. **一级页重写**：重写 `SettingsScreen.kt` 为分组列表。
5. **二级页面**：新建 `ui/screens/settings/` 下 `ProfilePage.kt`、`IdentityPage.kt`、`ServersPage.kt`、`DataPage.kt`、`AboutPage.kt`。
6. **验证**：编译 → 安装到 MuMu 模拟器 → 逐页面截图核对分组/圆角/分隔线/返回导航 → 检查崩溃。

## 7. 验收标准

- [ ] 一级页为分组卡片列表，组间间距明显，行高 44~56dp。
- [ ] 每行整行可点，点击有高亮反馈。
- [ ] 二级页面顶栏标题居中、左上返回按钮，系统返回键可用。
- [ ] 危险操作（重置身份/清空会话）有 Alert 二次确认。
- [ ] 开关即时生效无保存按钮。
- [ ] 全流程（进入各子页、返回、切组）无崩溃、无 ANR。
