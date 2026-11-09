package edu.hitsz.application;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

/**
 * 程序入口
 * @author hitsz
 */
public class Main {

    public static final int WINDOW_WIDTH = 512;
    public static final int WINDOW_HEIGHT = 768;

    public static CardLayout cardLayout;
    public static JPanel cardPanel;
    public static Game gameInstance;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(Main::showWindow);
    }

    private static void showWindow() {
        System.out.println("Hello Aircraft War");

        Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
        JFrame frame = new JFrame("Aircraft War");
        frame.setResizable(false);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (gameInstance != null) gameInstance.stop();
                AudioManager.getInstance().stopAll();
            }
        });

        cardLayout = new CardLayout(0, 0);
        cardPanel = new JPanel(cardLayout);
        frame.add(cardPanel);

        StartMenu startMenu = new StartMenu();
        cardPanel.add(startMenu.getMainPanel(), "StartMenu");

        frame.pack();
        frame.setLocation((screenSize.width - frame.getWidth()) / 2, 0);
        frame.setVisible(true);
    }
}
