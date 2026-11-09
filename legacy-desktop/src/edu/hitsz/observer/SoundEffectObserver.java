package edu.hitsz.observer;

import edu.hitsz.application.AudioManager;

public class SoundEffectObserver implements GameObserver {

    @Override
    public void onBulletHit() {
        AudioManager.getInstance().playSoundEffect("src/videos/bullet_hit.wav");
    }

    @Override
    public void onBombExplosion() {
        AudioManager.getInstance().playSoundEffect("src/videos/bomb_explosion.wav");
    }

    @Override
    public void onGameOver() {
        AudioManager.getInstance().playSoundEffect("src/videos/game_over.wav");
    }

    @Override
    public void onBossSpawn() {
        AudioManager.getInstance().stopBGM();
        AudioManager.getInstance().playBossBGM("src/videos/bgm_boss.wav");
    }

    @Override
    public void onBossDefeated() {
        AudioManager.getInstance().stopBossBGM();
        AudioManager.getInstance().playBGM("src/videos/bgm.wav");
    }

    @Override
    public void onPropCollected() {
        AudioManager.getInstance().playSoundEffect("src/videos/get_supply.wav");
    }
}
