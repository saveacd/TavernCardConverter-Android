# 酒馆角色卡转换器（原生安卓版）

> 一款纯本地、零联网、无敏感权限的 Android 原生工具，用于将 **SillyTavern（酒馆）** 角色卡 PNG 图片无损解析并转换为标准格式化 JSON 文件，完整兼容 Character Card **V1 / V2 / V3** 规范。

## 为什么做这个工具？
- **不依赖浏览器与电脑**：直接在安卓手机上离线解析、预览、复制和导出角色卡 JSON。
- **真正无损读取**：绕过 Android `BitmapFactory`（解码图片会剥离元数据），直接按 PNG 底层字节流读取文本数据块。
- **零隐私风险**：无网络请求、无统计埋点、不需要申请广域存储权限，全程通过系统 SAF（Storage Access Framework）安全读写文件。

## 核心功能
- **V1 / V2 / V3 全规范兼容**：
  - 自动识别 `ccv3`（Character Card V3）与 `chara`（Character Card V2 / V1）。
  - 当单张 PNG 同时内嵌 `ccv3` 与 `chara` 双区块时，支持在界面一键切换导出 V3 或 V2 版本。
- **多文本块与编码支持**：兼容标准 `tEXt`、`zTXt`（zlib 压缩）与 `iTXt`（无压缩/zlib 压缩）三种 PNG 文本块，严格采用 UTF-8 解码，避免中文与 Emoji 乱码。
- **单张预览 + 批量转换**：
  - **单张模式**：显示角色名称、规范版本、区块字段、简介预览及格式化 JSON 内容，支持一键复制或导出 `.json`。
  - **批量模式**：支持一次多选多张 PNG 角色卡，自动按「角色名 + 版本后缀」批量导出到指定文件夹。

## 规范支持一览

| 角色卡版本 | PNG 区块关键字 | 支持情况 |
| :--- | :--- | :--- |
| Character Card V3 | `ccv3` | 完整支持（默认优先解析） |
| Character Card V2 | `chara`（含 `spec: "chara_card_v2"`） | 完整支持（支持双区块手动切换） |
| Character Card V1 | `chara`（旧版扁平 JSON） | 完整支持 |

## 下载与安装
1. 前往本仓库右侧的 **[Releases](https://github.com/saveacd/TavernCardConverter-Android/releases)** 页面下载最新编译的 `.apk` 安装包。
2. 在安卓手机上直接安装即可使用（要求 **Android 8.0 / API 26** 及以上）。

## 常见问题
**Q：为什么提示「未在 PNG 中找到 ccv3 或 chara 元数据」？**  
A：通过微信、QQ 非原图发送，或经过系统相册编辑/截图/转存为 JPG、WebP 后，PNG 内部的元数据块会被清除。请确保导入的是未压缩的原始角色卡 PNG 文件。

**Q：需要授予「所有文件访问权限」吗？**  
A：不需要。应用全程使用 Android 原生文件选择器（SAF），仅在你手动选择文件或输出目录时读取/写入对应位置。

## 本地编译（开发者）
- **环境要求**：Android Studio 2024.2（Ladybug）及以上、JDK 17、Gradle 8.9（AGP 8.7.2 + Kotlin 2.0.21 + Jetpack Compose Material 3）。
- **步骤**：
  ```bash
  git clone https://github.com/saveacd/TavernCardConverter-Android.git
  ```
  使用 Android Studio 打开项目根目录，等待 Gradle Sync 完成后点击 **Run**，或执行 `gradle testDebugUnitTest assembleDebug` 运行单元测试并编译 Debug APK。

## 开源协议
本项目基于 [MIT License](LICENSE) 开源，欢迎提交 Issue 或 Pull Request。
