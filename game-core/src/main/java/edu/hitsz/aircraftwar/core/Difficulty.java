package edu.hitsz.aircraftwar.core;

/** The three difficulty settings retained from the desktop game. */
public enum Difficulty {
    EASY(false),
    MEDIUM(true),
    HARD(true);

    private final boolean bossEnabled;

    Difficulty(boolean bossEnabled) {
        this.bossEnabled = bossEnabled;
    }

    public boolean isBossEnabled() {
        return bossEnabled;
    }
}
