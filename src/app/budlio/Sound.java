// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
// Contains material from CAPod (https://github.com/d4rken-org/capod, commit 1c2bb949),
// Copyright (C) the CAPod authors, GPL-3.0. Adapted and modified, 2026-12-25. See NOTICE.
package app.budlio;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRouting;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import java.util.function.BooleanSupplier;

/** Everything the app does to the phone's playback and volume. Used from the main thread only. */
final class Sound {
    static final String DUCK = "duck", VOLUME_LIMIT = "volume_limit", AUTOPAUSE = "autopause";
    /** Percent of the maximum volume and minutes, in the order of their arrays. The first is off. */
    static final int[] VOLUME_LIMITS = {0, 30, 50, 70}, SLEEP_MINUTES = {0, 5, 15, 30, 60};
    /** Percent taken off the volume while the wearer talks. 0 leaves the amount to Android. */
    private static final int[] DUCK_PERCENTS = {0, 30, 50, 70, 90};
    private static final String VOLUME_FROM = "duck_from", VOLUME_TO = "duck_to";
    private static final long RESUME_MS = 600_000, HOLD_REPEAT_MS = 3_500, COMMAND_SETTLE_MS = 1_500,
            SPEECH_END_MS = 1_000, SPEECH_MAX_MS = 60_000, ASLEEP_AGAIN_MS = 300_000,
            VOLUME_SETTLE_MS = 500;
    private static final int RING_RATE = 44_100, RING_SECONDS = 30;
    /** Percent of the maximum volume: lower if the earbuds did not confirm that nobody wears them. */
    private static final int RING_SURE = 100, RING_UNSURE = 70;
    /** The first beeps are soft, so an earbud worn against all signs can be taken out. */
    private static final float RING_SOFT = 0.1f;
    private static final long RING_SOFT_MS = 3_000, RING_PAUSE_MS = 3_000;

    /** When the timer pauses the music, in elapsedRealtime, or 0. */
    static volatile long sleepAt;
    static volatile boolean ringing;
    /** Why the last ringing did not start, as a text of the app, or 0. */
    static volatile int ringRefusal;

    private final SharedPreferences prefs;
    private final AudioManager audio;
    private final Handler main;
    private final Runnable refresh;
    private final BooleanSupplier onlyEarbuds;
    private final Runnable speechEnd = this::endDuck, sleepEnd = this::sleepNow, ringEnd = this::stopRinging,
            ringLouder = this::ringLouder;

    private long pausedAt, heldAt, asleepAt = -ASLEEP_AGAIN_MS, commandAt = -COMMAND_SETTLE_MS;
    private int heldSide, holdStep;
    private boolean commandPlay, volumeLimited, conversing, speechEnding, volumeChanged;
    private AudioFocusRequest duck;
    private AudioTrack ring;
    private boolean ringSure, ringChangedVolume, restoreWaits;
    private int ringWorn;
    private Runnable ringStart;

    /** onlyEarbuds tells whether the earbuds are the only Bluetooth audio device connected. */
    Sound(Context context, Handler main, Runnable refresh, BooleanSupplier onlyEarbuds) {
        this.main = main;
        this.refresh = refresh;
        this.onlyEarbuds = onlyEarbuds;
        prefs = context.getSharedPreferences(PodsService.PREFS, Context.MODE_PRIVATE);
        audio = context.getSystemService(AudioManager.class);
    }

    void close() {
        sleepAt = 0;
        endDuck();
        stopRinging();
    }

    // ---- play, pause and tracks ----------------------------------------------------------

    void press(int press) {
        switch (press) {
            case Aap.SINGLE: setPlaying(!isPlaying()); break;
            case Aap.DOUBLE: key(KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case Aap.TRIPLE: key(KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            default: break;
        }
    }

    /** isMusicActive() can lag just after a command, so within that time the command is trusted. */
    boolean isPlaying() {
        return SystemClock.elapsedRealtime() - commandAt < COMMAND_SETTLE_MS ? commandPlay : audio.isMusicActive();
    }

    /** An explicit play or pause: with the combined PLAY_PAUSE key, players wait for a second press. */
    void setPlaying(boolean play) {
        commandAt = SystemClock.elapsedRealtime();
        commandPlay = play;
        // Only a pause made by the ear detection may resume on its own.
        pausedAt = 0;
        key(play ? KeyEvent.KEYCODE_MEDIA_PLAY : KeyEvent.KEYCODE_MEDIA_PAUSE);
        logEffect(play, commandAt);
    }

    /** Logs how long the phone took to carry out the command, to tell its delay from the earbuds' one. */
    private void logEffect(boolean play, long since) {
        long ms = SystemClock.elapsedRealtime() - since;
        if (audio.isMusicActive() == play) {
            PodsService.log((play ? "play" : "pause") + " done in " + ms + " ms");
        } else if (ms < 2_000) {
            main.postDelayed(() -> logEffect(play, since), 50);
            return;
        } else {
            PodsService.log((play ? "play" : "pause") + " had no effect");
        }
        refresh.run();
    }

    /** After this, putting an earbud back in does not restart the music. */
    void forgetPause() {
        pausedAt = 0;
    }

    private void key(int code) {
        long t = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }

    /**
     * A long press of the headset button makes Android itself open voice input, so this app needs
     * no permission to open windows from the background (AOSP MediaSessionService.startVoiceInput).
     */
    void openAssistant() {
        long t = SystemClock.uptimeMillis();
        int code = KeyEvent.KEYCODE_HEADSETHOOK;
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 1, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_LONG_PRESS));
        audio.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        PodsService.log("assistant asked");
    }

    void onEarChange(int before, int now) {
        if (before < 0 || !prefs.getBoolean(AUTOPAUSE, true)) return;
        long t = SystemClock.elapsedRealtime();
        if (now < before && audio.isMusicActive()) {
            setPlaying(false);
            pausedAt = t;
        } else if (now > before && pausedAt != 0) {
            // Never restart music the user forgot about long ago.
            if (t - pausedAt < RESUME_MS && !isPlaying()) setPlaying(true);
            pausedAt = 0;
        }
    }

    /** The earbuds may repeat the message, and music restarted by hand must not be paused again at once. */
    void onAsleep() {
        long t = SystemClock.elapsedRealtime();
        if (t - asleepAt < ASLEEP_AGAIN_MS || !audio.isMusicActive()) return;
        asleepAt = t;
        setPlaying(false);
    }

    void setTimer(int minutes) {
        main.removeCallbacks(sleepEnd);
        sleepAt = minutes == 0 ? 0 : SystemClock.elapsedRealtime() + minutes * 60_000L;
        if (minutes != 0) main.postDelayed(sleepEnd, minutes * 60_000L);
        PodsService.log("sleep timer " + minutes);
        refresh.run();
    }

    private void sleepNow() {
        // The handler stops while the phone sleeps, and music keeps the phone awake. So a call that comes
        // more than a minute late means that nothing was playing.
        boolean late = SystemClock.elapsedRealtime() - sleepAt > 60_000;
        sleepAt = 0;
        pausedAt = 0;
        if (!late && audio.isMusicActive()) setPlaying(false);
        PodsService.log("sleep timer ended");
        refresh.run();
    }

    // ---- volume --------------------------------------------------------------------------

    /**
     * Android 17 silently ignores volume changes from a background app. An app that targets API 36
     * only needs a running foreground service; one that targets API 37 also needs that service to
     * have been started by the user, which is not the case when the earbuds connect on their own.
     * See TARGET_SDK in build.py and developer.android.com/about/versions/17/changes/bg-audio
     */
    void step(int side) {
        // The earbuds report that a hold began but not when it ends, so a continuous change could not
        // be stopped. Holding again on the same side soon after moves by 1, then 2, then 3 steps.
        long t = SystemClock.elapsedRealtime();
        holdStep = side == heldSide && t - heldAt < HOLD_REPEAT_MS ? Math.min(holdStep + 1, 3) : 1;
        heldAt = t;
        heldSide = side;
        int before = volume();
        for (int n = 0; n < holdStep; n++) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    side == Aap.LEFT ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI);
        }
        // The change is applied asynchronously and never reports a refusal, so read it back.
        main.postDelayed(() -> PodsService.log("volume " + before + " to " + volume()), VOLUME_SETTLE_MS);
    }

    private int volume() {
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC);
    }

    /**
     * The volume to return to is stored until it is read back, so it is not lost if this app dies or
     * Android refuses the change in the meantime.
     */
    private void changeForNow(int to) {
        int from = volume();
        // Still waiting for an earlier return: that is the volume the user chose.
        if (from == prefs.getInt(VOLUME_TO, -1)) from = prefs.getInt(VOLUME_FROM, from);
        prefs.edit().putInt(VOLUME_FROM, from).putInt(VOLUME_TO, to).apply();
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0);
        volumeChanged = true;
        PodsService.log("volume " + from + " to " + to + " for now");
    }

    /**
     * Goes back to the stored volume, but never above cap, and tells whether it had to. A volume changed
     * by hand in the meantime is kept, unless it is still louder than before the ringing. The last try
     * lets the stored volume go.
     */
    private boolean restoreVolume(boolean lastTry, int cap) {
        volumeChanged = false;
        int from = prefs.getInt(VOLUME_FROM, -1), to = prefs.getInt(VOLUME_TO, -1);
        // Each output has its own volume: this must not change the loudspeaker or another headset.
        // The stored value then waits until the earbuds are the output again.
        restoreWaits = from != -1
                && (!onBluetooth() || (ringChangedVolume || to > from) && !onlyEarbuds.getAsBoolean());
        if (from == -1 || restoreWaits) return false;
        int now = volume(), back = Math.min(from, cap);
        // The old volume may still be read while the change is on its way, so that one is undone too.
        boolean change = now == to || now == from || to > from && now > from;
        if (change) {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, back, 0);
            PodsService.log("volume restored " + now + " to " + back);
        } else if (lastTry && now != from) {
            PodsService.log("volume kept at " + now);
        }
        if (lastTry) main.postDelayed(this::forgetOldVolume, VOLUME_SETTLE_MS);
        return change;
    }

    /** If the change was refused or the earbuds are gone, the stored volume waits for the next connection. */
    private void forgetOldVolume() {
        if (volumeChanged || restoreWaits || !onBluetooth() || volume() == prefs.getInt(VOLUME_TO, -1)) return;
        prefs.edit().remove(VOLUME_FROM).remove(VOLUME_TO).apply();
    }

    private boolean onBluetooth() {
        for (AudioDeviceInfo d : audio.getAudioDevicesForAttributes(attributes(AudioAttributes.USAGE_MEDIA))) {
            if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
        }
        return false;
    }

    private static AudioAttributes attributes(int usage) {
        return new AudioAttributes.Builder().setUsage(usage).build();
    }

    /** Once per connection, so a louder volume chosen later is respected. */
    void limitVolumeOnce() {
        if (volumeLimited) return;
        volumeLimited = true;
        limitVolume(false);
        // The phone may load the volume saved for the earbuds a moment after they connect.
        main.postDelayed(() -> limitVolume(true), 1_500);
    }

    private void limitVolume(boolean lastTry) {
        if (volumeChanged) return;
        int percent = PodsService.pick(prefs, VOLUME_LIMIT, VOLUME_LIMITS);
        int limit = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * percent / 100, now = volume();
        // A restore is carried out a moment later: the volume read now would still be the old one.
        if (restoreVolume(lastTry, percent == 0 ? Integer.MAX_VALUE : limit)) return;
        if (percent == 0 || now <= limit) return;
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, limit, 0);
        PodsService.log("volume limited, " + now + " to " + limit);
    }

    // ---- lower music while the wearer talks ----------------------------------------------

    /** Status meanings come from CAPod, ConversationAwarenessEvent.kt. */
    void onSpeech(int status) {
        switch (status) {
            case 1: case 2:
                conversing = true;
                startDuck();
                break;
            case 5:
                // Speech resumed after a pause: the music may already be back up.
                if (conversing) startDuck();
                break;
            case 6: case 8: case 9:
                conversing = false;
                endDuck();
                break;
            default:
                // A pause. Several of these follow each other, so only the first starts the wait.
                if (!speechEnding) waitForSpeechEnd(SPEECH_END_MS);
                speechEnding = true;
                break;
        }
    }

    private void startDuck() {
        speechEnding = false;
        if (duck == null && !volumeChanged && !ringing && audio.isMusicActive()) {
            int cut = PodsService.pick(prefs, DUCK, DUCK_PERCENTS), now = volume();
            int low = Math.max(1, Math.round(now * (100 - cut) / 100f));
            if (cut == 0) duck = lowerByFocus();
            else if (low < now) {
                ringChangedVolume = false;
                changeForNow(low);
            }
        }
        waitForSpeechEnd(SPEECH_MAX_MS);
    }

    /** Holding audio focus makes Android turn the player down by its own amount and restore it. */
    private AudioFocusRequest lowerByFocus() {
        AudioFocusRequest r = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE))
                .build();
        boolean granted = audio.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        PodsService.log("lower music " + granted);
        return granted ? r : null;
    }

    private void waitForSpeechEnd(long ms) {
        main.removeCallbacks(speechEnd);
        if (duck != null || volumeChanged) main.postDelayed(speechEnd, ms);
    }

    private void endDuck() {
        main.removeCallbacks(speechEnd);
        if (volumeChanged && ring == null) restoreVolume(true, Integer.MAX_VALUE);
        if (duck == null) return;
        audio.abandonAudioFocusRequest(duck);
        duck = null;
        PodsService.log("music restored");
    }

    // ---- find the earbuds ----------------------------------------------------------------

    /** Loud beeps. Sure means that both earbuds say they are not worn; otherwise the user confirmed it. */
    void startRinging(boolean sure, int worn) {
        if (ringing) return;
        ringRefusal = 0;
        ringSure = sure;
        ringWorn = Math.max(0, worn);
        if (!routeAllowed()) return;
        endDuck();
        ringing = true;
        if (audio.isMusicActive()) setPlaying(false);
        long since = SystemClock.elapsedRealtime();
        // Raising the volume before the player has paused would make its music loud.
        ringStart = () -> {
            if (!audio.isMusicActive()) {
                ringNow();
            } else if (SystemClock.elapsedRealtime() - since < RING_PAUSE_MS) {
                main.postDelayed(ringStart, 100);
            } else {
                refuseRinging(R.string.find_music, "the music did not pause");
            }
        };
        ringStart.run();
        refresh.run();
    }

    /** With a second headset connected, the beeps could end up in the ears of whoever wears it. */
    private boolean routeAllowed() {
        if (!onBluetooth()) {
            refuseRinging(R.string.find_route, "the sound does not go to the earbuds");
        } else if (!onlyEarbuds.getAsBoolean()) {
            refuseRinging(R.string.find_other, "another audio device");
        } else {
            return true;
        }
        return false;
    }

    private void ringNow() {
        if (!routeAllowed()) return;
        // Ready before the volume goes up, so a failure cannot leave it loud.
        AudioTrack track = ringTrack();
        if (track == null) {
            refuseRinging(R.string.find_failed, "no audio track");
            return;
        }
        int loud = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * (ringSure ? RING_SURE : RING_UNSURE) / 100;
        if (volume() != loud) {
            ringChangedVolume = true;
            changeForNow(loud);
        }
        ring = track;
        track.addOnRoutingChangedListener((AudioRouting.OnRoutingChangedListener) r -> {
            if (ring == track) routeAllowed();
        }, main);
        track.play();
        main.postDelayed(ringLouder, RING_SOFT_MS);
        main.postDelayed(ringEnd, RING_SECONDS * 1_000L);
        PodsService.log("ringing, sure " + ringSure);
        refresh.run();
    }

    /** Also ends a ringing that has already started. */
    private void refuseRinging(int text, String reason) {
        ringRefusal = text;
        PodsService.log("not ringing: " + reason);
        stopRinging();
        refresh.run();
    }

    /** Stops as soon as an earbud is worn, or when it is no longer sure that none is. */
    void checkRinging(Aap.State s) {
        // The count is compared too, because worn() is always false with ear detection turned off.
        if (ringing && (s.worn() || s.inEar > ringWorn || ringSure && !s.surelyNotWorn())) stopRinging();
        if (restoreWaits && !ringing && !volumeChanged) restoreVolume(true, Integer.MAX_VALUE);
    }

    private void ringLouder() {
        if (ring != null && routeAllowed()) ring.setVolume(1);
    }

    private AudioTrack ringTrack() {
        short[] second = beeps();
        try {
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(attributes(AudioAttributes.USAGE_MEDIA))
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RING_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(second.length * 2)
                    .build();
            boolean ready = track.write(second, 0, second.length) == second.length
                    && track.setLoopPoints(0, second.length, RING_SECONDS - 1) == AudioTrack.SUCCESS
                    && track.setVolume(RING_SOFT) == AudioTrack.SUCCESS;
            if (ready) return track;
            track.release();
        } catch (UnsupportedOperationException e) {
            // Reported by the caller, like a track that is not ready.
        }
        return null;
    }

    void stopRinging() {
        main.removeCallbacks(ringEnd);
        main.removeCallbacks(ringLouder);
        if (ringStart != null) main.removeCallbacks(ringStart);
        if (!ringing) return;
        ringing = false;
        if (ring == null) {
            refresh.run();
            return;
        }
        ring.release();
        ring = null;
        if (volumeChanged) restoreVolume(true, Integer.MAX_VALUE);
        PodsService.log("ringing stopped");
        refresh.run();
    }

    /**
     * One second: three short beeps, faded at both ends to avoid clicks, then silence. Each one rises
     * from 2 to 4 kHz, so it is heard whatever pitch a tiny speaker lying on a table plays best.
     */
    private static short[] beeps() {
        short[] pcm = new short[RING_RATE];
        int beep = RING_RATE * 12 / 100, gap = RING_RATE * 6 / 100, fade = RING_RATE / 200;
        for (int n = 0; n < 3; n++) {
            double phase = 0;
            for (int i = 0; i < beep; i++) {
                phase += 2 * Math.PI * (2_000 + 2_000.0 * i / beep) / RING_RATE;
                double level = Math.min(1, Math.min(i, beep - i) / (double) fade);
                pcm[n * (beep + gap) + i] = (short) (level * 30_000 * Math.sin(phase));
            }
        }
        return pcm;
    }
}
