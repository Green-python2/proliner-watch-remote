package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Element;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class XmlStreamTest {
    private XmlStream s = new XmlStream();

    private List<String> feed(byte[] b) {
        List<String> names = new ArrayList<>();
        for (Element e : s.feed(b, b.length)) names.add(e.getNodeName());
        return names;
    }

    private List<String> feed(String text) {
        return feed(text.getBytes(StandardCharsets.UTF_8));
    }

    private static List<String> list(String... s) {
        return java.util.Arrays.asList(s);
    }

    @Test public void severalAtOnce() {
        assertEquals(list("buttons", "sounds"), feed("\0<buttons/>\0<sounds/>\0"));
    }

    @Test public void splitAtEveryByte() {
        byte[] all = "\0<buttons><button id='0' text='Точка'/></buttons>\0<sounds/>\0"
                .getBytes(StandardCharsets.UTF_8);
        for (int cut = 1; cut < all.length; cut++) {
            s = new XmlStream();
            List<String> got = new ArrayList<>(feed(java.util.Arrays.copyOfRange(all, 0, cut)));
            got.addAll(feed(java.util.Arrays.copyOfRange(all, cut, all.length)));
            assertEquals("разрез " + cut, list("buttons", "sounds"), got);
        }
    }

    @Test public void byteByByteKeepsCyrillic() {
        byte[] all = "<buttons><button id='0' text='Точка'/></buttons>\0".getBytes(StandardCharsets.UTF_8);
        List<Element> got = new ArrayList<>();
        for (byte b : all) got.addAll(s.feed(new byte[]{b}, 1));
        assertEquals(1, got.size());
        assertEquals("Точка", ((Element) got.get(0).getFirstChild()).getAttribute("text"));
    }

    @Test public void wholeDocumentWithoutSeparator() {
        assertEquals(list("sounds"), feed("<sounds><signal>1</signal></sounds>"));
        assertEquals(list("buttons"), feed("<buttons/>"));
    }

    @Test public void brokenDataIsSkipped() {
        assertEquals(list(), feed("\0<buttons><oops\0"));
        assertEquals(list(), feed("\0\0\0"));
        assertEquals(list("sounds"), feed("мусор\0<sounds/>\0"));
    }

    @Test public void scrapWithoutSeparatorDoesNotBlockNext() {
        assertEquals(list(), feed("<buttons><oops"));
        assertEquals(list("sounds"), feed("<sounds/>"));
    }

    @Test public void oversizedIsDroppedThenRecovers() {
        s = new XmlStream(64);
        assertEquals(list(), feed("<a>" + "x".repeat(100)));
        assertEquals(list(), feed("x".repeat(100) + "</a>"));
        assertEquals(list("sounds"), feed("\0<sounds/>\0"));
    }

    @Test public void oversizedRecoversAtNextRootWithoutSeparator() {
        s = new XmlStream(64);
        assertEquals(list(), feed("<a>" + "x".repeat(100)));
        assertEquals(list(), feed("x".repeat(30)));
        assertEquals(list("sounds"), feed("xx</a><sounds><signal>1</signal></sounds>"));
    }

    @Test public void deepNestingIsRejected() {
        assertNull(XmlStream.parse(("<a>".repeat(30_000) + "</a>".repeat(30_000)).getBytes(StandardCharsets.UTF_8)));
        assertEquals("a", XmlStream.parse("<a><b><c/></b></a>".getBytes(StandardCharsets.UTF_8)).getNodeName());
    }

    @Test public void hugeLabelIsCut() {
        RemoteState r = new RemoteState();
        r.applyButtons(XmlStream.parse(("<buttons><button id='0' text='" + "x".repeat(100_000) + "'/></buttons>")
                .getBytes(StandardCharsets.UTF_8)));
        assertEquals(61, r.label(0).length());
    }

    @Test public void doctypeAndEntitiesAreRejected() {
        String xxe = "<?xml version='1.0'?><!DOCTYPE a [<!ENTITY e SYSTEM 'file:///etc/hosts'>]><a>&e;</a>";
        assertNull(XmlStream.parse(xxe.getBytes(StandardCharsets.UTF_8)));
        assertNull(XmlStream.parse("<!doctype a><a/>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void stateFromDocument() {
        RemoteState r = new RemoteState();
        Element root = XmlStream.parse(("<buttons><button id='5' text='Undo' enabled='1'/>"
                + "<button id='6' text='Undo all' enabled='0'/><button id='99' text='x' enabled='1'/>"
                + "<button id='z' text='x' enabled='1'/><button id='32' text='OK' enabled='1'/>"
                + "<message id='7' title='T' text='a&amp;x0A;b'/></buttons>")
                .getBytes(StandardCharsets.UTF_8));
        r.applyButtons(root);
        assertEquals("Undo", r.label(5));
        assertTrue(r.isEnabled(5));
        assertEquals("Undo all", r.label(6));
        assertFalse(r.isEnabled(6));
        assertEquals("OK", r.reply(0));
        assertEquals("7", r.messageId);
        assertEquals("a\nb", r.messageText);
        r.applyButtons(XmlStream.parse("<buttons/>".getBytes(StandardCharsets.UTF_8)));
        assertNull(r.messageId);
        assertEquals("Undo", r.label(5));
        r.reset();
        assertEquals("", r.label(5));
        assertTrue(r.isEnabled(6));
    }

    /** Ответ настоящего ProLiner: нулевых байтов нет. */
    static final String REAL = "<buttons>\n\t<button id=\"0\" enabled=\"1\" text=\"Add point\"/>\n"
            + "\t<button id=\"1\" enabled=\"0\" text=\"\"/>\n"
            + "\t<button id=\"2\" enabled=\"1\" text=\"Start continuous mode\"/>\n"
            + "\t<button id=\"3\" enabled=\"1\" text=\"New contour\"/>\n"
            + "\t<button id=\"4\" enabled=\"1\" text=\"New layer\"/>\n"
            + "\t<button id=\"5\" enabled=\"1\" text=\"Undo\"/>\n"
            + "\t<button id=\"6\" enabled=\"1\" text=\"Clear contour\"/>\n</buttons>\n\n";

    @Test public void realDataFromProliner() {
        RemoteState r = new RemoteState();
        byte[] b = REAL.getBytes(StandardCharsets.UTF_8);
        r.applyButtons(s.feed(b, b.length).get(0));
        assertEquals("Undo", r.label(Protocol.shortCommand(3)));
        assertEquals("Clear contour", r.label(Protocol.holdCommand(3)));
        assertEquals("New layer", r.label(Protocol.holdCommand(2)));
        assertFalse(r.isEnabled(Protocol.holdCommand(0)));
    }

    @Test public void realDataGluedAndSplitWithoutSeparator() {
        byte[] all = (REAL + "<sounds><signal>3</signal></sounds>\n" + REAL).getBytes(StandardCharsets.UTF_8);
        for (int cut = 1; cut < all.length; cut++) {
            s = new XmlStream();
            List<String> got = new ArrayList<>(feed(java.util.Arrays.copyOfRange(all, 0, cut)));
            got.addAll(feed(java.util.Arrays.copyOfRange(all, cut, all.length)));
            assertEquals("разрез " + cut, list("buttons", "sounds", "buttons"), got);
        }
    }

    @Test public void signals() {
        Element root = XmlStream.parse("<sounds><signal>3</signal><signal>77</signal><signal>x</signal><signal>5</signal></sounds>"
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(java.util.Arrays.asList(3, 5), RemoteState.signals(root));
    }
}
