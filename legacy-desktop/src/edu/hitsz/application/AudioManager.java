package edu.hitsz.application;

import javax.sound.sampled.*;
import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

public class AudioManager {
    private static final AudioManager instance = new AudioManager();

    private MusicThread bgmThread;
    private MusicThread bossBgmThread;
    private final Set<MusicThread> effects = new HashSet<>();

    private AudioManager() {}

    public static AudioManager getInstance() {
        return instance;
    }

    public synchronized void playBGM(String filename) {
        stopBGM();
        bgmThread = new MusicThread(filename, true);
        bgmThread.start();
    }

    public synchronized void stopBGM() {
        if (bgmThread != null) {
            bgmThread.stopPlaying();
            bgmThread = null;
        }
    }

    public synchronized void playBossBGM(String filename) {
        stopBossBGM();
        bossBgmThread = new MusicThread(filename, true);
        bossBgmThread.start();
    }

    public synchronized void stopBossBGM() {
        if (bossBgmThread != null) {
            bossBgmThread.stopPlaying();
            bossBgmThread = null;
        }
    }

    public synchronized void playSoundEffect(String filename) {
        MusicThread effect = new MusicThread(filename, false);
        effects.add(effect);
        effect.start();
    }

    public synchronized void setPaused(boolean paused) {
        if (bgmThread != null) bgmThread.setPaused(paused);
        if (bossBgmThread != null) bossBgmThread.setPaused(paused);
        for (MusicThread effect : effects) effect.setPaused(paused);
    }

    public synchronized void stopAll() {
        stopBGM();
        stopBossBGM();
        for (MusicThread effect : effects) effect.stopPlaying();
        effects.clear();
    }

    private final class MusicThread extends Thread {
        private final String filename;
        private final boolean loop;
        private volatile boolean stopped;
        private boolean paused;
        private SourceDataLine line;

        MusicThread(String filename, boolean loop) {
            super("aircraft-audio-" + new File(filename).getName());
            setDaemon(true);
            this.filename = filename;
            this.loop = loop;
        }

        synchronized void setPaused(boolean paused) {
            this.paused = paused;
            if (line != null && !stopped) {
                if (paused) line.stop();
                else line.start();
            }
            notifyAll();
        }

        synchronized void stopPlaying() {
            stopped = true;
            if (line != null) {
                line.stop();
                line.flush();
            }
            notifyAll();
            interrupt();
        }

        private synchronized boolean awaitPlayback() throws InterruptedException {
            while (paused && !stopped) wait();
            return !stopped;
        }

        @Override
        public void run() {
            try (AudioInputStream stream = AudioSystem.getAudioInputStream(new File(filename))) {
                AudioFormat format = stream.getFormat();
                byte[] samples = stream.readAllBytes();
                if (samples.length == 0 || stopped) return;

                int chunkSize = Math.max(1, (int) (format.getFrameRate() / 25)) * format.getFrameSize();
                try (SourceDataLine output = AudioSystem.getSourceDataLine(format)) {
                    output.open(format, 4 * chunkSize);
                    synchronized (this) {
                        if (stopped) return;
                        line = output;
                        if (!paused) output.start();
                    }
                    try {
                        do {
                            int offset = 0;
                            while (offset < samples.length && awaitPlayback()) {
                                int length = Math.min(chunkSize, samples.length - offset);
                                offset += output.write(samples, offset, length);
                            }
                        } while (loop && !stopped);
                        if (!stopped) output.drain();
                    } finally {
                        synchronized (this) {
                            line = null;
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | UnsupportedAudioFileException | LineUnavailableException | IllegalArgumentException e) {
                if (!stopped) System.err.println("Audio playback failed for " + filename + ": " + e.getMessage());
            } finally {
                synchronized (AudioManager.this) {
                    effects.remove(this);
                }
            }
        }
    }
}
