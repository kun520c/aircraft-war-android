# Java 后端源码阅读指南

从主线学习后端，可以选一条完整的调用链，先读入口，再打开对应测试查看输入、状态变化和结果。当前实现采用单 Token、WebSocket v2 和 MySQL 成绩事务。下表按今天的实现定位，后半页按提交阶段追溯。[现行通信协议](../通信协议与成绩接口.md) · [正式主线验收](最终main集成与后端交付报告.md)

## 沿主线走四条调用链

| 从哪里开始 | 顺着什么读 | 用什么核对 |
| --- | --- | --- |
| 一次登录 | [AuthController](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthController.java) → [AuthService](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/AuthService.java) → [SessionRegistry](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SessionRegistry.java)。账号保存在 MySQL，当前会话在 JVM 内存。 | [真实 HTTP 闭环](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/auth/AuthHttpIntegrationTest.java) |
| 从准备到开局 | [WebSocket 入口](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java) → [RoomMatchService](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java) → [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)。跟踪双方准备、房主授权和调度发布。 | [原子开局测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RoomMatchStartTest.java) |
| 一次 MOVE 到两个屏幕 | [RoomGameLoop](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java) → [SharedWorld](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/world/SharedWorld.java) → [BattleNetworkDto](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkDto.java)。两名玩家接收同一权威世界的投影。 | [真实双客户端](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopBattleNetworkIntegrationTest.java) · [恢复测试](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RecoveryNetworkIntegrationTest.java) |
| 一局结果到两条成绩 | [MatchResult](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java) → [CoopScoreWriter](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/CoopScoreWriter.java) → [ScoreService](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/score/ScoreService.java) → [Mapper SQL](../../game-server/src/main/resources/mapper/score/ScoreMapper.xml)。读到事务提交后，再核对榜单与个人历史。 | [双行事务回滚](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/score/CoopScoreTransactionTest.java) · [成绩 HTTP](../../game-server/src/test/java/edu/hitsz/aircraftwar/server/score/ScoreHttpIntegrationTest.java) |

## 阶段源码与设计记录

| 阶段 | 主题与入口 | 阅读时留意 |
| --- | --- | --- |
| B01 | [Spring Boot 初始化与健康检查](后端开发进度与后续规划.md#b01--spring-boot-初始化) | 初始骨架，当前启动还需要数据库 |
| B02 | [账号设计](B02_玩家账号与认证重设计.md) · [账号与 MyBatis](B02-A1_玩家账号与MyBatis持久化.md) · [注册登录与双令牌](B02-A2-A3_注册登录与双令牌认证.md) · [早期 WebSocket 握手](B02.2-A_WebSocket握手与连接管理.md) | 账号延续使用，双令牌、旧信封按历史提交查 |
| B03、B04 | [双人等待大厅](B03-A_双人房间与等待大厅.md) · [状态机与并发](B04_房间状态机与并发控制.md) | 房间索引、身份、状态和锁如何配合 |
| B05、B06 | [房间游戏循环](B05_房间游戏循环与摇杆输入.md) · [共享战场](B06-A_双玩家共享战场与不可变快照.md) · [权威移动](B06-B_权威摇杆移动与安全停止规则.md) · [原子开局](B06-C_双玩家原子开局与对局调度.md) · [战斗网络](B06-D_战斗WebSocket与异步投递.md) | 从内部模型到真实双端，旧方向时限后来在 R1 调整 |
| B07～B09 | [协作 Boss 与结算](B07_双人协作Boss战与权威结算.md) · [B08 暂缓范围](后端开发进度与后续规划.md#b08-deferred) · [B09 运行中恢复](B09_运行中断线恢复与安全续战.md) | B08 属于选做。B09 保留旧版显式恢复记录 |
| R1～R3 | [R1 持续移动与回中](../通信协议与成绩接口.md#r1-movement) · [R2 单 Token](R2_单Token认证.md) · [R3 握手自动接管](R3_握手自动恢复.md) | 先确认身份与方向，R3 三帧恢复后来收敛为 v2 单帧 |
| R4 | [投递基线](R4-A_消息投递安全基线.md) · [STATE 草案](R4-A_STATE_v2草案.md) · [直接投递](R4-B_直接投递源码指南.md) · [v2 报文](R4-C_WebSocket_v2_STATE与Android接入.md) · [实测收据](R4_完整重构交付与测试收据.md) | A 是设计时点，Android 可用 C 的实收报文编写解析器 |
| R5、B10、B11 | [R5 代码审查与验收](R5_最终验收与Java简洁性审查.md) · [B10 成绩与排行榜](B10_成绩与排行榜源码指南.md) · [B11 后端验收](B11_Java后端最终验收.md) | R5 后补齐成绩持久化，最终 972 项按主线收据核对 |

跨阶段查问题用[工程实践与问题复盘](后端工程实践与问题复盘.md#issue-index)。核查日期、分支和验收提交可从[进度表](后端开发进度与后续规划.md)、[GitHub 集成记录](GitHub分支集成与历史记录.md)、[D01 文档审计](D01_全仓文档审计与阶段状态核对.md)或[合并前独立复验](Java后端最终整理与GitHub集成审计.md)进入。
