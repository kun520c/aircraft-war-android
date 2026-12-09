package edu.hitsz.aircraftwar.android.music;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.util.HashMap;
import java.util.Map;

import edu.hitsz.aircraftwar.android.R;

/**
 * 短音效播放器（子弹命中、拾取、结束），用 SoundPool。
 *
 * <p>为什么不用 MediaPlayer：短音效要求低延迟、可并发叠加播放，
 * SoundPool 会预先把音频解码进内存，播放时几乎零延迟；代价是只适合短音频。
 *
 * <p>{@link SoundPool#load} 是异步的，刚构造完立刻 play 可能没有声音，
 * 这是正常现象——真实游戏里音效在几秒后才密集触发，感知不到。
 */
public final class MySoundPool {

    private final SoundPool pool;
    /** R.raw 资源 id → SoundPool 的 soundId。 */
    private final Map<Integer, Integer> soundIds = new HashMap<>();
    private boolean enabled = true;

    public MySoundPool(Context context) {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        pool = new SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(attributes)
                .build();

        load(context, R.raw.bullet_hit);
        load(context, R.raw.get_supply);
        load(context, R.raw.game_over);
        load(context, R.raw.bomb_explosion);
    }

    private void load(Context context, int resId) {
        soundIds.put(resId, pool.load(context, resId, 1));
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /** 播放一个资源 id 对应的音效；开关关闭时直接返回。 */
    public void play(int resId) {
        if (!enabled) {
            return;
        }
        Integer soundId = soundIds.get(resId);
        if (soundId == null) {
            return;
        }
        pool.play(soundId, 1f, 1f, 1, 0, 1f);
    }

    public void release() {
        pool.release();
    }
}
