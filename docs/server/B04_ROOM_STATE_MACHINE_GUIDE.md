# B04 房间状态机｜生产源码学习指南

日期：2026-11-12。实现提交 `31993ba`，[Draft PR #16](https://github.com/kun520c/aircraft-war-android/pull/16)。基于 B03-A 业务提交 `88267e4` 和文档提交 `1f33205`。本轮新增状态规则，当前网络仍只提供 WAITING 大厅及关闭通知。完成状态与实际测试见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，线上消息见[协议](../PROTOCOL.md)。

## 1. 状态机解决什么问题

房间的状态决定“现在能做什么”。WAITING 可以加入、准备和恢复；RUNNING 表示权威战场已开始；FINISHED 表示战斗已结束，结果尚待完成保留和清理；CLOSED 表示房间不能再使用。分开 FINISHED 与 CLOSED，是为了给将来的结算与结果保留留出明确边界，本轮没有定义保留时长或实现持久化。

合法方向只有 `WAITING → RUNNING → FINISHED → CLOSED`，以及等待时房主离开/超时触发的 `WAITING → CLOSED`。CLOSED 是生命周期终态；FINISHED 只结束战斗，还允许关闭。重复转换一律拒绝，不会再启动另一局，也不把旧结束事件套到新对局上。同一绑定连接的重复 RESUME 仍按 B03-A 幂等同步。

## 2. 三个生产类各管什么

- 新增 [RoomPhase](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomPhase.java)：四个枚举值，`canTransitionTo()` 只检查状态方向，使用普通 if，不引入 State Pattern。
- 修改 [GameRoom](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java)：私有 `phase`、`matchId` 保存生命周期事实。`checkStartConditions()` 检查资格，`startAfterInitialization()`、`finish()`、`close()` 在全部校验通过后修改状态。当前生产只调用 `close()`；开局和结束方法没有生产调用者。
- 修改 [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)：仍管理房间、成员与玩家归属。大厅方法检查 WAITING；房主关闭时先保存收件人和成员 ID，再调用 `room.close()`，最后删两份索引并生成 CLOSED 空成员快照。快照不再用临时布尔值猜状态，而是读取枚举名称和当前 matchId。

RoomManager 的房间 Map 是私有的，返回的是快照，没有向 Handler 返回可变 GameRoom。测试通过独立模型或测试反射准备未来状态，不是生产初始化路径。

## 3. 怎样检查开局条件

`checkStartConditions()` 依次检查：当前可以进入 RUNNING；发起人是成员且使用绑定连接；发起人是房主；恰好两人；双方有连接且 `isOpen()` 为 true；双方 ready=true。检查成功不会预占房间，稍后条件仍可能变化。

`startAfterInitialization()` 在同一同步方法内重新检查资格，再检查初始化结果的 matchId 非空、非空白。成功时一起写入 matchId、RUNNING，并把两人的 ready 清为 false。校验失败保留原状态、标识和成员数据。非成员返回 NOT_IN_ROOM，空标识返回 INVALID_INPUT，其他资格、重复或非法转换返回 INVALID_STATE；这些只是内部规则，当前网络 START_GAME 仍统一是未实现消息。

**非空 matchId 不能证明真实战场存在。** 方法名表达未来调用契约，不是已接通的初始化器。B05/B06 接线时必须先有真实战场、失败清理和原子提交方案，并复核当前连接与最终资格。`isOpen()` 也只能反映检查当刻的传输状态，不能识别所有静默断网。

## 4. synchronized 如何保护转换

RoomManager 的同步方法使用同一实例锁，保护成员、容量和两个 Map 的一致性，当前锁顺序为 `connections → RoomManager → GameRoom`。GameRoom 的同步方法使用该房间对象的 Monitor，使状态检查与转换不可被另一个模型转换插入；两个线程同时调用开局方法时，第一个把 WAITING 改成 RUNNING，第二个便返回 INVALID_STATE。

这两把锁各有职责：GameRoom 的锁只保护生命周期规则调用，不能代替 RoomManager 对成员和双索引的管理。受管对象的所有业务访问仍必须持 RoomManager 锁，未来开局也不能绕过这一约束。GameRoom 不回调 Manager 或 Handler，避免反向拿锁；转换方法没有 send/close 网络操作。原来的网络发送仍在业务锁外，CAS/队列逻辑未改动。

模型双线程测试验证的是同一对象只能转换成功一次，不证明未来真实战场只能初始化一次。后者在 B05/B06 接入时还需要覆盖初始化与成员变化、连接替换、关闭并发、初始化失败后的资源清理。

## 5. 为什么目前不能生成 GAME_STARTED

当前没有双人权威世界、固定步循环、有效输入消费与战场快照。修改 phase 不能创造这些业务事实，所以 Handler 没有 START_GAME 分支，仍返回 ERROR/INVALID_INPUT。双方准备后继续收到 WAITING，matchId/tick 为 null，不生成 GAME_STARTED、快照或结算。

`finish()` 仅校验 RUNNING 和同一 matchId 后进入 FINISHED，未来由权威结束事件触发；客户端没有宣布胜利的入口。`close()` 只允许从 WAITING 或 FINISHED 进入 CLOSED，清空成员，已存在的 matchId 保留，供未来最终通知关联；当前 WAITING 关闭的 matchId 始终为 null，房间对象立即从 Manager 移除。

运行中断线、主动退出、异常结束、FINISHED 结果保留时长都未接入。等待房间的断线扫描会跳过其他状态，不能套用等待规则销毁战斗。B06 开放真实 RUNNING 前必须先补最小运行中结束/清理，完整保留恢复再由 B09 实现。

## 6. 在 IDEA 中重点读这五个方法

1. `RoomPhase.canTransitionTo()`：写出四条合法方向，确认重复和倒退均拒绝。
2. `GameRoom.checkStartConditions()`：跟踪房主、成员连接、人数和 ready 的判断，尝试解释每个失败分支。
3. `GameRoom.startAfterInitialization()`：观察先校验后修改，以及同步方法内再次检查资格的意义。
4. `GameRoom.finish()`：解释为什么仅状态正确还不够，还须验证事件的 matchId。
5. `RoomManager.removeMember()`：对比房主关闭与普通成员离开，确认清理名单在 members 清空之前取得。

随后补读 `GameRoom.close()` 和 `RoomManager.requireWaiting()`。独立练习可以在 IDEA 对现有测试设置断点，观察未准备、旧连接和重复开局如何失败；不要把测试夹具的 matchId 接到客户端流程。指南已交付不等于本人已独立掌握，学习验收仍待记录。

## 7. 本轮 Java API

- `enum`：用固定集合表达状态，避免到处手写状态字符串；新增的是项目自己的 RoomPhase 类型。
- `Enum.name()`：把枚举转成现有协议的 WAITING/CLOSED 字符串，保持 JSON v1 兼容。
- `String.isBlank()`：拒绝空串和纯空白的内部对局标识，属于 JDK 标准 API。
- `synchronized`：本轮沿用的 Java 关键字，不是新框架。锁随正常返回或异常自动释放；不需要手动 unlock。
- `new ArrayList<>(room.members.keySet())`：在关闭清空成员前保存 ID，保证还能完整删除玩家索引；沿用现有集合 API。

没有新增第三方依赖、线程池、数据库表、Redis 或外部 MQ，也没有修改单机 game-core。
