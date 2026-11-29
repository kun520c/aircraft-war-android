# Android 飞机大战

哈尔滨工业大学（深圳）《软件构造实践》两人小组项目。Android 单机和 Java 服务端共用游戏规则。联网时，两名游客加入同一战场，各自控制一架飞机，共同攻击敌机和 Boss。服务端计算碰撞和个人得分，直到两端收到同一份结算。

当前版本使用 **HTTP `/api/v2` 和 WebSocket `/ws/v3/battle`**。服务端和无 UI 的 Android Java 接入样例均可构建。正式游戏界面、触控、音效、本地排行与双真机演示由 Android 组员接续。[运行指南](docs/开发环境与运行指南.md) · [Android 接入](docs/Android接入与双端联调指南.md) · [文档导航与历史证据](docs/文档导航.md)

## 从游客到成绩

1. 每台设备首次联网创建一个游客，私有保存服务端返回的 ID 和随机凭据。以后使用原凭据重新连接。
2. 房主创建房间，另一人按房间码加入。双方准备后由房主开局。两端从完整 STATE 读取战场，发送 MOVE 或 DASH。
3. 普通和困难模式共用一个 Boss 的生命值。简单模式有 1,500 步时限。服务端统一结算，并把自然结束的两条 COOP 成绩放在同一 MySQL 事务中。
4. 设备可按模式和难度查看公开榜单，在个人历史中逐页查找同一 matchId，确认联机成绩已提交。单机离线成绩按原游客和 clientMatchId 补传。[协议与字段](docs/通信协议与成绩接口.md)

## 开发入口

- `game-core/` 的 CoreWorld 运行单机规则，SharedWorld 推进两架独立飞机。逻辑步为 40 ms，Core 保持 Java 11 兼容。[模块边界](docs/项目架构与模块边界.md)
- `game-server/` 使用 JDK 21、Spring Boot、WebSocket、MyBatis、Flyway 和 MySQL。五条源码路径附有断点与可运行的测试。[后端源码掌握指南](docs/server/README.md)
- `android-app/` 的 Gradle 工程名为 AircraftWar2026，使用 Java 11、minSdk 30。网络样例演示游客私有存储、HTTP/WS、首帧处理、断线接回与离线补传归属。[接入步骤](docs/Android接入与双端联调指南.md)
- `legacy-desktop/` 保留 Swing 原版参考。课程承诺、组员分工和仍需演示的实验内容见[课程验收范围](docs/课程需求与验收范围.md)和[团队分工](docs/团队分工与实验验收.md)。

安装 JDK 21，启动 Docker 后，可在仓库根目录运行完整后端回归。Server 测试创建临时 MySQL 8.4.7 容器。

```sh
(cd game-core && ./gradlew clean test build)
(cd game-server && ./gradlew clean test build)
```

旧版正式账号、HTTP v1 和 WebSocket v2 的实现及验收数字保留在固定基线。已有数据的环境须先看停写、复制与配套回退步骤。[旧版源码](https://github.com/kun520c/aircraft-war-android/tree/488e92c973b7c7c43ec701b8ad448bce40e68c53) · [数据库切换与回退](docs/开发环境与运行指南.md#数据库切换与回退)
