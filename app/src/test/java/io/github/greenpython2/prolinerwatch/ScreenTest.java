package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Запускает настоящую MainActivity и рисует её экраны в app/build/screens. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en-w234dp-h234dp-round-watch-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
    @Test public void screens() throws IOException {
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN);
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        Shadows.shadowOf(adapter).setEnabled(true);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle();
        assertEquals("1", label(a, R.id.key1));
        save(a, "main-offline");
        TwoFingerScroll pages = a.findViewById(R.id.pages);
        pages.scrollTo(0, pages.getHeight());
        save(a, "connection");
        pages.scrollTo(0, 0);

        RemoteServer.Link link = data -> true;
        a.onConnected(link);
        a.onDocument(link, XmlStream.parse(XmlStreamTest.REAL.getBytes(StandardCharsets.UTF_8)));
        idle();
        assertEquals("Undo", label(a, R.id.key4));
        save(a, "main-connected");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
        assertTrue(a.isEco());
        save(a, "main-eco");

        a.onDocument(link, XmlStream.parse(("<buttons><button id='32' text='Yes' enabled='1'/>"
                + "<button id='33' text='No' enabled='1'/><message id='7' title='Example' text='Message text'/></buttons>")
                .getBytes(StandardCharsets.UTF_8)));
        idle();
        assertEquals(View.VISIBLE, a.findViewById(R.id.messagePanel).getVisibility());
        assertEquals("Yes", ((TextView) a.findViewById(R.id.reply1)).getText().toString());
        assertEquals(View.GONE, a.findViewById(R.id.reply3).getVisibility());
        save(a, "message");
        a.onDisconnected(link);
        idle();
        assertEquals("1", label(a, R.id.key1));
        assertEquals(View.GONE, a.findViewById(R.id.messagePanel).getVisibility());
        a.finish();
    }

    @Test public void lockWarning() throws IOException {
        lockWarning("en");
    }

    @Config(qualifiers = "ru-w234dp-h234dp-round-watch-340dpi")
    @Test public void lockWarningRussian() throws IOException {
        lockWarning("ru");
    }

    private void lockWarning(String language) throws IOException {
        Application app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        idle();
        TwoFingerScroll pages = a.findViewById(R.id.pages);
        View toggle = a.findViewById(R.id.lockToggle);
        pages.scrollTo(0, ((View) toggle.getParent()).getTop() + toggle.getTop() - pages.getHeight() / 3);
        save(a, "lock-toggle-" + language);
        toggle.performClick();
        idle();
        save(a, "lock-warning-" + language);
        View panel = a.findViewById(R.id.lockPanel), cancel = a.findViewById(R.id.lockCancel);
        panel.scrollTo(0, cancel.getBottom() - panel.getHeight() * 3 / 4);
        save(a, "lock-warning-end-" + language);
        a.finish();
    }

    private static String label(MainActivity a, int id) {
        String d = a.findViewById(id).getContentDescription().toString();
        return d.substring(d.indexOf(": ") + 2);
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    private static void save(MainActivity a, String name) throws IOException {
        View root = a.findViewById(android.R.id.content);
        assertTrue(root.getWidth() > 0);
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Path circle = new Path();
        circle.addCircle(root.getWidth() / 2f, root.getHeight() / 2f, root.getWidth() / 2f, Path.Direction.CW);
        canvas.clipPath(circle);
        canvas.drawColor(0xFF000000);
        root.draw(canvas);
        File dir = new File(System.getProperty("screens.dir"));
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
