# 桌面代码迁移计划

原版快照来自 `AircraftWar-base1.3-readable`，保留源包名和素材路径。查看 `legacy-desktop/src/edu/hitsz`、`legacy-desktop/test` 和 `legacy-desktop/uml` 对照实现。Lab1–Lab6 依次提供实体和单例、工厂、射击策略、DAO、Swing/音效、观察者与模板方法的设计背景。

## 已确认的依赖边界

- `AbstractFlyingObject` 通过 `ImageManager` 取得 `BufferedImage`，宽高、碰撞与边界处理也依赖图片和 `Main.WINDOW_*`。其子类、射击策略和具体工厂通过实体与子弹传递该依赖。迁移前须先定义独立的逻辑尺寸和碰撞规则。
- `Game.step()` 包含生成、射击、移动、碰撞、清理和结算，与 Swing 定时器、界面切换和火力道具调度同处一类。抽取玩法时将平台生命周期和画面刷新留给 Android，并用游戏逻辑时钟管理道具。
- `HeroAircraft` 单例和 `resetForGame` 只用于桌面版。新核心按每局、每个玩家分别创建状态，隔离血量、经验、射击策略和冲刺计时。
- `GameObserver` 的事件接口本身可脱离平台，`SoundEffectObserver` 及 `AudioManager` 依赖 Java Sound。保留事件与消费方的分离，Android 用 MediaPlayer 播放音乐、SoundPool 播放短音效。
- `ScoreRecord` 的字段可用于设计新数据模型；`ScoreDaoImpl` 的文本持久化由 Room 和 MySQL 分别适配，历史榜单不进入迁移素材。

## 分步迁移

1. 以桌面 `512 × 768` 作为逻辑坐标的评估起点，确认中心点、边界和逻辑碰撞盒。逐一测出素材原尺寸和原碰撞行为，再把尺寸记录进可测试的规则配置。Android Canvas 负责等比缩放、留边和触摸反变换。
2. 在 C01、C03、C04 确认最小契约。定义 `playerId`、`entityId`、`matchId` 的作用域、操作意图、固定步和不可变快照。先提取移动、基础生成、自动射击、命中、扣血与单机结束。用固定随机源和输入序列验证 A05 单机闭环，再迁移工厂和直射／散射／环射策略。
3. 按 `EasyGame`、`MediumGame`、`HardGame` 移植生成频率、Boss 阈值、射击周期与难度递进。用原回归用例核对冲刺、经验与回血、火力持续与暂停、Boss 退出和计分。
4. 核对 Lab6 的炸弹与冰冻差异。Boss 对两者免疫；炸弹清除敌弹，击毁计分且无掉落；普通永久冻结，精英 4 秒、精锐 3 秒、王牌减速 5 秒、敌弹冻结 5 秒。王牌炸弹伤害上限和保留 1 HP 的细节以旧版源码为准。
5. Android 可用模拟记录先做 Room，本地单机结算就绪后接入；后端并行起草成绩模型和 REST 样例。
6. 后端可并行验证房间和通信，Android 用协议样例开发联机画面。以同一核心先打通双玩家移动与结束，再加入共享敌机、子弹和 Boss。通过双人输入回放验证归属、Boss 血量和一次性结算，之后验证重连快照。

M00A 初始化时基线仅迁入 `Difficulty`（历史记录；单机 Core 已合并，当前状态见[进度](server/DEVELOPMENT_PROGRESS_AND_ROADMAP.md)），保留原有难度 ID 与 Boss 资格。各批次进入集成的条件见[阶段与实验验收](WORK_SPLIT.md#阶段与实验验收)。旧版单元测试的运行方法见[开发指南](DEVELOPMENT_GUIDE.md#桌面回归测试)。
