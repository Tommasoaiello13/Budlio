// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.app.Notification;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import java.util.Map;

/** Draws the notification, the widget and the panel of the app from the last reported state. */
final class Surfaces {
    static final int LOW_BATTERY = 20;
    /** The modes in the order they are shown and cycled. The arrays below follow it. */
    static final int[] MODES = {Aap.TRANSPARENCY, Aap.ADAPTIVE, Aap.ANC, Aap.OFF};
    private static final int[] BUTTONS = {R.id.transparency, R.id.adaptive, R.id.anc, R.id.off};
    private static final int[] ICON_VIEWS = {R.id.transparency_icon, R.id.adaptive_icon, R.id.anc_icon, R.id.off_icon};
    private static final int[] LABELS = {R.id.transparency_label, R.id.adaptive_label, R.id.anc_label, R.id.off_label};
    private static final int[] ICONS = {R.drawable.ic_transparency, R.drawable.ic_adaptive, R.drawable.ic_anc, R.drawable.ic_off};
    static final int[] NAMES = {R.string.transparency, R.string.adaptive, R.string.anc, R.string.off};
    /** Request codes 1 to 4 belong to the modes. */
    private static final int REQUEST_NEXT = 10;

    private Surfaces() {}

    static void update(Context c) {
        updateWidget(c);
        ModeTile.refresh(c);
    }

    /**
     * One widget for every size: the launcher picks, among the drawings that fit, the one nearest in size.
     * The two 360 wide entries keep the batteries on wide widgets, where the bar would be nearer.
     */
    static void updateWidget(Context c) {
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, ModeWidget.class),
                new RemoteViews(Map.of(
                        new SizeF(40, 40), draw(c, R.layout.widget_dot),
                        new SizeF(110, 40), draw(c, R.layout.widget_pair),
                        new SizeF(260, 40), draw(c, R.layout.widget_modes),
                        new SizeF(330, 40), draw(c, R.layout.widget_bar),
                        new SizeF(110, 140), draw(c, R.layout.widget_square),
                        new SizeF(260, 140), draw(c, R.layout.widget_panel),
                        new SizeF(360, 140), draw(c, R.layout.widget_panel),
                        new SizeF(330, 200), draw(c, R.layout.widget_large),
                        new SizeF(360, 200), draw(c, R.layout.widget_large))));
    }

    static Notification notification(Context c) {
        Aap.State s = PodsService.state;
        return new Notification.Builder(c, PodsService.CHANNEL)
                .setSmallIcon(modeIcon(s))
                .setContentTitle(c.getString(modeName(s)))
                .setContentText(status(c))
                .setContentIntent(openApp(c))
                .setCustomContentView(draw(c, R.layout.compact))
                .setCustomBigContentView(draw(c, R.layout.panel))
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                // The time of the connection, so an update does not count as a recent notification.
                // Android silently discards a notification dated more than 14 days ago.
                .setWhen(PodsService.since)
                .setOngoing(true)
                .build();
    }

    /** Fills any layout: RemoteViews skips the views that a layout does not have. */
    static RemoteViews draw(Context c, int layout) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        Aap.State s = PodsService.state;
        batteries(c, v, s);
        modes(c, v, s, PodsService.wanted);
        // The panel swaps the status line for the batteries.
        v.setTextViewText(R.id.status, status(c));
        v.setViewVisibility(R.id.status, s.ready ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.battery, s.ready ? View.VISIBLE : View.GONE);
        // The closed notification has room for one ring and one button.
        v.setViewVisibility(R.id.closed_controls, s.ready ? View.VISIBLE : View.GONE);
        v.setTextViewText(R.id.closed_title, c.getString(modeName(s)));
        v.setTextViewText(R.id.closed_text, s.ready ? c.getString(R.string.lowest, c.getString(lowerName(s))) : status(c));
        return v;
    }

    private static void batteries(Context c, RemoteViews v, Aap.State s) {
        Palette p = Palette.of(c);
        battery(v, R.id.left_ring, R.id.left_percent, s.left, s.leftCharging, p.accent());
        battery(v, R.id.right_ring, R.id.right_percent, s.right, s.rightCharging, p.right());
        battery(v, R.id.box_ring, R.id.box_percent, box(c, s), boxCharging(s), p.box());
        // Softer when it is the last known level and not the present one.
        if (!s.boxHere) v.setColor(R.id.box_percent, "setTextColor", R.color.text_soft);
        boolean left = leftIsLower(s);
        battery(v, R.id.lower_ring, R.id.lower_percent, left ? s.left : s.right,
                left ? s.leftCharging : s.rightCharging, left ? p.accent() : p.right());
        // Set here because the launcher would resolve the layout strings in its own language, not the app's.
        label(c, v, R.id.left_label, s.single ? R.string.headphones : R.string.left, s.leftCharging);
        v.setViewVisibility(R.id.right_cell, s.single ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.box_cell, s.single ? View.GONE : View.VISIBLE);
        label(c, v, R.id.right_label, R.string.right, s.rightCharging);
        label(c, v, R.id.box_label, R.string.box, boxCharging(s));
        label(c, v, R.id.lower_label, lowerName(s), left ? s.leftCharging : s.rightCharging);
    }

    /** The present level of the case, or the last one it reported, -1 when there is none. */
    private static int box(Context c, Aap.State s) {
        return s.boxHere || s.single ? s.box
                : c.getSharedPreferences(PodsService.PREFS, Context.MODE_PRIVATE).getInt(PodsService.BOX, -1);
    }

    private static boolean boxCharging(Aap.State s) {
        return s.boxHere && s.boxCharging;
    }

    private static void battery(RemoteViews v, int ring, int percent, int value, boolean charging, int color) {
        boolean low = value >= 0 && value <= LOW_BATTERY && !charging;
        v.setProgressBar(ring, 100, Math.max(value, 0), false);
        v.setColorStateList(ring, "setProgressTintList", low ? R.color.low : color);
        v.setColor(percent, "setTextColor", low ? R.color.low : R.color.text);
        v.setTextViewText(percent, value < 0 ? "?" : value + "%");
    }

    private static void label(Context c, RemoteViews v, int view, int name, boolean charging) {
        v.setTextViewText(view, c.getString(name));
        v.setTextViewCompoundDrawablesRelative(view, charging ? Palette.of(c).bolt() : 0, 0, 0, 0);
    }

    private static void modes(Context c, RemoteViews v, Aap.State s, int wanted) {
        Palette p = Palette.of(c);
        for (int i = 0; i < MODES.length; i++) {
            boolean asked = wanted == MODES[i], on = s.ready && s.mode == MODES[i] && (wanted == -1 || asked);
            v.setInt(ICON_VIEWS[i], "setBackgroundResource",
                    on ? p.modeOn() : asked ? R.drawable.mode_pending : R.drawable.mode);
            v.setColor(ICON_VIEWS[i], "setColorFilter", on ? R.color.on_mode : R.color.text);
            v.setTextViewText(LABELS[i], c.getString(NAMES[i]));
            v.setContentDescription(BUTTONS[i], c.getString(NAMES[i]) + (on ? " ✓" : ""));
            v.setOnClickPendingIntent(BUTTONS[i], tap(c, MODES[i], PodsService.intent(c, MODES[i])));
        }
        int shown = index(wanted == -1 ? s.mode : wanted);
        boolean known = s.ready && shown != -1, pending = wanted != -1;
        v.setImageViewResource(R.id.next_icon, known ? ICONS[shown] : R.drawable.ic_buds);
        v.setInt(R.id.next_icon, "setBackgroundResource",
                pending ? R.drawable.mode_pending : known ? p.modeOn() : R.drawable.mode);
        v.setColor(R.id.next_icon, "setColorFilter", known && !pending ? R.color.on_mode : R.color.text);
        // The smallest widget has a tappable frame instead of a button behind its icon.
        v.setImageViewResource(R.id.dot_icon, known ? ICONS[shown] : R.drawable.ic_buds);
        v.setTextViewText(R.id.next_label, c.getString(known ? NAMES[shown] : R.string.connect));
        v.setContentDescription(R.id.next, c.getString(R.string.next_mode));
        v.setOnClickPendingIntent(R.id.next,
                tap(c, REQUEST_NEXT, PodsService.intent(c, -1).putExtra(PodsService.NEXT, true)));
    }

    /** Without the Bluetooth permission the service cannot start: open the app instead. */
    private static PendingIntent tap(Context c, int request, Intent service) {
        return PodsService.allowed(c)
                ? PendingIntent.getForegroundService(c, request, service,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                : openApp(c);
    }

    static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    static String status(Context c) {
        Aap.State s = PodsService.state;
        if (!s.ready) return c.getString(PodsService.running ? R.string.connecting : R.string.disconnected);
        if (s.single) return c.getString(R.string.headphones) + " " + percent(s.left, s.leftCharging);
        return c.getString(R.string.battery, percent(s.left, s.leftCharging),
                percent(s.right, s.rightCharging), percent(box(c, s), boxCharging(s)));
    }

    private static String percent(int v, boolean charging) {
        return v < 0 ? "?" : v + "%" + (charging ? "⚡" : "");
    }

    private static boolean leftIsLower(Aap.State s) {
        return s.right < 0 || s.left >= 0 && s.left <= s.right;
    }

    private static int lowerName(Aap.State s) {
        return s.single ? R.string.headphones : s.left == s.right ? R.string.both : leftIsLower(s) ? R.string.left : R.string.right;
    }

    /** Name of the reported mode, or the app name while it is unknown. */
    static int modeName(Aap.State s) {
        int i = s.ready ? index(s.mode) : -1;
        return i == -1 ? R.string.app_name : NAMES[i];
    }

    static int modeIcon(Aap.State s) {
        int i = s.ready ? index(s.mode) : -1;
        return i == -1 ? R.drawable.ic_logo : ICONS[i];
    }

    private static int index(int mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i] == mode) return i;
        }
        return -1;
    }
}
