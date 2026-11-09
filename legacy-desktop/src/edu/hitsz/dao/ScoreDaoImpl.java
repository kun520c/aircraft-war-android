package edu.hitsz.dao;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ScoreDaoImpl implements ScoreDao {

    private final String filePath;
    private final List<ScoreRecord> records;

    public ScoreDaoImpl(String difficulty) {
        this(Paths.get("data"), difficulty);
    }

    ScoreDaoImpl(Path dataDirectory, String difficulty) {
        this.filePath = dataDirectory.resolve("leaderboard_" + difficulty + ".txt").toString();
        this.records = new ArrayList<>();
        ensureDataDir(dataDirectory);
        loadFromFile();
    }

    private void ensureDataDir(Path dir) {
        if (!Files.exists(dir)) {
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private void loadFromFile() {
        records.clear();
        File file = new File(filePath);
        if (!file.exists()) {
            return;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    ScoreRecord record = ScoreRecord.fromFileString(line);
                    if (record != null) {
                        records.add(record);
                    }
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        refreshRanks();
    }

    private void saveToFile() {
        try (BufferedWriter writer = new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(filePath), StandardCharsets.UTF_8))) {
            for (ScoreRecord record : records) {
                writer.write(record.toFileString());
                writer.newLine();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void refreshRanks() {
        records.sort(Comparator.comparingInt(ScoreRecord::getScore).reversed());
        for (int i = 0; i < records.size(); i++) {
            records.get(i).setRank(i + 1);
        }
    }

    @Override
    public List<ScoreRecord> getAllRecords() {
        return new ArrayList<>(records);
    }

    @Override
    public void doAdd(ScoreRecord record) {
        records.add(record);
        refreshRanks();
        saveToFile();
    }

    @Override
    public void doDelete(int rank) {
        if (rank < 1 || rank > records.size()) {
            System.out.println("Invalid rank: " + rank);
            return;
        }
        ScoreRecord removed = records.remove(rank - 1);
        System.out.println("Delete Record: Rank [" + rank + "], Player [" + removed.getPlayerName() + "]");
        refreshRanks();
        saveToFile();
    }

    @Override
    public void doDeleteByName(String playerName) {
        records.removeIf(r -> r.getPlayerName().equals(playerName));
        refreshRanks();
        saveToFile();
    }

    public void printLeaderboard() {
        System.out.println("******************************************************************************");
        System.out.printf("%-6s %-16s %-8s %s%n", "RANK", "PLAYER", "SCORE", "TIME");
        System.out.println("------------------------------------------------------------------------------");
        if (records.isEmpty()) {
            System.out.println("                          No Records Found");
        } else {
            for (ScoreRecord record : records) {
                System.out.println(record);
            }
        }
        System.out.println("******************************************************************************");
    }
}
