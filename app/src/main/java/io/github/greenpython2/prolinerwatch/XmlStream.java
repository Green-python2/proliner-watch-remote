package io.github.greenpython2.prolinerwatch;

import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Собирает XML-сообщения из потока. Нулевой байт между ними возможен, но не обязателен:
 * проверенный ProLiner присылает документы без него. Битые и слишком большие сообщения отбрасываются.
 */
final class XmlStream {
    static final int MAX_BYTES = 256 * 1024;
    /** У протокола два уровня; глубокая вложенность переполнила бы стек парсера. */
    private static final int MAX_DEPTH = 16;
    private static final String[] ROOTS = {"<buttons", "<sounds"};

    private final int maxBytes;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private boolean skipping; // сообщение больше предела: ждём разделитель или новый корень

    XmlStream() {
        this(MAX_BYTES);
    }

    XmlStream(int maxBytes) {
        this.maxBytes = maxBytes;
    }

    List<Element> feed(byte[] data, int length) {
        List<Element> out = new ArrayList<>();
        int from = 0;
        for (int i = 0; i < length; i++) {
            if (data[i] != 0) continue;
            append(data, from, i - from);
            from = i + 1;
            extract(out);
            buffer.reset(); // остаток перед разделителем уже не закончится
            skipping = false;
        }
        int rest = length - from;
        if (rest == 0) return out;
        int before = out.size();
        append(data, from, rest);
        if (skipping) {
            int root = rootStart(data, from, length);
            if (root < 0) return out;
            skipping = false;
            append(data, root, length - root);
        }
        extract(out);
        if (out.size() == before && buffer.size() > rest) {
            // Впереди мог остаться обрывок, который мешает целому документу
            Element alone = parse(Arrays.copyOfRange(data, from, length));
            if (alone != null) {
                out.add(alone);
                buffer.reset();
            }
        }
        return out;
    }

    /** Забирает из буфера все законченные документы; недочитанный хвост остаётся. */
    private void extract(List<Element> out) {
        if (skipping) return;
        byte[] all = buffer.toByteArray();
        int start = 0;
        int end;
        while ((end = documentEnd(all, start, Integer.MAX_VALUE)) > 0) {
            Element root = parse(Arrays.copyOfRange(all, start, end));
            if (root != null) out.add(root);
            start = end;
        }
        if (start == 0) return;
        buffer.reset();
        buffer.write(all, start, all.length - start);
    }

    /** Начало известного корневого элемента или -1. */
    private static int rootStart(byte[] data, int from, int to) {
        String text = new String(data, from, to - from, StandardCharsets.ISO_8859_1); // байт = символ
        int best = -1;
        for (String root : ROOTS) {
            int at = text.indexOf(root);
            if (at >= 0 && (best < 0 || at < best)) best = at;
        }
        return best < 0 ? -1 : from + best;
    }

    /** Позиция сразу за корневым элементом или -1, если он ещё не закрыт или вложен глубже предела. */
    private static int documentEnd(byte[] b, int from, int maxDepth) {
        int depth = 0;
        for (int i = from; i < b.length; i++) {
            if (b[i] != '<') continue;
            int open = i;
            byte quote = 0;
            for (i++; i < b.length && (quote != 0 || b[i] != '>'); i++) {
                if (quote != 0) {
                    if (b[i] == quote) quote = 0;
                } else if (b[i] == '"' || b[i] == '\'') {
                    quote = b[i];
                }
            }
            if (i >= b.length) return -1;
            byte first = b[open + 1];
            if (first == '?' || first == '!') continue;
            if (first == '/') depth--;
            else if (b[i - 1] != '/' && ++depth > maxDepth) return -1;
            if (depth <= 0) return i + 1;
        }
        return -1;
    }

    private void append(byte[] data, int from, int count) {
        if (skipping) return;
        if (buffer.size() + count > maxBytes) {
            buffer.reset();
            skipping = true;
            return;
        }
        buffer.write(data, from, count);
    }

    /** Корневой элемент или null, если это не целый допустимый XML. */
    static Element parse(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).trim();
        if (text.isEmpty() || documentEnd(bytes, 0, MAX_DEPTH) < 0) return null;
        // DTD протоколу не нужен. Запрет не зависит от того, какой парсер в системе
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")) return null;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            try {
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            } catch (ParserConfigurationException ignored) {
                // Парсер Android этого флага не знает, DTD уже отсечён выше
            }
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            builder.setErrorHandler(new DefaultHandler() {
                @Override public void fatalError(SAXParseException e) throws SAXException {
                    throw e;
                }
            });
            return builder.parse(new InputSource(new StringReader(text))).getDocumentElement();
        } catch (ParserConfigurationException | SAXException | IOException | RuntimeException
                 | StackOverflowError e) {
            return null;
        }
    }
}
