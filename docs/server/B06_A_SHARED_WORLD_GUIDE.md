# B06-A｜双玩家共享世界与只读快照

> **历史阶段记录：** 本文反映 B06-A 交付时的实现范围、当时尚未开发项和原测试结果，不代表项目最新进度。当前请看[中文文档导航](../文档导航.md)和[长期进度表](DEVELOPMENT_PROGRESS_AND_ROADMAP.md)。B06-B/C/D、B07、B09 已在未合并 Draft 链交付后端能力；main 仍以 B06-A 与 G03 为边界。
> B06-A 当时只交付双玩家模型、真实 HP 与不可变快照；当时没有权威移动、网络 Boss 战或恢复。今天这些后续能力已在 B06-B/C/D、B07、B09 Draft 链实现，不能倒写为 B06-A 原验收成果。

[PR #20](https://github.com/kun520c/aircraft-war-android/pull/20)（B06-A 阶段 base 为 `refactor/server-joystick-input`，后随 G03-S2 合入 main）。实现固定在 [f60cc68](https://github.com/kun520c/aircraft-war-android/commit/f60cc689fb9d5d87b3914722b9a570e0988806bf)；[实际构建、用例数量与环境限制](DEVELOPMENT_PROGRESS_AND_ROADMAP.md#b06-a-shared-world)集中维护于进度文档。B05 档案补录是独立提交 `964f9e9`。

以下为 B06-A 阶段记录，文中“本阶段/当前/尚未完成”限定于当时。2026-11-15 复核：B06-A 已合入 main；B06-B 已在 [Draft PR #23](https://github.com/kun520c/aircraft-war-android/pull/23) 完成内部移动与快照执行权，但尚未合并；B06-C/D 未实现。后续精确坐标和内部 loop 见 [B06-B 实现指南](B06_B_AUTHORITATIVE_MOVEMENT_GUIDE.md)及[D01 状态入口](DOCUMENTATION_ALIGNMENT_20261115.md)。

## 源码取舍：新增世界，组合复用

选择 B：在 `game-core` 的 `core.world` 包新增 `SharedWorld`，复用 `HeroAircraft`、`LogicField`、`EntityKind`、`EntityView.of()`，不改变单机入口。Core 继续使用 Java 21 工具链和 `--release 11`，无 Spring、WebSocket、数据库或 Android 依赖。

方案 A 直接扩大 `CoreWorld` 会牵涉其唯一 `hero`、敌机/子弹集合、随机源、计分、碰撞短路与终局判定；`WorldView` 和 `HeroStatusView` 也是单英雄/HUD 结构。它不是增加一个列表就能安全完成的改动。M12 的绑定原子性、深不可变视图与单机回归应保留，见 [M12 审查](../core-migration/M12_FINAL_CORE_AUDIT.md) 与 [迁移计划](../MIGRATION_PLAN.md)。

`AbstractDifficultyRules` 不只是参数对象：它持有 `CoreWorld bound`/安装状态，`apply()` 写入单机世界，`advanceFrame()` 返回单机 `WorldView`。简单/普通/困难初始生命分别为 1200/1000/800（普通来自父类钩子）；这些不能靠创建临时单机世界间接套到多人世界。B06-A 采用**调用者显式传入正数初始生命**，这是服务端初始化参数，不接受客户端血量，不把英雄默认 1000 宣传为已应用完整难度规则。后续需要难度接入时再提取无状态参数能力，本轮不复制三档规则或碰撞流程。

这里只创建一个共享世界、两个各自独占的真实英雄；不拼接两个 `CoreWorld`，不修改旧 `moveHero(x,y)` 和单英雄视图。`SharedWorld` 不接收昵称或网络会话，仅接收已验证的两名玩家 UUID，因此同名不会合并身份。

## 所有权与后续调用约定

世界的可变实体只由世界持有。由外部串行调用世界修改、单人查询和整局快照；单一写入者契约不表示任意线程安全。未来世界计算和复制必须放在**同一房间执行权内、共享业务锁外**。不可变快照可以安全传递，但复制过程不能与修改任意并发。

Handler 不得直接调用伤害入口或修改飞机；Core 不接收 `GameRoom`/`RoomManager` Monitor，也不持连接。`connections → RoomManager` 仍是房间锁顺序；共享锁内不做网络/数据库 I/O 或完整世界计算。当前 `tickOnce()` 返回就释放 CAS，不能在返回后把结果交给另一个线程更新世界。

本阶段没有世界步进，因此不提供空 `step()` 或伪造 tick。B06-C 将由房间循环提供每局唯一的逻辑步序列，两名玩家随同一个世界一起推进，不各自持有独立游戏时间。

## 新增生产类型与调用链

- `SharedWorld`：校验后创建完整世界，私有 `LinkedHashMap<UUID, PlayerAircraft>` 保存确定顺序；私有内部类仅关联 entityId 与独占的 `HeroAircraft`，不重复维护 HP、坐标或死亡标志。
- `PlayerAircraftView`：final 类，保存不可变 UUID、局内 entityId、已有不可变 `EntityView`。不返回飞机、策略或可变引用。
- `SharedWorldView`：final 类，保存 matchId 与复制后的只读双玩家列表；列表元素和嵌套实体视图也不可变。旧 `WorldView`/HUD 含义不变。

初始化链：可信服务端两名玩家 UUID 与初始生命 → `SharedWorld.create()` → 复制成员顺序并完成数量/身份/参数/出生校验 → 创建两架 `HeroAircraft` → 返回完整世界。matchId 标识对局，playerId 标识账号，entityId 只在局内稳定唯一，外部实体键使用 `(matchId, entityId)`。当前每局按顺序分配 1、2；未来共享敌机等实体必须继续使用同一局内分配规则，不能与玩家 ID 冲突。matchId 唯一性与成员认证由未来服务端协调器保证，这个工厂不承担全局登记、身份认证或并发重复开局去重。

出生规则：固定逻辑场地 512×768，英雄逻辑宽高 100×83；成员 1 中心为 `(170, 685)`，成员 2 为 `(341, 685)`，按完整逻辑矩形检查场地边界并留出横向间距。奇数高度以半尺寸 41.5 检查，不借用碰撞压缩盒掩盖越界。该多人出生规则不改变单机鼠标边界。当前位置唯一权威值仍是 `HeroAircraft` 继承的整数中心；本轮未引入小数精度层，B06-B 如有需要应明确余量与实体坐标的提交关系。

状态修改链：未来可信领域计算裁定伤害 → `applyDamage(playerId, damage)` → `requirePlayer()` → `HeroAircraft.decreaseHp()`，沿用非负伤害、HP 下限 0 与死亡失效。最大生命不变，0 伤害不改状态，负伤害拒绝；未知或空 playerId 的查询/修改均抛 `IllegalArgumentException`。这不是 setter，不能借负伤害回血，也不负责命中、无敌、伤害归属或结算；这些仍属 B07。当前没有网络调用者。

快照链：`snapshot()` 顺序读取两架真实飞机 → `PlayerAircraft.view()` → `EntityView.of(hero)` 复制值 → `SharedWorldView` 再复制并封装只读列表。一次返回两名玩家的一致状态；`playerView()` 同样只返回复制值，但两次独立查询不能代替整局快照。只表达实际身份、位置、尺寸、生命和实体有效状态，不伪造得分、敌机、Boss、结算或步号。

最小领域调用示例（在同一个串行执行范围内）：

```java
SharedWorld world = SharedWorld.create(matchId, Arrays.asList(hostId, guestId), 900);
SharedWorldView s1 = world.snapshot();
world.applyDamage(hostId, 100); // 已裁定的领域伤害，不是客户端报文
SharedWorldView s2 = world.snapshot();
// s1 中房主仍为 900 HP，s2 为 800 HP；队友仍为 900 HP。
```

`900` 只是显式初始化参数示例，不新增第四档难度。工厂只用自身局部数据，校验失败抛异常，不会返回只登记一个玩家的可用世界，也不会改动入参。它从未修改 RoomManager 的 RUNNING 状态；候选世界初始化成功不意味着正式对局已发布。

## 在 IDEA 中重点读这五个方法

1. `SharedWorld.create()`：先校验、后创建，为什么复制成员列表、为什么不接收 nickname/session/HeroAircraft。
2. `validateSpawns()`：声明边界，复用逻辑尺寸，避免只验证中心坐标。
3. `applyDamage()`：从账号定位独占实体，复用现有生命规则，避免第二套可变 HP。
4. `snapshot()`：同一次串行调用复制两名玩家；追到 `EntityView.of()`，解释历史快照为何不变。
5. `SharedWorldView` 构造器：先复制列表再包装只读，结合元素 final 字段理解深不可变，而不是只阻止 add/remove。

需要掌握的 Java API：`UUID.equals()` 按值比较账号；`new ArrayList<>(source)` 防御性复制；`LinkedHashMap` 保持插入顺序；`Map.get()/entrySet()` 查询及确定顺序遍历；`Collections.unmodifiableList()` 只限制结构修改，深不可变仍依赖元素；`private` 构造器/静态工厂与 `final` 字段防止引用泄漏。没有新框架、record、同步锁或后台线程。源码指南交付不代表本人掌握，本轮初始化、所有权与快照仍待复盘及独立修改验收。

## 未接通能力与交接条件

**双玩家世界模型和快照基础已实现，尚未接通可玩的联机战场。B06-A 双玩家世界基础完成，B06-B/C/D 尚未完成。**

- B06-B（B06-A 阶段交接要求）：沿用 `axisX/axisY` 的有限 `[-1,1]` 分量和 360° 连续方向；径向长度 <=0.1 时停止普通移动，死区外归一化，以服务端固定基础速度积分，不能用消息数量加速。处理持续方向、边界和安全停止；回中不擅自改变 DASH，队列 TTL 与采纳方向有效期分开，连接失效既拒绝旧输入也清除旧方向。同一步转向、回中、DASH 顺序与轨迹取舍要明确，多条输入不能各积分一次完整 40 ms。速度、控制超时和刷新频率待该阶段确认。
- B06-C：协调候选初始化、成员版本/连接/难度最终复核、失败回收和世界/循环/RUNNING 原子发布；处理多个候选并发及重复开局，再在同房执行权内推进世界、接受控共享调度。仅构造一个世界没有解决这些事务问题。
- B06-D：真实游戏消息、快照广播、最小结束与断线/退出/异常清理闭环。START_GAME 只有在真实世界、运行循环、失败回收和最小终止清理均形成闭环后才开放；本 PR 保持 START_GAME/MOVE_INPUT/ACTION_INPUT 原拒绝行为。不可变领域视图不是已经冻结的网络 JSON 格式。
- B07：共享敌机、子弹、Boss、命中与伤害归属及完整结算。排行榜、持久化战绩与运行中重连也未在本阶段实现。

未修改 Android 或 legacy-desktop，未加入 Redis、MQ、Actor 或其他架构层。Core 公共接口的跨端使用仍须双方审核。
