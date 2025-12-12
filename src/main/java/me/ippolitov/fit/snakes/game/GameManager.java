package me.ippolitov.fit.snakes.game;

import me.ippolitov.fit.snakes.network.MessageRouter;
import me.ippolitov.fit.snakes.network.MessageSender;
import me.ippolitov.fit.snakes.network.NetworkManager;
import me.ippolitov.fit.snakes.ui.GameListUpdateListener;
import me.ippolitov.fit.snakes.ui.MainWindow;
import me.ippolitov.fit.snakes.SnakesProto.GameState.*;
import me.ippolitov.fit.snakes.SnakesProto.GameMessage.*;
import me.ippolitov.fit.snakes.SnakesProto.*;
import javax.swing.*;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;


public class GameManager implements MessageRouter.Handlers {
    private static final boolean DEBUG = true;
    private final long PING_INTERVAL_MS;
    private final long TIMEOUT_MS;
    private GameEngine gameEngine;
    private NetworkManager networkManager;
    private final RoleManager roleManager;
    private MessageSender messageSender;
    private MainWindow mainWindow;
    private final Map<Integer, PlayerInfo> allPlayers = new ConcurrentHashMap<>();
    private GameState currentState;
    private GameConfig gameConfig;
    private final Map<Integer, SteerCommand> steerCommands = new ConcurrentHashMap<>();
    private ScheduledExecutorService scheduler;
    private final ExecutorService taskExecutor;
    private String gameName;
    private int myPlayerId = -1;
    private boolean gameRunning = false;
    private volatile boolean isShuttingDown = false;
    private int currentDeputyId = -1;
    private int currentMasterId = -1;
    private final AtomicBoolean isBecomingMaster = new AtomicBoolean(false);
    private InetAddress pendingJoinAddress;
    private int pendingJoinPort;
    private String pendingJoinName;
    private NodeRole pendingJoinRole;
    private GameListUpdateListener gameListListener;

    private static class PlayerInfo {
        private GamePlayer gamePlayer;
        private InetAddress networkAddress;
        private int networkPort;
        private long lastSeen;

        PlayerInfo(int id, String name, NodeRole role, InetAddress address, int port) {
            this.gamePlayer = GamePlayer.newBuilder().setId(id).setName(name).setRole(role).setScore(0).setType(PlayerType.HUMAN).build();
            this.networkAddress = address;
            this.networkPort = port;
            this.lastSeen = System.currentTimeMillis();
        }

        GamePlayer toGamePlayerForSender(int senderId) {
            GamePlayer.Builder builder = gamePlayer.toBuilder();
            if (gamePlayer.getId() != senderId && networkAddress != null && networkPort > 0) {
                builder.setIpAddress(networkAddress.getHostAddress()).setPort(networkPort);
            }
            return builder.build();
        }

        GamePlayer toGamePlayerWithAddress() {
            GamePlayer.Builder builder = gamePlayer.toBuilder();
            if (networkAddress != null && networkPort > 0) {
                builder.setIpAddress(networkAddress.getHostAddress()).setPort(networkPort);
            }
            return builder.build();
        }

        int getId() { return gamePlayer.getId(); }
        String getName() { return gamePlayer.getName(); }
        NodeRole getRole() { return gamePlayer.getRole(); }
        int getScore() { return gamePlayer.getScore(); }
        InetAddress getAddress() { return networkAddress; }
        int getPort() { return networkPort; }

        void setRole(NodeRole role) {
            gamePlayer = gamePlayer.toBuilder().setRole(role).build();
            debug("PlayerInfo: Установлена роль " + role + " для игрока " + getId());
        }

        void setScore(int score) {
            gamePlayer = gamePlayer.toBuilder().setScore(score).build();
        }

        void setNetworkAddress(InetAddress address, int port) {
            this.networkAddress = address;
            this.networkPort = port;
        }

        void updateSeen() { this.lastSeen = System.currentTimeMillis(); }

        boolean isExpired(long timeout) { return System.currentTimeMillis() - lastSeen > timeout; }
    }

    private static class SteerCommand {
        final Direction direction;
        final long seq;
        SteerCommand(Direction direction, long seq) {
            this.direction = direction;
            this.seq = seq;
        }
    }

    public GameManager(RoleManager roleManager, GameConfig config, String gameName) {
        this.roleManager = roleManager;
        this.gameConfig = config;
        this.gameName = gameName;
        PING_INTERVAL_MS = config.getStateDelayMs() / 10;
        TIMEOUT_MS = (long) (config.getStateDelayMs() * 0.8);
        this.taskExecutor = Executors.newFixedThreadPool(2, new ThreadFactory() {
            private int count = 0;
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r);
                t.setDaemon(true);
                t.setName("GameManager-Task-" + (++count));
                return t;
            }
        });
    }

    public void setNetworkManager(NetworkManager networkManager) {
        this.networkManager = networkManager;
        this.messageSender = new MessageSender(networkManager, gameConfig.getStateDelayMs());
    }

    public void setMainWindow(MainWindow mainWindow) { this.mainWindow = mainWindow; }
    public void setMyPlayerId(int playerId) {
        this.myPlayerId = playerId;
    }
    public void setGameListListener(GameListUpdateListener listener) { this.gameListListener = listener; }

    public void startAsMaster() {
        debug("Начинаю игру как MASTER");
        roleManager.setMyRole(NodeRole.MASTER);
        gameRunning = true;
        isBecomingMaster.set(false);
        myPlayerId = 1;
        currentMasterId = myPlayerId;
        setMyPlayerId(myPlayerId);
        gameEngine = new GameEngine(gameConfig);

        try {
            InetAddress myAddress = InetAddress.getLocalHost();
            int myPort = networkManager.getLocalPort();
            boolean added = gameEngine.addSnakeAtFreeArea(myPlayerId, "Master", NodeRole.MASTER);
            if (!added) {
                debug("Не удалось добавить змейку MASTER");
                JOptionPane.showMessageDialog(mainWindow, "Не удалось создать игру: недостаточно места на поле", "Ошибка", JOptionPane.ERROR_MESSAGE);
                return;
            }

            PlayerInfo masterInfo = new PlayerInfo(myPlayerId, "Master", NodeRole.MASTER, myAddress, myPort);
            allPlayers.put(myPlayerId, masterInfo);
            debug("Игра начата как MASTER, ID=" + myPlayerId);
            startPeriodicTasks();
            sendAnnouncement();
        } catch (Exception e) {
            debug("Ошибка получения адреса: " + e.getMessage());
            JOptionPane.showMessageDialog(mainWindow, "Ошибка при создании игры: " + e.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE);
            return;
        }

        currentState = gameEngine.getGameState();
        debug("Игра успешно создана как MASTER");
    }

    @Override
    public void onAnnouncement(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        if (gameListListener != null) {
            for (GameAnnouncement game : msg.getAnnouncement().getGamesList()) {
                gameListListener.onGameDiscovered(game, from.getHostAddress(), port);
            }
        }
    }

    @Override
    public void onJoin(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        taskExecutor.submit(() -> handleJoin(msg, from, port));
    }

    private void handleJoin(GameMessage msg, InetAddress from, int port) {
        if (roleManager.getMyRole() != NodeRole.MASTER) {
            debug("Не MASTER, игнорирую Join");
            sendError(from, port, "Not a master node");
            return;
        }

        JoinMsg joinMsg = msg.getJoin();
        debug("Обрабатываю Join: " + joinMsg.getPlayerName() + ", роль: " + joinMsg.getRequestedRole());
        if (!joinMsg.getGameName().equals(gameName)) {
            sendError(from, port, "Wrong game name");
            return;
        }

        if (findPlayerByAddress(from, port).isPresent()) {
            debug("Игрок уже присоединился");
            return;
        }

        int newId = generatePlayerId();
        NodeRole playerRole = joinMsg.getRequestedRole();
        PlayerInfo newPlayer = new PlayerInfo(newId, joinMsg.getPlayerName(), playerRole, from, port);
        allPlayers.put(newId, newPlayer);
        sendAckWithPlayerId(from, port, newId);

        if (playerRole == NodeRole.NORMAL) {
            boolean added = gameEngine.addSnakeAtFreeArea(newId, joinMsg.getPlayerName(), NodeRole.NORMAL);
            if (!added) {
                allPlayers.remove(newId);
                sendError(from, port, "No space for new snake");
                return;
            }

            if (currentDeputyId == -1 && newId != myPlayerId) {
                debug("Назначаю нового игрока " + newId + " как DEPUTY");
                newPlayer.setRole(NodeRole.DEPUTY);
                currentDeputyId = newId;
                gameEngine.updatePlayerRole(newId, NodeRole.DEPUTY);
                sendRoleChangeMsgToPlayer(newPlayer, NodeRole.MASTER, NodeRole.DEPUTY);
            }
        }

        debug("Добавлен игрок: " + newPlayer);
        currentState = gameEngine.getGameState();
        broadcastState();
    }

    @Override
    public void onAck(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        if (messageSender != null) messageSender.receiveAck(msg.getMsgSeq());

        if (pendingJoinAddress != null && pendingJoinAddress.equals(from) && pendingJoinPort == port && msg.hasReceiverId()) {
            int assignedId = msg.getReceiverId();
            myPlayerId = assignedId;
            setMyPlayerId(assignedId);
            roleManager.setMyRole(pendingJoinRole);
            PlayerInfo myInfo = new PlayerInfo(myPlayerId, pendingJoinName, pendingJoinRole, from, port);
            allPlayers.put(myPlayerId, myInfo);
            PlayerInfo masterInfo = allPlayers.get(1);
            if (masterInfo == null) {
                masterInfo = new PlayerInfo(1, "Master", NodeRole.MASTER, from, port);
                allPlayers.put(1, masterInfo);
            }
            currentMasterId = 1;
            gameRunning = true;
            clearPendingJoin();
            debug("Успешно присоединился. Мой ID: " + myPlayerId + ", роль: " + roleManager.getMyRole());
            startPeriodicTasks();
        }

        findPlayerByAddress(from, port).ifPresent(PlayerInfo::updateSeen);
    }

    @Override
    public void onState(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;

        GameState newState = msg.getState().getState();
        debug("Получен State #" + newState.getStateOrder() + " от " + from + ":" + port);
        long msgSeq = msg.getMsgSeq();

        if (currentState == null || newState.getStateOrder() > currentState.getStateOrder()) {
            debug("Принимаю новый State #" + newState.getStateOrder());
            currentState = newState;

            if (msg.hasSenderId()) {
                PlayerInfo sender = allPlayers.get(msg.getSenderId());
                if (sender != null && sender.getRole() == NodeRole.MASTER) {
                    currentMasterId = msg.getSenderId();
                    debug("MASTER ID обновлен из State сообщения: " + currentMasterId);
                }
            }

            updatePlayersFromState(newState);
            SwingUtilities.invokeLater(() -> {
                if (mainWindow != null && mainWindow.getGamePanel() != null) mainWindow.getGamePanel().repaint();
            });

            sendAck(from, port, msgSeq);
        } else {
            debug("Игнорирую старый State #" + newState.getStateOrder());
        }
    }

    @Override
    public void onSteer(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        long msgSeq = msg.getMsgSeq();
        findPlayerByAddress(from, port).ifPresent(player -> {
            player.updateSeen();
            SteerMsg steerMsg = msg.getSteer();
            SteerCommand existing = steerCommands.get(player.getId());
            if (existing == null || msg.getMsgSeq() > existing.seq) {
                steerCommands.put(player.getId(), new SteerCommand(steerMsg.getDirection(), msg.getMsgSeq()));
                debug("Команда поворота сохранена для игрока " + player.getId());
            }
        });
        sendAck(from, port, msgSeq);
    }

    @Override
    public void onRoleChange(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;

        RoleChangeMsg roleChangeMsg = msg.getRoleChange();
        int senderId = msg.getSenderId();
        long msgSeq = msg.getMsgSeq();

        debug("Получен RoleChange от " + from + ":" + port + ": senderId=" + senderId + ", senderRole=" + roleChangeMsg.getSenderRole() + ", receiverRole=" + (roleChangeMsg.hasReceiverRole() ? roleChangeMsg.getReceiverRole() : "none"));
        findPlayerByAddress(from, port).ifPresent(player -> {
            player.updateSeen();
            player.setNetworkAddress(from, port);
        });

        if (msg.hasReceiverId() && msg.getReceiverId() == myPlayerId) {
            debug("RoleChangeMsg адресован мне (ID=" + myPlayerId + ")");
            if (roleChangeMsg.hasReceiverRole()) {
                NodeRole newRole = roleChangeMsg.getReceiverRole();
                debug("Меня назначают " + newRole);
                if (newRole == NodeRole.MASTER && isBecomingMaster.get()) {
                    debug("Игнорирую назначение MASTER, т.к. уже становлюсь им");
                    sendAck(from, port, msgSeq);
                    return;
                }

                roleManager.setMyRole(newRole);
                PlayerInfo me = allPlayers.get(myPlayerId);
                if (me != null) me.setRole(newRole);

                if (newRole == NodeRole.DEPUTY) {
                    currentDeputyId = myPlayerId;
                    debug("Я теперь DEPUTY!");
                } else if (newRole == NodeRole.MASTER) {
                    currentMasterId = myPlayerId;
                    debug("Я теперь MASTER!");
                    if (!isBecomingMaster.get()) {
                        isBecomingMaster.set(true);
                        becomeMasterFromRoleChange();
                    }
                } else if (newRole == NodeRole.VIEWER) {
                    if (myPlayerId == currentMasterId) currentMasterId = -1;
                    if (myPlayerId == currentDeputyId) currentDeputyId = -1;
                }
            }
        } else if (roleChangeMsg.getSenderRole() == NodeRole.MASTER && !roleChangeMsg.hasReceiverRole()) {
            int newMasterId = senderId;
            debug("Игрок " + newMasterId + " объявил себя MASTER");
            if (roleManager.getMyRole() == NodeRole.MASTER && myPlayerId != newMasterId) {
                if (newMasterId < myPlayerId) {
                    debug("Другой MASTER с меньшим ID (" + newMasterId + " < " + myPlayerId + "), уступаю");
                    roleManager.setMyRole(NodeRole.NORMAL);
                    PlayerInfo me = allPlayers.get(myPlayerId);
                    if (me != null) me.setRole(NodeRole.NORMAL);
                    currentMasterId = newMasterId;
                    if (scheduler != null) scheduler.shutdownNow();
                    startPeriodicTasks();
                } else {
                    debug("Я остаюсь MASTER'ом (мой ID меньше: " + myPlayerId + " < " + newMasterId + ")");
                }
                sendAck(from, port, msgSeq);
                return;
            }

            currentMasterId = newMasterId;
            PlayerInfo newMaster = allPlayers.get(newMasterId);
            if (newMaster != null) {
                newMaster.setRole(NodeRole.MASTER);
                newMaster.setNetworkAddress(from, port);
                debug("Новый MASTER обновлен: " + newMaster);
            }

            if (myPlayerId != newMasterId && roleManager.getMyRole() == NodeRole.MASTER) {
                debug("Я больше не MASTER, становлюсь NORMAL");
                roleManager.setMyRole(NodeRole.NORMAL);
                PlayerInfo me = allPlayers.get(myPlayerId);
                if (me != null) me.setRole(NodeRole.NORMAL);
                if (scheduler != null) scheduler.shutdownNow();
                startPeriodicTasks();
            }
        } else if (roleChangeMsg.getReceiverRole() == NodeRole.DEPUTY && msg.hasReceiverId()) {
            int newDeputyId = msg.getReceiverId();
            debug("Игрок " + newDeputyId + " стал DEPUTY");
            if (myPlayerId != newDeputyId) {
                currentDeputyId = newDeputyId;
                PlayerInfo newDeputy = allPlayers.get(newDeputyId);
                if (newDeputy != null) {
                    newDeputy.setRole(NodeRole.DEPUTY);
                    debug("Новый DEPUTY обновлен: " + newDeputy);
                }

                if (myPlayerId == currentDeputyId && roleManager.getMyRole() == NodeRole.DEPUTY) {
                    debug("Меня больше не DEPUTY, становлюсь NORMAL");
                    roleManager.setMyRole(NodeRole.NORMAL);
                    PlayerInfo me = allPlayers.get(myPlayerId);
                    if (me != null) me.setRole(NodeRole.NORMAL);
                    currentDeputyId = newDeputyId;
                }
            }
        }

        sendAck(from, port, msgSeq);
    }

    @Override
    public void onError(GameMessage msg, InetAddress from, int port) {
        String error = msg.getError().getErrorMessage();
        debug("Получена ошибка: " + error);
        long msgSeq = msg.getMsgSeq();

        if (pendingJoinAddress != null && pendingJoinAddress.equals(from)) {
            SwingUtilities.invokeLater(() -> {
                if (mainWindow != null) JOptionPane.showMessageDialog(mainWindow, "Не удалось присоединиться: " + error, "Ошибка присоединения", JOptionPane.ERROR_MESSAGE);
            });
            clearPendingJoin();
        }

        sendAck(from, port, msgSeq);
    }

    @Override
    public void onPing(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        long msgSeq = msg.getMsgSeq();
        findPlayerByAddress(from, port).ifPresent(PlayerInfo::updateSeen);
        sendAck(from, port, msgSeq);
    }

    @Override
    public void onDiscover(GameMessage msg, InetAddress from, int port) {
        if (isShuttingDown) return;
        if (roleManager.getMyRole() == NodeRole.MASTER && gameRunning) sendAnnouncement();
    }

    private void updateGame() {
        if (isShuttingDown || roleManager.getMyRole() != NodeRole.MASTER || !gameRunning) return;

        debug("MASTER: Обновляю игру, ход: " + (currentState != null ? currentState.getStateOrder() : 0));
        for (Map.Entry<Integer, SteerCommand> entry : steerCommands.entrySet()) gameEngine.steer(entry.getKey(), entry.getValue().direction);
        steerCommands.clear();
        gameEngine.nextTurn();
        currentState = gameEngine.getGameState();
        syncScoresFromGameEngine();
        broadcastState();
        debug("MASTER: Ход завершен, новый порядок: " + currentState.getStateOrder());
    }

    private void sendAnnouncement() {
        if (isShuttingDown || messageSender == null) return;

        List<GamePlayer> playersForMessage = new ArrayList<>();
        for (PlayerInfo player : allPlayers.values()) playersForMessage.add(player.toGamePlayerForSender(myPlayerId));

        AnnouncementMsg msg = AnnouncementMsg.newBuilder().addGames(GameAnnouncement.newBuilder()
                .setGameName(gameName)
                .setPlayers(GamePlayers.newBuilder().addAllPlayers(playersForMessage))
                .setConfig(gameConfig)
                .setCanJoin(true)
                .build()).build();

        long seq = messageSender.getNextSeq();
        GameMessage gameMsg = GameMessage.newBuilder().setMsgSeq(seq).setAnnouncement(msg).build();
        messageSender.sendMulticast(gameMsg);
        debug("Отправлен Announcement, игроков: " + playersForMessage.size());
    }

    private void broadcastState() {
        if (isShuttingDown || currentState == null || messageSender == null) return;

        List<GamePlayer> currentPlayers = new ArrayList<>();
        debug("Собираю игроков для State. Всего игроков в allPlayers: " + allPlayers.size());

        for (PlayerInfo player : allPlayers.values()) {
            GamePlayer gp = player.toGamePlayerWithAddress();
            currentPlayers.add(gp);
            debug("  Игрок " + player.getId() + " (" + player.getRole() + "): " + (player.getAddress() != null ? player.getAddress() + ":" + player.getPort() : "нет адреса"));
        }

        GameState updatedState = currentState.toBuilder()
                .setPlayers(GamePlayers.newBuilder().addAllPlayers(currentPlayers)).build();

        debug("MASTER: Отправляю State #" + updatedState.getStateOrder() + " с " + updatedState.getPlayers().getPlayersCount() + " игроками");
        StateMsg stateMsg = StateMsg.newBuilder().setState(updatedState).build();
        long seq = messageSender.getNextSeq();
        GameMessage gameMsg = GameMessage.newBuilder().setMsgSeq(seq).setState(stateMsg).build();

        int sentCount = 0;
        for (PlayerInfo player : allPlayers.values()) {
            if (player.getId() == myPlayerId) continue;
            if (player.getAddress() != null && player.getPort() > 0) {
                messageSender.sendWithAck(gameMsg, player.getAddress(), player.getPort());
                debug("  Отправлен State игроку " + player.getId() + " (" + player.getRole() + ") на " + player.getAddress() + ":" + player.getPort());
                sentCount++;
            } else {
                debug("  ВНИМАНИЕ: Не могу отправить State игроку " + player.getId() + " (" + player.getRole() + "): адрес неизвестен!");
            }
        }

        debug("Отправлено State: " + sentCount + " из " + (allPlayers.size() - 1) + " игроков");
        if (sentCount == 0 && allPlayers.size() > 1) debug("КРИТИЧЕСКАЯ ОШИБКА: Не отправлено ни одного State! Проверьте адреса игроков.");
    }

    private void sendAck(InetAddress addr, int port, long msgSeq) {
        if (isShuttingDown || messageSender == null) return;

        GameMessage ackMsg = GameMessage.newBuilder()
                .setMsgSeq(msgSeq)
                .setAck(AckMsg.newBuilder().build())
                .build();

        messageSender.sendWithoutAck(ackMsg, addr, port);
    }

    private void sendAckWithPlayerId(InetAddress addr, int port, int playerId) {
        if (isShuttingDown || messageSender == null) return;

        long seq = messageSender.getNextSeq();
        GameMessage ackMsg = GameMessage.newBuilder()
                .setMsgSeq(seq)
                .setSenderId(myPlayerId)
                .setReceiverId(playerId)
                .setAck(AckMsg.newBuilder().build())
                .build();

        messageSender.sendWithAck(ackMsg, addr, port);
        debug("Отправлен ACK с receiverId=" + playerId);
    }

    private void sendError(InetAddress addr, int port, String error) {
        if (isShuttingDown || messageSender == null) return;

        long seq = messageSender.getNextSeq();
        GameMessage errorMsg = GameMessage.newBuilder()
                .setMsgSeq(seq)
                .setError(ErrorMsg.newBuilder().setErrorMessage(error).build())
                .build();

        messageSender.sendWithAck(errorMsg, addr, port);
    }

    private void sendRoleChangeMsgToPlayer(PlayerInfo player, NodeRole senderRole, NodeRole receiverRole) {
        if (isShuttingDown || messageSender == null || player == null || player.getAddress() == null) return;

        debug("Отправляю RoleChangeMsg игроку " + player.getId() + ": senderRole=" + senderRole + ", receiverRole=" + receiverRole);
        RoleChangeMsg roleChangeMsg = RoleChangeMsg.newBuilder().setSenderRole(senderRole).setReceiverRole(receiverRole).build();
        long seq = messageSender.getNextSeq();
        GameMessage gameMsg = GameMessage.newBuilder()
                .setMsgSeq(seq)
                .setSenderId(myPlayerId)
                .setReceiverId(player.getId())
                .setRoleChange(roleChangeMsg)
                .build();

        messageSender.sendWithAck(gameMsg, player.getAddress(), player.getPort());
    }

    private void broadcastRoleChangeAsMaster() {
        if (isShuttingDown || messageSender == null) return;

        debug("Broadcast: Я теперь MASTER (ID=" + myPlayerId + ")");
        RoleChangeMsg roleChangeMsg = RoleChangeMsg.newBuilder().setSenderRole(NodeRole.MASTER).build();
        long seq = messageSender.getNextSeq();
        GameMessage gameMsg = GameMessage.newBuilder().setMsgSeq(seq).setSenderId(myPlayerId).setRoleChange(roleChangeMsg).build();

        for (PlayerInfo player : allPlayers.values()) {
            if (player.getId() == myPlayerId) continue;
            if (player.getAddress() != null && player.getPort() > 0) {
                messageSender.sendWithAck(gameMsg, player.getAddress(), player.getPort());
                debug("  Отправил RoleChange (я MASTER) игроку " + player.getId());
            }
        }
    }

    public void sendSteerCommand(Direction direction) {
        if (isShuttingDown || myPlayerId <= 0) return;

        debug("Игрок " + myPlayerId + " хочет повернуть: " + direction);
        if (roleManager.getMyRole() == NodeRole.MASTER) {
            SteerCommand cmd = new SteerCommand(direction, System.currentTimeMillis());
            steerCommands.put(myPlayerId, cmd);
            debug("Я MASTER, сохраняю команду для себя");
        } else {
            PlayerInfo master = allPlayers.get(currentMasterId);
            if (master != null && master.getAddress() != null && master.getPort() > 0) {
                long seq = messageSender.getNextSeq();
                SteerMsg steerMsg = SteerMsg.newBuilder().setDirection(direction).build();
                GameMessage gameMsg = GameMessage.newBuilder().setMsgSeq(seq).setSenderId(myPlayerId).setSteer(steerMsg).build();
                messageSender.sendWithAck(gameMsg, master.getAddress(), master.getPort());
                debug("Отправлен SteerMsg MASTER " + master.getId());
            } else {
                debug("MASTER не найден для отправки команды");
            }
        }
    }

    public void sendJoinRequest(String address, int port, String gameName, String playerName, NodeRole requestedRole) {
        try {
            debug("Отправляю Join запрос на " + address + ":" + port);
            InetAddress inetAddress = InetAddress.getByName(address);
            pendingJoinAddress = inetAddress;
            pendingJoinPort = port;
            pendingJoinName = playerName;
            pendingJoinRole = requestedRole;
            this.gameName = gameName;

            long seq = messageSender.getNextSeq();
            JoinMsg joinMsg = JoinMsg.newBuilder()
                    .setPlayerType(PlayerType.HUMAN)
                    .setPlayerName(playerName)
                    .setGameName(gameName)
                    .setRequestedRole(requestedRole)
                    .build();

            GameMessage gameMsg = GameMessage.newBuilder().setMsgSeq(seq).setJoin(joinMsg).build();
            messageSender.sendWithAck(gameMsg, inetAddress, port);
            debug("Join запрос отправлен");
        } catch (Exception e) {
            debug("Ошибка отправки Join: " + e.getMessage());
            SwingUtilities.invokeLater(() -> {
                if (mainWindow != null) JOptionPane.showMessageDialog(mainWindow, "Ошибка подключения: " + e.getMessage(), "Ошибка подключения", JOptionPane.ERROR_MESSAGE);
            });
        }
    }

    private Optional<PlayerInfo> findPlayerByAddress(InetAddress address, int port) {
        return allPlayers.values().stream().filter(p -> p.getAddress() != null && p.getAddress().equals(address) && p.getPort() == port).findFirst();
    }

    private int generatePlayerId() {
        int id = 1;
        while (allPlayers.containsKey(id)) id++;
        return id;
    }

    private void updatePlayersFromState(GameState state) {
        debug("Обновляю игроков из State");
        Set<Integer> playersInState = new HashSet<>();
        Map<Integer, PlayerInfo> oldPlayers = new HashMap<>();
        for (PlayerInfo player : allPlayers.values()) oldPlayers.put(player.getId(), player);

        for (GamePlayer gamePlayer : state.getPlayers().getPlayersList()) {
            playersInState.add(gamePlayer.getId());
            PlayerInfo existing = allPlayers.get(gamePlayer.getId());
            if (existing != null) {
                existing.setRole(gamePlayer.getRole());
                existing.setScore(gamePlayer.getScore());
                if (gamePlayer.hasIpAddress() && gamePlayer.hasPort()) {
                    try {
                        InetAddress newAddress = InetAddress.getByName(gamePlayer.getIpAddress());
                        int newPort = gamePlayer.getPort();
                        if (!newAddress.equals(existing.getAddress()) || newPort != existing.getPort()) {
                            existing.setNetworkAddress(newAddress, newPort);
                            debug("Обновлен адрес игрока " + gamePlayer.getId() + " из State: " + newAddress + ":" + newPort);
                        }
                    } catch (UnknownHostException e) {
                        debug("Ошибка парсинга адреса игрока " + gamePlayer.getId());
                    }
                } else if (existing.getAddress() == null) {
                    PlayerInfo oldPlayer = oldPlayers.get(gamePlayer.getId());
                    if (oldPlayer != null && oldPlayer.getAddress() != null) {
                        existing.setNetworkAddress(oldPlayer.getAddress(), oldPlayer.getPort());
                        debug("Восстановлен старый адрес игрока " + gamePlayer.getId() + ": " + oldPlayer.getAddress() + ":" + oldPlayer.getPort());
                    }
                }
                existing.updateSeen();
            } else {
                PlayerInfo newPlayer;
                if (gamePlayer.hasIpAddress() && gamePlayer.hasPort()) {
                    try {
                        InetAddress addr = InetAddress.getByName(gamePlayer.getIpAddress());
                        int playerPort = gamePlayer.getPort();
                        newPlayer = new PlayerInfo(gamePlayer.getId(), gamePlayer.getName(), gamePlayer.getRole(), addr, playerPort);
                        newPlayer.setScore(gamePlayer.getScore());
                        debug("Создан игрок из State с адресом: " + addr + ":" + playerPort);
                    } catch (UnknownHostException e) {
                        newPlayer = new PlayerInfo(gamePlayer.getId(), gamePlayer.getName(), gamePlayer.getRole(), null, 0);
                        newPlayer.setScore(gamePlayer.getScore());
                        debug("Создан игрок без адреса (ошибка парсинга)");
                    }
                } else {
                    newPlayer = new PlayerInfo(gamePlayer.getId(), gamePlayer.getName(), gamePlayer.getRole(), null, 0);
                    newPlayer.setScore(gamePlayer.getScore());
                    debug("Создан игрок без адреса (не указан в State)");
                }
                allPlayers.put(gamePlayer.getId(), newPlayer);
                if (gamePlayer.getId() == myPlayerId) debug("Это я! Обновляю myPlayerId на " + myPlayerId);
            }
        }

        Iterator<Map.Entry<Integer, PlayerInfo>> it = allPlayers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, PlayerInfo> entry = it.next();
            if (!playersInState.contains(entry.getKey()) && entry.getKey() != myPlayerId) {
                debug("Удален игрок " + entry.getKey() + " из локального списка");
                it.remove();
            }
        }

        for (GamePlayer gamePlayer : state.getPlayers().getPlayersList()) {
            if (gamePlayer.getRole() == NodeRole.MASTER) {
                currentMasterId = gamePlayer.getId();
                debug("MASTER ID из State: " + currentMasterId);
            } else if (gamePlayer.getRole() == NodeRole.DEPUTY) {
                currentDeputyId = gamePlayer.getId();
                debug("DEPUTY ID из State: " + currentDeputyId);
            }
        }

        debug("После обновления allPlayers содержит " + allPlayers.size() + " игроков:");
        for (PlayerInfo player : allPlayers.values()) debug("  " + player);
    }

    private void clearPendingJoin() {
        pendingJoinAddress = null;
        pendingJoinPort = 0;
        pendingJoinName = null;
        pendingJoinRole = null;
    }

    private void startPeriodicTasks() {
        if (isShuttingDown || scheduler != null) return;

        scheduler = Executors.newScheduledThreadPool(2, new ThreadFactory() {
            private int count = 0;
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r);
                t.setDaemon(true);
                t.setName("GameManager-Scheduler-" + (++count));
                return t;
            }
        });

        NodeRole myRole = roleManager.getMyRole();
        debug("Запускаю периодические задачи. Моя роль: " + myRole);

        if (myRole == NodeRole.MASTER) {
            debug("Запускаю задачи MASTER");
            scheduler.scheduleAtFixedRate(() -> {
                if (!isShuttingDown && gameRunning) sendAnnouncement();
            }, 0, 1, TimeUnit.SECONDS);

            scheduler.scheduleAtFixedRate(() -> {
                if (!isShuttingDown && gameRunning) updateGame();
            }, gameConfig.getStateDelayMs(), gameConfig.getStateDelayMs(), TimeUnit.MILLISECONDS);
        }

        scheduler.scheduleAtFixedRate(() -> {
            if (!isShuttingDown && gameRunning && roleManager.getMyRole() != NodeRole.MASTER) sendPingToMaster();
        }, PING_INTERVAL_MS, PING_INTERVAL_MS, TimeUnit.MILLISECONDS);

        scheduler.scheduleAtFixedRate(() -> {
            if (!isShuttingDown && gameRunning) checkTimeouts();
        }, 2000, 2000, TimeUnit.MILLISECONDS);
    }

    private void sendPingToMaster() {
        if (isShuttingDown || messageSender == null) return;
        if (currentMasterId <= 0) {
            debug("MASTER ID не известен, не отправляю ping");
            return;
        }

        PlayerInfo master = allPlayers.get(currentMasterId);
        if (master != null && master.getAddress() != null && master.getPort() > 0 && master.getId() != myPlayerId) {
            long seq = messageSender.getNextSeq();
            GameMessage pingMsg = GameMessage.newBuilder().setMsgSeq(seq).setPing(PingMsg.newBuilder().build()).build();
            messageSender.sendWithAck(pingMsg, master.getAddress(), master.getPort());
        } else {
            debug("MASTER не найден или адрес неизвестен для отправки ping");
        }
    }

    private void checkTimeouts() {
        Map<Integer, PlayerInfo> playersCopy = new HashMap<>(allPlayers);
        for (PlayerInfo player : playersCopy.values()) {
            if (player.getId() == myPlayerId) continue;
            long lastSeen = player.lastSeen;
            if (System.currentTimeMillis() - lastSeen > TIMEOUT_MS) {
                PlayerInfo current = allPlayers.get(player.getId());
                if (current != null && current.isExpired(TIMEOUT_MS)) {
                    handlePlayerTimeout(player.getId());
                }
            }
        }
    }

    private void handlePlayerTimeout(int playerId) {
        if (isShuttingDown) return;

        PlayerInfo player = allPlayers.get(playerId);
        if (player == null) return;

        NodeRole myRole = roleManager.getMyRole();
        NodeRole playerRole = player.getRole();
        debug("Обработка таймаута игрока " + playerId + " (" + playerRole + "), моя роль: " + myRole);

        if (myRole == NodeRole.MASTER && gameEngine != null) {
            debug("Игрок " + playerId + " отвалился по таймауту, делаю VIEWER и ZOMBIE");
            player.setRole(NodeRole.VIEWER);
            gameEngine.makeSnakeZombie(playerId);
        } else {
            debug("Игрок " + playerId + " отвалился, но я не MASTER, не могу сделать ZOMBIE");
        }

        if (myRole == NodeRole.DEPUTY && playerRole == NodeRole.MASTER && playerId == currentMasterId) {
            debug("MASTER отвалился! DEPUTY должен стать новым MASTER...");
            if (isBecomingMaster.compareAndSet(false, true)) {
                becomeMaster();
            } else {
                debug("Уже становлюсь MASTER, пропускаю");
            }
            return;
        } else if (myRole == NodeRole.MASTER && playerRole == NodeRole.DEPUTY) {
            debug("DEPUTY отвалился, выбираю нового...");
            selectNewDeputy();
            return;
        }

        if (playerId == currentDeputyId) {
            currentDeputyId = -1;
            if (myRole == NodeRole.MASTER) selectNewDeputy();
        }
        if (playerId == currentMasterId) {
            currentMasterId = -1;
            if (myRole == NodeRole.NORMAL && currentDeputyId > 0) {
                debug("MASTER отвалился, переключаюсь на DEPUTY " + currentDeputyId);
                PlayerInfo deputy = allPlayers.get(currentDeputyId);
                if (deputy != null && deputy.getRole() == NodeRole.DEPUTY) {
                    currentMasterId = currentDeputyId;
                    debug("Переключился на DEPUTY как нового MASTER ЙОУ " + currentDeputyId + " " + currentMasterId);
                }
            }
        }

        if (myRole == NodeRole.MASTER && gameEngine != null) {
            currentState = gameEngine.getGameState();
            broadcastState();
        }
    }

    private void becomeMaster() {
        try {
            debug("DEPUTY становится MASTER...");
            roleManager.setMyRole(NodeRole.MASTER);
            currentMasterId = myPlayerId;
            PlayerInfo me = allPlayers.get(myPlayerId);
            if (me != null) me.setRole(NodeRole.MASTER);

            if (currentState != null) {
                restoreGameEngineFromState(currentState);
            } else {
                gameEngine = new GameEngine(gameConfig);
            }

            Integer oldMasterId = null;
            for (PlayerInfo player : allPlayers.values()) {
                if (player.getRole() == NodeRole.MASTER && player.getId() != myPlayerId) {
                    oldMasterId = player.getId();
                    debug("Старый MASTER " + player.getId() + " отвалился, делаю его VIEWER и ZOMBIE");
                    break;
                }
            }

            if (oldMasterId != null) debug("Старый MASTER " + oldMasterId + " теперь VIEWER (ZOMBIE)");

            for (PlayerInfo player : allPlayers.values()) {
                if (player.getId() != myPlayerId && player.getId() != oldMasterId) {
                    player.updateSeen();
                    debug("Сброшен lastSeen для игрока " + player.getId());
                }
            }

            sendImmediatePingToAllPlayers();
            broadcastRoleChangeAsMaster();
            selectNewDeputy();

            if (gameEngine != null) {
                currentState = gameEngine.getGameState();
                broadcastState();
            }

            restartScheduler();
        } finally {
            isBecomingMaster.set(false);
        }
    }

    private void sendImmediatePingToAllPlayers() {
        if (isShuttingDown || messageSender == null) return;

        debug("Отправляю срочный PING всем игрокам после смены MASTER");
        for (PlayerInfo player : allPlayers.values()) {
            if (player.getId() == myPlayerId) continue;
            if (player.getAddress() != null && player.getPort() > 0) {
                long seq = messageSender.getNextSeq();
                GameMessage pingMsg = GameMessage.newBuilder().setMsgSeq(seq).setPing(PingMsg.newBuilder().build()).build();
                messageSender.sendWithAck(pingMsg, player.getAddress(), player.getPort());
                debug("  Отправлен PING игроку " + player.getId());
            }
        }
    }

    private void becomeMasterFromRoleChange() {
        try {
            debug("Становлюсь MASTER по RoleChangeMsg...");
            roleManager.setMyRole(NodeRole.MASTER);
            currentMasterId = myPlayerId;
            PlayerInfo me = allPlayers.get(myPlayerId);
            if (me != null) me.setRole(NodeRole.MASTER);
            restartScheduler();
        } finally {
            isBecomingMaster.set(false);
        }
    }

    private void restoreGameEngineFromState(GameState state) {
        debug("Восстанавливаю GameEngine из State #" + state.getStateOrder());
        gameEngine = new GameEngine(gameConfig);
        gameEngine.setStateOrder(state.getStateOrder());

        for (Coord food : state.getFoodsList()) gameEngine.addFood(food);

        for (Snake snake : state.getSnakesList()) {
            for (GamePlayer gp : state.getPlayers().getPlayersList()) {
                if (gp.getId() == snake.getPlayerId()) {
                    NodeRole correctedRole = gp.getRole();
                    if (gp.getId() == myPlayerId) correctedRole = NodeRole.MASTER;

                    GamePlayer correctedPlayer = gp.toBuilder().setRole(correctedRole).build();
                    gameEngine.restoreSnake(snake, correctedPlayer);
                    PlayerInfo player = allPlayers.get(gp.getId());
                    if (player != null) {
                        player.setRole(correctedRole);
                        player.setScore(gp.getScore());
                        if (gp.hasIpAddress() && gp.hasPort()) {
                            try {
                                InetAddress addr = InetAddress.getByName(gp.getIpAddress());
                                player.setNetworkAddress(addr, gp.getPort());
                            } catch (UnknownHostException e) {
                                debug("Ошибка парсинга адреса игрока " + gp.getId() + " при восстановлении");
                            }
                        }
                    }
                    break;
                }
            }
        }

        debug("GameEngine восстановлен");
    }

    private void selectNewDeputy() {
        if (roleManager.getMyRole() != NodeRole.MASTER) return;
        debug("Выбираю нового DEPUTY...");

        PlayerInfo newDeputy = null;
        for (PlayerInfo player : allPlayers.values()) {
            if (player.getRole() == NodeRole.NORMAL && player.getAddress() != null && player.getPort() > 0 && player.getId() != myPlayerId) {
                newDeputy = player;
                break;
            }
        }

        if (newDeputy == null) {
            debug("Нет подходящих игроков для DEPUTY");
            currentDeputyId = -1;
            return;
        }

        debug("Выбран новый DEPUTY: " + newDeputy.getId());
        newDeputy.setRole(NodeRole.DEPUTY);
        currentDeputyId = newDeputy.getId();

        if (gameEngine != null) gameEngine.updatePlayerRole(newDeputy.getId(), NodeRole.DEPUTY);
        sendRoleChangeMsgToPlayer(newDeputy, NodeRole.MASTER, NodeRole.DEPUTY);
        debug("Новый DEPUTY назначен");

        if (currentState != null && gameEngine != null) {
            currentState = gameEngine.getGameState();
            broadcastState();
        }
    }

    private void restartScheduler() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            try {
                if (!scheduler.awaitTermination(1, TimeUnit.SECONDS)) debug("Scheduler не завершился за 1 секунду");
            } catch (InterruptedException e) {
                debug("Прервано ожидание завершения scheduler");
                Thread.currentThread().interrupt();
            }
            scheduler = null;
        }
        startPeriodicTasks();
    }

    public void shutdown() {
        if (isShuttingDown) return;
        isShuttingDown = true;
        gameRunning = false;
        if (scheduler != null) scheduler.shutdownNow();
        if (taskExecutor != null) taskExecutor.shutdownNow();
        if (messageSender != null) messageSender.cleanup();
        debug("GameManager завершен");
    }

    public RoleManager getRoleManager() { return roleManager; }
    public GameConfig getGameConfig() { return gameConfig; }
    public String getGameName() { return gameName; }
    public int getMyPlayerId() { return myPlayerId; }
    public GameState getCurrentState() { return currentState; }

    public boolean isMyGame(String address, int port) {
        for (PlayerInfo player : allPlayers.values()) {
            if (player.getRole() == NodeRole.MASTER && player.getAddress() != null && player.getAddress().getHostAddress().equals(address) && player.getPort() == port) {
                return true;
            }
        }
        return false;
    }

    public void setGameConfig(GameConfig config) { this.gameConfig = config; }
    public void setGameName(String name) { this.gameName = name; }

    private void syncScoresFromGameEngine() {
        if (gameEngine == null || currentState == null) return;
        for (GamePlayer gamePlayer : currentState.getPlayers().getPlayersList()) {
            PlayerInfo player = allPlayers.get(gamePlayer.getId());
            if (player != null) {
                player.setScore(gamePlayer.getScore());
                debug("Синхронизированы очки игрока " + gamePlayer.getId() + ": " + gamePlayer.getScore());
            }
        }
    }

    private static void debug(String message) {
        if (DEBUG) System.out.println("[DEBUG] " + Thread.currentThread().getName() + " | " + message);
    }
}