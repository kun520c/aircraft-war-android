package edu.hitsz.application;

import edu.hitsz.dao.ScoreDao;
import edu.hitsz.dao.ScoreDaoImpl;
import edu.hitsz.dao.ScoreRecord;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

public class LeaderboardPanel {

    private JPanel mainPanel;
    private JTable scoreTable;
    private DefaultTableModel model;
    private JButton deleteButton;
    private JButton returnButton;
    private JLabel headerLabel;

    private ScoreDao scoreDao;
    private String difficulty;

    public LeaderboardPanel(String difficulty) {
        this.difficulty = difficulty;
        this.scoreDao = new ScoreDaoImpl(difficulty);

        mainPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                g.drawImage(ImageManager.BACKGROUND_IMAGE, 0, 0, getWidth(), getHeight(), null);
            }
        };
        mainPanel.setLayout(new BorderLayout(10, 10));
        mainPanel.setPreferredSize(new Dimension(Main.WINDOW_WIDTH, Main.WINDOW_HEIGHT));

        // 标题
        headerLabel = new JLabel("LEADERBOARD - " + difficulty, SwingConstants.CENTER);
        headerLabel.setFont(new Font("SansSerif", Font.BOLD, 28));
        headerLabel.setForeground(Color.YELLOW);
        headerLabel.setBorder(BorderFactory.createEmptyBorder(20, 0, 10, 0));

        // 表格
        String[] columnNames = {"RANK", "PLAYER", "SCORE", "TIME"};
        model = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        scoreTable = new JTable(model);
        scoreTable.setFont(new Font("SansSerif", Font.PLAIN, 14));
        scoreTable.setRowHeight(24);
        scoreTable.getTableHeader().setFont(new Font("SansSerif", Font.BOLD, 14));
        scoreTable.getTableHeader().setBackground(new Color(50, 50, 150));
        scoreTable.getTableHeader().setForeground(Color.WHITE);
        scoreTable.setSelectionBackground(new Color(100, 100, 200));
        scoreTable.setGridColor(Color.GRAY);

        JScrollPane scrollPane = new JScrollPane(scoreTable);
        scrollPane.setOpaque(false);
        scrollPane.getViewport().setOpaque(false);

        // 按钮面板
        JPanel buttonPanel = new JPanel();
        buttonPanel.setOpaque(false);
        buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.X_AXIS));
        buttonPanel.setBorder(BorderFactory.createEmptyBorder(10, 20, 20, 20));

        deleteButton = new JButton("DELETE");
        deleteButton.setFont(new Font("SansSerif", Font.BOLD, 16));
        deleteButton.setBackground(new Color(180, 50, 50));
        deleteButton.setForeground(Color.WHITE);
        deleteButton.setFocusPainted(false);

        returnButton = new JButton("RETURN TO MENU");
        returnButton.setFont(new Font("SansSerif", Font.BOLD, 16));
        returnButton.setBackground(new Color(50, 50, 150));
        returnButton.setForeground(Color.WHITE);
        returnButton.setFocusPainted(false);

        buttonPanel.add(Box.createHorizontalGlue());
        buttonPanel.add(deleteButton);
        buttonPanel.add(Box.createHorizontalStrut(30));
        buttonPanel.add(returnButton);
        buttonPanel.add(Box.createHorizontalGlue());

        mainPanel.add(headerLabel, BorderLayout.NORTH);
        mainPanel.add(scrollPane, BorderLayout.CENTER);
        mainPanel.add(buttonPanel, BorderLayout.SOUTH);

        // 删除按钮事件
        deleteButton.addActionListener(e -> {
            int row = scoreTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(mainPanel,
                        "Please select a record to delete.",
                        "No Selection",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            int result = JOptionPane.showConfirmDialog(mainPanel,
                    "Are you sure you want to delete this record?",
                    "Confirm Delete",
                    JOptionPane.YES_NO_OPTION);
            if (result == JOptionPane.YES_OPTION) {
                int rank = (int) model.getValueAt(row, 0);
                scoreDao.doDelete(rank);
                model.removeRow(row);
                refreshTableData();
            }
        });

        // 返回按钮事件
        returnButton.addActionListener(e -> {
            AudioManager.getInstance().stopAll();
            CardLayout cl = (CardLayout) Main.cardPanel.getLayout();
            cl.show(Main.cardPanel, "StartMenu");
            Main.cardPanel.remove(mainPanel);
        });

        refreshTableData();
    }

    public void refreshTableData() {
        model.setRowCount(0);
        List<ScoreRecord> records = scoreDao.getAllRecords();
        for (ScoreRecord record : records) {
            model.addRow(new Object[]{
                    record.getRank(),
                    record.getPlayerName(),
                    record.getScore(),
                    record.getTime()
            });
        }
    }

    public void addNewRecordAndRefresh(String playerName, int score) {
        if (playerName != null && !playerName.trim().isEmpty()) {
            scoreDao.doAdd(new ScoreRecord(playerName.trim(), score));
        }
        refreshTableData();
    }

    public JPanel getMainPanel() {
        return mainPanel;
    }
}
