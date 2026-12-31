package io.github.greenpython2.prolinerwatch;

import java.nio.charset.StandardCharsets;

/** Байты, которые уходят на ProLiner. */
final class Protocol {
    static final int NONE = -1;
    /** Команды кнопок 1–4 на короткое нажатие. */
    private static final int[] SHORT = {0, 2, 3, 5};
    /** Команды кнопок 1–4 на удержание; у кнопки 2 его нет. */
    private static final int[] HOLD = {1, NONE, 4, 6};
    static final int KEYS = 4;
    static final int COMMANDS = 7;
    static final int FIRST_REPLY = 32;
    static final int REPLIES = 3;

    private Protocol() {}

    static int shortCommand(int key) {
        return SHORT[key];
    }

    static int holdCommand(int key) {
        return HOLD[key];
    }

    /** Номер, пробел, нулевой байт. */
    static byte[] command(int code) {
        if (code < 0 || code >= COMMANDS) throw new IllegalArgumentException("code " + code);
        return (code + " \0").getBytes(StandardCharsets.UTF_8);
    }

    /** Ответ на сообщение: номер кнопки ответа, @, id сообщения, пробел, нулевой байт. */
    static byte[] reply(int index, String messageId) {
        if (index < 0 || index >= REPLIES) throw new IllegalArgumentException("reply " + index);
        return ((FIRST_REPLY + index) + "@" + messageId + " \0").getBytes(StandardCharsets.UTF_8);
    }
}
