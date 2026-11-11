# 架构与构建

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。单机迁移及 M12 终审已随 PR #8 合入 `main`，包含实体、碰撞、弹道、道具、三档难度、Boss、冲刺、成长、完整循环及不可变视图；详见 [M12 报告](core-migration/M12_FINAL_CORE_AUDIT.md)。多人状态与归属、Android 接入仍需各自验收。
- `android-app` 负责输入、渲染、生命周期、音频和 Room 本地存储。单机由本地循环调用共享规则；联机将操作提交服务端，按已收到的快照做渲染插值。
- `game-server` 使用 Java 21 和 Spring Boot。当前 B02.1 分支提供 HTTP 健康检查和访客会话签发、内部 token 校验；[C05a 契约](PROTOCOL.md#c05a-访客会话契约提案)仍待 Android 审核，后端按授权先行实现。[会话接入说明](server/B02_1_INTEGRATION.md)记录本地用法；WebSocket、房间及 REST 排行榜尚未实现。MySQL 接入在 B10 完成，基础启动无需数据库。
- `legacy-desktop` 独立保留。三个新工程的 Gradle 源集及运行时均与该目录隔离。

## 单机与联机的规则边界

共享实体、生成参数、弹道策略、道具、命中盒、碰撞、伤害、计分与升级等单机规则已从桌面版迁入，每局持有独立世界状态。后续接入时，单机由 Android 本地逻辑循环推进，联机由服务端房间推进，Android 联机端消费快照和事件。共享核心的输入、状态和结算模型保持平台无关；WebSocket JSON、会话和数据库适配留在各自模块，B02.1 不改 Core。

多人增量包括两名玩家的状态与归属、共享 Boss 的触发与击毁、队伍结果和个人分数。先评审逻辑坐标、玩家和实体 ID、输入、固定步及不可变快照，再按[迁移顺序](MIGRATION_PLAN.md#分步迁移)接入两端，避免复制战斗规则。

## 服务端房间所有权

WebSocket 线程解析消息、验证连接身份和房间成员资格，把校验过的有界指令入队。由每个房间的逻辑执行者统一处理房间状态、玩家输入、生成、移动、碰撞和结算。多个房间可共用调度线程池，同一房间的步进须串行。准备、退出、断线和重连等状态变更也交由该执行者处理。

逻辑步以桌面版 40 ms 为起点。执行者应用输入前复核当前对局和连接，按确定顺序推进生成、移动、碰撞、伤害及结算，再生成不可变快照和事件。掉线保留期、连接替换、结束与回收也由同一执行者处理，避免旧连接的已入队操作作用于恢复后的战场。

逻辑循环外异步发送状态和写入 MySQL。慢连接只保留待发送的最新全量快照，房间状态和结束消息按可靠顺序发送，持续积压时关闭连接并走恢复流程。数据库使用同一份结算按对局与玩家去重，两人记录同事务写入。具体字段和恢复顺序见[协议草案](PROTOCOL.md)。

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
