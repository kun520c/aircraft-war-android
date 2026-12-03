package edu.hitsz.aircraftwar.android.game;

import java.util.UUID;

import edu.hitsz.aircraftwar.android.network.PendingSolo;
import edu.hitsz.aircraftwar.android.render.FieldTransform;
import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.difficulty.AbstractDifficultyRules;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldView;

/**
 * 一局单机。持有 {@link CoreWorld} 和本局成绩。
 *
 * <p><b>线程约定</b>：{@link #step()}、{@link #drag}、{@link #dash()} 只在游戏线程调用；
 * 触控回调（主线程）只把坐标写进队列，或者由游戏线程每帧取一次。
 * 本类内部没有加锁 —— 加锁反而会把一条 40 ms 的步进拖长。
 *
 * <p>成绩只在第一次观测到 {@code isGameOver()} 时生成一次，重复回调不会覆盖。
 */
public final class SoloRound {
    private final CoreWorld world = new CoreWorld();
    private final Difficulty difficulty;
    private PendingSolo result;

    public SoloRound(Difficulty difficulty) {
        this.difficulty = difficulty;
        // 模板方法：一次性安装该难度的生成周期、射击周期、Boss 规则
        world.useDifficulty(AbstractDifficultyRules.create(difficulty));
    }

    public Difficulty difficulty() {
        return difficulty;
    }

    /**
     * 把屏幕坐标换算成逻辑中心坐标后交给 Core。
     *
     * <p>Core 的 {@code moveHero} 收的是**绝对中心**，不是位移增量；越界输入整次忽略，
     * 这样飞机永远不会被拖到黑边上。
     */
    public void drag(float viewX, float viewY, FieldTransform transform) {
        float logicX = transform.toLogicX(viewX);
        float logicY = transform.toLogicY(viewY);
        if (!transform.inside(logicX, logicY)) {
            return;
        }
        world.moveHero(logicX, logicY);
    }

    /** 冲刺。冷却未好时 Core 自己忽略，不需要客户端判。 */
    public void dash() {
        world.startDash();
    }

    /** 暂停时冻住 Core 的墙钟计时（8 秒火力、无敌帧都按有效时间算）。 */
    public void setPaused(boolean paused) {
        world.setPaused(paused);
    }

    /** 开局静止帧，事件列表为空。 */
    public WorldView begin() {
        return world.view();
    }

    /** 推进一个固定步（40 ms），返回该步快照。 */
    public WorldView step() {
        WorldView frame = world.step();
        if (frame.isGameOver() && result == null) {
            result = new PendingSolo(
                    UUID.randomUUID().toString(),
                    difficulty.name(),
                    frame.getScore(),
                    System.currentTimeMillis(),
                    null);   // 单机离线时没有游客归属，实验五补传前用 bind(playerId) 绑定
        }
        return frame;
    }

    /** 本局成绩；未结束时为 {@code null}。 */
    public PendingSolo result() {
        return result;
    }
}
