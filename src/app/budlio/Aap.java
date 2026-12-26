// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
// Contains material from CAPod (https://github.com/d4rken-org/capod, commit 1c2bb949),
// Copyright (C) the CAPod authors, GPL-3.0. Adapted and modified, 2026-12-25. See NOTICE.
package app.budlio;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Apple Accessory Protocol: the few messages this app needs, with no Android dependency.
 *
 * Message layouts are derived from CAPod (https://github.com/d4rken-org/capod, GPL-3.0),
 * DefaultAapDeviceProfile.kt, AapControlId.kt and AapPacket.kt at commit 1c2bb949.
 *
 * Safety: every byte sequence the app can send is built in this file, and every value is checked
 * against its range. There is no "send raw" entry point and no firmware, reset or rename message.
 */
final class Aap {
    static final int PSM = 0x1001;
    static final int OFF = 1, ANC = 2, TRANSPARENCY = 3, ADAPTIVE = 4;

    /** Settings stored by the earbuds. Each model reports only the ones it has. */
    enum Setting {
        /** 1 on, 2 off. */
        SWIPE(0x25, 1, 2), CONVERSATION(0x28, 1, 2), ONE_BUD(0x1B, 1, 2),
        ALLOW_OFF(0x34, 1, 2), CHARGE_LIMIT(0x3B, 1, 2),
        /** 0 default, then two steps: shorter holds, more time between clicks or between swipes. */
        HOLD_TIME(0x18, 0, 2), CLICK_GAP(0x17, 0, 2), SWIPE_GAP(0x23, 0, 2),
        /** 0 automatic, 1 right, 2 left. */
        MICROPHONE(0x01, 0, 2),
        /** 2: one press ends a call and two mute it. 3: the opposite. */
        CALLS(0x24, 2, 3),
        /** Outside sound let in by the adaptive mode: 0 is the least, 100 the most. */
        LEVEL(0x2E, 0, 100),
        /** Volume of the earbuds' own sounds. */
        TONES(0x1F, 15, 100),
        /** Modes a long press goes through, as {@link #modeBit} values. */
        CYCLE(0x1A, 0, 15),
        /** 1 on, 2 off: the earbuds tell the phone when the wearer falls asleep. */
        ASLEEP(0x35, 1, 2);

        final int id, min, max;

        Setting(int id, int min, int max) {
            this.id = id;
            this.min = min;
            this.max = max;
        }

        /** The earbuds need at least two modes to go through. */
        boolean accepts(int value) {
            return value >= min && value <= max && (this != CYCLE || Integer.bitCount(value) >= 2);
        }
    }

    private static final int MSG_BATTERY = 0x04, MSG_EAR = 0x06, MSG_CONTROL = 0x09, MSG_STEM = 0x19,
            MSG_SPEECH = 0x4B, MSG_ASLEEP = 0x57, MSG_EQUALIZER = 0x63;
    private static final int CONTROL_LISTEN_MODE = 0x0D, CONTROL_STEM = 0x39, CONTROL_EAR_DETECTION = 0x0A,
            CALLS_FORMAT = 0x20;

    /** Stem presses as reported by the earbuds. */
    static final int SINGLE = 5, DOUBLE = 6, TRIPLE = 7, HOLD = 8, LEFT = 1;
    /** Bits for {@link #claimPresses}. */
    static final int CLAIM_TAPS = 0b0111, CLAIM_HOLD = 0b1000;

    private Aap() {}

    /** Opening sequence, in order: handshake, two notification filters, feature flags. */
    static byte[][] opening() {
        return new byte[][] {
            bytes(0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            bytes(4, 0, 4, 0, 0x0F, 0, 0xFF, 0xFF, 0xEF, 0xFF),
            allNotices(),
            bytes(4, 0, 4, 0, 0x4D, 0, 0xD7, 0, 0, 0, 0, 0, 0, 0),
        };
    }

    /** Asks the earbuds to report everything, battery and ear detection included. */
    static byte[] allNotices() {
        return bytes(4, 0, 4, 0, 0x0F, 0, 0xFF, 0xFF, 0xFF, 0xFF);
    }

    static byte[] setMode(int mode) {
        if (mode < OFF || mode > ADAPTIVE) throw new IllegalArgumentException("mode " + mode);
        return control(CONTROL_LISTEN_MODE, mode, 0);
    }

    static int modeBit(int mode) {
        return 1 << (mode - 1);
    }

    /** Presses in the mask are reported to the phone instead of being handled by the earbuds. */
    static byte[] claimPresses(int mask) {
        return control(CONTROL_STEM, mask & 0x0F, 0);
    }

    static byte[] set(Setting setting, int value) {
        if (!setting.accepts(value)) throw new IllegalArgumentException(setting + " " + value);
        return setting == Setting.CALLS
                ? control(setting.id, CALLS_FORMAT, value) : control(setting.id, value, 0);
    }

    /** Bands go from 0 to 100 and 50 is neutral. When off, the earbuds use their own tuning. */
    static byte[] setEqualizer(boolean on, int low, int mid, int high) {
        for (int band : new int[] {low, mid, high}) {
            if (band < 0 || band > 100) throw new IllegalArgumentException("band " + band);
        }
        return bytes(4, 0, 4, 0, MSG_EQUALIZER, 0, 5, 0, 1, on ? 2 : 1, low, mid, high);
    }

    private static byte[] control(int id, int first, int second) {
        return bytes(4, 0, 4, 0, MSG_CONTROL, 0, id, first, second, 0, 0);
    }

    /** Last values reported by the earbuds. -1 means never reported. */
    static final class State {
        volatile boolean ready;
        volatile boolean rejected;
        /** Set by the service once the settings, which follow the first answer, have had time to arrive. */
        volatile boolean settled;
        /** A battery message has arrived in this session. */
        volatile boolean batteryHeard;
        volatile int mode = -1, left = -1, right = -1, box = -1, inEar = -1;
        volatile boolean leftCharging, rightCharging, boxCharging;
        /** The case is in reach. It is only while an earbud sits in it. */
        volatile boolean boxHere;
        /** Headphones: one battery and no case that reports a level. */
        volatile boolean single;
        private volatile boolean bothOut, earDetectionOff;
        /** On (1) or off (0), then low, mid and high. Null when never reported. Replaced, never edited. */
        volatile int[] equalizer;
        /** Carried by the last frame, 0 when it carried none. */
        int press, pressSide, speech;
        /** The last frame said that the wearer fell asleep. */
        boolean asleep;
        private final AtomicIntegerArray settings = new AtomicIntegerArray(Setting.values().length);

        State() {
            for (Setting s : Setting.values()) note(s, -1);
        }

        /** True only if both earbuds say they are out of the ear: silence or an unknown place is not enough. */
        boolean surelyNotWorn() {
            return ready && bothOut && !earDetectionOff;
        }

        boolean worn() {
            return inEar > 0 && !earDetectionOff;
        }

        int get(Setting s) {
            return settings.get(s.ordinal());
        }

        void note(Setting s, int value) {
            settings.set(s.ordinal(), value);
        }

        /** Applies one received frame and returns a short description without identifiers. */
        String apply(byte[] f) {
            press = 0;
            speech = 0;
            asleep = false;
            if (f.length < 6) return "short frame";
            // 1 answers the handshake, 4 carries a message.
            int packet = u16(f, 0);
            if (packet == 1) {
                rejected = u16(f, 4) != 0;
                return "connect response status " + u16(f, 4);
            }
            if (packet != 4) return "packet type " + packet;
            int type = u16(f, 4);
            byte[] p = Arrays.copyOfRange(f, 6, f.length);
            // Settings can arrive before the earbuds accept commands; any other message means they do.
            if (type != MSG_CONTROL) ready = true;
            switch (type) {
                case MSG_BATTERY:
                    batteryHeard = true;
                    return battery(p);
                case MSG_EAR:
                    if (p.length < 2) return "ear: short";
                    // 0 in the ear, 1 out, 2 in the case, others unknown.
                    inEar = (p[0] == 0 ? 1 : 0) + (p[1] == 0 ? 1 : 0);
                    bothOut = (p[0] == 1 || p[0] == 2) && (p[1] == 1 || p[1] == 2);
                    return "in ear: " + inEar + " (" + p[0] + ", " + p[1] + ")";
                case MSG_CONTROL: return p.length < 2 ? "control: short" : control(p);
                case MSG_STEM:
                    if (p.length < 2) return "press: short";
                    press = p[0];
                    pressSide = p[1];
                    return "press " + press + " side " + pressSide;
                case MSG_SPEECH:
                    // Payload: 02 00 01 status, or the status alone.
                    if (p.length != 1 && p.length != 4) return "speech: unknown";
                    speech = p[p.length - 1] & 0xFF;
                    return "speech " + speech;
                case MSG_ASLEEP:
                    // The payload is undocumented, so it is logged to learn it.
                    asleep = true;
                    return "asleep " + Arrays.toString(p);
                case MSG_EQUALIZER:
                    // Payload: length (2 bytes), 01, 1 off or 2 on, low, mid, high.
                    if (p.length < 7 || p[3] != 1 && p[3] != 2) return "equalizer: unknown";
                    equalizer = new int[] {p[3] - 1, band(p[4]), band(p[5]), band(p[6])};
                    return "equalizer " + Arrays.toString(equalizer);
                default: return String.format("message 0x%02X", type);
            }
        }

        private String control(byte[] p) {
            int id = p[0] & 0xFF, value = p[1] & 0xFF;
            if (id == CONTROL_LISTEN_MODE && value >= OFF && value <= ADAPTIVE) {
                mode = value;
                return "mode: " + mode;
            }
            if (id == CONTROL_EAR_DETECTION) earDetectionOff = value == 2;
            for (Setting s : Setting.values()) {
                if (s.id != id) continue;
                // This one carries a format byte before the value.
                if (s == Setting.CALLS) {
                    value = p.length > 2 && (value == 0 || value == CALLS_FORMAT) ? p[2] & 0xFF : -1;
                }
                if (s.accepts(value)) note(s, value);
                return s + " = " + value;
            }
            return String.format("control 0x%02X = %d", id, value);
        }

        /** Payload: count, then 5 bytes each: type, ?, percent, charging, ?. */
        private String battery(byte[] p) {
            int count = p.length == 0 ? 0 : p[0] & 0xFF;
            for (int i = 0, o = 1; i < count && o + 5 <= p.length; i++, o += 5) {
                int percent = p[o + 2] & 0xFF, status = p[o + 3] & 0xFF;
                // Above 100 is a placeholder; status 4 is a component that is out of reach.
                boolean here = percent <= 100 && status != 4;
                if (p[o] == 8) boxHere = here;
                if (p[o] == 1) single = true;
                if (!here) continue;
                boolean charging = status == 1 || status == 5;
                switch (p[o]) {
                    case 1: left = right = percent; leftCharging = rightCharging = charging; break;
                    case 2: right = percent; rightCharging = charging; break;
                    case 4: left = percent; leftCharging = charging; break;
                    case 8: box = percent; boxCharging = charging; break;
                    default: break;
                }
            }
            return "battery L" + left + " R" + right + " C" + box;
        }

        private static int band(byte b) {
            return Math.min(b & 0xFF, 100);
        }
    }

    private static int u16(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8;
    }

    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }
}
