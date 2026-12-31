package io.github.greenpython2.prolinerwatch;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.ArrayList;
import java.util.List;

/** То, что ProLiner сообщил о кнопках и сообщении. */
final class RemoteState {
    /** Значения signal из sounds. */
    static final int WARN = 0, ERROR_HIGH = 1, ERROR_LOW = 2, CONFIRM_HIGH = 3, CONFIRM_LOW = 4,
            ALARM_ON = 5, ALARM_OFF = 6, BATTERY_ON = 7, BATTERY_OFF = 8, STREAM_ON = 9, STREAM_OFF = 10;

    /** На часах длиннее не прочитать, а разметка огромной строки подвесит экран. */
    private static final int MAX_LABEL = 60, MAX_TITLE = 200, MAX_TEXT = 2000;

    private final String[] labels = new String[Protocol.COMMANDS];
    private final boolean[] enabled = new boolean[Protocol.COMMANDS];
    private final String[] replies = new String[Protocol.REPLIES];
    String messageId;
    String messageTitle = "";
    String messageText = "";

    RemoteState() {
        reset();
    }

    /** Новое соединение: прежние подписи и сообщение недействительны. */
    void reset() {
        for (int i = 0; i < Protocol.COMMANDS; i++) {
            labels[i] = "";
            enabled[i] = true;
        }
        clearMessage();
    }

    private void clearMessage() {
        messageId = null;
        messageTitle = "";
        messageText = "";
        for (int i = 0; i < replies.length; i++) replies[i] = "";
    }

    String label(int command) {
        return labels[command];
    }

    boolean isEnabled(int command) {
        return enabled[command];
    }

    String reply(int index) {
        return replies[index];
    }

    /** Каждый buttons заменяет сообщение; неупомянутые кнопки остаются как были. */
    void applyButtons(Element root) {
        clearMessage();
        for (Element e : children(root)) {
            if (e.getNodeName().equals("button")) {
                applyButton(e);
            } else if (e.getNodeName().equals("message") && e.hasAttribute("id")) {
                messageId = e.getAttribute("id");
                messageTitle = cut(e.getAttribute("title"), MAX_TITLE);
                messageText = cut(e.getAttribute("text").replace("&x0A;", "\n"), MAX_TEXT);
            }
        }
    }

    private void applyButton(Element e) {
        int id = number(e.getAttribute("id"), -1);
        String text = cut(e.getAttribute("text").trim(), MAX_LABEL);
        if (id >= 0 && id < Protocol.COMMANDS) {
            labels[id] = text;
            enabled[id] = number(e.getAttribute("enabled"), 1) != 0;
        } else if (id >= Protocol.FIRST_REPLY && id < Protocol.FIRST_REPLY + Protocol.REPLIES) {
            replies[id - Protocol.FIRST_REPLY] = text;
        }
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    static List<Integer> signals(Element root) {
        List<Integer> out = new ArrayList<>();
        for (Element e : children(root)) {
            if (!e.getNodeName().equals("signal")) continue;
            int n = number(e.getTextContent(), -1);
            if (n >= WARN && n <= STREAM_OFF) out.add(n);
        }
        return out;
    }

    private static List<Element> children(Element root) {
        List<Element> out = new ArrayList<>();
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) out.add((Element) n);
        }
        return out;
    }

    private static int number(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
