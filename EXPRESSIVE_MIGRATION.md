# MD3 Expressive 迁移契约（所有 UI 重构必须遵守）

项目：BiliMusic（Compose + material3 1.4.0，BOM 2026.08.00，Kotlin 2.1.21）。
目标：把原 MD3 界面全面重构为 Material Design 3 Expressive 风格。

## 硬性规则（违反=返工）

1. **不得破坏任何对外签名**：Composable 的参数名、参数类型、ViewModel 接口、路由参数必须保持不变。
   其他文件（MainActivity、Navigation）会照旧调用它们。
2. **只用 material3 1.4.0 稳定 API**。以下 opt-in 已在 build.gradle.kts 全局开启，可直接用：
   `ExperimentalMaterial3Api`、`ExperimentalMaterial3ExpressiveApi`、`ExperimentalFoundationApi`、`ExperimentalAnimationApi`。
3. **只用 Read/Edit/Write 工具改文件**，禁止用 shell（PowerShell Get-Content/Set-Content）读写源码，
   否则中文注释会被编码破坏。文件均为 UTF-8。
4. 不得改动业务逻辑、ViewModel、data/ 层。重构只针对 UI 层（ui/ 目录）。
5. 每改完一批文件必须保证语法自洽：import 与代码一致，不引用不存在的 API。

## Expressive 风格要求

- **主题**：`Theme.kt` 已改用 `MaterialExpressiveTheme(colorScheme, motionScheme = MotionScheme.expressive(), typography = Typography)`。
  组件内部仍通过 `MaterialTheme.*` 读取颜色/形状，不需要感知差异。
  （material3 已固定为 **1.5.0-alpha26**——Expressive API 在 1.4.0 还是 internal。）

## 已验证可用的 API（1.5.0-alpha26，直接放心用）

- `androidx.compose.material3.MaterialExpressiveTheme`、`MotionScheme.Companion.expressive()/standard()`
- `MaterialTheme.motionScheme.fastSpatialSpec()/defaultSpatialSpec()/slowSpatialSpec()/fastEffectsSpec()/defaultEffectsSpec()/slowEffectsSpec()`（泛型 FiniteAnimationSpec）
- `androidx.compose.material3.MaterialShapes`：`Circle/Square/Slanted/Arch/Fan/Arrow/SemiCircle/Oval/Pill/Triangle/Diamond/ClamShell/Pentagon/Gem/Sunny/VerySunny/Cookie4Sided/Cookie6Sided/Cookie7Sided/Cookie9Sided/Cookie12Sided/Ghostish/Clover4Leaf/Clover8Leaf/Burst/SoftBurst/Boom/SoftBoom/Flower/Puffy/PuffyDiamond/PixelCircle/PixelTriangle/Bun/Heart`
  （`MaterialShapes.X` 是 `RoundedPolygon`，用 `X.toShape()` 变 Shape，`toShape()` 是 @Composable 扩展）
- `LoadingIndicator()` / `ContainedLoadingIndicator()`（expressive 圆形加载）
- `LinearWavyProgressIndicator(progress = { p })`（确定型）/ `LinearWavyProgressIndicator()`（不确定型）/ `CircularWavyProgressIndicator`（波浪进度；注意不是 WavyLinearProgressIndicator）
- `ButtonGroup` + `ButtonGroupDefaults`、`HorizontalFloatingToolbar` / `VerticalFloatingToolbar` + `FloatingToolbarDefaults`
- **运动（Motion）**：
  - 用 `MaterialTheme.motionScheme.fastSpatialSpec()` / `defaultSpatialSpec()` / `fastEffectsSpec()` /
    `defaultEffectsSpec()` 作为 `animate*AsState`、`animateContentSize`、`AnimatedContent.transitionSpec` 的规格；
    现有 `bounceSpring()` / `bounceGentle()`（ui/theme/Bounce.kt）保留可用，二选一保持文件内一致。
  - 容器尺寸变化用 `Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())`。
  - 列表/界面切换用 `AnimatedContent`/`Crossfade` 时配 expressive spring，禁止生硬的瞬变。
- **形状（Shape）**：
  - 优先 `MaterialTheme.shapes.small/medium/large/extraLarge`，不要硬编码小圆角（4/6.dp）。
  - 有个性强调的元素（封面容器、播放按钮、分类徽章、空状态插画容器）用
    `androidx.compose.material3.MaterialShapes`（如 `MaterialShapes.Cookie9Sided`、`MaterialShapes.Sunny`、
    `MaterialShapes.Square`→`MaterialShapes.Cookie12Sided` 等）配 `Modifier.clip(MaterialShapes.XXX.toShape())`。
  - 注意：`MaterialShapes` 的 `toShape()` 在 1.4.0 是 `MaterialShapes.toShape()` 扩展；
    需要动画变形时用 `rememberAnimatedShape(...)`（1.4.0 提供，若签名不符就退回静态 `toShape()`，别硬造 API）。
- **Expressive 组件替换**：
  - 加载中状态：`CircularProgressIndicator()` → `LoadingIndicator()`（圆形 expressive）；小场景可用 `ContainedLoadingIndicator()`。
  - 线性进度：`LinearProgressIndicator` → `WavyLinearProgressIndicator`（下载进度条、缓冲指示）。
  - 按钮组：并排多个 IconButton 的工具条可用 `ButtonGroup` / `HorizontalFloatingToolbar`（播放器、多选操作条）。
  - FAB：扩展 FAB 用 `ExtendedFloatingActionButton` + 大圆角；悬浮菜单用 `FloatingActionButtonMenu`（若实现成本高可保留 FAB）。
  - 底部弹层/对话框：保留现有 ModalBottomSheet/Dialog 结构，但圆角升级为 `MaterialTheme.shapes.extraLarge`。
- **交互反馈**：点击态不要只改 alpha，卡片/按钮用组合的 scale（0.96f pressed spring）+ 形状/色调反馈。
- **分隔线**：`Divider` → `HorizontalDivider`；返回箭头等 → `Icons.AutoMirrored.*`。
- **排版**：标题用 `MaterialTheme.typography.headline*` 时允许 expressive 加粗（Type.kt 已上调字重）。

## 编译验证

命令（在 D:\Bilimusic 下）：
```
set "JAVA_HOME=C:\Users\eason\.gradle\jdks\jetbrains_s_r_o_-21-amd64-windows.2" && gradlew.bat :app:compileDebugKotlin --console=plain
```
`e:` 开头的行是编译错误；`w:` 是警告（尽量消除弃用警告）。
