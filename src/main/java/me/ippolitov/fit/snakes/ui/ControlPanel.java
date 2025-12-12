package me.ippolitov.fit.snakes.ui;

import me.ippolitov.fit.snakes.SnakesProto.*;
import me.ippolitov.fit.snakes.game.*;
import me.ippolitov.fit.snakes.network.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.*;
import java.util.List;
import java.util.Timer;
import java.util.concurrent.ConcurrentHashMap;

public class ControlPanel extends JPanel implements GameListUpdateListener {
    private static final boolean DEBUG = true;
    private GameManager gameManager;
    private MainWindow mainWindow;
    private JLabel gameInfoLabel;
    private JTable availableGamesTable;
    private JButton newGameButton;
    private JButton exitButton;
    private JButton refreshButton;
    private JPanel playersPanel;
    private DefaultTableModel gamesTableModel;
    private final Map<String, DiscoveredGame> discoveredGames = new ConcurrentHashMap<>();

    public static class DiscoveredGame {
        private final GameAnnouncement announcement;
        private final String address;
        private final int port;
        private long lastSeen;

        public DiscoveredGame(GameAnnouncement announcement, String address, int port) {
            this.announcement = announcement;
            this.address = address;
            this.port = port;
            this.lastSeen = System.currentTimeMillis();
        }

        public GameAnnouncement getAnnouncement() { return announcement; }
        public String getAddress() { return address; }
        public int getPort() { return port; }
        public String getGameName() { return announcement.getGameName(); }
        public int getPlayerCount() { return announcement.getPlayers() != null ? announcement.getPlayers().getPlayersCount() : 0; }
        public boolean canJoin() { return announcement.getCanJoin(); }
        public GameConfig getConfig() { return announcement.getConfig(); }

        public void updateLastSeen() { this.lastSeen = System.currentTimeMillis(); }
        public boolean isExpired(long timeoutMs) { return System.currentTimeMillis() - lastSeen > timeoutMs; }
    }

    public ControlPanel() {
        initializeUI();
        startCleanupTimer();
        setFocusable(false);
    }

    public void setGameManager(GameManager gameManager) {
        this.gameManager = gameManager;
        if (gameManager != null) gameManager.setGameListListener(this);
    }

    public void setMainWindow(MainWindow mainWindow) {
        this.mainWindow = mainWindow;
    }

    @Override
    public void onGameDiscovered(GameAnnouncement announcement, String address, int port) {
        SwingUtilities.invokeLater(() -> {
            DiscoveredGame game = new DiscoveredGame(announcement, address, port);
            String key = address + ":" + port + ":" + announcement.getGameName();
            discoveredGames.put(key, game);
            refreshGamesTable();
        });
    }

    @Override
    public void onGameRemoved(String address, int port, String gameName) {
        SwingUtilities.invokeLater(() -> {
            String key = address + ":" + port + ":" + gameName;
            discoveredGames.remove(key);
            refreshGamesTable();
        });
    }

    private void initializeUI() {
        setLayout(new BorderLayout());
        setPreferredSize(new Dimension(350, 600));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        add(createPlayersPanel(), BorderLayout.NORTH);
        add(createGameInfoPanel(), BorderLayout.CENTER);
        add(createControlButtonsPanel(), BorderLayout.SOUTH);
    }

    private JPanel createPlayersPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createTitledBorder("Рейтинг игроков"));
        panel.setPreferredSize(new Dimension(330, 150));
        playersPanel = new JPanel();
        playersPanel.setLayout(new BoxLayout(playersPanel, BoxLayout.Y_AXIS));
        JScrollPane scrollPane = new JScrollPane(playersPanel);
        scrollPane.setPreferredSize(new Dimension(320, 140));
        panel.add(scrollPane, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createGameInfoPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        JPanel currentGamePanel = new JPanel(new GridLayout(0, 1, 5, 5));
        currentGamePanel.setBorder(BorderFactory.createTitledBorder("Текущая игра"));
        gameInfoLabel = new JLabel("<html><center>Не в игре<br>Создайте новую игру<br>или присоединитесь к существующей</center></html>");
        gameInfoLabel.setHorizontalAlignment(SwingConstants.CENTER);
        currentGamePanel.add(gameInfoLabel);
        JPanel gamesPanel = new JPanel(new BorderLayout());
        gamesPanel.setBorder(BorderFactory.createTitledBorder("Доступные игры"));
        gamesPanel.setPreferredSize(new Dimension(330, 250));
        String[] columnNames = {"Игра", "Адрес", "Игроков", "Размер", ""};
        gamesTableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return column == 4; }
        };
        availableGamesTable = new JTable(gamesTableModel);
        availableGamesTable.setRowHeight(30);
        availableGamesTable.getTableHeader().setReorderingAllowed(false);
        availableGamesTable.getColumnModel().getColumn(0).setPreferredWidth(120);
        availableGamesTable.getColumnModel().getColumn(1).setPreferredWidth(80);
        availableGamesTable.getColumnModel().getColumn(2).setPreferredWidth(60);
        availableGamesTable.getColumnModel().getColumn(3).setPreferredWidth(60);
        availableGamesTable.getColumnModel().getColumn(4).setPreferredWidth(60);
        availableGamesTable.getColumn("").setCellRenderer(new ButtonRenderer());
        availableGamesTable.getColumn("").setCellEditor(new ButtonEditor(new JCheckBox(), this));
        JScrollPane tableScrollPane = new JScrollPane(availableGamesTable);
        tableScrollPane.setPreferredSize(new Dimension(320, 200));
        gamesPanel.add(tableScrollPane, BorderLayout.CENTER);
        panel.add(currentGamePanel, BorderLayout.NORTH);
        panel.add(gamesPanel, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createControlButtonsPanel() {
        JPanel panel = new JPanel(new GridLayout(3, 1, 5, 5));
        newGameButton = new JButton("Новая игра");
        refreshButton = new JButton("Обновить список");
        exitButton = new JButton("Выход");
        newGameButton.addActionListener(this::handleNewGame);
        refreshButton.addActionListener(this::handleRefresh);
        exitButton.addActionListener(this::handleExit);
        newGameButton.setFocusable(false);
        refreshButton.setFocusable(false);
        exitButton.setFocusable(false);
        panel.add(newGameButton);
        panel.add(refreshButton);
        panel.add(exitButton);
        return panel;
    }

    private void handleNewGame(ActionEvent e) {
        NewGameDialog dialog = new NewGameDialog(mainWindow, gameManager);
        dialog.setVisible(true);
    }

    private void handleRefresh(ActionEvent e) {
        updateGamesTable();
    }

    public void addDiscoveredGame(DiscoveredGame game) {
        String key = game.getAddress() + ":" + game.getPort() + ":" + game.getGameName();
        discoveredGames.put(key, game);
        game.updateLastSeen();
        SwingUtilities.invokeLater(() -> refreshGamesTable());
    }

    private void refreshGamesTable() {
        long now = System.currentTimeMillis();
        discoveredGames.entrySet().removeIf(entry -> now - entry.getValue().lastSeen > 5000);
        gamesTableModel.setRowCount(0);
        List<DiscoveredGame> sortedGames = new ArrayList<>(discoveredGames.values());
        sortedGames.sort((g1, g2) -> {
            int nameCompare = g1.getGameName().compareTo(g2.getGameName());
            if (nameCompare != 0) return nameCompare;
            return Integer.compare(g1.getPort(), g2.getPort());
        });

        for (DiscoveredGame game : sortedGames) {
            String addressPort = game.getAddress() + ":" + game.getPort();
            String playersCount = game.getPlayerCount() + "";
            String size = game.getConfig().getWidth() + "x" + game.getConfig().getHeight();
            String buttonText = game.canJoin() ? "Вход" : "Полно";
            Object[] row = {game.getGameName(), addressPort, playersCount, size, buttonText};
            gamesTableModel.addRow(row);
        }
    }

    private void updateGamesTable() {
        refreshGamesTable();
    }

    public void updateGameInfo() {
        StringBuilder info = new StringBuilder("<html>");
        NodeRole myRole = gameManager.getRoleManager().getMyRole();
        GameState currentState = gameManager.getCurrentState();

        if (myRole == NodeRole.MASTER) {
            info.append("<b>Роль:</b> Ведущий (MASTER)<br>");
            info.append("<b>Игра:</b> ").append(gameManager.getGameName()).append("<br>");
            if (currentState != null) {
                info.append("<b>Ход:</b> ").append(currentState.getStateOrder()).append("<br>");
                info.append("<b>Игроков:</b> ").append(currentState.getPlayers().getPlayersCount()).append("<br>");
                info.append("<b>Змей:</b> ").append(currentState.getSnakesCount()).append("<br>");
            }
        } else if (myRole == NodeRole.DEPUTY) {
            info.append("<b>Роль:</b> Заместитель (DEPUTY)<br>");
            info.append("<b>ID:</b> ").append(gameManager.getMyPlayerId()).append("<br>");
            if (currentState != null) {
                info.append("<b>Ход:</b> ").append(currentState.getStateOrder()).append("<br>");
                info.append("<b>Игроков:</b> ").append(currentState.getPlayers().getPlayersCount()).append("<br>");
                info.append("<b>Змей:</b> ").append(currentState.getSnakesCount()).append("<br>");
            }
        } else if (myRole == NodeRole.NORMAL) {
            info.append("<b>Роль:</b> Игрок (NORMAL)<br>");
            info.append("<b>ID:</b> ").append(gameManager.getMyPlayerId()).append("<br>");
            if (currentState != null) {
                info.append("<b>Ход:</b> ").append(currentState.getStateOrder()).append("<br>");
                info.append("<b>Игроков:</b> ").append(currentState.getPlayers().getPlayersCount()).append("<br>");
                info.append("<b>Змей:</b> ").append(currentState.getSnakesCount()).append("<br>");
            }
        } else if (myRole == NodeRole.VIEWER) {
            info.append("<b>Роль:</b> Наблюдатель (VIEWER)<br>");
            if (currentState != null) {
                info.append("<b>Ход:</b> ").append(currentState.getStateOrder()).append("<br>");
                info.append("<b>Змей:</b> ").append(currentState.getSnakesCount()).append("<br>");
            }
        } else {
            info.append("<b>Не в игре</b><br>");
            info.append("Создайте новую игру<br>");
            info.append("или присоединитесь к существующей");
        }

        info.append("</html>");
        gameInfoLabel.setText(info.toString());
        updatePlayersList();
    }

    private void updatePlayersList() {
        playersPanel.removeAll();
        GameState currentState = gameManager.getCurrentState();
        if (currentState == null) {
            JLabel label = new JLabel("Не в игре");
            playersPanel.add(label);
            return;
        }

        JLabel header = new JLabel("Имя | Очки | Роль");
        header.setFont(new Font("Arial", Font.BOLD, 12));
        playersPanel.add(header);
        playersPanel.add(new JSeparator());

        List<GamePlayer> sortedPlayers = new ArrayList<>(currentState.getPlayers().getPlayersList());
        sortedPlayers.sort((p1, p2) -> Integer.compare(p2.getScore(), p1.getScore()));

        for (GamePlayer player : sortedPlayers) {
            String playerInfo = String.format("%s | %d | %s", player.getName(), player.getScore(), roleToString(player.getRole()));
            JLabel playerLabel = new JLabel(playerInfo);
            playerLabel.setFont(new Font("Arial", Font.PLAIN, 11));
            if (player.getId() == gameManager.getMyPlayerId()) {
                playerLabel.setFont(new Font("Arial", Font.BOLD, 11));
                playerLabel.setForeground(Color.BLUE);
            }
            playersPanel.add(playerLabel);
        }

        playersPanel.revalidate();
        playersPanel.repaint();
    }

    private String roleToString(NodeRole role) {
        switch (role) {
            case MASTER: return "Ведущий";
            case DEPUTY: return "Заместитель";
            case NORMAL: return "Игрок";
            case VIEWER: return "Наблюдатель";
            default: return "Неизвестно";
        }
    }

    private void startCleanupTimer() {
        Timer cleanupTimer = new Timer(true);
        cleanupTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                SwingUtilities.invokeLater(() -> {
                    updateGamesTable();
                    updateGameInfo();
                });
            }
        }, 1000, 1000);
    }

    private void handleExit(ActionEvent e) {
        int result = JOptionPane.showConfirmDialog(mainWindow, "Вы уверены, что хотите выйти?", "Выход из игры", JOptionPane.YES_NO_OPTION);
        if (result == JOptionPane.YES_OPTION) {
            gameManager.shutdown();
            System.exit(0);
        }
    }

    class ButtonRenderer extends JButton implements javax.swing.table.TableCellRenderer {
        public ButtonRenderer() {
            setOpaque(true);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                                                       boolean isSelected, boolean hasFocus, int row, int column) {
            List<DiscoveredGame> games = new ArrayList<>(discoveredGames.values());
            if (row < games.size()) {
                DiscoveredGame game = games.get(row);
                boolean isOwnGame = gameManager.isMyGame(game.getAddress(), game.getPort());
                boolean alreadyInGame = gameManager.getRoleManager().getMyRole() != NodeRole.NORMAL &&
                        gameManager.getRoleManager().getMyRole() != NodeRole.VIEWER;

                setText("▷");
                if (isOwnGame) {
                    setEnabled(false);
                    setBackground(Color.LIGHT_GRAY);
                } else if (!game.canJoin()) {
                    setEnabled(false);
                    setBackground(Color.LIGHT_GRAY);
                } else if (alreadyInGame) {
                    setEnabled(true);
                    setBackground(Color.YELLOW);
                } else {
                    setEnabled(true);
                    setBackground(Color.GREEN);
                }
            }

            setForeground(Color.BLACK);
            setBackground(isSelected ? Color.LIGHT_GRAY : getBackground());
            return this;
        }
    }

    class ButtonEditor extends DefaultCellEditor {
        private JButton button;
        private int currentRow;
        private ControlPanel parentPanel;

        public ButtonEditor(JCheckBox checkBox, ControlPanel parentPanel) {
            super(checkBox);
            this.parentPanel = parentPanel;
            button = new JButton();
            button.setOpaque(true);
            button.addActionListener(e -> {
                fireEditingStopped();
                handleJoinGame(currentRow);
            });
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value,
                                                     boolean isSelected, int row, int column) {
            currentRow = row;
            List<DiscoveredGame> games = new ArrayList<>(parentPanel.discoveredGames.values());
            if (row < games.size()) {
                DiscoveredGame game = games.get(row);
                boolean isOwnGame = gameManager.isMyGame(game.getAddress(), game.getPort());
                boolean alreadyInGame = gameManager.getRoleManager().getMyRole() != NodeRole.NORMAL &&
                        gameManager.getRoleManager().getMyRole() != NodeRole.VIEWER;

                button.setText("▷");
                if (isOwnGame) {
                    button.setEnabled(false);
                    button.setBackground(Color.LIGHT_GRAY);
                } else if (!game.canJoin()) {
                    button.setEnabled(false);
                    button.setBackground(Color.LIGHT_GRAY);
                } else if (alreadyInGame) {
                    button.setEnabled(true);
                    button.setBackground(Color.YELLOW);
                } else {
                    button.setEnabled(true);
                    button.setBackground(Color.GREEN);
                }
            }

            return button;
        }

        @Override
        public Object getCellEditorValue() {
            return button.getText();
        }

        private void handleJoinGame(int row) {
            debug("UI: Handling join game for row " + row);
            List<DiscoveredGame> games = new ArrayList<>(parentPanel.discoveredGames.values());
            if (row < games.size()) {
                DiscoveredGame game = games.get(row);
                debug("UI: Selected game: " + game.getGameName() + " at " + game.getAddress() + ":" + game.getPort());

                if (gameManager.isMyGame(game.getAddress(), game.getPort())) {
                    parentPanel.mainWindow.showError("Это ваша собственная игра!");
                    return;
                }

                boolean alreadyInGame = gameManager.getRoleManager().getMyRole() != NodeRole.VIEWER;
                if (alreadyInGame) {
                    int result = JOptionPane.showConfirmDialog(parentPanel.mainWindow,
                            "Вы уже в игре. Присоединение к новой игре приведет к выходу из текущей.\nПродолжить?",
                            "Выход из текущей игры", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                    if (result != JOptionPane.YES_OPTION) return;
                    gameManager.shutdown();
                }

                if (!game.canJoin()) {
                    parentPanel.mainWindow.showError("Нельзя присоединиться к этой игре (мест нет)");
                    return;
                }

                String playerName = JOptionPane.showInputDialog(parentPanel.mainWindow,
                        "Введите ваше имя:", "Присоединение к игре", JOptionPane.QUESTION_MESSAGE);
                if (playerName == null || playerName.trim().isEmpty()) return;
                playerName = playerName.trim();

                Object[] options = {"Игрок", "Наблюдатель"};
                int choice = JOptionPane.showOptionDialog(parentPanel.mainWindow,
                        "Выберите режим присоединения:", "Режим присоединения",
                        JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
                if (choice == -1) return;

                NodeRole requestedRole = (choice == 0) ? NodeRole.NORMAL : NodeRole.VIEWER;
                debug("UI: Sending join request for player: " + playerName + ", role: " + requestedRole);

                try {
                    if (gameManager != null) gameManager.setGameConfig(game.getConfig());
                    gameManager.sendJoinRequest(game.getAddress(), game.getPort(), game.getGameName(),
                            playerName, requestedRole);
                    debug("UI: Join request sent successfully");
                } catch (Exception e) {
                    debug("UI: Error sending join request: " + e.getMessage());
                    e.printStackTrace();
                    parentPanel.mainWindow.showError("Ошибка при присоединении: " + e.getMessage());
                }
            } else {
                debug("UI: Row " + row + " out of bounds, games size: " + games.size());
            }
        }

        @Override
        public boolean stopCellEditing() {
            return super.stopCellEditing();
        }
    }

    private static void debug(String message) {
        if (DEBUG) System.out.println("[DEBUG] " + Thread.currentThread().getName() + " | " + message);
    }
}