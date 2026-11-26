# R4-A｜删除全局比赛消息队列之前

> 历史归档。本文的实现、接口和测试数字保留原阶段口径。[在固定旧版中阅读本文与源码](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/server/R4-A_消息投递安全基线.md) · [游客版源码入口](README.md)

**阶段记录**　供后端维护者回看 R4-A 重构前的锁顺序、积压边界和验证条件。建议结合下一阶段的连接出站队列阅读，正文保留设计当时的判断。 [源码入口 · ConnectionOutbox](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/ConnectionOutbox.java) · [现行协议](https://github.com/kun520c/aircraft-war-android/blob/488e92c973b7c7c43ec701b8ad448bce40e68c53/docs/通信协议与成绩接口.md)

**页内导读**　[1. R3 实际怎样投递](#1-r3-实际怎样投递) · [2. 锁图与调用点审计](#2-锁图与调用点审计) · [3. 目标：谁提交、谁发送](#3-目标谁提交谁发送) · [5. 可以重跑的不变量](#5-可以重跑的不变量) · [6. B 的修改清单、收益与停止线](#6-b-的修改清单收益与停止线)

本页保留该阶段的协议和验收证据。当前成绩接口与 Java 后端整体验收见 [B10 源码指南](B10_成绩与排行榜源码指南.md) 和 [B11 测试收据](B11_Java后端最终验收.md)。

> 2026-11-20 实施附记。下面为 R4-A 设计原文，文中的“当前”指 R4-A 提交。B 对一次开局暂存不足保留两端的准备状态并允许重试。两端联合提交和退役连接占位已用故障注入验证。握手另加入登记前处理旧座位期限，以保护到期边界。 [R4-B 实现](R4-B_直接投递源码指南.md) · [可联调的 v2](R4-C_WebSocket_v2_STATE与Android接入.md) · [实际验收](R4_完整重构交付与测试收据.md)

**结论：有条件可行（`CONDITIONAL_GO`）。** 队列不是游戏事实的来源。可以删除它，但必须把它承担的排序职责移到**房间提交及具体连接入队的同一个临界区**，而不是在房间解锁后再按玩家查连接。另一个独立问题是慢写耗尽发送线程：删除队列不会解决它。

评审对象是 [R3 Draft #32](https://github.com/kun520c/aircraft-war-android/pull/32) 的 `632bc39ec5138b0b0f968511686abe29f03d4a45`。本分支只增加测试、设计和导航；下文凡称「目标」均未实施。B 只动投递，仍发 v1；C 才切换 [v2 STATE 草案](R4-A_STATE_v2草案.md)。[实际构建与 Git 收据](GitHub分支集成与历史记录.md#r4-a-integration)。

## 1. R3 实际怎样投递

```text
每局定时任务 → RoomMatchService.step → RoomGameLoop.tickOnce（独占 SharedWorld）
  → RoomManager.completeStep → 接纳 settledWorld；自然结束时同锁 endMatch
  → matchEvents（全服 FIFO、256 格，开局时预留一格 END）
  → MatchEventDispatcher：取事件 → 查 MatchDelivery → BattleNetworkDto.from
  → Handler.deliver：复核 Binding、Flight、tick → 各 socket 的 outbox（256 格）
  → wake / drain（8 个共享 worker、每连接最多一个在发）→ 序列化 → 原 socket
旁路：大厅变动、握手首帧、ERROR、PONG → Handler 直接入该连接 outbox
```

[RoomGameLoop](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomGameLoop.java) 的 `ticking` CAS 保护世界计算，不覆盖返回后的结果提交。`publishSnapshot` 校验当前房间/比赛对象、`ADVANCED`、同 matchId、结果 tick 等于视图 tick 且严格大于已接纳 tick；**先**更新 `settledWorld`，**再**试入全局队列。返回 `false` 既可能是拒绝迟到步，也可能是世界已接纳但队列满；`completeStep` 按视图对象身份判定，而不是按这个布尔值结算。[MatchResult.from](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchResult.java) 仅读已接纳的视图。`endMatch` 在原房间和索引消失前生成一次结果，缓存符合条件的自然结果。

[MatchEvent](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchEvent.java) 是值；[MatchDelivery](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java) 却活到房间删除以后，接管时会替换收件 Binding。已出队不等于有权发送。`Flight` 在具体连接上记录 context、Binding、最后入队 tick 和 ended；恢复基线带标记。`deliver/drain` 靠它们拦旧帧，允许已经准入的一帧在**原** socket 完成。全局 FIFO 只排比赛事件，**不排大厅旁路**：如果旧 ENDED 尚未 dispatch，新房 WAITING 可以先入同一 socket 的队列。不能把「旧局 ENDED 先于新局 GAME_STARTED」误写成「先于新大厅」。

**一个可以穷举的反例。** E=旧局结束提交，D=旧 END 入目标箱，W=新 WAITING 入箱，S=新开局提交，G=新 START 入箱。R3 只强制 `E<D`、`E<W<S<G`、`D<G`。对五个动作的 120 个排列按这五条边筛选，恰余 `EDWSG`、`EWDSG`、`EWSDG`；后两种 W 早于 D（不是发生概率）。直接提交把 D 并入 E、G 并入 S，合法顺序只余 `EWS`。必要的是这个提交顺序，而不是一条全服 FIFO。R3 还用 `队列长度 + reservedEnds + 2 ≤ 256` 且 `deliveries.size < 256` 决定开局容量；去掉这种跨房间抵押，不等于去掉终局容量保护。

## 2. 锁图与调用点审计

记 `A=SessionRegistry.this`（仅登录/禁用串行区），`C=ConnectionRegistry.this`，`R=RoomManager.this`。`GameRoom` 要求持有 R，不是第四把房间锁。箭头仅指**持有左侧再获取右侧**；连续运行且先释放前一把锁不构成箭头。

```text
R3（实线是嵌套获取）
A ─→ C ─→ R ─→ 输入队列内部短锁
     ├────────→ outbox / 发送池内部短锁（握手时也可能已持 R）
     └────────→ R 可重入；持 C、R 再验 C 是重入，不是首次取 C
独立入口：R → R（completeStep / endMatch / stop）；R 还用于 FIFO poll/wait
CAS 是非等待执行权；消费者生命周期锁只置标志/取线程，不跨 join；I/O 不在 C/R 内

目标 B（没有跨房间的事件消费者）
A ─→ C ─→ R ─→ Qᵢ（一个已确定连接的 outbox，短时访问）
     └────────→ Qᵢ（控制帧；或 writer 取帧并作最终准入）
writer 只持 Qᵢ 等非空，释放后才进 C；从不持 Qᵢ 取 C/R 或另一把 Q
锁外：世界计算、DTO/JSON、send/close、任务取消、等待线程退出
```

| 入口 | R3 真正的获取顺序 / 例外 | B 必须如何改或保持 |
|---|---|---|
| [start](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomMatchService.java)、输入和 tick | 候选捕获 C→R；无业务锁造世界、预注册任务；再持 C 复核会话并进 R 发布。`submit` 与 `tickOnce` 的采纳截止均 C→R；`world.step/snapshot` 在锁外。 | 保留两阶段和 CAS；只有最终发布可以向两个已选连接提交开局基线。PREPARED 回调直接返回。 |
| `step → completeStep`；自然/主动结束、停机 | `tickOnce` 返回已释放 C/R。`completeStep` **单独进 R**，重入 `publishSnapshot/endMatch`；独立 `end`、`endMatchesForShutdown` 也可单独进 R。`cancelParticipant` 则 C→R，解锁后 cancel。`loop.stop` 重入 R，不取 C。R 内的 `transport/binding/battleAccess` 是并发表只读查询，不是取 C。 | 在服务入口（尚未持 R）统一取 C→R；已在 C→R 内的撤销/退出复用持锁 helper。只读 R 方法可保留，但禁止单独持 R 的方法投递或执行连接失效。 |
| [SessionRegistry](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/auth/SessionRegistry.java) → `sessionRevoked` | login/disable 持 A，短时取 C；logout 单独取 C。remove 在 C 内失效旧 Binding，进 R。WAITING 同步发布 Spring 大厅通知，监听器沿已有 C 入队；RUNNING 取终止任务返回，调用者释放 C/R 后 cancel。账号写库不占 C/R。authenticate 发现过期会清索引，不等于每次都同步触发撤销。 | 不从 R 重新认领 C，不从 C/R 回调要取 A 的操作；同步大厅通知换成同提交的本地入队（或保留同锁等价路径），非业务副作用带出锁。认证规则不改。 |
| [握手](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/BattleWebSocketHandler.java) `afterConnectionEstablished` | C→R 内过期清理、`requireCurrent` 重入 C、`replace`、`connected/initialState`、三帧基线入队；接管旧连接的正常关闭在外层解锁后。`previousActivity` 的过期路径会在已持 C/R 时 `enqueueClose`；`connected` 的错登录/超时分支甚至在锁内 `.run()`/`.cancel()`（当前是 `future.cancel(false)`，不是 join）。握手 `valueToTree` **当前在锁内**。 | 锁内只选首帧的不可变材料并成组入队；旧连接退役、任务取消区分逻辑失效与实际关闭。将上述两个例外的取消也带出锁，不依赖它们碰巧不等待。 |
| `enqueueClose`、网络回调和心跳 | 调用方已持 C；`detach → invalidateBattleAccess` 重入 C，`disconnected` 取 R 并可能广播。清比赛帧、放 close、wake；线程池拒绝会同步回 `afterConnectionClosed`。**不是**无回调的纯 `offer`。真实 `disconnect` 先条件清理再在外部关 socket。 | Q 内只改队列/关闭位并唤醒；从 Q 返回后，在已经持有的 C 下条件失效，按 C→R 处理离线。绝不把旧 `enqueueClose/wake` 当作 R 内可调用的接口。 |
| [dispatch](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/MatchEventDispatcher.java)、`drain` | `nextMatchEvent` 的 wait 释放 R；查 delivery 后**释放 R**，锁外做比赛投影，再由 `deliver` 取 C→R 复核 context。drain 持 C 取帧/校验；遇物理关闭可重入关闭回调并进 R。实际 JSON 写和 `sendMessage` 解锁后发生；写完 END 再取 C 清旧 Flight。 | 无 dispatch。writer 在 C→Q 取帧并按原 Binding 验权，放锁后投影/发送，写失败重新从 C 进入；不按玩家 ID 重找目的 socket。 |
| 停机 / 故障 | dispatcher.stop 在自身锁置标志后释放；`matches.close` 在 R 里封开局并生成 SHUTDOWN，锁外 cancel、scheduler.shutdown；消费者限时 join 5 s，连接 drain 2.5 s，handler.close 里 C 下投 close，锁外等池 5+1 s。意外消费者崩溃是**全局** fail-closed；单事件投影异常仅按对应 match 处理。 | 用既有生命周期所有者显式编排停机，删除全局消费者故障域；不在 C、R、Q 内等待任务、writer 或 socket。 |

**反例与证明。** 线程甲在 `completeStep(R)` 内调用旧 `handler.deliver` 等 C；线程乙在握手持 C 等 R，形成闭环。把 `deliver` 放到 R 外再找「玩家当前 socket」虽破环，却会把迟到帧给新连接。目标同时消除两者：所有会写连接和房间的入口先取 C，再取 R；提交者只触及不回调的 Q；writer 的等待和网络写均不持 C/R，退出 Q 后才可进入故障处理。为 A、C、R、Q 依次编号 0–3，所有**首次嵌套**获取只向高编号，没有 Q→C、R→C 或双 Q 边，因此这些业务监视器不能成环。实现验收要逐一检查失败、拒绝和关闭分支的调用点；门闩测试不是这个证明的替代品。

## 3. 目标：谁提交、谁发送

```text
RoomGameLoop → 不可变 SharedWorldView → RoomManager 在 C→R 接纳
   ├─ 原 Binding A 的 outbox：短 offer → A 的唯一 writer → A 的 WebSocket
   └─ 原 Binding B 的 outbox：短 offer → B 的唯一 writer → B 的 WebSocket
                         MatchResult 独立于任何一条发送是否成功
```

1. **归属。** 每次实际握手创建一个 outbox，绑定一个不可变的登录 Binding 和物理 socket；Handler 拥有连接及 writer 的生灭，ConnectionRegistry 暴露给提交者的是该 Binding 的入队端，不是 Handler。房间只保留成员身份，不存第二张 Binding 表。撤销哨兵不是新 socket，不创建新队列。单条待发材料携带原 roomId/matchId 及不可变视图或结果；禁止捕获可变 `RoomMatch`/`SharedWorld` 给 writer 查询。终局之后也不需要留一张异步路由表。
2. **提交。** 在 C→R 验 `isCurrentMatch`、视图身份/严格递增 tick，覆盖 `settledWorld`；按成员登录实例、注册 Binding 身份、期限、关闭状态选择最多两个目的端。在线信息在此复制为两个布尔值，不让网络线程回读登记表。入队与这次提交不可分；**不可把目的端列表拿到锁外再异步 offer**，否则两线程可逆序投递。普通状态允许没人收。终止时先生成唯一 `MatchResult`，自然结果先保留，再在相同临界区投 END、释放成员索引；迟到步和二次 finish 均为 no-op。
3. **例如 A 发 MOVE。** socket 上的请求序号属于 A 的这次连接。处理器验证 Binding/比赛并将输入加入该局原有 FIFO；下一个 40 ms 步在 C→R 取输入和在线集合，锁外把两架飞机及实体推进一次，得到例如 tick 41。提交者给 A、B 的队列各放同一不可变世界的引用。两个 writer 各自在锁外投影并发送；B 忙时可从 39 直接看到 42，不会卡住 A 的 41，也不会替 B 重算一步。
4. **依赖与线程。** `SessionRegistry/RoomMatchService/Handler → RoomManager → ConnectionRegistry/入队端`；Registry/入队端不反向依赖 Handler、房间或比赛服务。writer 的异常由锁外调用它的现有 Handler 处理。R3 的 8 个共享 worker 全被慢写占住时，第 9 个健康连接也会排队；「单慢端隔离」不是「任意 8 个慢端隔离」。目标建议每个获准 socket 配一个串行平台 writer，最多 128（**包括正在建立、退役但未退出**）；不要在全局锁内启动线程。先预留连接名额，锁外启动等待空箱的 writer，再在 C→R 复核并原子登记/入基线；建线程或握手失败也必须通知退出，退出后才归还名额。没有按 tick 提交线程池任务。代价及准入见第 6 节。
5. **唤醒与关停。** offer、清队列及置关闭位只在单个 Q 内；writer 在 Q 的条件循环检查「非空或关闭」，wait 时不持 C/R，醒后**先释放 Q**，再 C→Q poll/校验。允许虚假唤醒和期间清空。已获准写的一帧只能在老 socket 完成或失败。关闭先停止该 Binding 接纳，清未发送数据，唤醒唯一 writer；回调按原 Binding/实际 socket 条件失效，不误拆接替者。真实 `send/close`、join 及资源回收不在业务锁内。

同一个物理 session 重复登记不得再起第二个 writer；旧错误回调不得对已被另一 Binding 复用的 session 执行物理 close。大厅、ERROR、PONG 也只往箱里放不可变字段，不能只把比赛的 JSON 转换移出锁，留下握手的 `valueToTree`。`offer` 清理至多扫描一个有界箱的 256 项，绝不扫描世界实体或其他房间。

## 4. 容量、顺序与故障

建议每连接**最多 256 个待发帧单位**，另至多一帧正在写；关闭位不占数据格。首帧组按实际帧数计费。无阻塞是指不等队列腾位、不碰网络，不是声称 Java 监视器无竞争。

| 类型 | 入队、满载与对外承诺 |
|---|---|
| START / 握手基线 | 先校验两名参与者和任务、预检每个目标箱能放整组且有一格 END 空间，再发布；持 C 时没有其他准入或 dequeue 能破坏预检，不同时持两把 Q。失败保持 WAITING、不开半局、归还候选任务；只退役过载目标，开局请求报现有错误。B 保留 v1 新开局 `GAME_STARTED`、随后首个完整 SNAPSHOT；RUNNING 重连的 `ROOM_STATE → GAME_STARTED → SNAPSHOT` 是不可拆/不可合并的基线。C 二者各只需一帧完整 RUNNING（可为 tick 0）。 |
| 普通状态及控制 | 非终局入队后长度不超过 255；普通 RUNNING 最多留一份可替换项。只移除同 Binding、同 match 的待发普通项，然后把较新的放在**队尾**，不原地越过中间控制/边界。无件可换且无空间就丢这次，不回滚世界。基线、END 和关闭绝不当普通项。ERROR/PONG/大厅边界按序；关键控制过量不能无限增长，必要时使该连接以 1013 退役。|
| END / 接着开下一局 | 普通项可剔除，已入队基线和先前关键帧保持 FIFO；END 可使用第 256 格。由于一场比赛只提交一次 END，且下一场的 START 必须再次满足整组+一格预检，旧 END 即使未写也不会被下一局覆盖；容量按所有尚未发送的旧 END 一并计算。不要拿「当前房间已换」作为丢弃排在新局**之前**的合法终局的理由。不设永久优先队列，不让 END 抢过恢复基线。在断网、撤销、退役或停机预算耗尽时不保证上屏。 |
| 断线与结果 | 握手与最后一击共用 C→R：握手先提交，基线先于 END；结束先提交，原登录可直接获同一自然结果。沿用 R3 每玩家一项、共 512 项、至多 30 s 且不超过既有离线期限；撤销、淘汰、过期或进入新房后不可再领；主动取消/超时等中止不新增可领取结果。`offer`、写成功甚至重复领取都**不是 Android ACK**，不改排名/数据库状态。 |
| 写入/投影异常 | `IOException` 或本连接序列化/关闭故障：仅条件退役该 Binding，通知原房间离线，若已接管则只回收旧 transport；原世界沿用恢复期限。若是可归因于**已接纳比赛数据**的不可投影错误，锁外上报原 Binding、roomId、matchId，再按 C→R 复核仍为该局且报告者仍有效，最多结束这局一次（`RESULT_FAILED`）。晚到错误不能触碰下一局，终局投影失败不能重算/撤销自然结果；单连接失败不重播给全局。 |
| 服务器关闭 | 先封握手、上行新准入和开局，不提前封 writer 或丢终局；在 C→R 把 ACTIVE 比赛逐一结为 SHUTDOWN 并提交终局、PREPARED 不得发布。锁外 cancel 任务/关 scheduler，用一个总期限排空健康端，再退役并限时关物理连接、等待 writer 和 scheduler。不要串行对 128 个连接各等一个完整期限。验证活跃/排队任务、存活 writer 和退役记录均归零。超时要报告；永久无视关闭/中断的传输不能靠 Java 强杀来保证退出。 |

R3 普通快照仅在 outbox 至少剩两格时入队；256 个关键控制仍可能占满，END 会导致 1013，而非保证送达。B 的保留格是**容量策略改进**，不是 R3 实测事实。B 应保留测「真正关键溢出仍只关闭该端」的断言，同时新增「正常积压不能挤掉 END」；不得只删去旧满载断言以换绿灯。

**开局原子性不能只靠“通常 offer 不会失败”。** 先准备不可变材料，在 C→R 下重验候选及容量，只暂存两个目标箱的关键组（不替换任何已有帧）；直到发布成功，writer 都不能越过 C 取得这些项。第二端注入失败时在同一临界区撤回第一端本批尾项，保留既有队列，房间仍为 WAITING；取消预注册任务在锁外。发布后的单端故障则走断线/恢复，不回滚已启动世界。该证明针对正常执行、可报告故障，不承诺 JVM 崩溃后仍有内存结果。卡在真实写入的线程不能负责唤醒自己：停机应使用传输超时（R3 的标准 Tomcat 会话已设 2 s 写超时），需要主动解阻时可在锁外关闭原传输，不能启动第二个数据写入者。

## 5. 可以重跑的不变量

测试均在 `game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/`，另注明的为 Core。R3 列是实际已有断言，不代表目标实现已经被验证。

| 边界 | R3 证据 / A 本次新增 | B/C 还须证明什么 |
|---|---|---|
| 开局一次、失败不泄漏 | `RoomMatchStartTest.twoCapturedCandidatesRaceAmongFullyConstructedWorldsAndLoserCancelsOnlyItsTask`、`constructionExceptionKeepsReadyPlayersAndNeverRegistersACallback`；`BattleNetworkConcurrencyTest.queuedSnapshotsCannotPrecedeStartOrFollowEndAndTickMustIncrease` | B：第二个目标箱恰好放不下、并发撤销/停机，双方都没有半组开局；C：只给第一帧 RUNNING 即可画完整世界。 |
| 只用不可变世界，tick 可跳不可退 | Core `SharedWorldTest.snapshotCopiesListAndExposesOnlyFinalImmutableValueFields`、`SharedBattleTest.identicalSeedReplayIsIndependentOfOtherRoomsAndSnapshotsStayImmutable`；`RoomMatchLifecycleTest.admittingTickTwoFirstRejectsAnOlderResultAndNeverEnqueuesAfterEnd` | B：1→3 合并时控制屏障不被跨越，writer 锁外投影的旧引用不会变；不以连续收到每一 tick 为契约。 |
| 最后一击、积压、退出 | `CoopMatchLifecycleTest.saturatedSnapshotQueueRetainsActualBossScoresBeforeRoomCleanup`（最终 tick 大于最后入队 tick，Boss 伤害 180）；同类 `naturalBossVictoryAndLeaveOrRevocationHaveOnlyOneWinner` 比较谁先提交、结果对象和只取消一次 | B：用实际 outbox 满代替旧全局队列满，分别阻住一端和两端，断言权威得分、最终 tick、唯一结果，而不只看 END 帧数。 |
| 慢端与跨房间 | `BattleNetworkConcurrencyTest.blockedSnapshotDoesNotBlockTicksHealthyPeerOrAnotherRoomAndEndPurgesBacklog`；`RoomMatchLifecycleTest.realSharedSchedulerKeepsSecondRoomMovingDuringAndAfterFirstRoomsFailure` | B：以门闩占住至少 8 个不同 writer，第 9 个健康 socket **在释放门闩前**得新状态；128 名额及退役占位仍受限。 |
| 晚到的上一局 | 真实双端重开用例先收完终局；**A 新增** `queuedEndKeepsItsOriginalRoomAndPrecedesNextBattleOnTheSameSocket`：故意让旧 END 仍在全局队列，复用双方 socket，阻塞一端写 PONG，先开新局再分发。两端实收比赛帧均为旧 START/SNAPSHOT/END → 新 START/SNAPSHOT，并核对两局 ID、房间、旧 finalTick 和原因。不把 R3 大厅旁路交错固化为正确断言。 | B：从旧 END 提交起，连新 WAITING 也不能越过它；慢端接连重开导致多个未发送终局时验证边界与容量。 |
| 原登录恢复、旧传输失败 | `RunningRecoveryTest.recoveryTransfersOriginalWorldAndRejectsQueuedOldSnapshotsAndInputs`；**A 新增** `writeFailureAfterTakeoverCannotDetachReplacementOrInterruptItsInputs`：旧写已准入，新端已见 tick 1 再让旧写抛 IOException，新端仍可 MOVE，双方实收相同 tick 2 视图。 | B：还要在序列化/退役名额回收窗口注入故障；C：用连接实例隔离迟到 UI 回调，无显式 RESUME。 |
| 握手与最后一击、离线获胜 | `RunningRecoveryTest.handshakeDuringWinningBossHitGetsAcceptedBaselineThenTheOnlyFinalResult`、`queuedRecoveryBaselinePrecedesNaturalEndButCannotSurviveReplacement`；真实 `RecoveryNetworkIntegrationTest.teammateWinsWhileOtherPlayerIsOfflineAndOriginalSessionClaimsSameResult` | C：握手先后分别为 RUNNING→ENDED 或首帧 ENDED；重复领取只显示一次，跨会话不可领。 |
| 故障与停机 | `BattleNetworkConcurrencyTest.projectionFailureEndsOnlyAffectedMatchAndTheRealConsumerContinues`、`shutdownDrainsRealTerminalEventsAndTerminatesWorkersWithoutLeakedTasks`；`RoomMatchLifecycleTest.endingOrShuttingDownWhileAnAdmittedSnapshotIsInFlightFencesItsReturn` | B：无消费者时仍能封准入、收尾；关停与新 writer 注册交错、一个在写时超时，验证无悬挂任务/名额。真实慢读及不可中断 transport 单列验收。 |

[新增测试及原有发送并发断言](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleNetworkConcurrencyTest.java) · [结算竞争](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/CoopMatchLifecycleTest.java) · [自动恢复竞争](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/RunningRecoveryTest.java)。没有新增 Disabled/预期失败测试；v2 客户端场景只列设计。

## 6. B 的修改清单、收益与停止线

以下都是下一阶段的**计划**。生产修改限于 `game-server/src/main/java/edu/hitsz/aircraftwar/server/`：

| 文件 / 方法 | B 的改动与不得改变的接口 |
|---|---|
| `battle/RoomMatchService.java`、`battle/RoomManager.java` | 为 `step/completeStep`、独立 `end`、`cancelParticipant`、`endMatchesForShutdown` 补齐 C→R 入口，统一已持锁的接纳/结算 helper；`publishMatch/connected/disconnected/sessionRevoked` 同提交入具体 outbox。删除 `matchEvents/reservedEnds/deliveries`、poll/通知和 `MatchDelivery`。保留资格复核、一次结算、`retainedResults` 及索引回收。 |
| `battle/ConnectionRegistry.java`、`battle/BattleWebSocketHandler.java` | 建立唯一 Binding→outbox 所有权；可用一个包内邮箱值类型，不加分发服务。改 `initialState/broadcast/deliver/enqueueClose/wake/drain/close`；删除 `Flight`、消费者入口、按局重复登记与失去意义的发送池调度状态。保留旧回调防护、输入序号与身份、容量及超时。把有序停止编排移入现有 Handler（复用 `SmartLifecycle`），不要依赖 Bean 销毁顺序。 |
| `battle/MatchEventDispatcher.java`、`battle/MatchEvent.java`、`battle/MatchResult.java`、`battle/BattleNetworkDto.java` | 删消费者文件与仅用于跨全服 FIFO 的事件封装；`EndReason` 可内聚到 `MatchResult`，保留枚举语义/字段不改。v1 显式 DTO 投影改吃不可变出站材料，由 writer 调用；不得把核心对象、Binding 或凭据交给 Jackson 自动导出。 |
| `battle/RoomMatch.java`、`battle/RoomGameLoop.java`、`battle/MatchScheduler.java`、`auth/SessionRegistry.java` | 保留 `settledWorld/result` 和循环 CAS；仅按需要调整结束原因类型/调用签名、取消任务的移交及 scheduler 的有界终止观察。会话表、认证/数据库行为不变。`GameRoom` 仍由 R 串行管理，Core、Android、配置、Flyway 不动。 |
| 测试适配 | 8 个测试源文件直接引用旧 dispatcher/delivery/poll 等入口（含 `MatchTestSupport`）。将手动 poll 或注入故障的接缝移至真正的 outbox / writer；保留真实双 socket、时序、比分、容量拒绝、房间/任务回收断言，不能用调用次数代替外部行为。`/ws/v1/battle` 和 v1 字段在 B 不切换。 |

| 同口径比较 | R3 实测源码结构 → 目标预测 | B/C 如何核验 |
|---|---|---|
| 全局比赛传输 | 一个 256 格共享 FIFO、一个 `battle-events` 消费者、一个按 matchId 的投递表及计数 `reservedEnds` → 各 0 | 在相同源码范围检索符号及语义替代品，确认没有换名队列；运行时抽查线程和停机记录。输入 FIFO 与每连接 outbox **不是**删除对象。 |
| 接管写点 | 每名 RUNNING 成员两处长期可变收件 Binding（注册表、delivery.recipients）→ 一处；每连接每局 Flight → 0 | 逐条跟踪 replace/恢复/失效；固定 socket 的 outbox、帧中不可变标识、退役资源表不算作第二个当前控制者，但都计入资源预算。 |
| 线程、计算、内存 | 少 1 个全局消费者；不是少 128 个线程：8 个共享写 worker → 最多 128 个独立 writer。一次比赛 DTO 投影 → 每个实际发送端最多一次（双人最多两次）；每箱最多 1 份普通待发世界，但一份完整世界不是固定字节数。 | 同种子、同房间数/连接数、同慢端注入，记录活跃/峰值线程、堆/线程栈、每秒投影数、p95/p99 步提交及健康端队列等待；尤其验证 64 局、128 个连接时 C 的新争用。A 没有吞吐/延迟或净删行数结论。 |
| 协议（只在 C） | v1 下行 7 类 → 3 类；RUNNING 恢复首组 3 帧 → 1 帧 | 用同局真实端到端抓取首组、恢复与结算，按语义比较完整战场/结果而非 JSON 字节；不把设计数字算作 A 或 B 的收益。 |

**准入 / 回退。** 可以按该锁序和所有权开 B 的独立改造，但在上述边界用例、满写隔离及资源预算有实测前不接受 B；若必须保留第二套路由表、业务锁内网络调用或无上限线程才能通过，则 `NO_GO`，保留 R3。B 只与此分支比较，逐项复跑 Core/Server、记录收益与代价；C 在 B 独立验收后再评审。均不需数据库迁移；不合并有问题的 Draft 即可继续使用 R3，已采纳的变更用普通 revert 而不是改写 R3 历史。
