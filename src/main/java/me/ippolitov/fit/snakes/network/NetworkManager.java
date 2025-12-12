package me.ippolitov.fit.snakes.network;

import me.ippolitov.fit.snakes.SnakesProto.GameMessage;
import java.io.IOException;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.*;

public class NetworkManager {
    public interface MessageListener {
        void onMessage(GameMessage msg, InetAddress from, int port, boolean isMulticast);
    }

    private static final int MAX_THREADS = 3;
    private DatagramSocket unicastSocket;
    private MulticastSocket multicastReceiveSocket;
    private final ExecutorService executor;
    private final MessageListener listener;
    private final InetAddress multicastGroup;
    private final int multicastPort;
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

    public NetworkManager(MessageListener listener, int unicastPort) throws IOException {
        this(listener, unicastPort, "239.192.0.4", 9192);
    }

    public NetworkManager(MessageListener listener, int unicastPort,
                          String multicastAddress, int multicastPort) throws IOException {
        this.listener = listener;
        this.multicastPort = multicastPort;
        this.multicastGroup = InetAddress.getByName(multicastAddress);
        this.isClosing = false;
        this.executor = Executors.newFixedThreadPool(MAX_THREADS, new DaemonThreadFactory("NetworkManager-Worker"));

        try {
            unicastSocket = new DatagramSocket(unicastPort);
            unicastSocket.setSoTimeout(100);
        } catch (BindException e) {
            unicastSocket = new DatagramSocket();
            unicastSocket.setSoTimeout(100);
        }

        try {
            multicastReceiveSocket = new MulticastSocket(multicastPort);
            multicastReceiveSocket.setSoTimeout(100);
            NetworkInterface networkInterface = NetworkInterface.getByInetAddress(InetAddress.getLocalHost());
            multicastReceiveSocket.joinGroup(new InetSocketAddress(multicastGroup, multicastPort), networkInterface);
        } catch (IOException e) {
            System.err.println("Ошибка создания multicast сокета: " + e.getMessage());
            throw e;
        }

        startReceivers();
    }

    private void startReceivers() {
        executor.submit(this::receiveUnicastLoop);
        executor.submit(this::receiveMulticastLoop);
    }

    private void receiveUnicastLoop() {
        byte[] buffer = new byte[65536];
        while (!isClosing && !Thread.currentThread().isInterrupted() && unicastSocket != null && !unicastSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                unicastSocket.receive(packet);
                handlePacket(packet, false);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                if (!isClosing && unicastSocket != null && !unicastSocket.isClosed()) {
                    System.err.println("Unicast receive error: " + e.getMessage());
                }
                break;
            }
        }
    }

    private void receiveMulticastLoop() {
        byte[] buffer = new byte[65536];
        while (!isClosing && !Thread.currentThread().isInterrupted() && multicastReceiveSocket != null && !multicastReceiveSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                multicastReceiveSocket.receive(packet);
                handlePacket(packet, true);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                if (!isClosing && multicastReceiveSocket != null && !multicastReceiveSocket.isClosed()) {
                    System.err.println("Multicast receive error: " + e.getMessage());
                }
                break;
            }
        }
    }

    private void handlePacket(DatagramPacket packet, boolean isMulticast) {
        if (isClosing) return;
        try {
            byte[] raw = Arrays.copyOf(packet.getData(), packet.getLength());
            GameMessage msg = GameMessage.parseFrom(raw);
            executor.submit(() -> {
                if (!isClosing && listener != null) listener.onMessage(msg, packet.getAddress(), packet.getPort(), isMulticast);
            });
        } catch (Exception e) {
            if (!isClosing) System.err.println("Failed to parse packet: " + e.getMessage());
        }
    }

    public void sendUnicast(GameMessage msg, InetAddress addr, int port) throws IOException {
        if (isClosing || unicastSocket == null || unicastSocket.isClosed()) throw new IOException("Сокет закрыт или завершается работа");
        byte[] data = msg.toByteArray();
        DatagramPacket packet = new DatagramPacket(data, data.length, addr, port);
        unicastSocket.send(packet);
    }

    public void sendMulticast(GameMessage msg) throws IOException {
        if (isClosing || unicastSocket == null || unicastSocket.isClosed()) throw new IOException("Сокет закрыт или завершается работа");
        byte[] data = msg.toByteArray();
        DatagramPacket packet = new DatagramPacket(data, data.length, multicastGroup, multicastPort);
        unicastSocket.send(packet);
    }

    public int getLocalPort() {
        if (unicastSocket != null && !unicastSocket.isClosed()) return unicastSocket.getLocalPort();
        return -1;
    }

    public boolean isClosing() {
        return isClosing;
    }

    public void close() {
        if (isClosing) return;
        isClosing = true;

        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
            try {
                if (!executor.awaitTermination(500, TimeUnit.MILLISECONDS)) {}
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        if (multicastReceiveSocket != null && !multicastReceiveSocket.isClosed()) {
            try {
                multicastReceiveSocket.leaveGroup(multicastGroup);
            } catch (IOException e) {}
            multicastReceiveSocket.close();
        }

        if (unicastSocket != null && !unicastSocket.isClosed()) unicastSocket.close();
    }
}