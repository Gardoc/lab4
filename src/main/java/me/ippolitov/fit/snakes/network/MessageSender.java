package me.ippolitov.fit.snakes.network;

import me.ippolitov.fit.snakes.SnakesProto.GameMessage;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.*;

public class MessageSender {
    private static final boolean DEBUG = false;
    private NetworkManager networkManager;
    private final long stateDelayMs;
    private final ScheduledExecutorService resendScheduler;
    private final Map<Long, PendingMessage> pendingMessages = new ConcurrentHashMap<>();
    private long nextMsgSeq = 1;
    private volatile boolean isClosing = false;

    private static class DaemonThreadFactory implements ThreadFactory {
        private final String namePrefix;
        private int threadCount = 0;
        DaemonThreadFactory(String namePrefix) {
            this.namePrefix = namePrefix;
        }
        @Override
        public Thread newThread(Runnable r) {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            thread.setName(namePrefix + "-" + (++threadCount));
            return thread;
        }
    }

    private static class PendingMessage {
        final GameMessage message;
        InetAddress address;
        int port;
        final long timestamp;
        int attempts;
        ScheduledFuture<?> resendTask;
        PendingMessage(GameMessage message, InetAddress address, int port) {
            this.message = message;
            this.address = address;
            this.port = port;
            this.timestamp = System.currentTimeMillis();
            this.attempts = 0;
        }
    }

    public MessageSender(NetworkManager networkManager, long stateDelayMs) {
        this.networkManager = networkManager;
        this.stateDelayMs = stateDelayMs;
        this.isClosing = false;
        this.resendScheduler = Executors.newScheduledThreadPool(1, new DaemonThreadFactory("MessageSender-Resend"));
    }

    public synchronized long getNextSeq() {
        return nextMsgSeq++;
    }

    public void sendWithAck(GameMessage msg, InetAddress addr, int port) {
        if (isClosing || networkManager == null || networkManager.isClosing()) return;

        long seq = msg.getMsgSeq();
        PendingMessage pending = new PendingMessage(msg, addr, port);
        pendingMessages.put(seq, pending);
        sendMessage(pending);

        ScheduledFuture<?> task = resendScheduler.scheduleAtFixedRate(() -> {
            if (isClosing) return;
            PendingMessage pm = pendingMessages.get(seq);
            if (pm == null) return;
            if (pm.attempts >= 5) {
                pendingMessages.remove(seq);
                return;
            }
            sendMessage(pm);
        }, stateDelayMs / 10, stateDelayMs / 10, TimeUnit.MILLISECONDS);

        pending.resendTask = task;
    }

    public void sendWithoutAck(GameMessage msg, InetAddress addr, int port) {
        if (isClosing || networkManager == null || networkManager.isClosing()) return;

        try {
            networkManager.sendUnicast(msg, addr, port);
        } catch (IOException e) {
            if (!isClosing) System.err.println("Failed to send message: " + e.getMessage());
        }
    }

    public void sendMulticast(GameMessage msg) {
        if (isClosing || networkManager == null || networkManager.isClosing()) return;

        try {
            networkManager.sendMulticast(msg);
        } catch (IOException e) {
            if (!isClosing) System.err.println("Failed to send multicast: " + e.getMessage());
        }
    }

    public void receiveAck(long seq) {
        if (isClosing) return;
        PendingMessage pending = pendingMessages.remove(seq);
        if (pending != null && pending.resendTask != null) pending.resendTask.cancel(false);
    }

    private void sendMessage(PendingMessage pending) {
        if (isClosing || networkManager == null || networkManager.isClosing()) return;

        try {
            networkManager.sendUnicast(pending.message, pending.address, pending.port);
            pending.attempts++;
        } catch (IOException e) {
            if (!isClosing) System.err.println("Failed to send message seq=" + pending.message.getMsgSeq() + ": " + e.getMessage());
        }
    }

    public void cleanup() {
        if (isClosing) return;
        isClosing = true;

        for (PendingMessage pending : pendingMessages.values()) {
            if (pending.resendTask != null) pending.resendTask.cancel(false);
        }
        pendingMessages.clear();

        if (resendScheduler != null && !resendScheduler.isShutdown()) {
            resendScheduler.shutdownNow();
            try {
                if (!resendScheduler.awaitTermination(500, TimeUnit.MILLISECONDS)) {}
            } catch (InterruptedException e) {
                resendScheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}