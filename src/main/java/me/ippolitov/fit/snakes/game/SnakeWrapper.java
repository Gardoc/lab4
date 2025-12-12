package me.ippolitov.fit.snakes.game;

import me.ippolitov.fit.snakes.SnakesProto.*;
import me.ippolitov.fit.snakes.SnakesProto.GameState.*;
import java.util.*;

public class SnakeWrapper {
    private final int playerId;
    private final GameConfig config;
    private LinkedList<Coord> absoluteBody = new LinkedList<>();
    private Direction headDirection;
    private Direction nextDirection;
    private Snake.SnakeState state = Snake.SnakeState.ALIVE;
    private int score = 0;

    public SnakeWrapper(int playerId, Coord head, Direction tailDirection, int initialLength, GameConfig config) {
        this.playerId = playerId;
        this.config = config;
        this.headDirection = getOppositeDirection(tailDirection);
        this.nextDirection = this.headDirection;
        absoluteBody.add(head);
        Coord tail = getTailPosition(head, tailDirection);
        absoluteBody.add(tail);
    }

    public SnakeWrapper(int playerId, GameConfig config) {
        this.playerId = playerId;
        this.config = config;
        this.state = Snake.SnakeState.ALIVE;
        this.score = 0;
        this.absoluteBody = new LinkedList<>();
    }

    public void restoreBody(List<Coord> absoluteCoords) {
        absoluteBody.clear();
        absoluteBody.addAll(absoluteCoords);
        if (absoluteCoords.size() >= 2) {
            Coord head = absoluteCoords.get(0);
            Coord neck = absoluteCoords.get(1);
            headDirection = calculateHeadDirection(head, neck);
            nextDirection = headDirection;
        }
    }

    private Direction calculateHeadDirection(Coord head, Coord neck) {
        int dx = neck.getX() - head.getX();
        int dy = neck.getY() - head.getY();
        if (dx > config.getWidth() / 2) dx -= config.getWidth();
        if (dx < -config.getWidth() / 2) dx += config.getWidth();
        if (dy > config.getHeight() / 2) dy -= config.getHeight();
        if (dy < -config.getHeight() / 2) dy += config.getHeight();
        if (Math.abs(dx) > Math.abs(dy)) {
            return dx > 0 ? Direction.LEFT : Direction.RIGHT;
        } else {
            return dy > 0 ? Direction.UP : Direction.DOWN;
        }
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

    private Coord getTailPosition(Coord head, Direction tailDirection) {
        int x = head.getX();
        int y = head.getY();
        switch (tailDirection) {
            case UP -> y = (head.getY() - 1 + config.getHeight()) % config.getHeight();
            case DOWN -> y = (head.getY() + 1) % config.getHeight();
            case LEFT -> x = (head.getX() - 1 + config.getWidth()) % config.getWidth();
            case RIGHT -> x = (head.getX() + 1) % config.getWidth();
        }
        return Coord.newBuilder().setX(x).setY(y).build();
    }

    public Coord getHead() {
        return absoluteBody.getFirst();
    }

    public List<Coord> getAbsoluteBodyCoords() {
        return Collections.unmodifiableList(absoluteBody);
    }

    public List<Coord> getRelativePoints() {
        List<Coord> relativePoints = new ArrayList<>();
        if (absoluteBody.isEmpty()) return relativePoints;

        Coord head = absoluteBody.get(0);
        relativePoints.add(Coord.newBuilder().setX(head.getX()).setY(head.getY()).build());

        for (int i = 1; i < absoluteBody.size(); i++) {
            Coord prev = absoluteBody.get(i - 1);
            Coord curr = absoluteBody.get(i);
            int dx = curr.getX() - prev.getX();
            int dy = curr.getY() - prev.getY();
            dx = adjustDelta(dx, config.getWidth());
            dy = adjustDelta(dy, config.getHeight());
            relativePoints.add(Coord.newBuilder().setX(dx).setY(dy).build());
        }

        return relativePoints;
    }

    private int adjustDelta(int delta, int size) {
        if (delta > size / 2) delta -= size;
        else if (delta < -size / 2) delta += size;
        return delta;
    }

    public Direction getHeadDirection() {
        return headDirection;
    }

    public void setNextDirection(Direction dir) {
        if (state == Snake.SnakeState.ZOMBIE) return;
        if ((headDirection == Direction.UP && dir == Direction.DOWN) ||
                (headDirection == Direction.DOWN && dir == Direction.UP) ||
                (headDirection == Direction.LEFT && dir == Direction.RIGHT) ||
                (headDirection == Direction.RIGHT && dir == Direction.LEFT)) return;
        nextDirection = dir;
    }

    public void applyNextDirection() {
        if (state == Snake.SnakeState.ZOMBIE) return;
        headDirection = nextDirection;
    }

    public void addHead(Coord newHead) {
        absoluteBody.addFirst(newHead);
    }

    public void removeHead() {
        if (!absoluteBody.isEmpty()) absoluteBody.removeFirst();
    }

    public void removeTail() {
        if (!absoluteBody.isEmpty()) absoluteBody.removeLast();
    }

    public void incrementScore(int delta) {
        score += delta;
    }

    public int getScore() {
        return score;
    }

    public int getPlayerId() {
        return playerId;
    }

    public Snake.SnakeState getState() {
        return state;
    }

    public void setState(Snake.SnakeState state) {
        this.state = state;
    }

    public void setHeadDirection(Direction direction) {
        this.headDirection = direction;
        this.nextDirection = direction;
    }

    public void setScore(int score) {
        this.score = score;
    }
}