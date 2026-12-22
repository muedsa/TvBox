# TvBox
[![API](https://img.shields.io/badge/API-24%2B-yellow.svg?style=flat&logo=android)](https://developer.android.com/about/versions/nougat)
[![GitHub commit activity](https://img.shields.io/github/commit-activity/m/muedsa/TvBox?logo=github)](https://github.com/muedsa/TvBox/commits/main)
[![GitHub Workflow Status (with event)](https://img.shields.io/github/actions/workflow/status/muedsa/TvBox/build.yml)](https://github.com/muedsa/TvBox/actions/workflows/build.yml)
[![GitHub Releases](https://img.shields.io/github/downloads/muedsa/TvBox/total?logo=github)](https://github.com/muedsa/TvBox/releases)

为AndroidTV提供一个插件化的媒体容器。

## Plugin
插件为 .tbp 后缀文件，可在应用内「添加插件」中选择安装方式：

- **从下载目录安装**：扫描 Download 目录中的 .tbp（Android 11+ 需授予「所有文件访问」，Android 10 及以下需存储读取权限）
- **从链接安装**：输入 http/https 直链，下载后安装到内部
- **选择文件**：设备带系统文件选择器（DocumentsUI）时可用

也可以在文件管理器中直接打开 .tbp 安装到内部。

安装前会展示插件信息、签名指纹和风险提示，点击「安装（并确认以上风险）」后才会写入内部目录。同一包名更换签名会被拒绝，需要先卸载旧版本。

推荐topic: [tvbox-plugin](https://github.com/topics/tvbox-plugin)
[插件安装教程](doc/InstallPlugin.md)  

## Requirement
Minimum Android Version: [API 24(Android 7.0 Nougat)](https://developer.android.com/about/versions/nougat)

## Development
- API: https://github.com/muedsa/TvBoxPlugin
- PluginDemo: https://github.com/muedsa/TvBoxDemoPlugin
- DandanPlay 通过代理访问；在 `keystore.properties` 配置 `muedsa.danDanPlay.url`（完整 base URL，如 `https://ddp.muedsa.com/api/`）与 `muedsa.danDanPlay.headers`（每行 `key=value`，多个用 `\n` 分隔），未配置 url 时不启用该弹幕源。

## Preview
[Screenshots](doc/SCREENSHOT.md)  

## Reference
- https://github.com/RyensX/MediaBox
