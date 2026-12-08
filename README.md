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

## 免责声明 / Disclaimer

本项目是《蔚蓝档案》的**非官方**二创工具，与 NEXON Korea Corp.、NEXON Games Co., Ltd.、
Yostar, Inc.、NAT GAMES Co., Ltd. 及上海星啸网络科技有限公司**没有任何关联、授权或背书关系**。

本仓库**不包含、不托管、不提供下载**任何游戏本体、素材、资源包或数据。资源包由使用者自行获取
并通过本工具导入，其内容与本项目无关。

《蔚蓝档案》/「Blue Archive」/「ブルーアーカイブ」及其全部游戏素材、角色、美术、音频的著作权与
商标权，均归上述权利人所有。

本项目仅供**学习与交流**使用，禁止任何商业用途。使用者应自行确保其行为符合所在地法律法规；
因使用本项目产生的任何直接或间接后果，由使用者自行承担。

---

This is an **unofficial** fan-made tool for Blue Archive. It is **not affiliated with, endorsed by,
or connected to** NEXON Korea Corp., NEXON Games Co., Ltd., Yostar, Inc., NAT GAMES Co., Ltd., or
Shanghai Xingxiao Network Technology Co., Ltd.

This repository contains **no game assets, resources, or data**, and provides no download for any of
them. Resource packs are obtained by users independently and imported through this tool.

All game assets and trademarks are the property of their respective owners. This project is for
**learning and non-commercial use only**. Use at your own risk.

## 许可证

GPL-3.0，沿袭上游 FusionCore。见 [LICENSE](LICENSE)。
