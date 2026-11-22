# 项目当前状态｜2026-11-15

> **历史阶段资料。** 以下认证、会话与测试记录保留编写时的实现。当前分支采用 JVM 单 Token，接口、恢复边界及测试迁移见 [R2 单 Token 认证](../../server/R2_单Token认证.md)。


> **历史快照（2026-11-15）：** 本文保留当时进度、下一步和测试证据；其中 B06-C/D、B07/B09 的计划描述不代表今天仍未实现。最新状态请看[中文文档导航](../../文档导航.md)和[长期进度表](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。

维护入口：[交接总入口](HANDOFF_INDEX.md) · [持续开发进度](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md) · [课程要求](../../REQUIREMENTS.md) · [分工](../../WORK_SPLIT.md)。本页是时点快照，开始新任务先重新查远端 PR 和源码。

## 目标、职责与结构

- 两人课程项目：将旧桌面飞机大战迁至 Android；课程目标包含双人**同一共享战场**、实时协作 Boss 战及在线排行榜，同时完成单机与课程实验。实验五是否需要额外竞技胜负口径需双方和教师确认。
- 用户主责 Java 后端 `game-server/`：认证、房间、权威循环及线上数据；队友主责 `android-app/`：触控、渲染、生命周期、本地数据、联网界面和真机；`game-core/` 与 `docs/PROTOCOL.md` 双方共管。`legacy-desktop/` 为只读参考，`tools/migration-baseline/` 保存迁移对照工具。
- 三个独立 Gradle 构建使用 Wrapper；server 和 Android 均通过 `includeBuild('../game-core')` 依赖同一个共享 Core。Core 为平台无关 Java 库，工具链 Java 21、编译 `--release 11`，不能引入 Android、Spring 或 AWT/Swing。Android 构建配置 Java 11、minSdk 26、compile/targetSdk 36；当前 APK 构建及设备启动无本轮验证。
- 服务端工具链 Java 21，Spring Boot 3.5.16、Spring Security、Spring 原生 WebSocket（非 STOMP）、MyBatis Spring Boot Starter 3.0.5 / Mapper XML、MySQL、Flyway 和 Gradle。测试用 Testcontainers MySQL **8.4.7** 是测试实例版本，不代表生产部署版本；Spring Security 使用不透明 Access/Refresh 和 Argon2id 密码哈希。[构建配置](../../../game-server/build.gradle) · [Core 配置](../../../game-core/build.gradle) · [Android 配置](../../../android-app/app/build.gradle)。

## Git 与能力分层

远端 main [`10fafc1a225640cb13aeb2120b543ec740f7479f`](https://github.com/kun520c/aircraft-war-android/commit/10fafc1a225640cb13aeb2120b543ec740f7479f)；[#23](https://github.com/kun520c/aircraft-war-android/pull/23) Open / Draft，head `ca0db13790b38617896d9a4e8b08ef8600f6f43d`，base main；[#24](https://github.com/kun520c/aircraft-war-android/pull/24) Open / Draft，head `fe0907f01d6ea35b7676b6f13ca918b19295f584`，base #23 功能分支。本包 [#25](https://github.com/kun520c/aircraft-war-android/pull/25) Open / Draft，base 为 #24 文档分支；其精确 head SHA 以 PR 及交付回执为准。#11 早期账号设计仍为 Open / Draft；#9/#10 旧访客探索已关闭且未合并。G03 的 #22 先合入 #15，再随后续分层进入 main，不是与 #23 一起才引入的功能。

- **B01 已合并**：Spring Boot 骨架、Actuator 健康检查。
- **B02 已合并的子阶段**：B02-A1 的账号持久化、B02-A2/A3 的注册/登录/刷新/退出/当前账号，以及 B02.2-A 的 Bearer 握手、连接替换、v1 信封和 PING/PONG。G03-S1/S2 保护单 JVM 受协调的连接登记及 WAITING 命令。
- **B03-A 已合并**：两人 WAITING 创建、加入、准备、离开、显式恢复和 ROOM_STATE；服务端识别断线后保留 30 秒。双方 ready 后仍等待，不能真实开局。
- **B04 已合并**：WAITING/RUNNING/FINISHED/CLOSED 规则和统一 RoomManager 锁边界；生产网络仅接 WAITING/关闭通知，内部状态方法不是生产战斗。
- **B05/B05.1 已合并**：有限 FIFO、输入校验、连接/对局复核、固定步和方向模型的内部基础；尚无生产调度器。B05.1 用二维摇杆方向取代联机目标坐标设计。
- **B06-A 已合并**：同一 `SharedWorld` 持有两位独立玩家、局内实体身份和不可变视图；没有把完整单机世界复制两份，也没有生产开局或共享 Boss。
- **B06-B 仅 #23 Draft**：可信内部 loop 以双玩家方向推进共享世界，绑定资格失效后安全停止，在同一 CAS 执行权中复制按步快照。它没有进入 main，也没有对外战斗调用链。
- **单机 Core**：已有按既定阶段迁移的单机难度、移动、射击、敌机、碰撞、道具、Boss、冲刺和结算；单机测试或代码存在不等于 Android 单机 APK 已验收，也不等于多人共享战斗已接通。

`RoomManager.commitStart()`、`openLoop()`、`finishMatch()` 与 loop 的 `submit()`、`tickOnce()` 当前是内部方法/夹具的基础，不能把它们的存在当成可用的生产开局和持续调度。`SharedWorld.applyDamage()` 是可信领域方法，不是网络攻击入口。[D01 源码调用核对](../../server/DOCUMENTATION_ALIGNMENT_20261115.md)。

## 对外能力与真实限制

已实现并可作为后端侧联调起点：`GET /actuator/health`；`/api/v1/auth/register`、`login`、`refresh`、`logout`、`GET /api/v1/me`；`/ws/v1/battle` Bearer 握手及 PING/PONG、CREATE_ROOM/JOIN_ROOM/READY/LEAVE_ROOM/RESUME、ROOM_STATE。细节以 [PROTOCOL.md](../../PROTOCOL.md) 为准。真实 Java HTTP/MySQL/WebSocket 自动化通过，**不等于 Android 双机联调通过或对外部署可用**。

`START_GAME`、`MOVE_INPUT`、`ACTION_INPUT` 仍返回 `INVALID_INPUT`；没有可下发的战斗 `GAME_STARTED`/`SNAPSHOT`、多人伤害、共享 Boss、结算、在线榜、RUNNING 恢复或真实可玩对局。单实例房间在内存中，服务重启丢房；静默断网检测未实现。B06-B 的 loop 和快照仅供内部测试。详见[协议与 Android 交接](ANDROID_AND_PROTOCOL_HANDOFF.md)。

Android：当前基线的 `android-app` 只有显示 Core 难度数量的初始化 `MainActivity`，不是已验收的客户端。2026-11-14 历史记录有用户确认当时 Android 尚未开始，但队友此后在仓库外的代码、协议审核和设备结果未核实；不得推断现在仍无进展。A01～A12 是分工目标，不是完成记录。

## 测试和证据的准确范围

D01 在代码 `ca0db13790b38617896d9a4e8b08ef8600f6f43d` 的隔离克隆，两模块分别执行 `./gradlew clean test build --offline --no-daemon --console=plain`：Core 40 suites / **439** 项，server 31 suites / **392** 项，失败、错误、跳过均为 0；真实 Testcontainers MySQL 8.4.7。实测环境记为 macOS 26.7.1 ARM64、Temurin 21.0.13、Gradle 8.14.3、Docker Engine 29.9.2，是 D01 测试记录，不假定当前环境版本相同。

D02 重新解析了 D01 保存的 71 份 JUnit XML，并核对两份构建日志 SHA-256，与 [D01 收据](../../server/DOCUMENTATION_ALIGNMENT_20261115.md)一致；**D02 未重跑 Java 构建或测试**。历史 G03 有红灯、绿灯及逐层 376 server / 425 Core 集成记录，不与 439/392 相加。证据保存在用户本机课程目录，非共享 CI 制品；#23 HEAD 查询的提交状态和 PR 触发工作流为空，不声称 GitHub CI 已通过，也不推断所有 check-run 类型。Java 11 运行时、Android API 26、WSS/真实部署、多实例、真实慢连接与负载、Android 双设备均未验收。

## 风险与下一步

1. **安全与生命周期**：G03 限单 JVM 受协调入口，外部 SQL/其他进程不参与锁；无空闲撤销推送，PING 不查库。失效/故障和到期边界见 [P-019 / V-002](../../server/ENGINEERING_HIGHLIGHTS_AND_ISSUES.md#p019-g03-s1)。
2. **启动原子性**：B06-C 需构造候选、最终复核双方资格、一次发布世界/loop/matchId/RUNNING；不能把现有 `commitStart → openLoop` 拼成生产开局。调度失败和过期快照的顺序必须闭合。
3. **容量与 I/O**：FIFO 128、每步最多 32、每连接每固定秒 100 次，队满拒绝新消息；单连接出站队列 256，发送可能阻塞调用线程。均不是已验证容量；晚到只推进一步。单 JVM 重启丢房。
4. **产品和协作**：多人归属、Boss、结束和排名资格仍待确认；队友协议认可、设备、可达网络及实际进度待核实。外部 MQ/Redis/微服务/分布式锁不是当前必要依赖。
5. **学习**：源码和测试主要由 Codex 编写，用户 G03 与 B06-B 已完成分项问答，但独立实现、调试、修改未验收；详见 [学习交接](LEARNING_AND_INTERVIEW_HANDOFF.md)。

后续优先级按[现有路线](../../server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)：共享战场、共享 Boss、在线榜，配合必要恢复与联调；B08 增强为可选。B06-C 的可执行拆分见[路线与任务](DEVELOPMENT_ROADMAP_AND_B06C.md)。
