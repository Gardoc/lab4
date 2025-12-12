package me.ippolitov.fit.snakes.app;

import me.ippolitov.fit.snakes.game.*;
import me.ippolitov.fit.snakes.network.*;
import me.ippolitov.fit.snakes.ui.*;
import me.ippolitov.fit.snakes.SnakesProto.*;
import javax.swing.*;
import java.io.IOException;
import java.net.InetAddress;

public class GameApplication {
    private GameManager gameManager;
    private NetworkManager networkManager;
    private MainWindow mainWindow;

    public void run() {
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    initialize();
                    showUI();
                    printConnectionInfo();
                } catch (Exception e) {
                    e.printStackTrace();
                    JOptionPane.showMessageDialog(null,
                            "Ошибка при запуске: " + e.getMessage(),
                            "Ошибка", JOptionPane.ERROR_MESSAGE);
                    System.exit(1);
                }
            });
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    private void initialize() throws IOException {
        GameConfig defaultConfig = GameConfig.newBuilder()
                .setWidth(40)
                .setHeight(30)
                .setFoodStatic(1)
                .setStateDelayMs(1000)
                .build();
        RoleManager roleManager = new RoleManager();
        gameManager = new GameManager(roleManager, defaultConfig, "DefaultGame");
        MessageRouter messageRouter = new MessageRouter(gameManager);
        networkManager = new NetworkManager(messageRouter, 0);
        gameManager.setNetworkManager(networkManager);
    }

    private void showUI() {
        mainWindow = new MainWindow();
        mainWindow.setGameManager(gameManager);
        gameManager.setMainWindow(mainWindow);
        mainWindow.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                shutdown();
            }
        });
        mainWindow.setVisible(true);
    }

    private void printConnectionInfo() {
        try {
            String localAddress = InetAddress.getLocalHost().getHostAddress();
            int port = networkManager.getLocalPort();
            System.out.println("\n=======================================");
            System.out.println("ИГРА ЗАПУЩЕНА");
            System.out.println("IP-адрес: " + localAddress);
            System.out.println("Порт: " + port);
            System.out.println("Multicast: 239.192.0.4:9192");
            System.out.println("=======================================\n");
        } catch (Exception e) {
            System.err.println("Не удалось получить информацию о подключении: " + e.getMessage());
        }
    }

    public void shutdown() {
        if (gameManager != null) {
            gameManager.shutdown();
        }
        if (networkManager != null) {
            networkManager.close();
        }
        System.exit(0);
    }
}