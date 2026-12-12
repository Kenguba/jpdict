# UI / UX / IxD 移动端设计规范（按需加载）

> **边界声明**：本规范为**手机端（Mobile）**适配，涵盖 **iOS 与 Android**，**不适用于 Web 网页端**。
> - `spec-version`: `v1.0.1`
> - `source-of-truth`: `useful-all`（`规范/通用前端/UI-UX-IxD设计规范.md`）
> - `updated`: `2026-12-12`
> - `origin`: `useful-all` / `jpdict-android` / `anki-android` / `jpcard-mix` 四仓现状审计定版

**与 `shareStyle` 的分工红线**：本仓 `shareStyle/readme.md`（具体路径见本仓 `AGENTS.md`）是全部**静态视觉令牌与风格数值**（色值、间距、圆角、字号、阴影、层级、动效时长与曲线数值、`htTag` 小标签等）的唯一数据源；本文件只管**动态行为、交互体验（IxD）与平台差异**，引用视觉数值一律写令牌名，严禁重复抄写数值。

## 一、UI 通用规则

### `CF-UI-01` `shareStyle` 令牌代码化与策略风格包
1. 界面层禁止散落硬编码色值、圆角、字号与间距，必须通过本仓代码化令牌接口读取（如 `JmailStylePack` / `ShareStyleTokens`），通过更换风格包值实现主题切换。
2. 公共头部高度、标题字号、列表行高、`htTag` 小标签等静态组件尺寸，统一以本仓 `shareStyle/readme.md`（具体路径见本仓 `AGENTS.md`）为准，不在本文件重复抄写。
3. 图标、字体与配色遵循清晰克制的国际审美，优先系统原生字体与线性/面性一致的图标体系；确有单仓例外须在本仓 `shareStyle/readme.md` 同目录的 `差异化风格.md` 与 `仓间差异.md` 具名登记。

### `CF-UI-02` 弹窗圆角动态适配设备屏幕圆角
1. 底部弹窗与全宽对话框圆角优先动态读取当前设备屏幕物理圆角半径（上限不超过 `rd36`），避免弹窗贴边时与机身圆角打架。
2. 无法获取设备物理圆角或系统版本不支持时，统一回退本仓 `shareStyle` 的 `rdDlg` 令牌。
3. 平台差异：
   - `[iOS]` 优先复用系统连续曲率超椭圆圆角与原生 Sheet 曲线；自定义底部弹层圆角匹配设备 `displayCornerRadius`（或安全回退 `rdDlg`）。
   - `[Android]` API 31+ 通过 `WindowInsets.getRoundedCorner(...)` 动态读取并做上限裁剪，API 30 及以下回退 `rdDlg`。

## 二、UX 体验通用规则

### `CF-UX-01` 全应用滚动时不显示滚动条
1. 应用内常规纵向/横向滚动容器、列表与设置页，默认不显示常驻或淡入滚动条，保持画面干净。
2. 平台差异：
   - `[iOS]` 设置 `showsVerticalScrollIndicator = false` / `showsHorizontalScrollIndicator = false`。
   - `[Android]` View 体系显式关闭 `isVerticalScrollBarEnabled = false` / `isHorizontalScrollBarEnabled = false`；Compose 默认不挂滚动条装饰器。
3. 业务确需快速定位的大列表（如上万条卡片浏览器的快速拖动条），允许以 `x-` 豁免并在本仓 `仓间差异.md` 登记理由与范围。

### `CF-UX-02` 触控热区下限与底部安全留白
1. 所有可点击控件与图标按钮的有效触控热区不低于 `tp48`（紧凑次级入口经布局受限时最低不低于 `ht44`），视觉图标可小但命中区域必须外扩。
2. 列表、表单与设置页底部必须保留安全区与底部留白（至少叠加系统底部安全区 + `pd48` 视觉呼吸区），避免最后一项被手势条或悬浮按钮遮挡。

## 三、IxD 交互设计通用规则

### `CF-IXD-01` 手势冲突抑制、缓动与可撤回反馈
1. **长按手势防误触**：自定义长按交互（如长按调宽、长按唤出分界线）激活期间，必须抑制系统文本选择/复制面板与外层下拉刷新，横向拖动达阈值后主动向父容器请求独占触摸事件。
2. **非线性缓动**：抽屉展开、页面切换、弹窗显隐与试拖回弹一律使用缓入缓出或物理弹簧曲线（引用 `shareStyle` 的 `ezMain` / `ezSpring` 令牌），禁止生硬线性匀速移动。
3. **破坏性操作先撤回**：删除、清空、移出等可逆破坏性操作，界面立即响应并弹出底部撤回提示条（Snackbar/Toast 位于安全区之上、距底边留标准间距），不阻断等待远端接口返回。
4. **输入框键盘语义**：所有输入框的键盘类型、右下角动作键与自动填充三件套，直接遵守与本仓 `shareStyle/readme.md` 同目录的 `输入框语义.md`（具体路径见本仓 `AGENTS.md`），键面文案与按下行为必须完全一致。

## 四、`CF-IXD-02` iOS 与 Android 七大平台差异总表

通用层不加标签；以下 `[iOS]` / `[Android]` 仅描述操作系统级差异，三仓共享，严禁与单仓 `x-` 差异混用：

| 维度 | 通用目标（无标签） | `[iOS]` 平台专属实现要点 | `[Android]` 平台专属实现要点 |
|---|---|---|---|
| 1. 导航与返回 | 分层「哪里来哪里回」，支持手势预览 | 左侧边缘右滑 `interactivePopGestureRecognizer` 与导航栈联动，不破坏系统侧滑返回 | 系统返回键/手势 + API 33+ `OnBackInvokedCallback` / Predictive Back 预返回 |
| 2. 手势与触控 | 抽屉拉出、滑动分界线不与系统手势打架 | 左侧系统返回边缘优先避让，抽屉与分界线起手带错开系统边缘或限定生效区 | 通过 `systemGestureExclusionRects` 与系统边缘返回协调，横向拖动后拦截父滚动 |
| 3. 安全区与圆角 | 内容不进异形屏，圆角贴合机身 | 刘海/灵动岛走 `safeAreaInsets`，连续曲率超椭圆圆角 | 挖孔/状态栏/导航栏/IME 走 `WindowInsets`，API 31+ 取 `RoundedCorner` |
| 4. 字体与尺寸 | `1dp = 1pt = 1 CSS px` 统一换算 | 系统字体 SF，适配 Dynamic Type 并设最大缩放保护防换行裁切 | 系统默认字体，`sp` 随系统缩放时宽/高不写死，窄屏自动堆叠 |
| 5. 弹窗与键盘 | 键盘不遮输入、弹层可手势关闭 | 原生 Sheet/Alert 规范，`returnKeyType`/`textContentType` 对齐输入框语义 | Dialog/BottomSheet，`imeOptions`/`autofillHints` + IME insets 避让 |
| 6. 权限与导入导出 | 拒绝权限可恢复，文件读写无侵入 | `UIDocumentPickerViewController` + 沙盒/iCloud Drive；拒权后引导跳转系统设置 | SAF（`ACTION_OPEN_DOCUMENT`/`ACTION_CREATE_DOCUMENT`）；API 33+ 通知权限按需申请 |
| 7. 振动反馈 | 关键落位、长按唤醒给轻触反馈 | `UIImpactFeedbackGenerator` / `UISelectionFeedbackGenerator` 分级触发 | `HapticFeedbackConstants` / `VibrationEffect`，无线性马达机型静默降级不报错 |
