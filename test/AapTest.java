// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
// Contains material from CAPod (https://github.com/d4rken-org/capod, commit 1c2bb949),
// Copyright (C) the CAPod authors, GPL-3.0. Adapted and modified, 2026-12-25. See NOTICE.
package app.budlio;

import java.util.HexFormat;

/** Runs on the PC. Frames marked "capture" come from CAPod's AirPods Pro 2 and Pro 3 tests. */
public final class AapTest {
    public static void main(String[] a) {
        batteryAndEars();
        presses();
        speech();
        settings();
        equalizer();
        brokenFrames();
        System.out.println("AapTest OK");
    }

    private static void batteryAndEars() {
        Aap.State s = new Aap.State();
        s.apply(hex("04 00 04 00 09 00 0D 02 00 00 00"));
        check(s.mode == Aap.ANC && !s.ready, "control frame sets mode, not ready");
        s.apply(hex("04 00 04 00 04 00 03 04 01 50 05 01 02 01 4F 05 01 08 01 30 01 01")); // capture
        check(s.ready && s.left == 80 && s.right == 79 && s.box == 48, "battery values");
        check(s.batteryHeard && !new Aap.State().batteryHeard, "battery message noticed");
        check(s.leftCharging && s.rightCharging && s.boxCharging && s.boxHere, "charging flags");
        s.apply(hex("04 00 04 00 04 00 03 02 01 4D 02 01 04 01 50 02 01 08 01 00 04 01")); // capture
        check(s.right == 77 && !s.rightCharging && s.box == 48 && !s.boxHere, "absent case keeps last value");
        Aap.State single = new Aap.State();
        single.apply(hex("04 00 04 00 04 00 01 01 01 3C 02 01"));
        check(single.left == 60 && single.right == 60 && single.single && !s.single, "headphones: one battery, no case");
        s.apply(hex("04 00 04 00 06 00 00 02"));
        check(s.inEar == 1 && s.worn() && !s.surelyNotWorn(), "one bud in ear");
        s.apply(hex("04 00 04 00 06 00 01 02"));
        check(s.inEar == 0 && s.surelyNotWorn(), "one out, one in the case");
        s.apply(hex("04 00 04 00 06 00 01 03"));
        check(!s.surelyNotWorn() && !s.worn(), "an unknown place may be an ear");
        s.apply(hex("04 00 04 00 06 00 01 01"));
        s.apply(hex("04 00 04 00 09 00 0A 02 00 00 00"));
        check(!s.surelyNotWorn(), "nothing is sure without ear detection");
        s.apply(hex("04 00 04 00 09 00 0D 09 00 00 00"));
        check(s.mode == Aap.ANC, "unknown mode ignored");
        sends(Aap.setMode(Aap.TRANSPARENCY), "0400040009000d03000000");
        for (int bad : new int[] {0, 5, -1}) refused(() -> Aap.setMode(bad), "mode " + bad);
        check(Aap.modeBit(Aap.OFF) == 1 && Aap.modeBit(Aap.ANC) == 2 && Aap.modeBit(Aap.TRANSPARENCY) == 4
                && Aap.modeBit(Aap.ADAPTIVE) == 8, "mode bits");
    }

    private static void presses() {
        Aap.State s = new Aap.State();
        s.apply(hex("04 00 04 00 19 00 06 01"));
        check(s.press == Aap.DOUBLE && s.pressSide == Aap.LEFT, "double press on the left");
        s.apply(hex("04 00 04 00 19 00 06"));
        check(s.press == 0, "a press is reported once");
        sends(Aap.claimPresses(Aap.CLAIM_TAPS), "0400040009003907000000");
    }

    private static void speech() {
        Aap.State s = new Aap.State();
        s.apply(hex("04 00 04 00 4B 00 02 00 01 08"));
        check(s.speech == 8, "speech ended");
        s.apply(hex("04 00 04 00 57 00 01"));
        check(s.speech == 0 && s.asleep, "speech reported once, sleep reported");
        s.apply(hex("04 00 04 00 4B 00"));
        check(s.speech == 0 && !s.asleep, "empty speech frame ignored, sleep reported once");
    }

    private static void settings() {
        sends(Aap.set(Aap.Setting.SWIPE, 1), "0400040009002501000000");
        sends(Aap.set(Aap.Setting.CONVERSATION, 2), "0400040009002802000000");
        sends(Aap.set(Aap.Setting.ONE_BUD, 1), "0400040009001b01000000");
        sends(Aap.set(Aap.Setting.ALLOW_OFF, 1), "0400040009003401000000");
        sends(Aap.set(Aap.Setting.CHARGE_LIMIT, 1), "0400040009003b01000000");
        sends(Aap.set(Aap.Setting.HOLD_TIME, 2), "0400040009001802000000");
        sends(Aap.set(Aap.Setting.CLICK_GAP, 1), "0400040009001701000000");
        sends(Aap.set(Aap.Setting.SWIPE_GAP, 0), "0400040009002300000000");
        sends(Aap.set(Aap.Setting.MICROPHONE, 2), "0400040009000102000000");
        sends(Aap.set(Aap.Setting.CALLS, 3), "0400040009002420030000");
        sends(Aap.set(Aap.Setting.LEVEL, 100), "0400040009002e64000000");
        sends(Aap.set(Aap.Setting.TONES, 50), "0400040009001f32000000");
        sends(Aap.set(Aap.Setting.CYCLE, 6), "0400040009001a06000000");

        Aap.State s = new Aap.State();
        for (Aap.Setting each : Aap.Setting.values()) {
            check(s.get(each) == -1, each + " unknown at first");
            refused(() -> Aap.set(each, each.min - 1), each + " below its range");
            refused(() -> Aap.set(each, each.max + 1), each + " above its range");
            s.apply(Aap.set(each, each.max));
            check(s.get(each) == each.max, each + " read back");
        }
        refused(() -> Aap.set(Aap.Setting.CYCLE, 4), "a cycle of one mode");
        check(!s.ready, "settings alone do not make the session ready");
        s.apply(hex("04 00 04 00 09 00 24 00 02 00 00"));
        check(s.get(Aap.Setting.CALLS) == 2, "call controls, other reported format");
        s.apply(hex("04 00 04 00 09 00 25 07 00 00 00"));
        check(s.get(Aap.Setting.SWIPE) == 2, "value out of range ignored");
    }

    private static void equalizer() {
        sends(Aap.setEqualizer(true, 60, 50, 40), "040004006300050001023c3228");
        sends(Aap.setEqualizer(false, 50, 50, 50), "04000400630005000101323232");
        refused(() -> Aap.setEqualizer(true, 101, 50, 50), "band above its range");
        Aap.State s = new Aap.State();
        s.apply(hex("04 00 04 00 63 00 05 00 01 02 3C 32 28"));
        check(java.util.Arrays.equals(s.equalizer, new int[] {1, 60, 50, 40}), "equalizer read");
        s.apply(hex("04 00 04 00 63 00 05 00 01 07 3C 32 28"));
        check(s.equalizer[0] == 1, "unknown equalizer state ignored");
    }

    /** Truncated or foreign frames must not throw. */
    private static void brokenFrames() {
        Aap.State s = new Aap.State();
        for (String frame : new String[] {"", "04 00", "04 00 04 00 04 00", "04 00 04 00 04 00 FF 02 01",
            "04 00 04 00 06 00 00", "04 00 04 00 09 00 0D", "04 00 04 00 09 00 24 20", "04 00 04 00 63 00 05 00 01",
            "04 00 04 00 FF FF FF", "09 00 04 00 01 00"}) {
            s.apply(hex(frame));
        }
        check(s.mode == -1 && s.equalizer == null && !s.rejected, "broken frames change nothing");
        s.apply(hex("01 00 04 00 01 00"));
        check(s.rejected, "non-zero connect status is a rejection");
    }

    private static void sends(byte[] message, String expected) {
        check(HexFormat.of().formatHex(message).equals(expected), "expected " + expected);
    }

    private static void refused(Runnable call, String what) {
        try {
            call.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " must be refused");
    }

    private static byte[] hex(String h) {
        return HexFormat.of().parseHex(h.replace(" ", ""));
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
