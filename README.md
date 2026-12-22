# 白板笔记

一个基于 Kotlin + Jetpack Compose 的 Android 手写白板应用：打开即画，支持像素粗细与色板、文字输入、撤销/清屏、自由画线框选复制与拖动粘贴，并自动保存。

## 功能

- **自由绘画**：打开应用直接进入全屏画布，无画笔切换按钮，手指直接画；按下到抬起算一步（一笔）。
- **颜色 / 粗细**：屏幕中间「颜色」按钮，打开色板（10 色）与粗细（2 / 4 / 8 / 16 / 32 像素）。
- **删除**：右下角按钮，单击删除上一步；长按 5 秒清屏（清屏后单击删除可恢复）。
- **文字**：左下角按钮，调起系统输入法，输入后文字显示在画面中央；颜色和字号跟随当前选中的颜色与粗细。
- **复制**：画布任意位置长按 2 秒出现「复制 / 粘贴」按钮；点「复制」后用自由画线框出任意形状区域，框内内容（含白板背景）复制到剪贴板。
- **粘贴**：点「粘贴」后内容出现在屏幕中央，可拖动到任意位置（虚线边框）；单击屏幕固定，内容不缩放不变形；同一份复制内容可重复粘贴。
- **自动保存**：内容保存在应用私有目录，强杀进程后重新打开仍在；不申请任何权限。
- **横屏支持**：允许横屏旋转，内容自动缩放适配。

## 操作速查

| 操作 | 方式 |
| --- | --- |
| 画一笔 | 直接在画布上按住拖动 / 轻点 |
| 换颜色 / 粗细 | 点中间「颜色」按钮 |
| 删除上一步 | 单击右下角「删除」 |
| 清屏 | 长按右下角「删除」5 秒 |
| 恢复清屏前内容 | 清屏后单击「删除」 |
| 输入文字 | 点左下角「文字」 |
| 复制 / 粘贴菜单 | 画布任意位置长按 2 秒 |
| 圈选复制 | 点「复制」后自由画线围出区域 |
| 固定粘贴内容 | 拖动到目标位置，单击屏幕 |

## 构建

环境要求：

- JDK 17
- Android SDK：compileSdk / targetSdk 36，minSdk 26
- Gradle 9.3.1（使用仓库自带 wrapper）、AGP 9.1.0、Kotlin Compose 插件 2.4.10

```bash
# Windows
.\gradlew.bat assembleDebug

# macOS / Linux
./gradlew assembleDebug
```

APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`，安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> 首次构建需要联网下载 Gradle 依赖；`app/build.gradle.kts` 中锁定了使用的 Compose BOM 与 AndroidX 版本。

## 项目结构

```
app/src/main/
├── AndroidManifest.xml
└── java/com/example/whiteboardnotes/
    ├── MainActivity.kt            # Compose 界面、手势与交互
    ├── WhiteboardController.kt    # 画布状态、撤销/清屏、复制粘贴、保存与恢复
    └── Element.kt                 # 元素数据模型与统一绘制（笔迹、文字、粘贴图片）
```

## 技术栈

- Kotlin + Jetpack Compose（Material 3）
- 使用 Android 原生 `Canvas` 绘制笔迹、文字与粘贴图片
- 状态保存在应用私有目录：`whiteboard_state.json` + `pastes/*.png`
- 不依赖网络、数据库或第三方 SDK

## 隐私

应用不声明任何权限、不联网、不收集或上传任何个人信息；所有白板内容仅保存在本机应用私有目录中。
