# AA 启动器 · 可公开源码

《蔚蓝档案》二创工具 AzureArchive 安卓端 1.0 版本的 mod 启动器，基于开源项目
[FusionCore](https://github.com/All-Of-Us-Mods/FusionCore) 改写。

## 这个仓库里有什么

只包含**与具体游戏无关的通用部分**：

- 启动内核的通用改动（`hooks/`、`tools/`）
- 原生选游戏界面、崩溃处理、设置页、悬浮日志
- 检查更新（`Updater.java`）

## 这个仓库里没有什么

启动器里与 AzureArchive 相关的部分**不在开源范围内**，因此本仓库：

- 不含资源包安装、额外自定义资源包导入
- 不含 Mod / 方案的导入与管理
- 不含界面层（WebView 页面与桥接）
- 不含任何游戏资源、素材、数据

> 因此本仓库**不能独立编译出可用应用**，这里发布的是可公开的那部分源码。

## 许可证

GPL-3.0，沿袭上游 FusionCore。见 [LICENSE](LICENSE)。
