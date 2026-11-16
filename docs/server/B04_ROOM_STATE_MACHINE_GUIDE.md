# B04 房间状态机｜生产源码学习指南

> **历史阶段记录：** 本文反映 B04 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。

日期：2026-11-12。初始规则提交 `31993ba`，[PR #16](https://github.com/kun520c/aircraft-war-android/pull/16)。基于 B03-A 业务提交 `88267e4` 和文档提交 `1f33205`。本次在 `be7cab1` 基线上统一锁边界，修复提交 [5d56c79](https://github.com/kun520c/aircraft-war-android/commit/5d56c792cc7902290c3b2acd88a089ec39016450) / [PR #17](https://github.com/kun520c/aircraft-war-android/pull/17)。#16/#17 已随 G03-S2 合入 main。当前网络仍只提供 WAITING 大厅及关闭通知。完成状态与实际测试见[长期进度](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)，线上消息见[协议](../PROTOCOL.md)。

> 本文保留 B04/B04 修复时点的调用建议。B06-B Draft 已有内部共享世界与 loop；B06-C 必须原子发布 RUNNING 和候选 loop，不能把下文历史 `commitStart()` 接 `openLoop()` 两段调用当作可用的生产开局方案。见 [B06-B 交接](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md#b06-c-执行权交接)。

## 1. 状态机解决什么问题

房间的状态决定“现在能做什么”。WAITING 可以加入、准备和恢复；RUNNING 表示权威战场已开始；FINISHED 表示战斗已结束，结果尚待完成保留和清理；CLOSED 表示房间不能再使用。分开 FINISHED 与 CLOSED，是为了给将来的结算与结果保留留出明确边界，本轮没有定义保留时长或实现持久化。

合法方向只有 `WAITING → RUNNING → FINISHED → CLOSED`，以及等待时房主离开/超时触发的 `WAITING → CLOSED`。CLOSED 是生命周期终态；FINISHED 只结束战斗，还允许关闭。重复转换一律拒绝，不会再启动另一局，也不把旧结束事件套到新对局上。同一绑定连接的重复 RESUME 仍按 B03-A 幂等同步。

## 2. 三个生产类各管什么

- 新增 [RoomPhase](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomPhase.java)：四个枚举值，`canTransitionTo()` 只检查状态方向，使用普通 if，不引入 State Pattern。
- 修改 [GameRoom](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/GameRoom.java)：私有 `phase`、`matchId` 保存生命周期事实。`checkStartConditions()` 检查资格，`startAfterInitialization()`、`finish()`、`close()` 在全部校验通过后修改状态。方法不再自行加锁，调用时须持所属 RoomManager 锁，`requireOwnerLock()` 会检查这一约定。
- 修改 [RoomManager](../../game-server/src/main/java/edu/hitsz/aircraftwar/server/battle/RoomManager.java)：集中管理房间、成员与生命周期。新增内部同步入口 `commitStart()`、`finishMatch()`，目前没有生产调用者。大厅方法检查 WAITING；房主关闭时先保存收件人和成员 ID，再调用 `room.close()`，最后删两份索引并生成 CLOSED 空成员快照。快照不再用临时布尔值猜状态，而是读取枚举名称和当前 matchId。

RoomManager 的房间 Map 是私有的，返回的是快照，没有向 Handler 返回可变 GameRoom。规则测试使用遵守 Manager 锁约定的模型；并发和阶段门禁测试通过真实 Manager 内部入口提交状态。反射仅用于核对索引或构造到期夹具，不是生产初始化路径。

## 3. 怎样检查开局条件

`checkStartConditions()` 依次检查：当前可以进入 RUNNING；发起人是成员且使用绑定连接；发起人是房主；恰好两人；双方有连接且 `isOpen()` 为 true；双方 ready=true。检查成功不会预占房间，稍后条件仍可能变化。

`RoomManager.commitStart()` 在自己的同步方法内复核玩家归属、绑定连接和 WAITING，再调用 `GameRoom.startAfterInitialization()` 重新检查开局资格及 matchId 非空、非空白。整个检查与修改过程不释放 Manager 锁。成功时一起写入 matchId、RUNNING，并把两人的 ready 清为 false。校验失败保留原状态、标识和成员数据。非成员返回 NOT_IN_ROOM，空标识返回 INVALID_INPUT，其他资格、重复或非法转换返回 INVALID_STATE；这些只是内部规则，当前网络 START_GAME 仍统一是未实现消息。

**非空 matchId 不能证明真实战场存在。** 方法名表达未来调用契约，不是已接通的初始化器。B05/B06 接线时必须先有真实战场、失败清理和原子提交方案，并复核当前连接与最终资格。`isOpen()` 也只能反映检查当刻的传输状态，不能识别所有静默断网。

## 4. synchronized 如何保护转换

RoomManager 的 `ready()`、`leave()`、`resume()`、断线/到期处理与内部 `commitStart()`、`finishMatch()` 都使用同一个 Manager 实例的 Monitor。最终开局条件检查与 RUNNING/matchId 提交完整地处于这一临界区。锁顺序保留 `connections → RoomManager`；GameRoom 不再有自己的同步锁，也不获取连接锁。

用户阅读初始源码时发现两把锁存在误用风险：旧 `ready()` 虽会在 `phase()` 中短暂取得 GameRoom 锁，但读完 WAITING 就释放它，后面的 ready 写入只持 Manager 锁。若未来另一路直接取得 GameRoom 锁开局，就可能在这一间隙与成员修改交错。原文档要求调用者额外持 Manager 锁，旧方法本身却未强制执行，旧模型双启动测试也没有覆盖 READY 路径。这属于未来接线风险，当前没有线上开局故障。

**检查两次仍然不够：** 如果成员修改不遵守同一把锁，它仍可发生在最后一次检查之后、写入 RUNNING 之前。共同 Monitor 才把“读条件→提交状态”和“取消准备”排成先后顺序：取消先完成，提交看到 false 并失败；提交先完成，取消随后看到 RUNNING，被 WAITING 门禁拒绝。

GameRoom 保存所属 Manager 引用，`requireOwnerLock()` 使用 `Thread.holdsLock(owner)` 检查当前线程是否已经持有这把锁。它不加锁、不等待；未持锁、仅锁 GameRoom 或锁了另一 Manager 都抛 IllegalStateException，暴露内部调用错误。成员字段只在 Manager 的私有房间索引中使用，Handler 只能拿不可变快照。我们统一现有锁，是因为成员与双 Map 本来就在这一边界内；再加更多锁反而需要维护跨锁原子性和顺序。

`RoomManagerConcurrencyTest` 通过 Manager 入口验证取消先完成、提交先完成、重复启动和关闭竞争。一次测试暂停在资格检查中，直接断言持有 Manager 锁，再观察取消线程实际阻塞于该 Monitor，解除暂停后取消返回 INVALID_STATE。测试不用 Thread.sleep；纯模型规则测试仍保留，但不再把 GameRoom 自己的 Monitor 当作并发保证。

### 未来初始化必须怎样接入

1. 在短临界区取得资格与初始化需要的候选数据，随后释放业务锁。
2. 在锁外初始化真实权威世界并取得对应的真实 matchId，不能在 Manager 或 connections 锁内运行耗时初始化。
3. 按 `connections → RoomManager` 顺序复核当前连接、成员、难度及候选战场是否仍匹配，调用 `commitStart()` 做最终资格检查和状态提交。
4. 初始化或提交失败时，在锁外回收候选资源；只有提交成功才能组织真实 GAME_STARTED，网络发送也在业务锁外。

当前没有初始化器、候选战场归属/版本检查或资源回收实现。多个候选初始化是否重复、成员变化后候选是否作废、断线/关闭后的资源处理，都须在 B05/B06 接线时实现和测试。内部提交测试只证明状态提交最多一次，不证明真实战场只初始化一次。

## 5. 为什么目前不能生成 GAME_STARTED

B04 阶段尚无双人权威世界、固定步循环、有效输入消费与战场快照；B06-A/B 已分别实现领域基础和 Draft 内部步进，但尚无生产开局和战斗网络。修改 phase 不能创造这些业务事实，所以 Handler 没有 START_GAME 分支，仍返回 ERROR/INVALID_INPUT。双方准备后继续收到 WAITING，matchId/tick 为 null，不生成 GAME_STARTED、快照或结算。

`finish()` 仅校验 RUNNING 和同一 matchId 后进入 FINISHED，未来由权威结束事件触发；客户端没有宣布胜利的入口。`close()` 只允许从 WAITING 或 FINISHED 进入 CLOSED，清空成员，已存在的 matchId 保留，供未来最终通知关联；当前 WAITING 关闭的 matchId 始终为 null，房间对象立即从 Manager 移除。

运行中断线、主动退出、异常结束、FINISHED 结果保留时长都未接入。等待房间的断线扫描会跳过其他状态，不能套用等待规则销毁战斗。B06 开放真实 RUNNING 前必须先补最小运行中结束/清理，完整保留恢复再由 B09 实现。

## 6. 在 IDEA 中重点读这五个方法

1. `RoomPhase.canTransitionTo()`：写出四条合法方向，确认重复和倒退均拒绝。
2. `GameRoom.checkStartConditions()`：跟踪房主、成员连接、人数和 ready 的判断，尝试解释每个失败分支。
3. `RoomManager.commitStart()` → `GameRoom.startAfterInitialization()`：确认检查和提交共用 Manager 锁；补读 `requireOwnerLock()` 的误用保护。
4. `RoomManager.finishMatch()` → `GameRoom.finish()`：解释权威结束事件为什么需要相同锁和 matchId。
5. `RoomManager.removeMember()`：对比房主关闭与普通成员离开，确认清理名单在 members 清空之前取得。

随后补读 `GameRoom.close()` 和 `RoomManager.requireWaiting()`。独立练习可以在 IDEA 对现有测试设置断点，观察未准备、旧连接和重复开局如何失败；不要把测试夹具的 matchId 接到客户端流程。指南已交付不等于本人已独立掌握，学习验收仍待记录。

## 7. 本轮 Java API

- `enum`：用固定集合表达状态，避免到处手写状态字符串；新增的是项目自己的 RoomPhase 类型。
- `Enum.name()`：把枚举转成现有协议的 WAITING/CLOSED 字符串，保持 JSON v1 兼容。
- `String.isBlank()`：拒绝空串和纯空白的内部对局标识，属于 JDK 标准 API。
- `synchronized`：统一锁住所属 RoomManager，锁随正常返回或异常自动释放。
- `Thread.holdsLock(owner)`：检查当前线程是否已持有指定对象的 Monitor，用于发现错误的内部调用；不会替调用方加锁。
- `new ArrayList<>(room.members.keySet())`：在关闭清空成员前保存 ID，保证还能完整删除玩家索引；沿用现有集合 API。

没有新增第三方依赖、线程池、数据库表、Redis 或外部 MQ，也没有修改单机 game-core。
