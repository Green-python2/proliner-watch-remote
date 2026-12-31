package io.github.greenpython2.prolinerwatch;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;

import org.w3c.dom.Element;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ждёт входящее RFCOMM-соединение; после обрыва ждёт снова. */
final class RemoteServer {
    private static final String SERVICE_NAME = "Prodim remote control";
    private static final UUID SERVICE_UUID =
            UUID.fromString("f7698feb-0808-4734-be01-ab7454021499");
    /** Команда, застрявшая дольше этого, уже не нужна. */
    private static final long STALE_MS = 1000;
    private static final long FIRST_RETRY_MS = 2000;
    private static final long MAX_RETRY_MS = 60_000;

    /** Вызывается из фоновых потоков. */
    interface Listener {
        void onWaiting();
        void onConnected(Link link);
        void onDisconnected(Link link);
        void onServerError();
        void onDocument(Link link, Element root);
        void onSendFailed(Link link);
    }

    /** Одно соединение. */
    interface Link {
        /** false, если соединения уже нет. */
        boolean send(byte[] data);
    }

    /** У соединения своя очередь: команды не переживают обрыв. */
    private final class SocketLink implements Link {
        private final BluetoothSocket socket;
        private final ExecutorService writer = Executors.newSingleThreadExecutor();
        private volatile boolean open = true;

        private SocketLink(BluetoothSocket socket) {
            this.socket = socket;
        }

        @Override
        public boolean send(byte[] data) {
            if (!open) return false;
            long created = SystemClock.elapsedRealtime();
            try {
                writer.execute(() -> write(data, created));
                return true;
            } catch (java.util.concurrent.RejectedExecutionException e) {
                return false;
            }
        }

        private void write(byte[] data, long created) {
            if (!open || SystemClock.elapsedRealtime() - created > STALE_MS) {
                log.add("Stale command dropped");
                listener.onSendFailed(this);
                return;
            }
            try {
                socket.getOutputStream().write(data);
                log.detail("TX ", data, data.length);
            } catch (IOException e) {
                log.add("TX error: " + e.getMessage());
                listener.onSendFailed(this);
                close();
            }
        }

        private void close() {
            open = false;
            writer.shutdownNow();
            closeQuietly(socket);
        }
    }

    private final BluetoothAdapter adapter;
    private final Listener listener;
    private final DiagLog log;
    private final Object lock = new Object();
    private boolean running = true;
    private BluetoothServerSocket server;
    private SocketLink link;

    RemoteServer(BluetoothAdapter adapter, DiagLog log, Listener listener) {
        this.adapter = adapter;
        this.log = log;
        this.listener = listener;
    }

    void start() {
        new Thread(this::loop, "rfcomm-server").start();
    }

    void stop() {
        synchronized (lock) {
            running = false;
            closeQuietly(server);
            if (link != null) link.close();
            lock.notifyAll();
        }
    }

    private boolean isRunning() {
        synchronized (lock) {
            return running;
        }
    }

    private void loop() {
        long pause = FIRST_RETRY_MS;
        while (isRunning()) {
            try {
                serveOnce();
                pause = FIRST_RETRY_MS;
            } catch (IOException | RuntimeException e) {
                if (!isRunning()) return;
                log.add("Error: " + e.getClass().getSimpleName() + " " + e.getMessage());
                listener.onServerError();
                if (!waitForRetry(pause)) return;
                pause = Math.min(pause * 2, MAX_RETRY_MS);
            }
        }
    }

    /** Пауза, которую сразу прерывает stop(). */
    private boolean waitForRetry(long ms) {
        long until = SystemClock.elapsedRealtime() + ms;
        synchronized (lock) {
            long left;
            while (running && (left = until - SystemClock.elapsedRealtime()) > 0) {
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    return false;
                }
            }
            return running;
        }
    }

    @SuppressLint("MissingPermission") // сервер создаётся только после выдачи разрешений
    private void serveOnce() throws IOException {
        BluetoothServerSocket ss =
                adapter.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID);
        BluetoothSocket socket;
        try {
            synchronized (lock) {
                if (!running) return;
                server = ss;
            }
            log.add("Waiting for connection");
            listener.onWaiting();
            socket = ss.accept();
        } finally {
            closeQuietly(ss);
        }
        SocketLink current = new SocketLink(socket);
        try {
            synchronized (lock) {
                if (!running) return;
                link = current;
            }
            log.add("Connected: " + socket.getRemoteDevice().getName());
            listener.onConnected(current);
            read(current);
        } catch (IOException e) {
            log.add("Link lost: " + e.getMessage());
        } finally {
            current.close();
            synchronized (lock) {
                link = null;
            }
            listener.onDisconnected(current);
        }
    }

    private void read(SocketLink current) throws IOException {
        InputStream in = current.socket.getInputStream();
        XmlStream stream = new XmlStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            log.detail("RX ", buf, n);
            for (Element root : stream.feed(buf, n)) listener.onDocument(current, root);
        }
        log.add("Connection closed");
    }

    private static void closeQuietly(Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (IOException ignored) {
            // закрываем в любом случае
        }
    }
}
