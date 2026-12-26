// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Holds the single control session with the earbuds. It runs only while they are connected
 * or while it tries to connect, never scans, and waits in a blocking read, so an idle session costs no CPU.
 */
public class PodsService extends Service {
    static final String PREFS = "prefs", STEM = "stem", HOLD_LEFT = "hold_left", HOLD_RIGHT = "hold_right",
            CHANNEL = "controls";
    /** Extras of the start intent. SETTING is the position in {@link Aap.Setting}, with its VALUE. */
    static final String MODE = "mode", NEXT = "next", SETTING = "setting", VALUE = "value",
            EQUALIZER = "equalizer", TIMER = "timer", RING = "ring";
    /** Values of RING. Confirmed: the user says that nobody wears the earbuds. */
    static final int RING_IF_SURE = 1, RING_CONFIRMED = 2;
    /** Actions for a long press, in the order of R.array.hold_actions. */
    private static final int VOLUME = 0, ASSISTANT = 1, TALK = 2, NEXT_MODE = 3, NOTHING = 4;
    private static final String LOW_SEEN = "low_seen", BATTERY_CHANNEL = "battery";
    /** The last level of the case in percent, and when it arrived in milliseconds. */
    static final String BOX = "box", BOX_TIME = "box_time";
    /** The last settings reported: one number per {@link Aap.Setting}, then the equalizer if there is one. */
    static final String LAST = "last_settings";
    private static final long BOX_TIME_STEP_MS = 60_000;
    private static final int CHARGED = 30, LOG_LINES = 200, LOG_REPEATS = 8, MAX_WAITING = 64;
    /**
     * {@link Aap#modeBit} values. One tap goes through all modes. A long press goes through noise
     * cancellation and transparency, unless the earbuds report another choice.
     */
    private static final int TAP_CYCLE = 0b1111, HOLD_CYCLE = 0b0110;

    private static final int ALLOW_OFF_MS = 500;
    private static final long[] RETRY_MS = {0, 2_000, 4_000, 8_000, 15_000};
    private static final long OPEN_TIMEOUT_MS = 12_000, STABLE_MS = 60_000, CONFIRM_MS = 3_000, SETTLE_MS = 2_000, ANSWER_MS = 5_000,
            REOPEN_MS = 2_000;
    /** Service advertised by Apple audio accessories. */
    private static final ParcelUuid AAP_UUID = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a");

    /** Process-wide view for the tile, widget and activity. */
    static volatile Aap.State state = new Aap.State();
    static volatile boolean running;
    /** Mode asked for and not yet confirmed by the earbuds, or -1. */
    static volatile int wanted = -1;
    /** Modes that the earbuds did not confirm, as {@link Aap#modeBit} values: cycling skips them. */
    private static volatile int refused;
    /** The phone sees the earbuds, but no attempt to open the control session worked. */
    static volatile boolean linkFailed;
    static Runnable onChange;
    /** The earbuds of the present or last session, null without one. */
    static volatile BluetoothDevice inUse;
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private volatile BluetoothSocket socket;
    private volatile BluetoothProfile a2dp;
    private volatile boolean destroyed;
    private final AudioManager.OnModeChangedListener callListener = m -> claimPresses();
    private Thread worker;
    private volatile int lastStart;
    /** Tasks of received frames that the main thread has not carried out yet. */
    private final AtomicInteger waiting = new AtomicInteger();
    private Sound sound;
    private boolean talking, talkPlaying;
    private int talkMode;
    private boolean refreshQueued;
    private String drawn;
    /** When the service started, in clock time. */
    static long since;

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isPods(BluetoothDevice d) {
        ParcelUuid[] uuids = d == null ? null : d.getUuids();
        return uuids != null && Arrays.asList(uuids).contains(AAP_UUID);
    }

    /** Mode -1 only connects. */
    static Intent intent(Context c, int mode) {
        return new Intent(c, PodsService.class).putExtra(MODE, mode);
    }

    static void connect(Context c) {
        start(c, intent(c, -1));
    }

    static void start(Context c, Intent i) {
        if (!allowed(c)) return;
        try {
            c.startForegroundService(i);
        } catch (IllegalStateException e) {
            log("start refused: " + e.getClass().getSimpleName());
        }
    }

    /** People paste the log in public, so a Bluetooth address inside an Android error is masked. */
    static synchronized void log(String line) {
        String safe = line.replaceAll("(?i)([0-9a-fx]{2}:){5}[0-9a-f]{2}", "(address)");
        LOG.addFirst(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + " " + safe);
        if (LOG.size() > LOG_LINES) LOG.removeLast();
    }

    /** The earbuds repeat their state many times; repeats would push out the lines that matter. */
    private static synchronized void logOnce(String line) {
        if (LOG.stream().limit(LOG_REPEATS).noneMatch(old -> old.endsWith(" " + line))) log(line);
    }

    static synchronized String logText() {
        return String.join("\n", LOG);
    }

    @Override public IBinder onBind(Intent i) {
        return null;
    }

    @Override public void onCreate() {
        since = System.currentTimeMillis();
        createChannel(this);
        sound = new Sound(this, main, this::refresh, this::onlyEarbuds);
        state = new Aap.State();
        wanted = -1;
        refused = 0;
        linkFailed = false;
        running = true;
        getSystemService(AudioManager.class).addOnModeChangedListener(getMainExecutor(), callListener);
    }

    static void createChannel(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(
                new NotificationChannel(CHANNEL, c.getString(R.string.channel), NotificationManager.IMPORTANCE_LOW));
        m.createNotificationChannel(new NotificationChannel(
                BATTERY_CHANNEL, c.getString(R.string.low_battery), NotificationManager.IMPORTANCE_DEFAULT));
    }

    /** Android runs the service even when the user has turned its notification off. */
    static boolean notificationOff(Context c) {
        NotificationManager m = c.getSystemService(NotificationManager.class);
        NotificationChannel controls = m.getNotificationChannel(CHANNEL);
        return !m.areNotificationsEnabled()
                || controls != null && controls.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    /** Redraws the notification, the widget and the tile after a language change. */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        createChannel(this);
        refresh();
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        lastStart = id;
        if (!allowed(this)) {
            // Android closes an app that is started this way and shows no notification, and without the
            // Bluetooth permission it accepts only the short type: show it, then stop.
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (i != null) carryOut(i);
        if (worker == null) {
            if (a2dp == null) bindA2dp();
            startWorker();
        }
        refresh();
        // A background restart by the system may not enter the foreground; the next connection starts us.
        return START_NOT_STICKY;
    }

    private void startWorker() {
        worker = new Thread(this::connectLoop, "aap");
        worker.start();
    }

    private void carryOut(Intent i) {
        if (i.hasExtra(TIMER)) sound.setTimer(i.getIntExtra(TIMER, 0));
        if (i.hasExtra(RING) && Sound.ringing) {
            sound.stopRinging();
            return;
        }
        if (!state.ready) {
            // Asked for before the connection: sent as soon as the earbuds answer.
            if (i.getIntExtra(MODE, -1) != -1) request(i.getIntExtra(MODE, -1));
            return;
        }
        int mode = i.hasExtra(NEXT) ? nextMode(TAP_CYCLE) : i.getIntExtra(MODE, -1);
        if (mode != -1) {
            if (talking) talkMode = mode;
            request(mode);
        } else if (i.hasExtra(SETTING)) {
            Aap.Setting setting = Aap.Setting.values()[i.getIntExtra(SETTING, 0)];
            int value = i.getIntExtra(VALUE, 0);
            allowOff(setting == Aap.Setting.CYCLE && (value & Aap.modeBit(Aap.OFF)) != 0);
            change(setting, value);
        } else if (i.hasExtra(EQUALIZER)) {
            int[] e = i.getIntArrayExtra(EQUALIZER);
            write(Aap.setEqualizer(e[0] == 1, e[1], e[2], e[3]), "equalizer " + Arrays.toString(e));
            state.equalizer = e;
            rememberSettings();
            refresh();
        } else if (i.hasExtra(RING)) {
            boolean sure = state.surelyNotWorn();
            if (sure || i.getIntExtra(RING, 0) == RING_CONFIRMED && !state.worn()) sound.startRinging(sure, state.inEar);
        } else {
            claimPresses();
        }
    }

    /** The earbuds ignore the Off mode until it is allowed, so asking for it also allows it. */
    private void allowOff(boolean asked) {
        if (asked && state.get(Aap.Setting.ALLOW_OFF) == 2) change(Aap.Setting.ALLOW_OFF, 1);
    }

    /** The earbuds store the setting and report it only on connect, so the new value is noted here. */
    private void change(Aap.Setting setting, int value) {
        write(Aap.set(setting, value), setting + " " + value);
        state.note(setting, value);
        rememberSettings();
        // A mode refused before may be accepted now.
        refused = 0;
        int cycle = state.get(Aap.Setting.CYCLE), off = Aap.modeBit(Aap.OFF);
        if (setting == Aap.Setting.ALLOW_OFF && value == 2 && cycle != -1 && (cycle & off) != 0) {
            int rest = cycle & ~off;
            change(Aap.Setting.CYCLE, Integer.bitCount(rest) < 2 ? rest | HOLD_CYCLE : rest);
        }
        refresh();
    }

    @Override public void onDestroy() {
        destroyed = true;
        running = false;
        inUse = null;
        wanted = -1;
        main.removeCallbacksAndMessages(null);
        sound.close();
        getSystemService(AudioManager.class).removeOnModeChangedListener(callListener);
        // Hand the presses back to the earbuds, or they would do nothing without this app.
        if (state.ready) write(Aap.claimPresses(0), "presses released");
        writer.execute(this::closeSocket);
        writer.shutdown();
        if (a2dp != null) {
            getSystemService(BluetoothManager.class).getAdapter().closeProfileProxy(BluetoothProfile.A2DP, a2dp);
        }
        state = new Aap.State();
        showEverywhere();
    }

    private void bindA2dp() {
        getSystemService(BluetoothManager.class).getAdapter().getProfileProxy(this,
                new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int p, BluetoothProfile proxy) {
                        a2dp = proxy;
                    }

                    @Override public void onServiceDisconnected(int p) {
                        a2dp = null;
                    }
                }, BluetoothProfile.A2DP);
    }

    // ---- session -------------------------------------------------------------------------

    private static final int REOPEN_NEVER = 0, REOPEN_ASKED = 1, REOPEN_DONE = 2;
    /** Whether this service closed a session without battery, to open it again. */
    private volatile int reopen = REOPEN_NEVER;

    private void connectLoop() {
        boolean secure = true, found = false, worked = false, protectedWorks = false;
        int seen = lastStart;
        for (int attempt = 0; attempt < RETRY_MS.length && !destroyed; attempt++) {
            seen = lastStart;
            SystemClock.sleep(RETRY_MS[attempt]);
            if (destroyed) return;
            BluetoothDevice pods = connectedPods();
            if (destroyed) return;
            if (pods == null) {
                log("no connected earbuds found");
                continue;
            }
            found = true;
            long began = SystemClock.elapsedRealtime();
            try {
                // Alternate the link security: which one is accepted depends on the phone.
                session(pods, secure);
            } catch (IOException | RuntimeException e) {
                log("session ended: " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
            // Once a protected link has worked there is no reason to accept an unprotected one.
            protectedWorks |= secure && state.ready;
            secure = protectedWorks || !secure;
            closeSocket();
            if (destroyed) return;
            worked |= state.ready;
            state = new Aap.State();
            main.post(() -> {
                // Without the session nobody would notice an earbud being put in.
                sound.stopRinging();
                refresh();
            });
            boolean again = reopen == REOPEN_ASKED;
            if (again) {
                reopen = REOPEN_DONE;
                // The earbuds need a moment before they accept a new connection.
                SystemClock.sleep(REOPEN_MS);
                if (destroyed) return;
            }
            // Only a session that really worked, or one closed on purpose, earns a fresh set of retries.
            if (again || SystemClock.elapsedRealtime() - began > STABLE_MS) {
                attempt = -1;
                secure = true;
            }
        }
        if (destroyed) return;
        linkFailed = found && !worked;
        int served = seen;
        main.post(() -> {
            worker = null;
            if (destroyed) return;
            // A tap that came during the last attempt deserves a new round.
            if (lastStart != served) startWorker();
            else stopSelfResult(lastStart);
        });
    }

    private BluetoothDevice connectedPods() {
        // Android hands over the proxy a moment after the service starts: wait up to two seconds.
        for (int i = 0; i < 20 && a2dp == null && !destroyed; i++) SystemClock.sleep(100);
        BluetoothProfile proxy = a2dp;
        if (proxy == null) return null;
        for (BluetoothDevice d : proxy.getConnectedDevices()) {
            if (isPods(d)) return d;
        }
        return null;
    }

    private boolean onlyEarbuds() {
        BluetoothProfile proxy = a2dp;
        if (proxy == null) return false;
        List<BluetoothDevice> connected = proxy.getConnectedDevices();
        return connected.size() == 1 && isPods(connected.get(0));
    }

    private void session(BluetoothDevice pods, boolean secure) throws IOException {
        inUse = pods;
        Aap.State s = new Aap.State();
        state = s;
        log("connecting");
        BluetoothSocket sock = L2cap.create(pods, Aap.PSM, secure);
        socket = sock;
        // The service may have ended while the socket was being made.
        if (destroyed) {
            close(sock);
            return;
        }
        main.post(this::refresh);
        // Covers both a hanging connect() and earbuds that never answer the handshake.
        Runnable watchdog = () -> {
            if (!s.ready) {
                log("timeout");
                close(sock);
            }
        };
        main.postDelayed(watchdog, OPEN_TIMEOUT_MS);
        try {
            sock.connect();
            log("socket open");
            for (byte[] m : Aap.opening()) sock.getOutputStream().write(m);

            byte[] buffer = new byte[2048];
            int[] earHandled = {s.inEar};
            int n;
            while ((n = sock.getInputStream().read(buffer)) > 0) {
                boolean wasReady = s.ready;
                String received = s.apply(Arrays.copyOf(buffer, n));
                if (s.press != 0 || s.speech != 0) log(received);
                else logOnce(received);
                if (s.rejected) throw new IOException("rejected by the earbuds");
                int mode = wanted;
                boolean begins = !wasReady && s.ready;
                if (begins) claimPresses();
                int press = s.press, side = s.pressSide, speech = s.speech;
                boolean asleep = s.asleep && s.get(Aap.Setting.ASLEEP) == 1;
                if (s.mode == mode) wanted = -1;
                // The state is already up to date: a device that floods the phone only loses its reactions.
                if (waiting.get() >= MAX_WAITING && !begins) continue;
                waiting.incrementAndGet();
                main.post(() -> {
                    waiting.decrementAndGet();
                    if (destroyed) return;
                    if (begins) {
                        // The settings, "allow Off" among them, arrive just after the first answer.
                        main.postDelayed(() -> {
                            if (wanted != -1) request(wanted);
                        }, 500);
                        main.postDelayed(() -> {
                            s.settled = true;
                            refresh();
                            askBattery(s, sock);
                        }, SETTLE_MS);
                        sound.limitVolumeOnce();
                    }
                    if (s.mode != -1) refused &= ~Aap.modeBit(s.mode);
                    sound.checkRinging(s);
                    if (press != 0) onPress(press, side);
                    if (speech != 0) sound.onSpeech(speech);
                    if (asleep) sound.onAsleep();
                    checkBattery(s);
                    // Compared with the last value handled, so a skipped task loses no change.
                    int earBefore = earHandled[0], earNow = s.inEar;
                    if (earBefore != earNow) {
                        earHandled[0] = earNow;
                        refused = 0;
                        sound.onEarChange(earBefore, earNow);
                    }
                    refresh();
                });
            }
            log("closed by the earbuds");
        } finally {
            main.removeCallbacks(watchdog);
        }
    }

    /**
     * Earbuds that have just connected can miss the request for battery and ear messages, and then send
     * neither for the whole session. It is asked again, then the connection is opened again, only once.
     */
    private void askBattery(Aap.State s, BluetoothSocket sock) {
        if (s.batteryHeard || state != s) return;
        write(Aap.allNotices(), "battery asked again");
        main.postDelayed(() -> {
            if (s.batteryHeard || state != s || reopen != REOPEN_NEVER || Sound.ringing) return;
            log("no battery, connecting again");
            reopen = REOPEN_ASKED;
            write(Aap.claimPresses(0), "presses released");
            // This session's own socket: a newer one must stay open.
            writer.execute(() -> close(sock));
        }, ANSWER_MS);
    }

    private void request(int mode) {
        // The earbuds have not reported their mode, so there is none to go on from.
        if (mode == -1) return;
        wanted = mode;
        if (state.ready) {
            if (mode == Aap.OFF && state.get(Aap.Setting.ALLOW_OFF) == 2) {
                // The earbuds need a moment between the permission for Off and Off itself.
                allowOff(true);
                main.postDelayed(() -> {
                    if (wanted == mode && state.ready) send(mode);
                }, ALLOW_OFF_MS);
            } else {
                send(mode);
            }
        }
        refresh();
        // The screen shows only the mode reported by the earbuds. Without a report the request is dropped.
        main.postDelayed(() -> {
            if (wanted == mode && state.ready) {
                wanted = -1;
                refused |= Aap.modeBit(mode);
                log("mode " + mode + " not confirmed");
                refresh();
            }
        }, CONFIRM_MS);
    }

    /** The mode after the current one, among those in the mask. */
    static int nextMode(int mask) {
        int now = wanted != -1 ? wanted : state.mode, count = Surfaces.MODES.length, at = count - 1;
        for (int i = 0; i < count; i++) {
            if (Surfaces.MODES[i] == now) at = i;
        }
        for (int i = 1; i < count; i++) {
            int next = Surfaces.MODES[(at + i) % count];
            if ((mask & ~refused & Aap.modeBit(next)) != 0) return next;
        }
        return now;
    }

    private void send(int mode) {
        write(Aap.setMode(mode), "mode " + mode);
    }

    private void write(byte[] message, String what) {
        BluetoothSocket sock = socket;
        if (sock == null || writer.isShutdown()) return;
        writer.execute(() -> {
            try {
                sock.getOutputStream().write(message);
                log("sent " + what);
            } catch (IOException e) {
                log("write failed: " + e.getMessage());
            }
        });
    }

    private void closeSocket() {
        BluetoothSocket sock = socket;
        socket = null;
        if (sock != null) close(sock);
    }

    private static void close(BluetoothSocket sock) {
        try {
            sock.close();
        } catch (IOException ignored) {
            // Already closed.
        }
    }

    // ---- stem presses --------------------------------------------------------------------

    /** During a ring or a call the earbuds keep their own behaviour, so answering still works. */
    private void claimPresses() {
        if (!state.ready) return;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        int mask = 0;
        if (getSystemService(AudioManager.class).getMode() == AudioManager.MODE_NORMAL) {
            if (prefs.getBoolean(STEM, true)) mask |= Aap.CLAIM_TAPS;
            // Changing mode is what the earbuds already do on their own.
            if (holdAction(prefs, true) != NEXT_MODE || holdAction(prefs, false) != NEXT_MODE) mask |= Aap.CLAIM_HOLD;
        }
        write(Aap.claimPresses(mask), "presses " + mask);
    }

    private void onPress(int press, int side) {
        if (press == Aap.HOLD) onHold(side);
        else sound.press(press);
    }

    static int holdAction(SharedPreferences prefs, boolean left) {
        int action = prefs.getInt(left ? HOLD_LEFT : HOLD_RIGHT, left ? TALK : ASSISTANT);
        return action < VOLUME || action > NOTHING ? NEXT_MODE : action;
    }

    private void onHold(int side) {
        switch (holdAction(getSharedPreferences(PREFS, MODE_PRIVATE), side == Aap.LEFT)) {
            case VOLUME: sound.step(side); break;
            case ASSISTANT: sound.openAssistant(); break;
            case TALK: talk(); break;
            case NOTHING: break;
            default:
                int cycle = state.get(Aap.Setting.CYCLE);
                request(nextMode(cycle == -1 ? HOLD_CYCLE : cycle));
                break;
        }
    }

    /** First hold: pause and transparency. Second hold: back to what it was. */
    private void talk() {
        talking = !talking;
        log("talk " + talking);
        if (talking) {
            // Putting an earbud back in must not restart the music in the middle of the talk.
            sound.forgetPause();
            talkMode = state.mode;
            talkPlaying = sound.isPlaying();
            if (talkPlaying) sound.setPlaying(false);
            request(Aap.TRANSPARENCY);
        } else {
            if (talkMode != -1) request(talkMode);
            if (talkPlaying && !sound.isPlaying()) sound.setPlaying(true);
        }
    }

    /** The entry chosen for a preference that stores a position in the list. */
    static int pick(SharedPreferences prefs, String key, int[] values) {
        return values[Math.max(0, Math.min(prefs.getInt(key, 0), values.length - 1))];
    }

    // ---- notification, widget and tile ---------------------------------------------------

    /** The case reports its level only for the few seconds in which an earbud is put back or taken out. */
    private void rememberBox(Aap.State s, SharedPreferences prefs) {
        long now = System.currentTimeMillis();
        if (!s.boxHere || s.box == prefs.getInt(BOX, -1)
                && Math.abs(now - prefs.getLong(BOX_TIME, 0)) < BOX_TIME_STEP_MS) return;
        prefs.edit().putInt(BOX, s.box).putLong(BOX_TIME, now).apply();
    }

    /** Kept on the phone, so the screen can show the settings while the earbuds are away. */
    private void rememberSettings() {
        Aap.State s = state;
        StringBuilder all = new StringBuilder();
        boolean any = false;
        for (Aap.Setting each : Aap.Setting.values()) {
            all.append(s.get(each)).append(' ');
            any |= s.get(each) != -1;
        }
        int[] e = s.equalizer;
        if (e != null) for (int v : e) all.append(v).append(' ');
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String now = all.toString();
        if (s.settled && any && !now.equals(prefs.getString(LAST, null))) prefs.edit().putString(LAST, now).apply();
    }

    /** The settings of the last session, in a state that is not ready. Null before the first session. */
    static Aap.State lastSettings(SharedPreferences prefs) {
        String saved = prefs.getString(LAST, null);
        if (saved == null) return null;
        String[] v = saved.trim().split(" ");
        Aap.Setting[] all = Aap.Setting.values();
        // Another version of the app may know other settings.
        if (v.length != all.length && v.length != all.length + 4) return null;
        Aap.State s = new Aap.State();
        for (Aap.Setting each : all) s.note(each, Integer.parseInt(v[each.ordinal()]));
        if (v.length > all.length) {
            s.equalizer = new int[4];
            for (int i = 0; i < 4; i++) s.equalizer[i] = Integer.parseInt(v[all.length + i]);
        }
        return s;
    }

    /** One notice per part, and again only after it has been charged. */
    private void checkBattery(Aap.State s) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        rememberBox(s, prefs);
        int seen = prefs.getInt(LOW_SEEN, 0), after = seen;
        int[] values = {s.left, s.right, s.box}, names = {s.single ? R.string.headphones : R.string.left, R.string.right, R.string.box};
        boolean[] charging = {s.leftCharging, s.rightCharging, s.boxCharging};
        StringBuilder low = new StringBuilder();
        for (int n = 0; n < values.length; n++) {
            if (values[n] < 0 || s.single && n == 1) continue;
            if (charging[n] || values[n] > CHARGED) {
                after &= ~(1 << n);
            } else if (values[n] <= Surfaces.LOW_BATTERY) {
                after |= 1 << n;
                if (low.length() > 0) low.append("   ");
                low.append(getString(names[n])).append(' ').append(values[n]).append('%');
            }
        }
        if (after == seen) return;
        prefs.edit().putInt(LOW_SEEN, after).apply();
        if ((after & ~seen) == 0) return;
        getSystemService(NotificationManager.class).notify(2, new Notification.Builder(this, BATTERY_CHANNEL)
                .setSmallIcon(R.drawable.ic_logo)
                .setContentTitle(getString(R.string.low_battery))
                .setContentText(low)
                .setContentIntent(Surfaces.openApp(this))
                .setAutoCancel(true)
                .build());
    }

    /**
     * The earbuds send a burst of frames on connect and Android drops notification updates that
     * come too fast, so bursts are merged and the final state is always the one drawn.
     */
    private void refresh() {
        if (destroyed || refreshQueued) return;
        refreshQueued = true;
        main.postDelayed(this::draw, 200);
    }

    private void draw() {
        refreshQueued = false;
        if (destroyed) return;
        rememberSettings();
        String now = state.ready + "/" + state.mode + "/" + wanted + "/" + Surfaces.status(this)
                + "/" + Palette.of(this).style();
        if (now.equals(drawn)) {
            if (onChange != null) onChange.run();
            return;
        }
        drawn = now;
        getSystemService(NotificationManager.class).notify(1, notification());
        showEverywhere();
    }

    private void showEverywhere() {
        Surfaces.update(this);
        if (onChange != null) onChange.run();
    }

    private Notification notification() {
        return Surfaces.notification(this);
    }
}
