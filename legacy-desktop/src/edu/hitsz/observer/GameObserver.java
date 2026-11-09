package edu.hitsz.observer;

public interface GameObserver {
    void onBulletHit();
    void onBombExplosion();
    void onGameOver();
    void onBossSpawn();
    void onBossDefeated();
    void onPropCollected();
}
