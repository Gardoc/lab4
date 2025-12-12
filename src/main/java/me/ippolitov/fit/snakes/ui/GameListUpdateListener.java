package me.ippolitov.fit.snakes.ui;

import me.ippolitov.fit.snakes.SnakesProto;

public interface GameListUpdateListener {
    void onGameDiscovered(SnakesProto.GameAnnouncement announcement, String address, int port);
    void onGameRemoved(String address, int port, String gameName);
}