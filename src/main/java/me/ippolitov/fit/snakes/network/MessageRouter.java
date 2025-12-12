package me.ippolitov.fit.snakes.network;

import me.ippolitov.fit.snakes.SnakesProto.GameMessage;
import java.net.InetAddress;

public class MessageRouter implements NetworkManager.MessageListener {

    public interface Handlers {
        void onAnnouncement(GameMessage msg, InetAddress from, int port);
        void onJoin(GameMessage msg, InetAddress from, int port);
        void onAck(GameMessage msg, InetAddress from, int port);
        void onState(GameMessage msg, InetAddress from, int port);
        void onSteer(GameMessage msg, InetAddress from, int port);
        void onRoleChange(GameMessage msg, InetAddress from, int port);
        void onError(GameMessage msg, InetAddress from, int port);
        void onPing(GameMessage msg, InetAddress from, int port);
        void onDiscover(GameMessage msg, InetAddress from, int port);
    }

    private static final boolean DEBUG = false;
    private final Handlers handlers;

    public MessageRouter(Handlers handlers) {
        this.handlers = handlers;
    }

    private static void debug(String message) {
        if (DEBUG) {
            System.out.println("[DEBUG] " + Thread.currentThread().getName() + " | " + message);
        }
    }

    @Override
    public void onMessage(GameMessage msg, InetAddress from, int port, boolean isMulticast) {
        debug("ROUTER: Received message from " + from + ":" + port +
                ", multicast: " + isMulticast +
                ", seq: " + msg.getMsgSeq());

        if (msg.hasAnnouncement()) {
            debug("ROUTER: Type: Announcement, games count: " + msg.getAnnouncement().getGamesCount());
            handlers.onAnnouncement(msg, from, port);
            return;
        }

        if (msg.hasJoin()) {
            debug("ROUTER: Type: Join");
            handlers.onJoin(msg, from, port);
            return;
        }

        if (msg.hasAck()) {
            debug("ROUTER: Type: Ack");
            handlers.onAck(msg, from, port);
            return;
        }

        if (msg.hasState()) {
            debug("ROUTER: Type: State");
            handlers.onState(msg, from, port);
            return;
        }

        if (msg.hasSteer()) {
            debug("ROUTER: Type: Steer");
            handlers.onSteer(msg, from, port);
            return;
        }

        if (msg.hasRoleChange()) {
            debug("ROUTER: Type: RoleChange");
            handlers.onRoleChange(msg, from, port);
            return;
        }

        if (msg.hasError()) {
            debug("ROUTER: Type: Error");
            handlers.onError(msg, from, port);
            return;
        }

        if (msg.hasPing()) {
            debug("ROUTER: Type: Ping");
            handlers.onPing(msg, from, port);
            return;
        }

        if (msg.hasDiscover()) {
            debug("ROUTER: Type: Discover");
            handlers.onDiscover(msg, from, port);
            return;
        }

        System.err.println("Unknown message type from " + from + ":" + port);
    }
}