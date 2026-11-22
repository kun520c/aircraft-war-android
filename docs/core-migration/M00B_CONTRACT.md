# M00B｜最小公共契约

> **历史记录说明（2026-11-15）**：本文的“当前”“Draft”“尚未合并”及实现范围保留撰写时点。PR #7/#8 后续已合入 main；多人增量与最新 Git、验证边界见 [D01 文档对齐收据](../server/DOCUMENTATION_ALIGNMENT_20261115.md)。本文不代表 Android 设备或多人功能已验收。

状态：几何、单例范围、课程模式的可追踪实现、8 秒火力和困难模式英雄射击周期的方向已经确认。其余输入、补步、双人结算和未定数值公式仍待确认。本文只约定 C01、C03、C04 的最小设计，供 M01 使用。它不修改 `docs/PROTOCOL.md`，本轮也不创建实现类。

基线是 `origin/main` 的 `95ab5846d45ebc17f1d29594de0ad3caad023f45`（PR #2，M00A）。撰写时 PR #1 仍未合并，head 为 `docs/taskbook-sync-20261109` 的 `eafd9a0c1664648a80ca3664c4f5cad1900c0a4f`。PR #1 里的 `matchId`、玩家 `entityId`、最后一击得分、协作 Boss 结束和 `ranked` 只作差异参考。

`game-core` 当前生产源码只有 `Difficulty`。构建使用 `--release 11`。下面的 Java 签名是设计示例，本轮不创建类。

## 目标与不变量

- 桌面已固定的几何继续成立：512×768、中心点、向零截断、整数碰撞顺序、相切不命中。M00A 的 30 条碰撞期望和运动用例不改。
- 一局一份可变状态，一名玩家一份英雄实例。新核心不再提供进程内静态英雄。`legacy-desktop` 里的饿汉式单例保持原样，作为桌面单局设计的历史证据。
- 核心只提供纯 Java 11 的步进和值对象。Swing `Timer`、Android `Handler`、WebSocket、鉴权和 JSON 留在调用方。
- Android 单机由本地调度者调用；服务端每个房间由一个执行者串行调用。房间之间不共享英雄、实体列表或 `Random`。
- 客户端拿到的是复制出来的不可变快照。血量、坐标和分数以快照为准；音效事件不能反向修改规则。

## A. 坐标与几何

逻辑场来自 `Main.WINDOW_WIDTH = 512`、`Main.WINDOW_HEIGHT = 768`。原点在左上，x 向右，y 向下。实体字段 `locationX`、`locationY` 是中心，不是左上角。桌面绘制用中心减去图片宽高各自的整数半值。

| 概念 | 语义 |
| --- | --- |
| 逻辑像素 | 碰撞、移动和输入使用的整数坐标。桌面窗口像素与它 1:1。 |
| 速度 | `speedX`、`speedY` 是每个逻辑步累加一次的整数像素。40 ms 只决定外部多久调用一次，速度不按毫秒积分。 |
| 余量 | 每实体各有 `remainderX`、`remainderY`。缩放或减速产生的小数留到下一步。 |
| 状态计数 | 冻结、减速、冲刺、无敌、冷却、生成和射击周期都按逻辑步计数。`Integer.MAX_VALUE` 表示永久冻结，该值不递减。 |

截断沿用 `setLocation`：

```java
this.locationX = (int) locationX;
this.locationY = (int) locationY;
```

`(int)` 向零截断。M00A 已固定：`12.9 → 12`，`-3.9 → -3`，`-0.9 → 0`，`0.9 → 0`。`Math.floor(-3.9)` 会得到 `-4`，不能替换。

共享位移沿用 `move(int horizontalDirection)`：

1. `freezeTicks > 0` 时不移动。除永久冻结外，本步把冻结计数减 1，并且不减少 `slowTicks`。冻结的最后一步仍然不移动。
2. `factor = speedScale * (slowTicks > 0 ? slowFactor : 1.0)`。
3. `deltaX = horizontalDirection * speedX * factor + remainderX`，`deltaY = speedY * factor + remainderY`。
4. `stepX = (int) deltaX`，`stepY = (int) deltaY`，中心加上这两个整数，余量改成 `delta - step`。
5. 本步确实移动后，`slowTicks > 0` 才减 1。

`getSpeedY()` 在冻结时返回 0，否则返回 `(int) (speedY * factor)`。它不包含余量。射击迁移时子弹初速继续使用这个已截断的整数。

M01 要保留并测试的边界，全部用中心判断：

- 普通反弹：移动后 `x <= 0` 或 `x >= 512` 时，`speedX` 取反，横向余量清零，坐标保持移动后的值，可以落在场外。用例包括 `(3,-3) → 0`、`(1,-3) → -2`、`(509,3) → 512`、`(511,3) → 514`，再走一步回到起点。
- 普通敌机、精英和道具：中心 `y >= 768` 时失效。`y` 从 766、速度 1 出发时，767 仍有效，768 失效。
- 子弹在调用共享 `forward` 之后检查：`x <= 0`、`x >= 512`、`y <= 0`，或原始 `speedY > 0 && y >= 768`。向上的子弹到达 `y = 768` 时仍然有效。`(200,769)`、速度 `(0,-1)` 走一步后位于 `(200,768)`，并且继续存活。冻结只跳过共享位移中的反弹；`BaseBullet` 随后仍执行自己的出界检查。

下列行为已经由 M00A 固定，但 M01 第一批不实现，后续移植时保持原样：

- 精锐和王牌先处理冻结；未冻结时才增加转向计数，并用 `Math.random()` 决定是否反向。越界时把中心钳到 1 或 511。冻结步不做钳制，也不增加转向计数。
- Boss 不走 `move()`。它执行 `locationX += speedX * moveDirection`，越界时同样钳到 1 或 511。`onFreeze()` 为空。Boss 没有横向余量。
- 英雄冲刺不走 `move()`。`dashTicks > 0` 时每步 `locationY += -25`，再把 y 限制到不小于 0。
- 英雄出生中心是 `(512 / 2, 768 - 83) = (256, 685)`。83 是 `hero.png` 的整张高度，不是半高。视觉底部因此离逻辑底边还有空隙。这个差值保持不变。
- 敌机出生 x 使用 `(int) (random * (512 - imageWidth))` 直接作为中心。生成逻辑不在 M01。

尺寸和图片分开。13 种实体的逻辑宽高就是 [M00A_SPRITES.csv](M00A_SPRITES.csv) 里的像素值，例如英雄 100×83、普通敌机 75×50、英雄弹 10×25、火力道具 35×33。背景图不进入命中盒。Android 可以缩放 Bitmap，碰撞仍读这张逻辑表，不读 `Bitmap.getWidth()`。

碰撞沿用 `crash` 的运算顺序。飞机使用纵向除数 2，子弹和道具使用 1。四个比较都是严格不等号：

```java
int widthTerm = (otherWidth + ownWidth) / 2;
int heightTerm = (otherHeight / otherHeightDivisor + ownHeight / ownHeightDivisor) / 2;
boolean hit = otherX + widthTerm > ownX
        && otherX - widthTerm < ownX
        && otherY + heightTerm > ownY
        && otherY - heightTerm < ownY;
```

先把两张宽度相加再整数除 2。横向不能先各自除 2。纵向先按各自的除数做整数除法，再把两个结果相加，最后再整数除 2。距离等于阈值时不命中。

M00A 的人工 5×5 与 7×7 飞机用来锁住这个顺序。横向阈值是 `(5 + 7) / 2 = 6`：间距 5 命中，间距 6 不命中。若先除后加，`5 / 2 + 7 / 2 = 5`，间距 5 会被算成相切。纵向有效高度是 `5 / 2 = 2` 和 `7 / 2 = 3`，阈值是 `(2 + 3) / 2 = 2`：间距 1 命中，间距 2 不命中。若把两个原始高度先加再除 4，阈值变成 3，间距 2 会被算成命中。

真实素材的阈值也与 [M00A_COLLISIONS.csv](M00A_COLLISIONS.csv) 一致。英雄对普通敌机的横向阈值是 `(100 + 75) / 2 = 87`，纵向阈值是 `(83 / 2 + 50 / 2) / 2 = 33`。英雄对非飞机火力道具的纵向阈值是 `(33 / 1 + 83 / 2) / 2 = 37`。左右对调的结果相同。这些边缘值保持不变。

Android 的等比缩放、留边和触摸反算属于客户端。进入核心的已经是逻辑坐标。

## B. ID 与状态归属

旧英雄在类加载时创建唯一静态对象，初始血量写死为 1000。`Game` 构造函数取出这个对象并调用 `resetForGame`。普通火力和超级火力的 `activate()` 也通过 `getInstance()` 修改它的射击策略。同一进程里的第二个 `Game` 会重置这一架英雄上的血量、位置、弹道和冲刺计时。这个唯一对象也保存不了两名玩家各自的状态。

标识分成三层：

| 标识 | 表示 | 唯一范围 | 重连 | 重用 |
| --- | --- | --- | --- | --- |
| `matchId` | 一次对局 | 由创建者保证，核心不查数据库 | 同一局保持不变 | 新的一局使用新值 |
| `playerId` | 玩家身份 | 调用方分配。单机可用 `"local"`，联机使用会话标识 | 保持不变 | 核心不回收，也不把两个玩家合成一个 |
| `entityId` | 一架飞机、一发子弹或一件道具 | 仅在所属 `matchId` 内唯一 | 活着的对象保持原值 | 本局删除后不再发给新对象 |

`playerId` 回答“是谁”。`entityId` 回答“场上哪一个对象”。玩家在开局前没有飞机；开局后每人有一架英雄，英雄另有自己的 `entityId`。玩家得分、等级和经验记在玩家状态上。英雄的中心、血量、余量、冻结和减速记在实体上。快照里的玩家视图同时带这两个标识，但模拟过程中只有一份血量，放在英雄实体上。

子弹在创建时复制 `ownerEntityId`。发射者后来失效，这个值仍保留到子弹被移除。玩家子弹同时有 `ownerPlayerId`；敌弹的 `ownerPlayerId` 为空。旧代码没有所有者字段，只是把子弹放进 `heroBullets` 或 `enemyBullets`。新核心用所有者表达这个区分，不再靠全局英雄。

每局对象自己持有：

- 一个 `Random`。调用者传入种子。核心规则不调用 `Math.random()`。
- 玩家表和实体表。
- `elapsedTicks`、暂停和结束标记。

局与局之间没有可变静态英雄、静态战场或共享随机源。服务端重连期间只要原来的对局对象还在，三个标识和其余量都不变，再导出一张新快照。核心不负责令牌、心跳和连接接管。Android 进程如果已经销毁，单机对局随之消失；快照不是存档格式。

`entityId` 使用本局从 1 递增的十进制字符串，按创建顺序分配。英雄在对局构造时按玩家加入顺序分配。展示层若要写成草案里的 `e-21`，放在 JSON 适配器，不写进规则。

### 单例迁移

实验一第 15 页的场景是桌面游戏每局只有一架英雄机，并用单例提供全局访问点。第 16–17 页的饿汉式、懒汉式和双重检查锁是参考写法。当前桌面代码采用饿汉式：类加载时创建唯一对象，`Game` 和两种火力道具都通过 `getInstance()` 修改它。

这是需求变化带来的设计适配，不是删除英雄机规则。本学期任务书要求一个服务端进程同时容纳多个房间，每个房间两名玩家。新核心不能让这些玩家共用同一个静态字段。每个对局创建自己的英雄实例，单机仍是一架，联机是每个 `playerId` 一架。旧桌面源码继续保留原来的单例，供对照，不在本轮修改。

旧代码没有第二名英雄，因此不存在英雄相撞、友军子弹或击毁归属的实现。这些多人规则尚未批准，本轮不定义。M01 只验证一名玩家和两个独立对局。

## C. 输入契约

> 历史设计，2026-11-14 补注：本节的目标坐标、拖动覆盖和单批应用顺序来自旧桌面鼠标迁移提案。作为联机控制方案，它已被 B05.1 的 `axisX/axisY` 360° 摇杆方向协议取代，不能用于解释当前 Android 多人玩法。现行约定见 [PROTOCOL.md](https://github.com/kun520c/aircraft-war-android/blob/b0d957d7a2442a2890fd0e2205f6674aec89ce17/docs/PROTOCOL.md#b06-joystick-movement)。B06-B 已实现内部方向保持、死区、归一化、固定速度和安全停止；完整离散动作仍待战斗规则接入。旧单机 `CoreWorld.moveHero(x, y)` 继续保留鼠标位置控制语义，不随本次协议重构修改。下文保留为历史记录，不是现行网络输入规范。

核心不读取鼠标、触摸或键盘。调用方提交已经标明 `playerId` 的意图：

- 移动：有限的逻辑坐标 `targetX`、`targetY`。
- 冲刺：一次请求，没有坐标。
- 以后的动作继续作为独立意图，不塞进移动坐标。

射击由射击周期自动产生，不是玩家输入。暂停由调度者调用 `setPaused`，也不是玩家意图。单机在切后台时暂停整个对局。共享战场不因为一部手机切后台而暂停；那名玩家只是不再送来新意图。掉线后是否停止这名玩家的自动射击，旧代码没有对应实现，本轮不决定。

旧输入发生在两次 `step()` 之间，因为 Swing 事件和 `Timer` 都在 EDT 上串行运行：

- 拖动在未暂停、未冲刺且 `0 <= x <= 512`、`0 <= y <= 768` 时立刻 `setLocation`。越界则整次忽略，不把坐标夹进场内。
- 暂停、冲刺中或结束后的拖动直接返回，不保存。
- 空格在未暂停且未结束时调用 `startDash()`。冷却、冲刺或无敌剩余时，方法自己返回。

新的等价顺序是：调度者把两次步进之间收到的意图按到达顺序组成一批，在下一次 `step` 的最开始应用。

1. 对局已暂停或已结束：整批丢弃，不改坐标，不登记冲刺，不增加 tick。已经送达的序号记为见过，恢复后不补放这批拖动。
2. 按列表顺序处理仍有效的意图。`inputSeq` 小于或等于该玩家在本局已接受的序号时，视为重复或过期，丢弃。大于已接受序号时可以留下空洞，不在核心里等待缺失包。
3. 移动：当前已经在冲刺，或本批前面已经登记冲刺时，忽略。坐标必须是有限数，并且落在闭区间 `[0,512] × [0,768]`。合法坐标按向零截断写入中心；非法坐标不夹紧，但序号仍然记为已处理。
4. 冲刺：只登记状态并记住登记时的中心。同一步里稍后的英雄 `forward()` 才消耗 `dashTicks` 并移动。登记后，本批里更晚的移动被忽略。

因此同一批里“先拖后冲”会从新位置起跳，“先冲后拖”不会被拖动改写。多次拖动依次覆盖，最后一次合法拖动留下。这和 EDT 上连续事件的结果一致。

服务端执行者只把已经验证过连接身份的意图放进这批列表，并写入服务端认可的 `playerId`。核心不解析访问令牌。列表里的 `matchId` 必须等于当前对局，否则丢弃。Android 单机适配器先把触摸点反算成逻辑坐标，再生成意图。

## D. 固定逻辑步

旧周期是 `TICK_MILLIS = 40`。`Timer` 每次回调调用一次 `step()`，类内没有补步循环。核心改成由调用方主动调用：

```java
public final class StepCommit {
    private final boolean advanced;
    private final WorldSnapshot snapshot;
    private final List<WorldEvent> events;
}
```

`step` 被调用一次，最多推进一个逻辑步。它不睡眠，不注册 `Timer` 或 `Handler`，也不读取 `System.nanoTime`。Android 用本地调度器在未暂停时大约每 40 ms 调用一次。服务端一个房间只由它自己的执行者调用；线程池可以同时跑多个房间，因为房间之间没有共享的可变对局对象。

成功推进一步的顺序与 `Game.step()` 相同。绘制、背景滚动、音效和排行榜弹窗不进入核心。

1. 应用本节 C 的输入批次。
2. `elapsedTicks` 加 1。第一步结束后它是 1。
3. 读取难度递进值。旧实现这里只比较并打印日志，实际倍率在生成时读取。
4. 尝试生成 Boss，然后处理普通敌机生成计数。计数在容量判断之前增加；容量已满时不重置。这个边缘行为以后原样迁移。
5. 先推进英雄射击计数，再推进敌机射击计数。本步新创建的子弹立刻留在列表里。
6. 先移动英雄弹，再移动敌弹。新弹在同一步移动。
7. 先英雄 `forward()`，再敌机，再道具。冲刺位移发生在这里。
8. 碰撞阶段依次是敌弹、英雄弹、机身、道具。敌弹击中无敌英雄时不扣血，但这发敌弹仍然失效。敌弹打死英雄后，后面的碰撞阶段不再执行。机身碰撞若已致命，不再拾取道具。英雄弹按 `heroBullets` 的顺序逐发处理，每发只结算 `enemyAircrafts` 里第一架仍有效且重叠的敌机。这些阶段的提前返回不跳过清理和结算。
9. 移除已经失效的子弹、敌机和道具。英雄对象保留，血量可以为 0。
10. 英雄血量已经不大于 0 时，把对局标为结束。旧桌面随后停表并打开录入框；核心只给出结束标记和本步事件。

伤害文字在旧代码里位于碰撞之前，属于画面提示。它不进入权威状态。

暂停或结束后再次调用 `step` 时，`advanced == false`，tick 不变，事件为空。调度者在卡顿后调用几次，核心就前进几步；核心自己不累计墙钟债务。桌面监听器也是一次回调一步。建议 Android 和房间执行者在一次唤醒时只调用一步，避免把停顿补成一段加速。这个上限属于调度策略，还需要两人确认。

随机回放的条件是：同一个种子、同一玩家加入顺序、同一串输入批次，以及相同的调用次数。当前桌面做不到这一点。精锐、王牌和 Boss 的初始方向与转向直接调用 `Math.random()`，不走 `Game` 注入的 `Random`。迁移这些类之前，不能把“记录 Game 的种子”说成整局可回放。

火力道具保留真实经过时间 8 秒。这个数字来自 `FIRE_DURATION_NANOS`，实验五只写“持续指定时长”，指导书和课件都没有指定 8 秒或 200 步。已确认的语义是：用可注入的单调时间源计满 8 秒后恢复直射；暂停时保存剩余时间，恢复后继续计时。到期检查由对局执行者在步边界应用。异步任务不得直接修改共享战场的实体、分数或列表。因此不把 8 秒改写成 200 个活跃逻辑步。

### 模板方法

实验六第 13 页要求用模板方法实现简单、普通、困难，并把游戏主流程做成算法骨架。银行示例只是参考，不必照搬类名。当前 `action()` 虽是 `final`，但只启动音乐和 `Timer`；固定顺序实际在 `step()`，三档差异在子类钩子里。

新核心保留可识别的模板方法结构：抽象规则基类用一个 `final` 方法固定本节 D 的阶段顺序，`Easy`、`Medium`、`Hard` 子类只覆盖指定钩子，例如生成周期、射击周期、Boss 资格、Boss 血量倍率和敌机倍率。不能把难度只做成一组可替换的策略对象，然后把这种组合称为模板方法。本轮只写这个约束，不创建类，也不替换现有的 `Difficulty` 枚举。

### 射击周期差异

已确认：新核心的困难模式里，英雄机射击周期随难度递进而延长，不沿用 `HardGame.getShootCycle()` 的 `Math.max(8, 14 - step)`。实验一第 6 页“游戏难度设定”写明要延长英雄机射击周期。此前把这句话记成第 4 页，与 PDF 不符；第 4 页是敌机角色表。该句同时提到普通模式，但本次只确认困难模式的英雄机方向。

必须同时保留这些差异，且不得在 M01 里实现或改写公式：

- 实验六第 8–9 页要求困难模式改变英雄机和敌机的射击周期，但没有写延长或缩短。
- 实验一第 6 页把普通模式也写入同一句射击周期描述。实验六第 8 页的普通模式随时间只列敌机产生周期、速度和血量，没有再列射击周期。二者不能混成同一条已定规则。
- 敌机射击周期的增减方向，以及英雄机、敌机的最终数值公式，都还没有批准。当前 `HardGame` 让双方共用逐渐变短的周期，这只说明旧代码做了什么。

## E. 快照与事件

每局在构造完成后就可以读取 tick 0 的快照。每次 `advanced == true` 的提交再产生一张新快照。tick 等于提交后的 `elapsedTicks`，因此第一张步进快照是 1。`docs/PROTOCOL.md` 说 tick 从 0 开始，和“开局前的初始快照”一致；传输层是否每步都广播，由以后的 C05 决定。核心每次成功步进都产出快照。

`WorldSnapshot` 至少包含：

- `matchId`、`tick`、`gameOver`。
- 玩家视图：`playerId`、英雄 `entityId`、中心 `x`/`y`、`hp`、`maxHp`、`score`。死亡当步仍保留该玩家，血量为 0。
- 实体视图：`entityId`、`kind`、中心、飞机的 `hp`/`maxHp`、子弹的 `ownerEntityId` 和 `ownerPlayerId`。
- 清理之后已经失效的敌机、子弹和道具不再出现。Boss 仍是实体列表中的一项，并用单独的 `bossEntityId` 指向它；没有 Boss 时该字段为 `null`。协议草案把 Boss 从敌机数组里拆出，这个拆分留在 JSON 适配器。

`kind` 使用 13 个实体名，与尺寸表一致。列表按创建顺序排列，不使用 `HashMap` 的遍历顺序。玩家顺序就是加入顺序。

快照是深不可变的值：

- 字段为 `private final`，没有修改方法。视图元素自身也不可变，只保存基本值和字符串。
- 先把每个玩家和实体复制成独立视图，再用 `Collections.unmodifiableList(new ArrayList<>(views))` 包装。不把 `List.copyOf` 当作默认实现。
- 公开集合中没有可变实体、数组或仍然连接模拟循环的对象。
- 缺失用 `null` 或空列表表示，不使用 `Optional`，以免和协议草案里的 `null` 出现两套空值。
- 调用方修改模拟对象后，已经返回的快照不变。对返回列表调用 `add` 会失败。

`game-core` 用 `--release 11` 编译，只说明字节码和 JDK API 的编译范围。Android 运行时还要能在项目自己选择的 `minSdk 26` 上调用这些方法。老师的实验环境写的是 IDEA 与 OpenJDK 25，没有指定 Android API。当前 `compileSdk 36`、`targetSdk 36`、`minSdk 26` 是工程配置，保持不变，不提高最低版本。`List.copyOf` 属于 Java 10，API 26 的设备运行时不一定提供。将来若要改用它，必须先写明 Core Library Desugaring 的配置，并在该最低 API 上实际验证。验证通过前，快照列表使用上面的 `Collections` 写法。

速度余量、`Random`、射击计数和冻结计数留在对局内部。它们是继续模拟所必需的，但不是渲染合同。服务端重连时继续使用原来的对局对象，并调用 `snapshot()` 导出当前视图；只把上一张渲染快照拿到另一台机器，恢复不了余量和随机状态。

事件是本步副作用的有序列表，类型只覆盖现有 `GameObserver`：`BULLET_HIT`、`BOMB`、`GAME_OVER`、`BOSS_SPAWN`、`BOSS_DEFEATED`、`PROP_COLLECTED`。旧方法没有参数。新事件额外带本局唯一的 `eventId`、所属 `tick`，以及能够对应到的 `entityId` 或 `playerId`。`eventId` 从 1 递增，删除后不复用。去重键是 `matchId + eventId`。同一击毁 Boss 在旧代码里会先通知炸弹爆炸，再通知 Boss 被击毁；这是两个事件，不能按类型合并。

血量、分数、位置和结束标记以同一步快照为准。事件只告诉消费端播放哪一个效果。核心把事件放进 `StepCommit` 返回，不在规则内部调用 Android 音效或 Spring 广播。

`PropObserver` 和 `WorldEvent` 是两套机制。道具在逻辑步内部同步调用 `PropObserver.onBomb` 或 `onFreeze`，由普通敌机、精英、精锐、王牌、Boss 和敌弹各自改变血量、冻结或减速，随后才结算本次新坠毁的分数。`WorldEvent` 是这次结算之后交给 Android 或服务端的数据，对应现有没有参数的 `GameObserver`。不能用事件列表代替道具观察者，也不能只用硬编码的 `instanceof` 分发全部道具效果，同时声称保留了实验六要求的观察者模式。实验六第 4 页的效果表仍是正式要求：普通敌机永久静止，精英静止 4 秒，精锐静止 3 秒，王牌掉血并减速 5 秒，Boss 不受影响，敌弹静止 5 秒，坠毁敌机不计掉落。王牌炸弹当前代码是 `min(60, hp - 1)`，这是项目数值，不是 PDF 指定的数字，尚未批准为新规则，M01 不实现也不修改它。

## 建议的最小类型

M01 可以按这个形状创建 Java 11 类，并且所调用的运行时 API 需要能在 Android API 26 上使用。这里没有 `record`、`sealed`、模式匹配 `instanceof`、`switch` 表达式或 `Stream.toList()`。快照列表不使用 `List.copyOf`。

```java
public final class LogicField {
    public static final int WIDTH = 512;
    public static final int HEIGHT = 768;
    private LogicField() {}
}

public final class Geometry {
    public static int truncateTowardZero(double value) {
        return (int) value;
    }

    public static boolean overlaps(
            int ownX, int ownY, int ownWidth, int ownHeight, boolean ownAircraft,
            int otherX, int otherY, int otherWidth, int otherHeight, boolean otherAircraft) {
        int ownDivisor = ownAircraft ? 2 : 1;
        int otherDivisor = otherAircraft ? 2 : 1;
        int widthTerm = (otherWidth + ownWidth) / 2;
        int heightTerm = (otherHeight / otherDivisor + ownHeight / ownDivisor) / 2;
        return otherX + widthTerm > ownX
                && otherX - widthTerm < ownX
                && otherY + heightTerm > ownY
                && otherY - heightTerm < ownY;
    }
}

public interface PlayerIntent {
    String matchId();
    String playerId();
    long inputSeq();
}
```

`MoveIntent` 和 `DashIntent` 是实现该接口的不可变类。`WorldSnapshot`、`PlayerView`、`EntityView`、`WorldEvent` 同样只有构造函数和读取方法。未来的对局持有者可以叫 `MatchState`，由调用方传入 `matchId`、`Difficulty`、随机种子和玩家标识。M01 不创建 `GameSession`，也不把 `step()` 的十个阶段一次搬完。

## 旧行为如何映射

| 旧位置 | 新职责 |
| --- | --- |
| `Main.WINDOW_WIDTH/HEIGHT` | `LogicField` 常量 |
| `ImageManager` 的 13 张实体图尺寸 | `EntityKind` 逻辑尺寸表。运行时不再加载 `BufferedImage` |
| `AbstractFlyingObject.setLocation`、`crash`、`move` | `Geometry` 与每实体运动状态 |
| `HeroAircraft.getInstance`、两个火力道具里的 `getInstance` | 每局、每玩家独立状态。火力道具以后接收目标玩家，不访问静态英雄 |
| `HeroController` | Android 或服务端适配器。核心只接收 `PlayerIntent` |
| `Game.step` 的规则顺序，以及三档难度钩子 | 抽象规则基类的 `final` 骨架和子类钩子。绘制和 `Timer` 留在调度者 |
| `PropObserver` | 逻辑步内部的同步领域效果。不能换成 `WorldEvent` 或整段 `instanceof` |
| `GameObserver` | `StepCommit` 中的有序 `WorldEvent`。音效实现留在 Android |
| 协议草案中的 JSON 信封 | 服务端或 Android 的适配器。核心不依赖 JSON 库 |

## M01 最小实现范围

M01 从这些旧方法开始，并新增纯 Java 测试：

1. `AbstractFlyingObject.setLocation`、`crash`、`move`。
2. `Main` 的 512 和 768，以及 `BaseBullet.forward`、`MobEnemy.forward` 中已由几何测试固定的出界行为。
3. [M00A_SPRITES.csv](M00A_SPRITES.csv) 的 13 行逻辑尺寸。
4. 用两个普通对象代替 `HeroAircraft.getInstance`，证明移动一个玩家不会改变另一个玩家。

M01 的测试直接读取两份 M00A CSV，不复制期望值，也不调用 ImageIO 或桌面 `HeroAircraft`。加载该类会执行 `ImageManager` 的静态初始化；图片读取失败时，`ImageManager` 调用 `System.exit`。

M01 不实现完整生成、射击策略、道具、Boss、冲刺位移、排行榜、WebSocket 和 `MatchState` 的完整阶段循环。也不实现尚未批准的困难模式数值公式、敌机射击周期方向、普通模式射击周期公式、王牌炸弹 60 点伤害和双人结算。这些阶段的顺序和已确认方向以本文为准，留到后续核心提交。

## 测试与风险

- 碰撞：30 行 CSV，左中心固定 `(200,200)`，双向断言 `expected_hit`。飞机种类传入 `aircraft=true`。
- 截断：使用 `LegacyGeometryTest` 已有的三组输入。
- 运动：普通反弹、底部失效、子弹四边、向上子弹穿过底边、0.5 倍速余量、冻结两步期间不消耗减速。期望与该测试的断言一致。
- 身份：两个对局或同一对局的两个玩家使用不同标识；修改其中一个中心后，另一个中心保持原值。
- 快照：一旦 M01 写出视图类，就断言返回列表不可修改，并且之后改变源对象不影响已创建视图。

主要风险：

- 用 `instanceof` 或图片真实像素代替显式的飞机纵向除数，奇数尺寸会偏离 CSV。
- 把 Boss、冲刺和普通 `move()` 合成一个“统一位移”，会改变已经固定的边缘位置。
- 为了方便引用 `legacy-desktop`，把 AWT 和静态英雄带进 `game-core`。
- 用 200 个活跃逻辑步替换已经确认的 8 秒单调时间，或让异步回调直接改战场。
- 把 `HardGame` 逐渐缩短的射击周期抄进新核心。困难模式英雄周期的方向已经定为延长，公式仍未批准。
- 把 PR #1 的最后一击得分、首个 Boss 结束和 `ranked` 写进 M01。它们还没有旧实现，也还没有合并。

## 源码定位

- 场宽高：[Main.java](../../legacy-desktop/src/edu/hitsz/application/Main.java#L14)
- 中心、位移、碰撞、截断和有效纵速：[AbstractFlyingObject.java](../../legacy-desktop/src/edu/hitsz/basic/AbstractFlyingObject.java#L58)
- 静态英雄、冲刺位移和出生点：[HeroAircraft.java](../../legacy-desktop/src/edu/hitsz/aircraft/HeroAircraft.java#L17)
- 鼠标与空格：[HeroController.java](../../legacy-desktop/src/edu/hitsz/application/HeroController.java#L25)
- 图片尺寸来源：[ImageManager.java](../../legacy-desktop/src/edu/hitsz/application/ImageManager.java#L59)
- 40 ms、8 秒火力、单例重置、`step()`、碰撞阶段、暂停和中心绘制：[Game.java](../../legacy-desktop/src/edu/hitsz/application/Game.java#L47)
- 子弹出界：[BaseBullet.java](../../legacy-desktop/src/edu/hitsz/bullet/BaseBullet.java#L22)
- 普通敌机底部失效：[MobEnemy.java](../../legacy-desktop/src/edu/hitsz/aircraft/MobEnemy.java#L22)
- 道具底部失效：[AbstractProp.java](../../legacy-desktop/src/edu/hitsz/prop/AbstractProp.java#L45)
- 精锐、王牌、Boss 的独立移动和 `Math.random()`：[EliteEnemyPLUS.java](../../legacy-desktop/src/edu/hitsz/aircraft/EliteEnemyPLUS.java#L20)、[SuperEliteEnemy.java](../../legacy-desktop/src/edu/hitsz/aircraft/SuperEliteEnemy.java#L20)、[BossEnemy.java](../../legacy-desktop/src/edu/hitsz/aircraft/BossEnemy.java#L26)
- 火力道具写回单例：[FireSupply.java](../../legacy-desktop/src/edu/hitsz/prop/FireSupply.java#L18)、[SuperFireSupply.java](../../legacy-desktop/src/edu/hitsz/prop/SuperFireSupply.java#L17)
- 道具领域观察者：[PropObserver.java](../../legacy-desktop/src/edu/hitsz/observer/PropObserver.java)、[AbstractProp.java](../../legacy-desktop/src/edu/hitsz/prop/AbstractProp.java#L26)
- 六个无参音效事件：[GameObserver.java](../../legacy-desktop/src/edu/hitsz/observer/GameObserver.java#L3)
- 当前困难模式缩短双方射击周期：[HardGame.java](../../legacy-desktop/src/edu/hitsz/application/HardGame.java#L24)
- 项目自选的 Android API：[app/build.gradle](../../android-app/app/build.gradle#L13)
- 现有核心生产代码和 Java 11 编译：[Difficulty.java](../../game-core/src/main/java/edu/hitsz/aircraftwar/core/Difficulty.java)、[game-core/build.gradle](../../game-core/build.gradle)
- 已固定期望：[M00A_SPRITES.csv](M00A_SPRITES.csv)、[M00A_COLLISIONS.csv](M00A_COLLISIONS.csv)、[LegacyGeometryTest.java](../../tools/migration-baseline/src/edu/hitsz/migration/LegacyGeometryTest.java)
- 未合并的身份和结算差异：PR #1 的 `docs/PROTOCOL.md`。已合并草案仍是 [PROTOCOL.md](../PROTOCOL.md)。
