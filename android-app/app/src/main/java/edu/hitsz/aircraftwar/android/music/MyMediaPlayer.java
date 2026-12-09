package edu.hitsz.aircraftwar.android.music;

import android.content.Context;
import android.media.MediaPlayer;

import edu.hitsz.aircraftwar.android.R;

/**
 * 背景音乐播放器（较长音频，用 MediaPlayer）。
 *
 * <p>对应课件的 {@code music} 包封装要求：把音乐能力收在一个类里，
 * Activity / View 只调 {@link #playNormal()}、{@link #playBoss()} 这类语义方法，
 * 不直接碰 MediaPlayer，做到"音频逻辑与界面解耦、单一职责、资源统一释放"。
 *
 * <p>三条约束：
 * <ul>
 *   <li>普通 BGM 与 Boss BGM 同一时间只播一首，切换时先释放旧实例；</li>
 *   <li>切后台 {@link #onPause()} 暂停，回来 {@link #onResume()} 从原处继续；</li>
 *   <li>页面销毁必须 {@link #release()}，否则 MediaPlayer 会一直占着音频通道。</li>
 * </ul>
 */
public final class MyMediaPlayer {

    /** 当前应该播的曲子。{@code wanted} 是"目标"，{@code current} 是"实际在播"。 */
    public enum Track {
        NONE, NORMAL, BOSS
    }

    private final Context context;
    private MediaPlayer player;
    private Track current = Track.NONE;
    private Track wanted = Track.NONE;
    private boolean enabled = true;
    private boolean paused = false;

    public MyMediaPlayer(Context context) {
        // 用 ApplicationContext，避免持有 Activity 造成泄漏
        this.context = context.getApplicationContext();
    }

    /** 音乐开关。关闭时立即停播，打开时恢复到目标曲目。 */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) {
            releasePlayer();
            current = Track.NONE;
        } else if (!paused) {
            playWanted();
        }
    }

    public void playNormal() {
        wanted = Track.NORMAL;
        if (enabled && !paused) {
            playWanted();
        }
    }

    public void playBoss() {
        wanted = Track.BOSS;
        if (enabled && !paused) {
            playWanted();
        }
    }

    /** 停止背景音乐（例如终局）。 */
    public void stop() {
        wanted = Track.NONE;
        releasePlayer();
        current = Track.NONE;
    }

    public void onPause() {
        paused = true;
        if (player != null && player.isPlaying()) {
            player.pause();
        }
    }

    public void onResume() {
        paused = false;
        if (!enabled) {
            return;
        }
        if (player != null) {
            player.start();
        } else {
            playWanted();
        }
    }

    public void release() {
        releasePlayer();
        current = Track.NONE;
        wanted = Track.NONE;
    }

    private void playWanted() {
        if (wanted == Track.NONE) {
            return;
        }
        if (current == wanted && player != null) {
            if (!player.isPlaying()) {
                player.start();
            }
            return;
        }

        releasePlayer();
        int resId = wanted == Track.BOSS ? R.raw.bgm_boss : R.raw.bgm;
        MediaPlayer created = MediaPlayer.create(context, resId);
        if (created == null) {
            current = Track.NONE;
            return;
        }
        created.setLooping(true);
        created.start();
        player = created;
        current = wanted;
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.stop();
            } catch (IllegalStateException ignored) {
                // 已经 stop 过或还没 prepare，忽略即可
            }
            player.release();
            player = null;
        }
    }
}
