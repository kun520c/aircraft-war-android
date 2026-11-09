package edu.hitsz.dao;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class ScoreRecord {
    private int rank;
    private String playerName;
    private int score;
    private String time;

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public ScoreRecord(int rank, String playerName, int score, LocalDateTime time) {
        this.rank = rank;
        this.playerName = playerName;
        this.score = score;
        this.time = time.format(FORMATTER);
    }

    public ScoreRecord(String playerName, int score) {
        this(0, playerName, score, LocalDateTime.now());
    }

    public int getRank() { return rank; }
    public void setRank(int rank) { this.rank = rank; }

    public String getPlayerName() { return playerName; }
    public void setPlayerName(String playerName) { this.playerName = playerName; }

    public int getScore() { return score; }
    public void setScore(int score) { this.score = score; }

    public String getTime() { return time; }
    public void setTime(String time) { this.time = time; }

    @Override
    public String toString() {
        return String.format("%-6d %-16s %-8d %s", rank, playerName, score, time);
    }

    public String toFileString() {
        return playerName + "," + score + "," + time;
    }

    public static ScoreRecord fromFileString(String line) {
        // 昵称可能含逗号，分数和时间字段由最后两个逗号界定。
        int timeSeparator = line.lastIndexOf(',');
        int scoreSeparator = line.lastIndexOf(',', timeSeparator - 1);
        if (scoreSeparator < 0) return null;

        try {
            String playerName = line.substring(0, scoreSeparator);
            int score = Integer.parseInt(line.substring(scoreSeparator + 1, timeSeparator));
            LocalDateTime time = LocalDateTime.parse(line.substring(timeSeparator + 1), FORMATTER);
            return new ScoreRecord(0, playerName, score, time);
        } catch (NumberFormatException | DateTimeParseException e) {
            return null;
        }
    }
}
