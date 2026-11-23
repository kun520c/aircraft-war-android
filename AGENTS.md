# 项目开发约定

供向本仓库提交改动的组员与开发工具查阅。开始前先确认分支基线、模块责任和验收边界，涉及共享规则或接口时由双方评审。 [源码入口 · SharedWorld](game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java)

2026-11-22，正式 Java 后端冻结在 `main`。Android 组员从更新后的 `origin/main` 建分支，按账号与成绩 HTTP v1、战斗 WebSocket v2 联调。B01～B11、R1～R5 的阶段材料用于追溯。B08 为暂缓选做项。[主线交付与验收](docs/server/最终main集成与后端交付报告.md)

- 目标是将桌面飞机大战迁移到 Android，并交付双人共享战场、实时协作 Boss 战和在线排行榜。
- Java 后端负责人维护 `game-server/`，Android 负责人维护 `android-app/`。双方共同维护 `game-core/` 和 `docs/通信协议与成绩接口.md`。
- `legacy-desktop/` 是只读参考。查阅原玩法、UML 和测试；在新模块开发功能。
- 保持三档难度、敌机与 Boss、弹道、道具、伤害、冲刺和升级的原有重要规则与数值。涉及规则调整时在 PR 中说明并由双方确认。
- 共享核心保持 Java 11 兼容和平台无关。每局分别持有玩家状态，碰撞尺寸来自逻辑配置。联机状态由服务端房间逻辑循环统一更新。
- 公共 API、通信协议和共享规则的变更由双方审核。协议变更须同时更新协议版本记录和联调样例。
- 独立任务从更新后的 `origin/main` 创建分支，以 `main` 为 PR base。连续任务依赖尚未合并的功能时，从已验证的父分支固定提交创建分支，以父分支为 PR base，并在正文记录依赖和基线 SHA。
- 集成前重新核对远端 base、head 及提交范围，用 `git merge-base --is-ancestor <base SHA> <head SHA>` 检查祖先关系。父 PR 合入后，再核对下一项的差异、评审和回归结果，然后调整其 base。保留已有历史和独立回退点。
- 功能修改须配套测试，PR 记录实际验证结果和环境限制。跨模块大规模重构须先与双方确认。
- 提交前检查暂存内容。凭据、签名密钥、真实玩家数据、本地 SDK/IDE 配置和构建产物留在本地。
