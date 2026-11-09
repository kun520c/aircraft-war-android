# 架构与构建

## 模块与数据流

- `game-core` 承载纯 Java 11 游戏模型及规则。当前仅有三档难度与 Boss 出场资格。以后按需加入实体、命中盒、输入、固定步模拟、事件和快照。
- `android-app` 负责输入、渲染、生命周期、音频和 Room 本地存储。单机由本地循环调用共享规则；联机将操作提交服务端，按已收到的快照做渲染插值。
- `game-server` 使用 Java 21 和 Spring Boot。当前提供 HTTP 健康检查，后续增加 WebSocket、房间及 REST 排行榜。MySQL 接入在 B10 完成，基础启动无需数据库。
- `legacy-desktop` 独立保留。三个新工程的 Gradle 源集及运行时均与该目录隔离。

## 服务端房间所有权

WebSocket 线程解析消息、验证连接身份和房间成员资格，把校验过的有界指令入队。由每个房间的逻辑执行者统一处理房间状态、玩家输入、生成、移动、碰撞和结算。多个房间可共用调度线程池，同一房间的步进须串行。准备、退出、断线和重连等状态变更也交由该执行者处理。

逻辑步从桌面版 40 ms 起步。每步按约定顺序应用输入并推进共享规则，再发布不可变快照及事件。广播、慢连接处理与 MySQL 写入放在逻辑循环外；结算使用唯一对局标识重试，避免重复写入。客户端坐标、血量和分数均由服务端计算或验证，客户端上传的是操作意图。

## 构建取舍

统一 Gradle 多项目可共享一个 Wrapper，依赖可直接写成 `project(...)`。其根构建会引入 Android 插件和 SDK 的配置，对仅做 Java 开发的环境增加耦合。

本仓库选择三个独立 Gradle 工程，各自使用固定版本的 Wrapper。Android 和服务端在 `settings.gradle` 中通过 `includeBuild('../game-core')` 引入共享工程。Gradle 将两端声明的 `edu.hitsz.aircraftwar:game-core` 依赖解析到同一个本地工程。各模块可独立导入和运行构建，开发者仍需 Clone 完整仓库。升级 Gradle 时同步维护三套 Wrapper。

当前固定 Gradle 8.14.3、Spring Boot 3.5.16 和 Android Gradle Plugin 8.13.2。构建 JVM 统一使用 JDK 21；核心通过 `--release 11` 限定字节码与 JDK API，Android Java 源码级别为 11。Android 新引入的标准库 API 还须验证最低 API 26 上的可用性。

参考：[Gradle Composite Builds](https://docs.gradle.org/current/userguide/composite_builds.html) · [Spring Boot 构建要求](https://docs.spring.io/spring-boot/3.5/system-requirements.html) · [AGP 兼容性](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
