# 架构与构建

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。单机迁移及 M12 终审已随 PR #8 合入 main，包含实体、碰撞、弹道、道具、难度、Boss、冲刺、成长、完整循环和不可变视图；见 [M12 历史报告](core-migration/M12_FINAL_CORE_AUDIT.md)。多人增量与 Android 接入仍需独立验收。
- `android-app` 负责输入、渲染、生命周期、音频和 Room 本地存储。单机由本地循环调用共享规则；联机将操作提交服务端，按已收到的快照做渲染插值。
- `game-server` 使用 Java 21 和 Spring Boot 3.5.16。main 当前提供 HTTP 健康检查；访客会话仅在未合并的 Draft PR #10 实现，拟被[正式账号方案](server/ACCOUNT_AUTH_REDESIGN.md)替代。账号、Spring Security、MySQL、WebSocket、房间及 REST 排行榜均未在 main 实现。提案将 MySQL 基础提前至 B02-A1，B10 继续负责战绩业务；当前骨架启动仍无需数据库。
- `legacy-desktop` 独立保留。三个新工程的 Gradle 源集及运行时均与该目录隔离。

## 单机与联机的规则边界

共享实体、生成参数、弹道策略、道具、命中盒、碰撞、伤害、计分与升级等单机规则已迁入。每局持有独立世界状态；后续 Android 单机由本地循环推进，联机由服务端房间推进，Android 联机端消费快照和事件。共享核心的输入、状态和结算模型保持平台无关；认证、WebSocket JSON 和数据库适配不进入 Core。单机开局不依赖在线账号服务。

多人增量包括两名玩家的状态与归属、共享 Boss 的触发与击毁、队伍结果和个人分数。先评审逻辑坐标、玩家和实体 ID、输入、固定步及不可变快照，再按[迁移顺序](MIGRATION_PLAN.md#分步迁移)接入两端，避免复制战斗规则。

## 账号与认证边界（设计提案）

注册生成稳定 playerId；username 唯一且用于登录，nickname 可重复且只用于显示。Spring Security 将密码认证或不透明 Bearer 校验的结果转成可信 principal，业务只使用其中的 playerId；禁止读取客户端 playerId 决定所有者。账号与登录会话、连接、房间/对局分别管理生命周期。

MySQL 保存账号、当前单设备登录会话和 refresh 轮换历史，只保存密码安全哈希与随机 token 哈希。推荐 Argon2id、15 分钟 access 与绝对 7 天 session/refresh，刷新原子轮换且识别重放；这些是待审初值，尚未配置或验证。业务持久化技术路线已确定为 MyBatis + Mapper + MySQL + Flyway + Spring 事务，官方 Starter 固定 3.0.5 适配 Boot 3.5；SQL 集中在 Mapper XML，生产业务不直接使用 JdbcTemplate。A1 在独立 Draft #12 验证，只能创建无密码哈希的 DISABLED 账号；后续认证语义仍待审。无 Redis 必要依赖。

HTTP 与新 WebSocket 握手通过安全链认证；房间线程显式持有不可变身份、sessionId 和连接代次，不依赖请求线程 SecurityContext。进行中对局不因 token 自然到期终止，但只可继续当前 matchId；新连接仍须有效凭据。退出/禁用/重放撤销另行使连接失效。完整事务、撤销竞态、数据库故障和多设备语义见重设计第 5–9 节。

## 服务端房间所有权

WebSocket 线程解析消息、验证连接身份和房间成员资格，把校验过的有界指令入队。由每个房间的逻辑执行者统一处理房间状态、玩家输入、生成、移动、碰撞和结算。多个房间可共用调度线程池，同一房间的步进须串行。准备、退出、断线和重连等状态变更也交由该执行者处理。

逻辑步以桌面版 40 ms 为起点。执行者应用输入前复核当前对局和连接，按确定顺序推进生成、移动、碰撞、伤害及结算，再生成不可变快照和事件。掉线保留期、连接替换、结束与回收也由同一执行者处理，避免旧连接的已入队操作作用于恢复后的战场。

逻辑循环外异步发送状态和写入 MySQL。慢连接只保留待发送的最新全量快照，房间状态和结束消息按可靠顺序发送，持续积压时关闭连接并走恢复流程。数据库使用同一份结算按对局与玩家去重，两人记录同事务写入。具体字段和恢复顺序见[协议草案](PROTOCOL.md)。

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
