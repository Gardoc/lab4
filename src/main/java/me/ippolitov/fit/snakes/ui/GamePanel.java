package me.ippolitov.fit.snakes.ui;

import me.ippolitov.fit.snakes.SnakesProto.*;
import me.ippolitov.fit.snakes.SnakesProto.GameState.*;
import me.ippolitov.fit.snakes.game.GameManager;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;


public class GamePanel extends JPanel {
    private GameManager gameManager;
    private static final int CELL_SIZE = 20;
    private final Color BACKGROUND_COLOR = Color.BLACK;
    private final Color GRID_COLOR = new Color(50, 50, 50);
    private final Color FOOD_COLOR = Color.RED;
    private final Color[] SNAKE_COLORS = {
            Color.GREEN, Color.BLUE, Color.YELLOW,
            Color.CYAN, Color.MAGENTA, Color.ORANGE,
            Color.PINK, Color.WHITE
    };

    public GamePanel() {
        setPreferredSize(new Dimension(800, 600));
        setBackground(BACKGROUND_COLOR);
        setFocusable(true);
        setBorder(BorderFactory.createLineBorder(Color.BLUE, 2));
        initializeEventHandlers();
    }

    public void setGameManager(GameManager gameManager) {
        this.gameManager = gameManager;
        repaint();
    }

    private void initializeEventHandlers() {
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                requestFocusInWindow();
            }
        });

        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentShown(ComponentEvent e) {
                requestFocusInWindow();
            }
        });

        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                handleKeyPress(e);
            }
        });
    }

    private void handleKeyPress(KeyEvent e) {
        if (gameManager == null) {
            System.err.println("GameManager is null!");
            return;
        }

        Direction direction = null;
        switch (e.getKeyCode()) {
            case KeyEvent.VK_UP:
            case KeyEvent.VK_W:
                direction = Direction.UP;
                break;
            case KeyEvent.VK_DOWN:
            case KeyEvent.VK_S:
                direction = Direction.DOWN;
                break;
            case KeyEvent.VK_LEFT:
            case KeyEvent.VK_A:
                direction = Direction.LEFT;
                break;
            case KeyEvent.VK_RIGHT:
            case KeyEvent.VK_D:
                direction = Direction.RIGHT;
                break;
        }

        if (direction != null) gameManager.sendSteerCommand(direction);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2d = (Graphics2D) g;
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        if (gameManager == null) {
            drawInitializationMessage(g);
            return;
        }

        GameState state = gameManager.getCurrentState();
        if (state == null) {
            drawNoGameMessage(g2d);
            return;
        }

        if (state.getStateOrder() % 10 == 0) {}

        GameConfig config = gameManager.getGameConfig();
        if (config == null) {
            config = GameConfig.newBuilder().setWidth(40).setHeight(30).build();
        }

        drawDebugInfo(g2d, state, config);
        int cellSize = calculateCellSize(config);
        drawGrid(g2d, config, cellSize);
        drawFood(g2d, state, cellSize);
        drawSnakes(g2d, state, config, cellSize);
    }

    private void drawInitializationMessage(Graphics g) {
        Graphics2D g2d = (Graphics2D) g;
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.setColor(Color.WHITE);
        g2d.setFont(new Font("Arial", Font.BOLD, 20));
        String message = "Инициализация игры...";
        FontMetrics fm = g2d.getFontMetrics();
        int x = (getWidth() - fm.stringWidth(message)) / 2;
        int y = getHeight() / 2;
        g2d.drawString(message, x, y);
        g2d.setFont(new Font("Arial", Font.PLAIN, 14));
        String instruction = "Пожалуйста, подождите";
        x = (getWidth() - fm.stringWidth(instruction)) / 2;
        y += 30;
        g2d.drawString(instruction, x, y);
    }

    private void drawNoGameMessage(Graphics2D g2d) {
        g2d.setColor(Color.WHITE);
        g2d.setFont(new Font("Arial", Font.BOLD, 20));
        String message = "Нет активной игры";
        FontMetrics fm = g2d.getFontMetrics();
        int x = (getWidth() - fm.stringWidth(message)) / 2;
        int y = getHeight() / 2;
        g2d.drawString(message, x, y);
    }

    private void drawDebugInfo(Graphics2D g2d, GameState state, GameConfig config) {
        g2d.setColor(Color.WHITE);
        g2d.setFont(new Font("Arial", Font.PLAIN, 12));
        String info = String.format("Ход: %d | Змеи: %d | Еда: %d | Поле: %dx%d",
                state.getStateOrder(), state.getSnakesCount(),
                state.getFoodsCount(), config.getWidth(), config.getHeight());
        g2d.drawString(info, 10, 20);
    }

    private int calculateCellSize(GameConfig config) {
        int maxWidth = getWidth() - 20;
        int maxHeight = getHeight() - 40;
        int cellWidth = maxWidth / config.getWidth();
        int cellHeight = maxHeight / config.getHeight();
        return Math.min(Math.max(cellWidth, 10), Math.max(cellHeight, 10));
    }

    private void drawGrid(Graphics2D g2d, GameConfig config, int cellSize) {
        g2d.setColor(GRID_COLOR);
        g2d.setStroke(new BasicStroke(1));
        int totalWidth = config.getWidth() * cellSize;
        int totalHeight = config.getHeight() * cellSize;
        int offsetX = (getWidth() - totalWidth) / 2;
        int offsetY = (getHeight() - totalHeight) / 2;

        for (int x = 0; x <= config.getWidth(); x++) {
            int lineX = offsetX + x * cellSize;
            g2d.drawLine(lineX, offsetY, lineX, offsetY + totalHeight);
        }

        for (int y = 0; y <= config.getHeight(); y++) {
            int lineY = offsetY + y * cellSize;
            g2d.drawLine(offsetX, lineY, offsetX + totalWidth, lineY);
        }
    }

    private void drawFood(Graphics2D g2d, GameState state, int cellSize) {
        g2d.setColor(FOOD_COLOR);
        GameConfig config = gameManager.getGameConfig();
        if (config == null) return;

        int totalWidth = config.getWidth() * cellSize;
        int totalHeight = config.getHeight() * cellSize;
        int offsetX = (getWidth() - totalWidth) / 2;
        int offsetY = (getHeight() - totalHeight) / 2;

        for (Coord food : state.getFoodsList()) {
            int x = offsetX + food.getX() * cellSize;
            int y = offsetY + food.getY() * cellSize;
            int padding = cellSize / 4;
            g2d.fillOval(x + padding, y + padding, cellSize - 2 * padding, cellSize - 2 * padding);
        }
    }

    private void drawSnakes(Graphics2D g2d, GameState state, GameConfig config, int cellSize) {
        int totalWidth = config.getWidth() * cellSize;
        int totalHeight = config.getHeight() * cellSize;
        int offsetX = (getWidth() - totalWidth) / 2;
        int offsetY = (getHeight() - totalHeight) / 2;

        for (int i = 0; i < state.getSnakesCount(); i++) {
            Snake snake = state.getSnakes(i);
            Color snakeColor = SNAKE_COLORS[i % SNAKE_COLORS.length];
            drawSnakeBody(g2d, snake, snakeColor, offsetX, offsetY, cellSize, config);
            drawSnakeHead(g2d, snake, snakeColor, offsetX, offsetY, cellSize, config);
        }
    }

    private void drawSnakeBody(Graphics2D g2d, Snake snake, Color color,
                               int offsetX, int offsetY, int cellSize, GameConfig config) {
        List<Coord> absoluteCoords = convertToAbsolute(snake, config);
        g2d.setColor(color.darker());

        for (Coord coord : absoluteCoords) {
            int x = wrapCoordinate(coord.getX(), config.getWidth());
            int y = wrapCoordinate(coord.getY(), config.getHeight());
            int drawX = offsetX + x * cellSize;
            int drawY = offsetY + y * cellSize;
            int padding = cellSize / 10;
            g2d.fillRect(drawX + padding, drawY + padding,
                    cellSize - 2 * padding, cellSize - 2 * padding);
        }
    }

    private void drawSnakeHead(Graphics2D g2d, Snake snake, Color color,
                               int offsetX, int offsetY, int cellSize, GameConfig config) {
        List<Coord> absoluteCoords = convertToAbsolute(snake, config);
        if (absoluteCoords.isEmpty()) return;

        Coord head = absoluteCoords.get(0);
        int x = wrapCoordinate(head.getX(), config.getWidth());
        int y = wrapCoordinate(head.getY(), config.getHeight());
        int drawX = offsetX + x * cellSize;
        int drawY = offsetY + y * cellSize;

        g2d.setColor(color);
        g2d.fillRect(drawX, drawY, cellSize, cellSize);
        drawEyes(g2d, drawX, drawY, cellSize, snake.getHeadDirection());

        if (snake.getState() == Snake.SnakeState.ZOMBIE) {
            drawZombieCross(g2d, drawX, drawY, cellSize);
        }
    }

    private int wrapCoordinate(int coord, int max) {
        return ((coord % max) + max) % max;
    }

    private void drawEyes(Graphics2D g2d, int x, int y, int cellSize, Direction direction) {
        g2d.setColor(Color.WHITE);
        int eyeSize = cellSize / 3;
        int eyePadding = cellSize / 6;

        switch (direction) {
            case UP:
                g2d.fillOval(x + eyePadding, y + eyePadding, eyeSize, eyeSize);
                g2d.fillOval(x + cellSize - eyePadding - eyeSize, y + eyePadding, eyeSize, eyeSize);
                break;
            case DOWN:
                g2d.fillOval(x + eyePadding, y + cellSize - eyePadding - eyeSize, eyeSize, eyeSize);
                g2d.fillOval(x + cellSize - eyePadding - eyeSize, y + cellSize - eyePadding - eyeSize, eyeSize, eyeSize);
                break;
            case LEFT:
                g2d.fillOval(x + eyePadding, y + eyePadding, eyeSize, eyeSize);
                g2d.fillOval(x + eyePadding, y + cellSize - eyePadding - eyeSize, eyeSize, eyeSize);
                break;
            case RIGHT:
                g2d.fillOval(x + cellSize - eyePadding - eyeSize, y + eyePadding, eyeSize, eyeSize);
                g2d.fillOval(x + cellSize - eyePadding - eyeSize, y + cellSize - eyePadding - eyeSize, eyeSize, eyeSize);
                break;
        }
    }

    private void drawZombieCross(Graphics2D g2d, int x, int y, int cellSize) {
        g2d.setColor(Color.RED);
        g2d.setStroke(new BasicStroke(2));
        g2d.drawLine(x, y, x + cellSize, y + cellSize);
        g2d.drawLine(x + cellSize, y, x, y + cellSize);
    }

    private List<Coord> convertToAbsolute(Snake snake, GameConfig config) {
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
}