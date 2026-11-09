package edu.hitsz.dao;

import java.util.List;

public interface ScoreDao {
    List<ScoreRecord> getAllRecords();
    void doAdd(ScoreRecord record);
    void doDelete(int rank);
    void doDeleteByName(String playerName);
    void printLeaderboard();
}
