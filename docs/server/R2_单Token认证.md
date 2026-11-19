# R2 单 Token 认证与测试迁移

基线为 R1 的 `5bc30c7`。下表按业务保证归类，参数化的游戏用例仍沿用原断言。

| R1 测试或场景 | R2 对应契约与验证 |
| --- | --- |
| AuthHttpIntegration、AuthValidation、AuthRateLimit | 保留真实 HTTP 注册、重名、Argon2id、错误口令、请求格式与大小、登录限流和身份隔离。登录只返回一个 Token，Logout 通过 Bearer，旧 Logout 再用返回 401。 |
| AuthTransactionIntegration、AuthCommitFailure | 保留账号事务失败、并发注册、密码验证后复核及并发登录。Refresh 的消费、轮换、重放及其提交故障点随接口退役。 |
| AuthPrimitive、AuthTokenCollision | 覆盖规范 256 位随机 Token、精确到期、索引冲突及容量，失败时其他玩家仍可用。 |
| AuthRestart、AuthDatabaseUnavailable、OnlineAuthorizationDatabaseFailure | 同一个隔离 MySQL 上重建应用后重新登录。账号库不可用时拒绝注册和登录，已建立的内存会话可继续认证、退出。 |
| PlayerAuthorizationCoordinator、OnlineAuthorizationConcurrency、OnlineAuthorizationBoundary | 退役段锁编号、外层事务和提交钩子断言。用可控交错验证登录与禁用、迟到握手与关闭、已认证旧 Logout、大厅操作和撤销的先后。 |
| OnlineAuthorizationProcessingExpiry、RoomMatchStart、RoomMatchIntegration | 保留处理期间到期、准备战场后复核双方 Binding、候选失败回收。验证撤销或到期先于开局，以及开局先于撤销。 |
| BattleAccess、RecoveryTransaction、RunningRecovery | 撤销丢弃旧输入并中止 RUNNING，恢复中的 Logout 结束原局。保留恢复基线、并发游戏步、结束帧与迟到关闭检查。轮换和数据库回滚恢复退役。 |
| BattleWebSocket、RecoveryNetwork、CoopBattleNetwork | 真实 Java 客户端经 HTTP 登录，完成 v1 建房、开战、同一 Boss 和一致结算。临时断网后用同一 Token 显式 RESUME，新的登录不能接管旧局。 |
| game-core、RoomGameLoop、其余房间和投递测试 | 保留单机核心、三档难度、R1 持续移动、CENTER、DASH、旧 Binding、FIFO、快照与结算断言。 |
