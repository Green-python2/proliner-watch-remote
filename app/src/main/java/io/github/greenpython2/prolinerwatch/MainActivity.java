package io.github.greenpython2.prolinerwatch;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import org.w3c.dom.Element;

import java.text.DateFormat;
import java.util.Date;

public class MainActivity extends Activity implements RemoteServer.Listener {
    private static final int RQ_PERMISSIONS = 1;
    private static final int RQ_DISCOVERABLE = 2;
    private static final int DISCOVERABLE_SECONDS = 300;
    private static final String PREF_KNOWN = "prolinerKnown";
    private static final String PREF_OVER_LOCK = "overLock";
    /** Без касаний на кнопках: экономный вид. */
    static final long ECO_MS = 10_000;
    /** На экране подключения и сообщении нужно время прочитать. */
    static final long ECO_READING_MS = 60_000;
    /** Без связи: дальше экран гаснет по системному правилу. */
    static final long NO_LINK_SCREEN_MS = 120_000;
    static final float ECO_BRIGHTNESS = 0.01f;
    private static final int[] KEY_IDS = {R.id.key1, R.id.key2, R.id.key3, R.id.key4};
    private static final int[] REPLY_IDS = {R.id.reply1, R.id.reply2, R.id.reply3};

    private enum Status {NO_BT, NO_PERMISSION, BT_OFF, WAITING, ERROR, CONNECTED}

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable enterEco = () -> setEco(true);
    private final Runnable releaseScreen = () -> keepScreen(false);
    private final Runnable refreshDiag = this::refreshDiagnostics;
    private final BroadcastReceiver bluetoothChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            sync();
        }
    };
    private final RemoteState remote = new RemoteState();
    private final KeyView[] keys = new KeyView[Protocol.KEYS];
    private final Button[] replies = new Button[Protocol.REPLIES];
    private DiagLog log;
    private Haptics haptics;
    private TextView link, connectionState, messageTitle, messageText, diagText;
    private View messagePanel, showMessage, lockPanel;
    private TwoFingerScroll pages;
    private long messageShownAt;
    private BluetoothAdapter adapter;
    private RemoteServer server;
    private RemoteServer.Link connection; // null, когда связи нет
    private RemoteServer.Link pressedOn;  // соединение на момент касания
    private Status status = Status.WAITING;
    private boolean askedDiscoverable, discoverableFailed, visibleNow, known, eco, touching, started;
    private boolean overLock; // пульт виден поверх блокировки
    private boolean userLeft; // ушли сами: циферблат или другое приложение
    private long visibleUntil; // по часам System.currentTimeMillis()
    private long lastBack;
    private int lastCircle;
    private SharedPreferences prefs;
    private Button logToggle, lockToggle;
    private int lastScanMode = -1;
    private String hiddenMessage;
    private String shownMessage;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        setContentView(R.layout.main);
        lockPanel = findViewById(R.id.lockPanel);
        lockToggle = findViewById(R.id.lockToggle);
        lockToggle.setOnClickListener(v -> toggleOverLock());
        findViewById(R.id.lockEnable).setOnClickListener(v -> confirmOverLock());
        findViewById(R.id.lockCancel).setOnClickListener(v -> lockPanel.setVisibility(View.GONE));
        applyOverLock(); // до показа экрана
        known = prefs.getBoolean(PREF_KNOWN, false);
        log = new DiagLog(this, prefs);
        log.setOnChange(() -> {
            handler.removeCallbacks(refreshDiag);
            handler.post(refreshDiag);
        });
        haptics = new Haptics(this);
        link = findViewById(R.id.link);
        messagePanel = findViewById(R.id.messagePanel);
        messageTitle = findViewById(R.id.messageTitle);
        messageText = findViewById(R.id.messageText);
        connectionState = findViewById(R.id.connectionState);
        showMessage = findViewById(R.id.showMessage);
        pages = findViewById(R.id.pages);
        pages.setFirstPage(findViewById(R.id.keys));
        diagText = findViewById(R.id.diagText);
        for (int i = 0; i < keys.length; i++) setupKey(i);
        for (int i = 0; i < replies.length; i++) setupReply(i);
        findViewById(R.id.messageHide).setOnClickListener(v -> hideMessage());
        findViewById(R.id.visible).setOnClickListener(v -> askVisibility());
        findViewById(R.id.reconnect).setOnClickListener(v -> {
            log.add("Reconnect requested");
            stopServer();
            sync();
        });
        showMessage.setOnClickListener(v -> {
            hiddenMessage = null;
            renderMessage();
        });
        findViewById(R.id.diagnostics).setOnClickListener(v -> {
            diagText.setVisibility(diagText.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            refreshDiagnostics();
        });
        logToggle = findViewById(R.id.logToggle);
        logToggle.setOnClickListener(v -> {
            log.setDetailed(!log.isDetailed());
            showLogToggle();
        });
        showLogToggle();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Системные рассылки Bluetooth идут не от system_server, поэтому EXPORTED
            registerReceiver(bluetoothChanges, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(bluetoothChanges, filter);
        }
        if (adapter == null) status = Status.NO_BT;
        else if (!hasPermissions() && !shownOverLock()) requestPermissions(permissions(), RQ_PERMISSIONS);
        render();
        onActive();
    }

    private void showLogToggle() {
        logToggle.setText(log.isDetailed() ? R.string.log_on : R.string.log_off);
    }

    // ---- Работа поверх блокировки ----

    /** Настройка действует, только пока на часах есть PIN или другая блокировка. */
    private void applyOverLock() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        boolean secure = keyguard != null && keyguard.isDeviceSecure();
        boolean chosen = prefs.getBoolean(PREF_OVER_LOCK, false);
        overLock = secure && chosen;
        setShowWhenLocked(overLock);
        lockToggle.setVisibility(secure ? View.VISIBLE : View.GONE);
        lockToggle.setText(chosen ? R.string.over_lock_on : R.string.over_lock_off);
        if (!secure) lockPanel.setVisibility(View.GONE);
    }

    private void toggleOverLock() {
        if (overLock) { // выключить можно всегда и без вопросов
            saveOverLock(false);
        } else if (canEnableOverLock()) {
            lockPanel.scrollTo(0, 0);
            lockPanel.setVisibility(View.VISIBLE);
        }
    }

    private void confirmOverLock() {
        if (!canEnableOverLock()) return; // часы могли заблокироваться, пока открыто предупреждение
        lockPanel.setVisibility(View.GONE);
        saveOverLock(true);
    }

    /** Включает только тот, кто разблокировал часы. */
    private boolean canEnableOverLock() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        if (keyguard != null && !keyguard.isDeviceLocked()) return true;
        Toast.makeText(this, R.string.unlock_first, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void saveOverLock(boolean on) {
        prefs.edit().putBoolean(PREF_OVER_LOCK, on).apply();
        applyOverLock();
    }

    // ---- Экран и батарея ----

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touching = true;
            onActive(); // яркий вид сразу, а само касание идёт дальше как обычно
        }
        boolean handled = super.dispatchTouchEvent(e);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touching = false;
            onActive();
        }
        return handled;
    }

    /** Касание, подключение, обрыв или сообщение: яркий вид и отсчёт заново. */
    private void onActive() {
        setEco(false);
        keepScreen(true);
        handler.removeCallbacks(enterEco);
        handler.removeCallbacks(releaseScreen);
        if (touching) return;
        boolean reading = messagePanel.getVisibility() == View.VISIBLE || !pages.isAtTop();
        handler.postDelayed(enterEco, reading ? ECO_READING_MS : ECO_MS);
        if (status != Status.CONNECTED) handler.postDelayed(releaseScreen, NO_LINK_SCREEN_MS);
    }

    private void keepScreen(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void setEco(boolean on) {
        if (eco == on) return;
        eco = on;
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = on ? ECO_BRIGHTNESS : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(p);
        for (KeyView key : keys) key.setEco(on);
        link.setAlpha(on ? 0.5f : 1f);
    }

    boolean isEco() {
        return eco;
    }

    private void setupKey(int index) {
        keys[index] = findViewById(KEY_IDS[index]);
        boolean hasHold = Protocol.holdCommand(index) != Protocol.NONE;
        keys[index].setup(index, hasHold, new KeyView.Listener() {
            @Override public void onPressStart() {
                pressedOn = connection;
            }

            @Override public void onAction(HoldTracker.Action action) {
                boolean hold = action == HoldTracker.Action.HOLD;
                int command = hold ? Protocol.holdCommand(index) : Protocol.shortCommand(index);
                boolean sent = connection != null && connection == pressedOn
                        && remote.isEnabled(command) && connection.send(Protocol.command(command));
                if (connection == null) {
                    Toast.makeText(MainActivity.this, R.string.no_link_hint, Toast.LENGTH_SHORT).show();
                }
                if (!sent) haptics.error();
                else if (hold) haptics.hold();
                else haptics.press();
            }
        });
    }

    private void setupReply(int index) {
        replies[index] = findViewById(REPLY_IDS[index]);
        replies[index].setOnClickListener(v -> {
            // Сообщение могло появиться или смениться прямо под пальцем; второе касание подряд лишнее
            if (SystemClock.elapsedRealtime() - messageShownAt < 600) return;
            boolean sent = connection != null && remote.messageId != null
                    && connection.send(Protocol.reply(index, remote.messageId));
            if (sent) {
                messageShownAt = SystemClock.elapsedRealtime();
                haptics.press();
            } else {
                haptics.error();
            }
        });
    }

    private void handleBack() {
        if (messagePanel.getVisibility() == View.VISIBLE) {
            hideMessage();
        } else if (lockPanel.getVisibility() == View.VISIBLE) {
            lockPanel.setVisibility(View.GONE);
        } else if (!pages.isAtTop()) {
            pages.scrollToTop();
        } else if (SystemClock.elapsedRealtime() - lastBack < 2500) {
            stopServer(); // не ждать onDestroy
            finish();
        } else {
            lastBack = SystemClock.elapsedRealtime();
            Toast.makeText(this, R.string.exit_hint, Toast.LENGTH_SHORT).show();
        }
    }

    @SuppressLint("GestureBackNavigation") // только для Android 12 и старше, дальше работает колбэк
    @Override
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        sync();
    }

    @Override
    protected void onResume() {
        super.onResume();
        userLeft = false;
        applyOverLock(); // блокировку на часах могли включить или убрать
        sync(); // разрешения могли измениться
        touching = false;
        onActive();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(enterEco);
        handler.removeCallbacks(releaseScreen);
        super.onPause();
    }

    /** Система не вызывает это, когда погас экран или появилась блокировка. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        userLeft = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        log.flush();
        // Ушли на циферблат без связи: ждать незачем. Экран погас или появилась блокировка: ждём дальше.
        // Есть связь: сохраняем, пока система не остановит приложение
        if (isFinishing() || (leftApp() && connection == null && !isChangingConfigurations())) stopServer();
    }

    /** Пульт не на экране, и дело не в погасшем экране и не в блокировке. */
    private boolean leftApp() {
        return isInteractive() && (userLeft || !shownOverLock());
    }

    /** Часы заблокированы, а пульту разрешено быть поверх. При выключенной настройке всегда false. */
    private boolean shownOverLock() {
        if (!overLock) return false;
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked() && keyguard.isKeyguardSecure();
    }

    private boolean isInteractive() {
        PowerManager power = getSystemService(PowerManager.class);
        return power == null || power.isInteractive();
    }

    @Override
    protected void onDestroy() {
        stopServer();
        unregisterReceiver(bluetoothChanges);
        handler.removeCallbacksAndMessages(null);
        log.setOnChange(null);
        log.flush();
        haptics.stopAlarm();
        super.onDestroy();
    }

    // ---- Bluetooth ----

    private static String[] permissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN};
        }
        return new String[0]; // на API 30 разрешения Bluetooth выдаются при установке
    }

    private boolean hasPermissions() {
        for (String p : permissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void askPermissions() {
        boolean canAsk = false;
        for (String p : permissions()) canAsk |= shouldShowRequestPermissionRationale(p);
        if (canAsk) {
            requestPermissions(permissions(), RQ_PERMISSIONS);
            return;
        }
        try { // система больше не покажет запрос: открываем настройки приложения
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            requestPermissions(permissions(), RQ_PERMISSIONS);
        }
    }

    /** Приводит сервер в соответствие с разрешениями и Bluetooth. Вызывается по событиям, не по таймеру. */
    @SuppressLint("MissingPermission") // проверяется в hasPermissions()
    private void sync() {
        if (adapter == null || isFinishing()) return;
        if (!hasPermissions()) {
            stopServer();
            status = Status.NO_PERMISSION;
        } else if (!adapter.isEnabled()) {
            stopServer();
            status = Status.BT_OFF;
        } else {
            int mode = adapter.getScanMode();
            visibleNow = mode == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE;
            if (mode != lastScanMode) log.add("scanMode " + mode);
            lastScanMode = mode;
            if (server == null && started) {
                status = Status.WAITING;
                server = new RemoteServer(adapter, log, this);
                server.start();
            }
            // Сам запрос только для первого знакомства с аппаратом
            if (!known && !askedDiscoverable && !visibleNow && connection == null && started
                    && !shownOverLock()) askVisibility();
        }
        render();
        refreshDiagnostics();
    }

    private void stopServer() {
        if (server != null) server.stop();
        server = null;
        connection = null;
        remote.reset();
        haptics.stopAlarm();
        if (status == Status.CONNECTED) status = Status.WAITING;
    }

    @SuppressLint("MissingPermission") // проверяется в hasPermissions()
    private void askVisibility() {
        if (adapter == null) return;
        if (shownOverLock()) { // системные окна и настройки только после разблокировки
            Toast.makeText(this, R.string.unlock_first, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!hasPermissions()) {
            askPermissions();
            return;
        }
        askedDiscoverable = true;
        try {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_SECONDS), RQ_DISCOVERABLE);
        } catch (ActivityNotFoundException | SecurityException e) {
            log.add("Visibility: " + e.getClass().getSimpleName());
            discoverableFailed = true;
            render();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != RQ_DISCOVERABLE) return;
        log.add("Visibility request result: " + result);
        discoverableFailed = false;
        // При согласии система возвращает число секунд, при отказе 0
        visibleUntil = result > 0 ? System.currentTimeMillis() + result * 1000L : 0;
        render();
    }

    // ---- Экран ----

    private void render() {
        boolean connected = status == Status.CONNECTED;
        for (int i = 0; i < keys.length; i++) {
            int shortCommand = Protocol.shortCommand(i), holdCommand = Protocol.holdCommand(i);
            String label = remote.label(shortCommand);
            if (label.isEmpty()) label = String.valueOf(i + 1);
            boolean canHold = holdCommand != Protocol.NONE && remote.isEnabled(holdCommand);
            String hold = canHold ? remote.label(holdCommand) : "";
            keys[i].setHoldAvailable(canHold);
            keys[i].show(label, hold, connected, remote.isEnabled(shortCommand));
            keys[i].setContentDescription(getString(R.string.key_description, i + 1, label));
        }
        boolean waiting = status == Status.WAITING && visibleNow;
        setText(link, connected ? (remote.messageId == null ? "✓" : "!") : waiting ? "…" : "✕");
        int color = connected ? 0xFF1B8A47 : waiting ? 0xFFB06A00 : 0xFFB3261E;
        if (color != lastCircle) {
            lastCircle = color;
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(color);
            circle.setStroke(Math.round(2 * getResources().getDisplayMetrics().density), 0xFFFFFFFF);
            link.setBackground(circle);
        }
        String stateText = linkText();
        setText(connectionState, stateText);
        link.setContentDescription(stateText);
        showMessage.setVisibility(remote.messageId == null ? View.GONE : View.VISIBLE);
        renderMessage();
    }

    /** Без лишней разметки и перерисовки, если текст прежний. */
    private static void setText(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    private String linkText() {
        switch (status) {
            case NO_BT: return getString(R.string.link_no_bt);
            case NO_PERMISSION: return getString(R.string.link_no_perm);
            case BT_OFF: return getString(R.string.link_bt_off);
            case ERROR: return getString(R.string.link_error);
            case CONNECTED:
                return getString(R.string.link_on);
            default:
                if (visibleNow) {
                    return visibleUntil > System.currentTimeMillis()
                            ? getString(R.string.link_wait_visible, DateFormat.getTimeInstance(DateFormat.SHORT)
                                    .format(new Date(visibleUntil)))
                            : getString(R.string.link_wait_visible_plain);
                }
                if (known && !discoverableFailed) return getString(R.string.link_wait_known);
                return getString(discoverableFailed ? R.string.link_unsupported : R.string.link_wait_hidden);
        }
    }

    private String messageKey() {
        return remote.messageId == null ? null
                : remote.messageId + "\n" + remote.messageTitle + "\n" + remote.messageText;
    }

    private void hideMessage() {
        hiddenMessage = messageKey();
        renderMessage();
    }

    private void renderMessage() {
        String key = messageKey();
        boolean show = key != null && !key.equals(hiddenMessage);
        if (key == null) hiddenMessage = null;
        if (show) {
            if (messagePanel.getVisibility() != View.VISIBLE || !key.equals(shownMessage)) {
                messageShownAt = SystemClock.elapsedRealtime();
                messagePanel.scrollTo(0, 0);
            }
            shownMessage = key;
            messageTitle.setText(remote.messageTitle);
            messageText.setText(remote.messageText);
            for (int i = 0; i < replies.length; i++) {
                replies[i].setText(remote.reply(i));
                replies[i].setVisibility(remote.reply(i).isEmpty() ? View.GONE : View.VISIBLE);
            }
        }
        messagePanel.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void refreshDiagnostics() {
        if (diagText.getVisibility() == View.VISIBLE) {
            diagText.setText(String.format("%s\nscanMode %s\n\n%s", status, lastScanMode, log.text()));
        }
    }

    // ---- События соединения, приходят из фоновых потоков ----

    @Override public void onWaiting() {
        runOnUiThread(() -> {
            if (server == null) return;
            status = Status.WAITING;
            render();
        });
    }

    @Override public void onConnected(RemoteServer.Link newLink) {
        runOnUiThread(() -> {
            if (server == null) return;
            connection = newLink;
            status = Status.CONNECTED;
            if (!known) prefs.edit().putBoolean(PREF_KNOWN, true).apply();
            known = true;
            remote.reset();
            haptics.confirm();
            render();
            if (started) onActive();
        });
    }

    @Override public void onDisconnected(RemoteServer.Link oldLink) {
        runOnUiThread(() -> {
            haptics.stopAlarm();
            if (connection != oldLink) return;
            connection = null;
            status = Status.WAITING;
            remote.reset();
            haptics.error();
            render();
            log.flush();
            if (started) onActive();
            else if (leftApp()) stopServer(); // приложение уже не на экране
        });
    }

    @Override public void onServerError() {
        runOnUiThread(() -> {
            if (server == null) return;
            status = Status.ERROR;
            render();
        });
    }

    @Override public void onSendFailed(RemoteServer.Link failed) {
        runOnUiThread(haptics::error);
    }

    @Override public void onDocument(RemoteServer.Link from, Element root) {
        runOnUiThread(() -> {
            if (connection != from) return;
            if (root.getNodeName().equals("buttons")) {
                String before = messageKey();
                remote.applyButtons(root);
                String after = messageKey();
                boolean fresh = after != null && !after.equals(before);
                if (fresh) haptics.warning();
                render();
                if (fresh && started) onActive();
            } else if (root.getNodeName().equals("sounds")) {
                for (int signal : RemoteState.signals(root)) playSignal(signal);
            }
        });
    }

    private void playSignal(int signal) {
        switch (signal) {
            case RemoteState.WARN: haptics.warning(); break;
            case RemoteState.ERROR_HIGH:
            case RemoteState.ERROR_LOW: haptics.error(); break;
            case RemoteState.CONFIRM_HIGH:
            case RemoteState.CONFIRM_LOW: haptics.confirm(); break;
            case RemoteState.ALARM_ON: haptics.startAlarm(); break;
            case RemoteState.ALARM_OFF: haptics.stopAlarm(); break;
            case RemoteState.BATTERY_ON: haptics.battery(); break;
            default: break; // потоковый режим и выключение батареи: без вибрации
        }
    }
}
