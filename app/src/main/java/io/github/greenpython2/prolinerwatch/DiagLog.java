package io.github.greenpython2.prolinerwatch;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * События связи хранятся в памяти для экрана диагностики. Подробный журнал (команды и данные)
 * по умолчанию выключен; включённый пишется в files/log.txt пачками.
 */
final class DiagLog {
    private static final String TAG = "ProlinerWatch";
    private static final String PREF = "detailedLog";
    private static final int LINES = 40;
    private static final int BATCH = 8 * 1024;
    private static final long MAX_FILE = 512 * 1024;
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private final StringBuilder pending = new StringBuilder();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
    private final SharedPreferences prefs;
    private final File file;
    private volatile boolean detailed;
    private volatile Runnable onChange;

    DiagLog(Context context, SharedPreferences prefs) {
        this.prefs = prefs;
        file = new File(context.getFilesDir(), "log.txt");
        detailed = prefs.getBoolean(PREF, false);
    }

    boolean isDetailed() {
        return detailed;
    }

    void setDetailed(boolean value) {
        if (!value) flush();
        detailed = value;
        prefs.edit().putBoolean(PREF, value).apply();
    }

    /** Слушатель вызывается из любого потока. */
    void setOnChange(Runnable listener) {
        onChange = listener;
    }

    /** Редкое событие: подключение, обрыв, ошибка. */
    void add(String text) {
        Log.i(TAG, text);
        synchronized (this) {
            String line = time.format(new Date()) + " " + text;
            lines.addFirst(line.length() > 400 ? line.substring(0, 400) + "…" : line);
            while (lines.size() > LINES) lines.removeLast();
            if (detailed) {
                pending.append(line).append('\n');
                if (pending.length() >= BATCH) flush();
            }
        }
        Runnable listener = onChange;
        if (listener != null) listener.run();
    }

    /** Команды и данные: без подробного журнала не делает ничего, даже строку не собирает. */
    void detail(String prefix, byte[] data, int length) {
        if (!detailed) return;
        add(prefix + new String(data, 0, length, StandardCharsets.UTF_8).replace("\0", "␀"));
    }

    synchronized void flush() {
        if (pending.length() == 0) return;
        try (FileOutputStream out = new FileOutputStream(file, file.length() < MAX_FILE)) {
            out.write(pending.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(TAG, "log.txt", e);
        }
        pending.setLength(0);
    }

    synchronized String text() {
        return String.join("\n", lines);
    }
}
