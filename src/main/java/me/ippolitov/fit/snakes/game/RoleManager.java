package me.ippolitov.fit.snakes.game;

import me.ippolitov.fit.snakes.SnakesProto.NodeRole;

public class RoleManager {
    private static final boolean DEBUG = true;

    private NodeRole myRole = NodeRole.VIEWER;

    public NodeRole getMyRole() {
        return myRole;
    }

    public void setMyRole(NodeRole role) {
        debug("Меняю свою роль с " + myRole + " на " + role);
        this.myRole = role;
    }

    private static void debug(String message) {
        if (DEBUG) {
            System.out.println("[DEBUG] RoleManager | " + message);
        }
    }
}