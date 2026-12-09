package edu.hitsz.aircraftwar.android.music;

import android.content.Context;

import edu.hitsz.aircraftwar.android.R;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.world.WorldEvent;
import edu.hitsz.aircraftwar.core.world.WorldEventType;

/**
 * 游戏音频总入口：把「领域事件」翻译成「音乐/音效动作」。
 *
 * <p>这一层是实验三的关键设计——Core 只发 {@link WorldEventType} 这类纯业务事实，
 * 完全不知道 Android 有 MediaPlayer 或 SoundPool；音频层也不知道 Core 内部结构，
 * 只按事件类型动作。两边各自独立，加一种音效不需要改 Core。
 *
 * <p>事件与声音的对应关系（课件第 17～23 页）：
 * <pre>
 *   BOSS_SPAWN      → 切到 Boss BGM（同时停普通 BGM）
 *   BOSS_DEFEATED   → 切回普通 BGM
 *   BULLET_HIT      → bullet_hit.wav（双方子弹命中通用）
 *   PROP_COLLECTED  → get_supply.wav；若是炸弹道具则不播（由 BOMB 播爆炸声）
 *   BOMB            → bomb_explosion.wav
 *   GAME_OVER       → 停 BGM + game_over.wav
 * </pre>
 */
public final class GameAudio {

    private final MyMediaPlayer music;
    private final MySoundPool effects;
    private boolean enabled;

    public GameAudio(Context context, boolean enabled) {
        this.music = new MyMediaPlayer(context);
        this.effects = new MySoundPool(context);
        setEnabled(enabled);
    }

    /** 音乐总开关。关掉后 BGM 与音效都不出声。 */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        music.setEnabled(enabled);
        effects.setEnabled(enabled);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** 进入游戏：开始播普通 BGM。 */
    public void start() {
        music.playNormal();
    }

    /** 每步的领域事件。由游戏线程调用。 */
    public void onWorldEvent(WorldEvent event) {
        if (event == null) {
            return;
        }
        WorldEventType type = event.getType();
        switch (type) {
            case BOSS_SPAWN:
                music.playBoss();
                break;
            case BOSS_DEFEATED:
                music.playNormal();
                break;
            case PROP_COLLECTED:
                // 炸弹道具的拾取声换成爆炸声，由下面的 BOMB 事件负责
                if (event.getPropKind() != EntityKind.BOMB_SUPPLY) {
                    effects.play(R.raw.get_supply);
                }
                break;
            case BOMB:
                effects.play(R.raw.bomb_explosion);
                break;
            case BULLET_HIT:
                effects.play(R.raw.bullet_hit);
                break;
            case GAME_OVER:
                music.stop();
                effects.play(R.raw.game_over);
                break;
            default:
                break;
        }
    }

    public void onPause() {
        music.onPause();
    }

    public void onResume() {
        music.onResume();
    }

    public void release() {
        music.release();
        effects.release();
    }
}
