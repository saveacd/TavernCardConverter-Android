# 酒馆角色卡转换器（原生安卓版）

纯本地离线的 Android 原生应用（Kotlin + Jetpack Compose + Material 3），用于将 SillyTavern（酒馆）角色卡 PNG 无损提取并转换为格式化 JSON 文件。

## 功能特性
- **完整兼容 V1 / V2 / V3 规范**：自动识别 `ccv3`（Character Card V3）与 `chara`（Character Card V2 / V1）。
- **双区块切换**：当一张 V3 角色卡同时内嵌 `ccv3` 与 `chara` 时，可在界面自由切换导出 V3 或 V2 版本。
- **多区块格式支持**：除标准 `tEXt` 块外，同时兼容 `zTXt` 与 `iTXt`（含 zlib 压缩）文本块，并严格按 UTF-8 解码中文与 Emoji。
- **单张预览 + 批量转换**：
  - 单张模式支持查看角色名、版本标识、简介预览、JSON 预览、一键复制与导出 `.json`。
  - 批量模式支持一次多选 PNG 并直接导出到指定文件夹。
- **零敏感权限**：全程使用 Android 系统 SAF（Storage Access Framework）读写文件，兼容 Android 8.0（API 26）至 Android 15（API 35）。

## 下载安装
点击仓库右侧的 **Releases** 即可下载自动编译好的 `.apk` 安装包（或在 **Actions** 页面查看最新构建产物）。

## 本地构建（Android Studio）
1. 克隆本仓库后，使用 **Android Studio（2024.2 及以上）** 打开根目录。
2. 等待 Gradle Sync 完成（AGP 8.7.2 + Kotlin 2.0.21 + JDK 17）。
3. 点击 **Run** 或选择 **Build → Build Bundle(s) / APK(s) → Build APK(s)** 生成安装包。
