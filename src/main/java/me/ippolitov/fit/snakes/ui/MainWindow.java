package me.ippolitov.fit.snakes.ui;

import me.ippolitov.fit.snakes.game.GameManager;
import javax.swing.*;
import java.awt.*;
import java.util.Timer;
import java.util.TimerTask;

public class MainWindow extends JFrame {
    private GamePanel gamePanel;
    private ControlPanel controlPanel;
    private Timer updateTimer;
    private GameManager gameManager;

    public MainWindow() {
        initializeUIComponents();
    }

    public void setGameManager(GameManager gameManager) {
        if (this.gameManager != null) return;
        this.gameManager = gameManager;
        if (gameManager == null) {
            System.err.println("ОШИБКА: GameManager is null!");
            return;
        }

        if (gamePanel != null) gamePanel.setGameManager(gameManager);
        if (controlPanel != null) controlPanel.setGameManager(gameManager);
        startUpdateTimer();

        SwingUtilities.invokeLater(() -> {
            if (gamePanel != null) gamePanel.requestFocusInWindow();
        });
    }

    private void initializeUIComponents() {
        setTitle("Змейка по сети");
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLayout(new BorderLayout());
        gamePanel = new GamePanel();
        controlPanel = new ControlPanel();
        add(gamePanel, BorderLayout.CENTER);
        add(controlPanel, BorderLayout.EAST);
        pack();
        setLocationRelativeTo(null);
        setMinimumSize(new Dimension(1200, 600));

        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent windowEvent) {
                dispose();
                System.exit(0);
            }
        });
    }

    private void startUpdateTimer() {
        if (updateTimer != null) updateTimer.cancel();
        updateTimer = new Timer("UI-Update-Timer", true);
        updateTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                SwingUtilities.invokeLater(() -> updateUI());
            }
        }, 0, 100);
    }

    private void updateUI() {
        try {
            if (gamePanel != null) gamePanel.repaint();
            if (controlPanel != null && gameManager != null) controlPanel.updateGameInfo();
        } catch (Exception e) {
            System.err.println("Ошибка при обновлении UI: " + e.getMessage());
        }
    }

    public GamePanel getGamePanel() {
        return gamePanel;
    }

    @Override
    public void dispose() {
        if (updateTimer != null) {
            updateTimer.cancel();
            updateTimer = null;
        }
        if (gameManager != null) gameManager.shutdown();
        super.dispose();
    }

    public void showError(String message) {
        SwingUtilities.invokeLater(() -> {
            JOptionPane.showMessageDialog(this, message, "Ошибка", JOptionPane.ERROR_MESSAGE);
        });
    }
}