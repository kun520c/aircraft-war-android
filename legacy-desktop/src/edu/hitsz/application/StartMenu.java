package edu.hitsz.application;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

public class StartMenu {

    private JPanel mainPanel;
    private JLabel titleLabel;
    private JButton easyButton;
    private JButton mediumButton;
    private JButton hardButton;

    public StartMenu() {
        mainPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                g.drawImage(ImageManager.BACKGROUND_IMAGE, 0, 0, getWidth(), getHeight(), null);
            }
        };
        mainPanel.setLayout(new BoxLayout(mainPanel, BoxLayout.Y_AXIS));
        mainPanel.setPreferredSize(new Dimension(Main.WINDOW_WIDTH, Main.WINDOW_HEIGHT));

        // 标题区域
        JPanel titlePanel = new JPanel();
        titlePanel.setOpaque(false);
        titleLabel = new JLabel("Aircraft War");
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 48));
        titleLabel.setForeground(Color.YELLOW);
        titleLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        titlePanel.add(titleLabel);

        // 按钮区域
        JPanel buttonPanel = new JPanel();
        buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.Y_AXIS));
        buttonPanel.setOpaque(false);

        easyButton = createStyledButton("EASY");
        mediumButton = createStyledButton("MEDIUM");
        hardButton = createStyledButton("HARD");

        easyButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        mediumButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        hardButton.setAlignmentX(Component.CENTER_ALIGNMENT);

        buttonPanel.add(Box.createVerticalStrut(200));
        buttonPanel.add(easyButton);
        buttonPanel.add(Box.createVerticalStrut(20));
        buttonPanel.add(mediumButton);
        buttonPanel.add(Box.createVerticalStrut(20));
        buttonPanel.add(hardButton);

        mainPanel.add(Box.createVerticalStrut(120));
        mainPanel.add(titlePanel);
        mainPanel.add(buttonPanel);

        // 按钮事件
        easyButton.addActionListener(e -> startGame("EASY"));
        mediumButton.addActionListener(e -> startGame("MEDIUM"));
        hardButton.addActionListener(e -> startGame("HARD"));
    }

    private JButton createStyledButton(String text) {
        JButton button = new JButton(text);
        button.setFont(new Font("SansSerif", Font.BOLD, 24));
        button.setForeground(Color.WHITE);
        button.setBackground(new Color(50, 50, 150));
        button.setFocusPainted(false);
        button.setMaximumSize(new Dimension(200, 60));
        return button;
    }

    private void startGame(String difficulty) {
        Game game;
        switch (difficulty) {
            case "MEDIUM":
                game = new MediumGame();
                break;
            case "HARD":
                game = new HardGame();
                break;
            default:
                game = new EasyGame();
                break;
        }
        Main.cardPanel.add(game, "Game");
        Main.gameInstance = game;
        CardLayout cl = (CardLayout) Main.cardPanel.getLayout();
        cl.show(Main.cardPanel, "Game");
        game.requestFocusInWindow();
        game.action();
    }

    public JPanel getMainPanel() {
        return mainPanel;
    }
}
