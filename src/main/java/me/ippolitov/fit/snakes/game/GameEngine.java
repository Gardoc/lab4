package me.ippolitov.fit.snakes.game;

import me.ippolitov.fit.snakes.SnakesProto.*;
import me.ippolitov.fit.snakes.SnakesProto.GameState.*;
import java.util.*;

public class GameEngine {
    private static final boolean DEBUG = true;
    private final GameConfig config;
    private final Map<Integer, SnakeWrapper> snakes = new HashMap<>();
    private final List<Coord> foods = new ArrayList<>();
    private final Random rnd = new Random();
    private final List<GamePlayer> players = new ArrayList<>();
    private final Set<Integer> snakesThatAteFood = new HashSet<>();
    private int stateOrder = 0;

    public GameEngine(GameConfig config) {
        this.config = config;
        debug("GameEngine создан с конфигом: " + config.getWidth() + "x" + config.getHeight());
    }

    public void nextTurn() {
        stateOrder++;
        snakes.values().forEach(SnakeWrapper::applyNextDirection);
        snakesThatAteFood.clear();
        moveSnakes();
        checkCollisions();
        generateFood();
        debug("Ход #" + stateOrder + " завершен. Змей: " + snakes.size() + ", игроков: " + players.size());
    }

    public void steer(int playerId, Direction newDir) {
        SnakeWrapper snake = snakes.get(playerId);
        if (snake != null && snake.getState() == Snake.SnakeState.ALIVE) {
            snake.setNextDirection(newDir);
            debug("Команда поворота для змейки " + playerId + ": " + newDir);
        }
    }

    public boolean addSnakeAtFreeArea(int playerId, String playerName, NodeRole role) {
        debug("Добавляю змейку для игрока " + playerId + " (" + playerName + ") роль: " + role);
        int width = config.getWidth();
        int height = config.getHeight();

        for (int attempt = 0; attempt < 100; attempt++) {
            int centerX = rnd.nextInt(width);
            int centerY = rnd.nextInt(height);
            boolean suitable = true;

            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    int x = wrapCoordinate(centerX + dx, width);
                    int y = wrapCoordinate(centerY + dy, height);
                    Coord cell = Coord.newBuilder().setX(x).setY(y).build();
                    boolean hasFood = foods.contains(cell);
                    boolean hasSnake = snakes.values().stream().anyMatch(s -> s.getAbsoluteBodyCoords().contains(cell));
                    if (hasFood || hasSnake) {
                        suitable = false;
                        break;
                    }
                }
                if (!suitable) break;
            }

            if (suitable) {
                int headX = wrapCoordinate(centerX, width);
                int headY = wrapCoordinate(centerY, height);
                Coord head = Coord.newBuilder().setX(headX).setY(headY).build();
                Direction[] directions = {Direction.UP, Direction.DOWN, Direction.LEFT, Direction.RIGHT};
                Direction tailDir = directions[rnd.nextInt(4)];
                int tailX = headX;
                int tailY = headY;

                switch (tailDir) {
                    case UP -> tailY = wrapCoordinate(headY - 1, height);
                    case DOWN -> tailY = wrapCoordinate(headY + 1, height);
                    case LEFT -> tailX = wrapCoordinate(headX - 1, width);
                    case RIGHT -> tailX = wrapCoordinate(headX + 1, width);
                }

                Coord tail = Coord.newBuilder().setX(tailX).setY(tailY).build();
                boolean tailHasFood = foods.contains(tail);
                boolean tailHasSnake = snakes.values().stream().anyMatch(s -> s.getAbsoluteBodyCoords().contains(tail));
                if (tailHasFood || tailHasSnake) continue;

                Direction headDirection = getOppositeDirection(tailDir);
                SnakeWrapper snake = new SnakeWrapper(playerId, head, headDirection, 2, config);
                snakes.put(playerId, snake);
                players.add(GamePlayer.newBuilder()
                        .setId(playerId)
                        .setName(playerName)
                        .setScore(0)
                        .setRole(role)
                        .setType(PlayerType.HUMAN)
                        .build());

                debug("Змейка " + playerId + " создана. Роль: " + role + " Голова: (" + headX + "," + headY + "), Хвост: (" + tailX + "," + tailY + ")");
                return true;
            }
        }

        debug("Не удалось найти свободный квадрат 5x5 для змейки " + playerId);
        return false;
    }

    public void updatePlayerRole(int playerId, NodeRole role) {
        debug("Обновляю роль игрока " + playerId + " на " + role);
        for (int i = 0; i < players.size(); i++) {
            GamePlayer player = players.get(i);
            if (player.getId() == playerId) {
                GamePlayer updatedPlayer = player.toBuilder().setRole(role).build();
                players.set(i, updatedPlayer);
                SnakeWrapper snake = snakes.get(playerId);
                if (snake != null && role == NodeRole.VIEWER) {
                    snake.setState(Snake.SnakeState.ZOMBIE);
                    debug("Змейка игрока " + playerId + " стала ZOMBIE");
                }
                return;
            }
        }

        players.add(GamePlayer.newBuilder()
                .setId(playerId)
                .setName("Player_" + playerId)
                .setRole(role)
                .setScore(0)
                .setType(PlayerType.HUMAN)
                .build());
        debug("Добавлен новый игрок " + playerId + " с ролью " + role);
    }

    public GameState getGameState() {
        for (SnakeWrapper snake : snakes.values()) {
            updatePlayerScore(snake.getPlayerId(), snake.getScore());
        }

        GameState.Builder builder = GameState.newBuilder()
                .setStateOrder(stateOrder)
                .setPlayers(GamePlayers.newBuilder().addAllPlayers(players).build());

        for (SnakeWrapper snake : snakes.values()) {
            List<Coord> relativePoints = snake.getRelativePoints();
            Snake.Builder snakeBuilder = Snake.newBuilder()
                    .setPlayerId(snake.getPlayerId())
                    .addAllPoints(relativePoints)
                    .setState(snake.getState())
                    .setHeadDirection(snake.getHeadDirection());
            builder.addSnakes(snakeBuilder.build());
        }

        foods.forEach(builder::addFoods);
        debug("getGameState(): ход " + stateOrder + ", игроков: " + players.size() + ", змей: " + snakes.size());

        for (GamePlayer player : players) {
            debug("  Игрок " + player.getId() + ": " + player.getName() + " роль: " + player.getRole() + " очки: " + player.getScore() + " port " + player.getPort());
        }

        return builder.build();
    }

    public boolean restoreSnake(GameState.Snake snakeState, GamePlayer player) {
        int playerId = player.getId();
        if (snakes.containsKey(playerId)) return false;

        try {
            List<Coord> absoluteCoords = convertToAbsolute(snakeState);
            if (absoluteCoords.isEmpty()) return false;

            SnakeWrapper snake = new SnakeWrapper(playerId, config);
            snake.restoreBody(absoluteCoords);
            snake.setState(snakeState.getState());
            snake.setHeadDirection(snakeState.getHeadDirection());
            snake.setScore(player.getScore());
            snakes.put(playerId, snake);
            players.add(player);

            debug("Восстановлена змейка игрока " + playerId + ", длина: " + absoluteCoords.size() + ", очки: " + player.getScore());
            return true;
        } catch (Exception e) {
            System.err.println("Ошибка восстановления змейки " + playerId + ": " + e.getMessage());
            return false;
        }
    }

    public void makeSnakeZombie(int playerId) {
        SnakeWrapper snake = snakes.get(playerId);
        if (snake == null) return;
        if (snake.getState() != Snake.SnakeState.ALIVE) return;

        snake.setState(Snake.SnakeState.ZOMBIE);
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).getId() == playerId) {
                GamePlayer player = players.get(i);
                GamePlayer updatedPlayer = player.toBuilder().setRole(NodeRole.VIEWER).build();
                players.set(i, updatedPlayer);
                debug("Игрок " + playerId + " стал VIEWER, змейка стала ZOMBIE");
                break;
            }
        }
    }

    public void updatePlayerScore(int playerId, int score) {
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).getId() == playerId) {
                players.set(i, players.get(i).toBuilder().setScore(score).build());
                break;
            }
        }
    }

    public void setStateOrder(int order) {
        this.stateOrder = order;
    }

    public void addFood(Coord food) {
        if (!foods.contains(food)) foods.add(food);
    }

    public void clear() {
        snakes.clear();
        foods.clear();
        players.clear();
        stateOrder = 0;
        snakesThatAteFood.clear();
        debug("GameEngine очищен");
    }

    private void moveSnakes() {
        List<Coord> eatenFood = new ArrayList<>();
        for (SnakeWrapper snake : snakes.values()) {
            if (snake.getState() != Snake.SnakeState.ALIVE && snake.getState() != Snake.SnakeState.ZOMBIE) continue;

            Coord head = snake.getHead();
            Direction dir = snake.getHeadDirection();
            int newX = head.getX();
            int newY = head.getY();

            switch (dir) {
                case UP -> newY = (head.getY() - 1 + config.getHeight()) % config.getHeight();
                case DOWN -> newY = (head.getY() + 1) % config.getHeight();
                case LEFT -> newX = (head.getX() - 1 + config.getWidth()) % config.getWidth();
                case RIGHT -> newX = (head.getX() + 1) % config.getWidth();
            }

            Coord newHead = Coord.newBuilder().setX(newX).setY(newY).build();
            boolean ateFood = foods.contains(newHead);
            snake.addHead(newHead);

            if (ateFood) {
                eatenFood.add(newHead);
                snakesThatAteFood.add(snake.getPlayerId());
                if (snake.getState() == Snake.SnakeState.ALIVE) {
                    snake.incrementScore(1);
                    updatePlayerScore(snake.getPlayerId(), snake.getScore());
                    debug("Змейка " + snake.getPlayerId() + " съела еду. Очки: " + snake.getScore());
                }
            } else {
                snake.removeTail();
            }
        }

        for (Coord food : eatenFood) {
            foods.remove(food);
        }
    }

    private void checkCollisions() {
        Map<Coord, List<SnakeWrapper>> headMap = new HashMap<>();
        Set<Coord> occupiedCells = new HashSet<>();

        for (SnakeWrapper snake : snakes.values()) {
            List<Coord> body = snake.getAbsoluteBodyCoords();
            if (body.isEmpty()) continue;
            for (int i = 1; i < body.size(); i++) occupiedCells.add(body.get(i));
        }

        for (SnakeWrapper snake : snakes.values()) {
            if (snake.getState() != Snake.SnakeState.ALIVE && snake.getState() != Snake.SnakeState.ZOMBIE) continue;
            Coord head = snake.getHead();
            headMap.computeIfAbsent(head, k -> new ArrayList<>()).add(snake);
        }

        Set<SnakeWrapper> snakesToKill = new HashSet<>();
        Map<Coord, List<SnakeWrapper>> collisionsWithFood = new HashMap<>();

        for (Map.Entry<Coord, List<SnakeWrapper>> entry : headMap.entrySet()) {
            List<SnakeWrapper> snakesInCell = entry.getValue();
            if (snakesInCell.size() > 1) {
                Coord collisionCell = entry.getKey();
                debug("Столкновение " + snakesInCell.size() + " голов в клетке (" + collisionCell.getX() + "," + collisionCell.getY() + ")");
                boolean hadFood = snakesInCell.stream().anyMatch(s -> snakesThatAteFood.contains(s.getPlayerId()));
                if (hadFood) collisionsWithFood.put(collisionCell, snakesInCell);
                snakesToKill.addAll(snakesInCell);

                for (SnakeWrapper deadSnake : snakesInCell) {
                    if (deadSnake.getState() == Snake.SnakeState.ALIVE) {
                        for (SnakeWrapper otherSnake : snakesInCell) {
                            if (otherSnake != deadSnake && otherSnake.getState() == Snake.SnakeState.ALIVE) {
                                otherSnake.incrementScore(1);
                                updatePlayerScore(otherSnake.getPlayerId(), otherSnake.getScore());
                            }
                        }
                    }
                }
            }
        }

        for (SnakeWrapper snake : snakes.values()) {
            if (snake.getState() != Snake.SnakeState.ALIVE && snake.getState() != Snake.SnakeState.ZOMBIE) continue;
            if (snakesToKill.contains(snake)) continue;
            Coord head = snake.getHead();
            if (occupiedCells.contains(head)) {
                snakesToKill.add(snake);
                debug("Змейка " + snake.getPlayerId() + " врезалась в тело в клетке (" + head.getX() + "," + head.getY() + ")");

                if (snake.getState() == Snake.SnakeState.ALIVE) {
                    for (SnakeWrapper otherSnake : snakes.values()) {
                        if (otherSnake == snake) continue;
                        if (snakesToKill.contains(otherSnake)) continue;
                        List<Coord> otherBody = otherSnake.getAbsoluteBodyCoords();
                        for (int i = 1; i < otherBody.size(); i++) {
                            if (otherBody.get(i).equals(head) && otherSnake.getState() == Snake.SnakeState.ALIVE) {
                                otherSnake.incrementScore(1);
                                updatePlayerScore(otherSnake.getPlayerId(), otherSnake.getScore());
                                break;
                            }
                        }
                    }
                }
            }
        }

        for (Map.Entry<Coord, List<SnakeWrapper>> entry : collisionsWithFood.entrySet()) {
            for (SnakeWrapper snake : entry.getValue()) snake.removeHead();
        }

        for (SnakeWrapper snake : snakesToKill) {
            if (snakes.containsKey(snake.getPlayerId())) killSnake(snake);
        }
    }

    private void killSnake(SnakeWrapper snake) {
        if (snake == null) return;
        int playerId = snake.getPlayerId();
        debug("Убиваю змейку " + playerId);
        List<Coord> snakeCells = new ArrayList<>(snake.getAbsoluteBodyCoords());
        snakes.remove(playerId);

        for (Coord c : snakeCells) {
            boolean occupiedByFood = foods.contains(c);
            boolean occupiedByOtherSnake = snakes.values().stream().anyMatch(s -> s.getAbsoluteBodyCoords().contains(c));
            if (!occupiedByFood && !occupiedByOtherSnake && rnd.nextBoolean()) foods.add(c);
        }

        players.removeIf(p -> p.getId() == playerId);
    }

    private void generateFood() {
        int targetFood = config.getFoodStatic() + (int) snakes.values().stream()
                .filter(s -> s.getState() == Snake.SnakeState.ALIVE).count();
        if (foods.size() >= targetFood) return;

        List<Coord> allCells = new ArrayList<>();
        for (int x = 0; x < config.getWidth(); x++) {
            for (int y = 0; y < config.getHeight(); y++) {
                allCells.add(Coord.newBuilder().setX(x).setY(y).build());
            }
        }

        Collections.shuffle(allCells, rnd);
        for (Coord cell : allCells) {
            if (foods.size() >= targetFood) break;
            boolean occupiedByFood = foods.contains(cell);
            boolean occupiedBySnake = snakes.values().stream().anyMatch(s -> s.getAbsoluteBodyCoords().contains(cell));
            if (!occupiedByFood && !occupiedBySnake) foods.add(cell);
        }
    }

    private List<Coord> convertToAbsolute(GameState.Snake snake) {
        List<Coord> absolute = new ArrayList<>();
        if (snake.getPointsCount() == 0) return absolute;

        Coord first = snake.getPoints(0);
        absolute.add(first);
        int currentX = first.getX();
        int currentY = first.getY();

        for (int i = 1; i < snake.getPointsCount(); i++) {
            Coord delta = snake.getPoints(i);
            currentX += delta.getX();
            currentY += delta.getY();
            currentX = wrapCoordinate(currentX, config.getWidth());
            currentY = wrapCoordinate(currentY, config.getHeight());
            absolute.add(Coord.newBuilder().setX(currentX).setY(currentY).build());
        }

        return absolute;
    }

    private int wrapCoordinate(int coord, int max) {
        return ((coord % max) + max) % max;
    }

    private Direction getOppositeDirection(Direction dir) {
        switch (dir) {
            case UP: return Direction.DOWN;
            case DOWN: return Direction.UP;
            case LEFT: return Direction.RIGHT;
            case RIGHT: return Direction.LEFT;
            default: return Direction.UP;
        }
    }

    private static void debug(String message) {
        if (DEBUG) System.out.println("[DEBUG] GameEngine | " + message);
    }
}