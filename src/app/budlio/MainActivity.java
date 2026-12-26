// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.LocaleManager;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.RemoteViews;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import app.budlio.Aap.Setting;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** The only screen: a home and its pages. A setting that the earbuds do not report is hidden.
 * While they are away the last values stay visible and cannot be changed. */
public class MainActivity extends Activity {
    /** An on or off setting of the earbuds. */
    private record Toggle(Setting setting, int row, int view) {}

    /** A page of settings and the row of the home that opens it. */
    private record Page(int row, int view, int title) {}

    /** A setting of the earbuds picked from a list: values follows the order of names. Hints may be 0. */
    private record Choice(Setting setting, int row, int value, int title, int names, int hints, int... values) {
        int index(int reported) {
            int best = 0;
            for (int i = 1; i < values.length; i++) {
                if (Math.abs(values[i] - reported) < Math.abs(values[best] - reported)) best = i;
            }
            return best;
        }
    }

    private static final Toggle[] TOGGLES = {
        new Toggle(Setting.SWIPE, R.id.swipe_row, R.id.swipe),
        new Toggle(Setting.CONVERSATION, R.id.conversation_row, R.id.conversation),
        new Toggle(Setting.ONE_BUD, R.id.one_bud_row, R.id.one_bud),
        new Toggle(Setting.ALLOW_OFF, R.id.allow_off_row, R.id.allow_off),
        new Toggle(Setting.CHARGE_LIMIT, R.id.charge_limit_row, R.id.charge_limit),
        new Toggle(Setting.ASLEEP, R.id.asleep_row, R.id.asleep),
    };
    private static final Choice[] CHOICES = {
        new Choice(Setting.HOLD_TIME, R.id.hold_time_row, R.id.hold_time_value, R.string.hold_time, 
                R.array.hold_times, R.array.hold_times_hints, 0, 1, 2),
        new Choice(Setting.CLICK_GAP, R.id.click_gap_row, R.id.click_gap_value, R.string.click_gap, 
                R.array.click_gaps, R.array.click_gaps_hints, 0, 1, 2),
        new Choice(Setting.SWIPE_GAP, R.id.swipe_gap_row, R.id.swipe_gap_value, R.string.swipe_gap, 
                R.array.swipe_gaps, R.array.swipe_gaps_hints, 0, 1, 2),
        new Choice(Setting.CALLS, R.id.calls_row, R.id.calls_value, R.string.calls, 
                R.array.call_actions, R.array.call_actions_hints, 2, 3),
        new Choice(Setting.MICROPHONE, R.id.microphone_row, R.id.microphone_value, R.string.microphone, 
                R.array.microphones, R.array.microphones_hints, 0, 1, 2),
        new Choice(Setting.LEVEL, R.id.level_row, R.id.level_value, R.string.level, 
                R.array.levels, R.array.levels_hints, 0, 50, 100),
        new Choice(Setting.TONES, R.id.tones_row, R.id.tones_value, R.string.tones, 
                R.array.tone_levels, 0, 15, 50, 100),
    };
    private static final int[] BANDS = {R.id.low, R.id.mid, R.id.high},
            BAND_LABELS = {R.id.low_label, R.id.mid_label, R.id.high_label},
            BAND_NAMES = {R.string.low, R.string.mid, R.string.high};
    private static final int NEUTRAL = 50, HOME = -1;
    private static final Page[] PAGES = {
        new Page(R.id.nav_stem, R.id.page_stem, R.string.page_stem),
        new Page(R.id.nav_listening, R.id.page_listening, R.string.page_listening),
        new Page(R.id.nav_calls, R.id.page_calls, R.string.page_calls),
        new Page(R.id.nav_sound, R.id.page_sound, R.string.page_sound),
        new Page(R.id.nav_tools, R.id.page_tools, R.string.page_tools),
        new Page(R.id.nav_log, R.id.page_log, R.string.page_log),
        new Page(R.id.nav_appearance, R.id.page_appearance, R.string.page_appearance),
    };
    private static final String PAGE = "page";
    private static final int SLIDE_DP = 28;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.23f, 1, 0.32f, 1);

    private SharedPreferences prefs;
    private View panel;
    /** True while the screen copies the state of the earbuds, which must not be sent back to them. */
    private boolean showing;
    /** Position in PAGES, or HOME. */
    private int page = HOME;
    private int homeScroll;
    private final OnBackInvokedCallback goHome = () -> open(HOME);

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getTheme().applyStyle(Palette.of(this).style(), true);
        setContentView(R.layout.main);
        prefs = getSharedPreferences(PodsService.PREFS, MODE_PRIVATE);
        findViewById(R.id.connect).setOnClickListener(v -> connect());
        for (Toggle t : TOGGLES) {
            Switch view = findViewById(t.view);
            // Android would restore an old position after a rotation and send it to the earbuds.
            view.setSaveEnabled(false);
            view.setOnCheckedChangeListener((v, on) -> {
                if (!showing) tell(PodsService.VALUE, on ? 1 : 2, t.setting);
            });
        }
        for (Choice c : CHOICES) {
            onPick(c.row, c.title, c.names, c.hints, () -> c.index(PodsService.state.get(c.setting)),
                    n -> tell(PodsService.VALUE, c.values[n], c.setting));
        }
        findViewById(R.id.cycle_row).setOnClickListener(v -> pickCycle());
        // The first entry turns off the equalizer of the earbuds, so that of the phone works alone.
        onPick(R.id.equalizer_row, R.string.equalizer, R.array.equalizers, R.array.equalizers_hints,
                this::equalizer, this::tellEqualizer);
        PodsService.createChannel(this);
        // Android shows the icon of a running service unless the user minimises its channel.
        findViewById(R.id.notification_row).setOnClickListener(v -> openNotificationSettings());
        findViewById(R.id.notification_off_row).setOnClickListener(v -> openNotificationSettings());
        findViewById(R.id.phone_sound_row).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS)));
        for (int id : BANDS) ((SeekBar) findViewById(id)).setOnSeekBarChangeListener(new OnRelease());
        findViewById(R.id.bands_reset).setOnClickListener(v -> {
            for (int id : BANDS) ((SeekBar) findViewById(id)).setProgress(NEUTRAL, true);
            tellEqualizer(1);
        });

        phoneToggle(R.id.stem, PodsService.STEM);
        phoneToggle(R.id.autopause, Sound.AUTOPAUSE);
        onPick(R.id.hold_left_row, R.string.hold_left, R.array.hold_actions, R.array.hold_actions_hints,
                () -> PodsService.holdAction(prefs, true), n -> store(PodsService.HOLD_LEFT, n));
        onPick(R.id.hold_right_row, R.string.hold_right, R.array.hold_actions, R.array.hold_actions_hints,
                () -> PodsService.holdAction(prefs, false), n -> store(PodsService.HOLD_RIGHT, n));
        onPick(R.id.volume_limit_row, R.string.volume_limit, R.array.volume_limits, 0,
                () -> prefs.getInt(Sound.VOLUME_LIMIT, 0), n -> store(Sound.VOLUME_LIMIT, n));
        onPick(R.id.duck_row, R.string.duck, R.array.duck_levels, R.array.duck_levels_hints,
                () -> prefs.getInt(Sound.DUCK, 0), n -> store(Sound.DUCK, n));
        onPick(R.id.timer_row, R.string.timer, R.array.timer_times, 0, () -> Sound.sleepAt == 0 ? 0 : -1,
                n -> tell(PodsService.TIMER, Sound.SLEEP_MINUTES[n], null));
        findViewById(R.id.find_row).setOnClickListener(v -> find());

        for (int n = 0; n < Palette.ALL.length; n++) {
            Palette p = Palette.ALL[n];
            int picked = n;
            boolean used = p.equals(Palette.of(this));
            findViewById(p.row()).setSelected(used);
            findViewById(p.tick()).setVisibility(used ? View.VISIBLE : View.INVISIBLE);
            findViewById(p.row()).setOnClickListener(v -> {
                if (used) return;
                // The service redraws the notification, and this screen starts again with the widget.
                store(Palette.KEY, picked);
                recreate();
            });
        }
        for (int n = 0; n < PAGES.length; n++) {
            int opened = n;
            findViewById(PAGES[n].row).setOnClickListener(v -> open(opened));
        }
        findViewById(R.id.back).setOnClickListener(v -> open(HOME));
        if (b != null && b.getInt(PAGE, HOME) != HOME) open(b.getInt(PAGE));

        findViewById(R.id.log_copy_row).setOnClickListener(v -> copyLog());
        findViewById(R.id.licences).setOnClickListener(v -> showLicences());
        text(R.id.version, getString(R.string.app_name) + " " + version());
        prepareRows(findViewById(R.id.scroll));
        // Android stores the choice and recreates this screen in the new language.
        findViewById(R.id.language).setOnClickListener(v -> {
            boolean italian = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("it");
            getSystemService(LocaleManager.class)
                    .setApplicationLocales(LocaleList.forLanguageTags(italian ? "en" : "it"));
        });
        // A screen that Android only rebuilds must not connect again.
        if (b == null) connect();
        else Surfaces.updateWidget(this);
    }

    /** Marked as sensitive, so Android does not show its content in the clipboard preview. */
    private void copyLog() {
        ClipData clip = ClipData.newPlainText(getString(R.string.page_log), PodsService.logText());
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        clip.getDescription().setExtras(extras);
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
    }

    private void openNotificationSettings() {
        boolean allowed = getSystemService(NotificationManager.class).areNotificationsEnabled();
        startActivity(new Intent(allowed
                ? Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                .putExtra(Settings.EXTRA_CHANNEL_ID, PodsService.CHANNEL));
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt(PAGE, page);
    }

    /** Shows a page of PAGES, or HOME. The back gesture of the phone leaves the app only from the home. */
    private void open(int to) {
        ScrollView scroll = findViewById(R.id.scroll);
        if (page == HOME) homeScroll = scroll.getScrollY();
        if (page == HOME && to != HOME) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, goHome);
        } else if (page != HOME && to == HOME) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(goHome);
        }
        page = to;
        visible(R.id.home, to == HOME);
        visible(R.id.page_bar, to != HOME);
        for (int n = 0; n < PAGES.length; n++) visible(PAGES[n].view, n == to);
        View shown = findViewById(to == HOME ? R.id.home : PAGES[to].view);
        if (to != HOME) {
            text(R.id.page_title, getString(PAGES[to].title));
            shown.setAccessibilityPaneTitle(getString(PAGES[to].title));
        }
        // Pages come from the right and the home from the left. With animations off, Android jumps to the end.
        float from = SLIDE_DP * getResources().getDisplayMetrics().density;
        shown.setAlpha(0);
        shown.setTranslationX(to == HOME ? -from : from);
        shown.animate().alpha(1).translationX(0).setDuration(to == HOME ? 170 : 220).setInterpolator(EASE_OUT);
        scroll.post(() -> scroll.scrollTo(0, to == HOME ? homeScroll : 0));
        show();
    }

    // ---- what the user changes -----------------------------------------------------------

    /** Stored on the phone, unlike the settings of the earbuds. */
    private void phoneToggle(int id, String key) {
        Switch view = findViewById(id);
        view.setSaveEnabled(false);
        view.setChecked(prefs.getBoolean(key, true));
        view.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean(key, on).apply();
            if (PodsService.running) PodsService.connect(this);
        });
    }

    private void store(String key, int value) {
        prefs.edit().putInt(key, value).apply();
        if (PodsService.running) PodsService.connect(this);
    }

    /** A tap anywhere on a row with a switch flips it, and a question mark opens the longer explanation. */
    private void prepareRows(ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof Switch) {
                View row = (View) parent.getParent();
                row.setOnClickListener(v -> child.performClick());
                // A screen reader needs only the switch, which also says whether it is on.
                row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            } else if ("help".equals(child.getTag())) {
                View more = ((View) parent.getParent()).findViewWithTag("more");
                child.setContentDescription(getString(R.string.explain) + ": " + ((TextView) parent.getChildAt(0)).getText());
                child.setOnClickListener(v -> {
                    boolean opens = more.getVisibility() == View.GONE;
                    more.setVisibility(opens ? View.VISIBLE : View.GONE);
                    child.setSelected(opens);
                    more.setAlpha(0);
                    more.animate().alpha(1).setDuration(160).setInterpolator(EASE_OUT);
                });
            } else if (child instanceof ViewGroup) {
                prepareRows((ViewGroup) child);
            }
        }
    }

    private void onPick(int row, int title, int names, int hints, IntSupplier current, IntConsumer picked) {
        findViewById(row).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(entries(names, hints), current.getAsInt(), (d, n) -> {
                    picked.accept(n);
                    d.dismiss();
                    show();
                }).show());
    }

    /** The names of a list, each with its explanation below in smaller letters. */
    private CharSequence[] entries(int names, int hints) {
        CharSequence[] all = getResources().getTextArray(names);
        if (hints == 0) return all;
        String[] about = getResources().getStringArray(hints);
        for (int i = 0; i < all.length; i++) {
            SpannableStringBuilder entry = new SpannableStringBuilder(all[i]).append("\n");
            int from = entry.length();
            entry.append(about[i]);
            entry.setSpan(new RelativeSizeSpan(0.78f), from, entry.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            entry.setSpan(new ForegroundColorSpan(getColor(R.color.text_soft)), from, entry.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            all[i] = entry;
        }
        return all;
    }

    /** Never silent: the row says why the earbuds cannot ring, and a doubt becomes a question. */
    private void find() {
        Aap.State s = PodsService.state;
        Sound.ringRefusal = 0;
        if (!Sound.ringing && !s.ready) {
            connect();
        } else if (Sound.ringing || s.surelyNotWorn()) {
            tell(PodsService.RING, PodsService.RING_IF_SURE, null);
        } else if (!s.worn()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.find)
                    .setMessage(R.string.find_ask)
                    .setPositiveButton(R.string.find_anyway,
                            (d, n) -> tell(PodsService.RING, PodsService.RING_CONFIRMED, null))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.find)
                    .setMessage(findText(s))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
        show();
    }

    private String findText(Aap.State s) {
        if (!s.ready) return Surfaces.status(this);
        if (Sound.ringing) return getString(R.string.find_stop);
        if (s.worn()) return getString(R.string.find_worn, s.inEar);
        if (Sound.ringRefusal != 0) return getString(Sound.ringRefusal);
        return getString(s.surelyNotWorn() ? R.string.find_start : R.string.find_unsure);
    }


    private void pickCycle() {
        int[] mask = {PodsService.state.get(Setting.CYCLE)};
        if (mask[0] == -1) return;
        String[] names = new String[Surfaces.MODES.length];
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(Surfaces.NAMES[i]);
            on[i] = (mask[0] & Aap.modeBit(Surfaces.MODES[i])) != 0;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.cycle)
                .setMultiChoiceItems(names, on, (d, n, checked) -> {
                    mask[0] ^= Aap.modeBit(Surfaces.MODES[n]);
                    ((AlertDialog) d).getButton(AlertDialog.BUTTON_POSITIVE)
                            .setEnabled(Setting.CYCLE.accepts(mask[0]));
                })
                .setPositiveButton(android.R.string.ok, (d, n) -> tell(PodsService.VALUE, mask[0], Setting.CYCLE))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(Setting.CYCLE.accepts(mask[0]));
    }

    /** Sends the bands when the finger lifts, not at every step. */
    private final class OnRelease implements SeekBar.OnSeekBarChangeListener {
        @Override public void onProgressChanged(SeekBar bar, int value, boolean byUser) {
            showBands();
            // A keyboard or a screen reader moves the bar without a finger to lift.
            if (byUser && !bar.isPressed()) tellEqualizer(1);
        }

        @Override public void onStartTrackingTouch(SeekBar bar) {}

        @Override public void onStopTrackingTouch(SeekBar bar) {
            tellEqualizer(1);
        }
    }

    /** Position in R.array.equalizers: 0 as the phone, 1 custom. */
    private int equalizer() {
        int[] e = PodsService.state.equalizer;
        return e == null ? 0 : e[0];
    }

    private void tellEqualizer(int custom) {
        int[] e = {custom, 0, 0, 0};
        for (int i = 0; i < BANDS.length; i++) e[i + 1] = ((SeekBar) findViewById(BANDS[i])).getProgress();
        tell(PodsService.intent(this, -1).putExtra(PodsService.EQUALIZER, e));
    }

    private void tell(String extra, int value, Setting setting) {
        Intent i = PodsService.intent(this, -1).putExtra(extra, value);
        if (setting != null) i.putExtra(PodsService.SETTING, setting.ordinal());
        tell(i);
    }

    private void tell(Intent i) {
        if (PodsService.running) PodsService.start(this, i);
    }

    private void connect() {
        if (PodsService.allowed(this)) {
            PodsService.connect(this);
        } else {
            requestPermissions(new String[] {
                Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (!PodsService.allowed(this)) {
            // After two refusals Android no longer asks, and only its settings can allow it.
            new AlertDialog.Builder(this)
                    .setMessage(R.string.permission_needed)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        Surfaces.updateWidget(this);
        PodsService.connect(this);
    }

    // ---- what the user sees --------------------------------------------------------------

    @Override protected void onStart() {
        super.onStart();
        PodsService.onChange = this::show;
        // Since Android 14 a swipe removes the notification: opening the app brings it back.
        if (PodsService.running) PodsService.connect(this);
        show();
    }

    @Override protected void onStop() {
        PodsService.onChange = null;
        super.onStop();
    }

    /** Says how old the level of the case is, or how to receive the first one. */
    private String boxNote() {
        long at = prefs.getLong(PodsService.BOX_TIME, 0);
        if (at == 0) return getString(R.string.box_unknown);
        int day = DateUtils.isToday(at) ? 0 : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH;
        return getString(R.string.box_last, DateUtils.formatDateTime(this, at, DateUtils.FORMAT_SHOW_TIME | day));
    }

    private void show() {
        showing = true;
        Aap.State s = PodsService.state;
        RemoteViews drawing = Surfaces.draw(this, R.layout.panel);
        ViewGroup host = findViewById(R.id.panel_host);
        if (panel == null) {
            panel = drawing.apply(this, host);
            host.addView(panel);
        } else {
            drawing.reapply(this, panel);
        }
        visible(R.id.connect, !PodsService.running);
        boolean off = PodsService.notificationOff(this);
        visible(R.id.notification_off_row, off);
        visible(R.id.notification_row, !off);
        visible(R.id.link_note, PodsService.linkFailed && !PodsService.running);
        visible(R.id.box_note, s.ready && !s.single && !s.boxHere);
        ((TextView) findViewById(R.id.box_note)).setText(boxNote());
        boolean live = s.ready && s.settled;
        Aap.State last = live ? s : PodsService.lastSettings(prefs);
        // Before the first connection nobody knows what the earbuds have: every row is shown, without values.
        boolean never = last == null;
        Aap.State k = never ? s : last;
        for (Toggle t : TOGGLES) {
            earbudRow(t.row, never || k.get(t.setting) != -1, live);
            ((Switch) findViewById(t.view)).setChecked(k.get(t.setting) == 1);
        }
        for (Choice c : CHOICES) {
            earbudRow(c.row, never || k.get(c.setting) != -1, live);
            if (never) text(c.value, getString(R.string.unknown));
            else value(c.value, c.names, c.hints, c.index(k.get(c.setting)));
        }
        showCycle(k, never, live);
        showEqualizer(never ? null : k.equalizer, never, live);
        value(R.id.hold_left_value, R.array.hold_actions, R.array.hold_actions_hints, PodsService.holdAction(prefs, true));
        value(R.id.hold_right_value, R.array.hold_actions, R.array.hold_actions_hints, PodsService.holdAction(prefs, false));
        value(R.id.volume_limit_value, R.array.volume_limits, 0, prefs.getInt(Sound.VOLUME_LIMIT, 0));
        visible(R.id.duck_row, never || k.get(Setting.CONVERSATION) == 1);
        value(R.id.duck_value, R.array.duck_levels, R.array.duck_levels_hints, prefs.getInt(Sound.DUCK, 0));
        showTimer();
        text(R.id.find_value, findText(s));
        text(R.id.log, PodsService.logText());
        text(R.id.page_offline, getString(never ? R.string.page_never : R.string.page_offline));
        visible(R.id.page_offline, page != HOME && PAGES[page].view != R.id.page_log
                && PAGES[page].view != R.id.page_appearance && !s.ready);
        for (Page p : PAGES) hideEmptyGroups(findViewById(p.view));
        showing = false;
    }

    private void earbudRow(int id, boolean shown, boolean usable) {
        visible(id, shown);
        usable(findViewById(id), usable);
        findViewById(id).setAlpha(usable ? 1 : 0.5f);
    }

    /** The question marks keep working, because reading an explanation needs no earbuds. */
    private static void usable(View v, boolean on) {
        if ("help".equals(v.getTag())) return;
        v.setEnabled(on);
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) usable(g.getChildAt(i), on);
    }

    /** A group is a title and a card: without rows in the card, the title goes too. */
    private static void hideEmptyGroups(ViewGroup page) {
        for (int i = 0; i < page.getChildCount(); i++) {
            ViewGroup group = (ViewGroup) page.getChildAt(i), card = (ViewGroup) group.getChildAt(1);
            boolean any = false;
            for (int n = 0; n < card.getChildCount(); n++) any |= card.getChildAt(n).getVisibility() == View.VISIBLE;
            group.setVisibility(any ? View.VISIBLE : View.GONE);
        }
    }

    /** The bands as a distance from the neutral sound: -50 to +50. */
    private void showBands() {
        boolean changed = false;
        for (int i = 0; i < BANDS.length; i++) {
            int value = ((SeekBar) findViewById(BANDS[i])).getProgress() - NEUTRAL;
            changed |= value != 0;
            text(BAND_LABELS[i], getString(BAND_NAMES[i]) + "  " + (value > 0 ? "+" : "") + value);
        }
        View reset = findViewById(R.id.bands_reset);
        reset.setEnabled(changed && PodsService.state.settled);
        reset.setAlpha(changed ? 1 : 0.35f);
    }

    private void showCycle(Aap.State s, boolean never, boolean usable) {
        int mask = s.get(Setting.CYCLE);
        earbudRow(R.id.cycle_row, never || mask != -1, usable);
        if (mask == -1) {
            text(R.id.cycle_value, getString(R.string.unknown));
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < Surfaces.MODES.length; i++) {
            if ((mask & Aap.modeBit(Surfaces.MODES[i])) == 0) continue;
            names.append(names.length() == 0 ? "" : ", ").append(getString(Surfaces.NAMES[i]));
        }
        text(R.id.cycle_value, names);
    }

    private void showEqualizer(int[] e, boolean never, boolean usable) {
        earbudRow(R.id.equalizer_row, never || e != null, usable);
        visible(R.id.bands, e != null && e[0] == 1);
        if (never) text(R.id.equalizer_value, getString(R.string.unknown));
        if (e == null) return;
        value(R.id.equalizer_value, R.array.equalizers, R.array.equalizers_hints, e[0]);
        for (int i = 0; i < BANDS.length; i++) {
            SeekBar bar = findViewById(BANDS[i]);
            // A bar disabled under the finger would never notice that the finger has left.
            if (!usable) bar.setPressed(false);
            if (!bar.isPressed()) bar.setProgress(e[i + 1]);
        }
        showBands();
    }

    private void showTimer() {
        earbudRow(R.id.timer_row, true, PodsService.running);
        long left = Sound.sleepAt - SystemClock.elapsedRealtime();
        if (Sound.sleepAt == 0) value(R.id.timer_value, R.array.timer_times, 0, 0);
        else text(R.id.timer_value, getString(R.string.timer_left, Math.max(1, (left + 59_999) / 60_000)));
    }

    private void showLicences() {
        try (InputStream in = getAssets().open("NOTICE")) {
            new AlertDialog.Builder(this)
                    .setTitle(getString(R.string.app_name) + " " + version())
                    .setMessage(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private void visible(int id, boolean on) {
        findViewById(id).setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** The choice in colour and, below it, what it means in practice. Hints may be 0. */
    private void value(int view, int names, int hints, int index) {
        SpannableStringBuilder text = new SpannableStringBuilder(getResources().getStringArray(names)[index]);
        if (hints != 0) {
            int from = text.length();
            text.append("\n").append(getResources().getStringArray(hints)[index]);
            text.setSpan(new ForegroundColorSpan(getColor(R.color.text_soft)), from, text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text(view, text);
    }

    private void text(int view, CharSequence text) {
        ((TextView) findViewById(view)).setText(text);
    }
}
