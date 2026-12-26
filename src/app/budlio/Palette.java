// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.content.Context;

/**
 * The colours the user can choose. The app reads them from its theme. The system draws the widget and the
 * notification without that theme, so there every colour is named one by one.
 */
record Palette(int style, int accent, int right, int box, int modeOn, int bolt, int row, int tick) {
    static final String KEY = "palette";
    /** The position is what is stored: add new ones at the end. The first is the default. */
    static final Palette[] ALL = {
        new Palette(R.style.Palette_green, R.color.accent_green, R.color.right_green, R.color.box_green,
                R.drawable.mode_on_green, R.drawable.ic_bolt_green, R.id.palette_green, R.id.palette_green_tick),
        new Palette(R.style.Palette_plum, R.color.accent_plum, R.color.right_plum, R.color.box_plum,
                R.drawable.mode_on_plum, R.drawable.ic_bolt_plum, R.id.palette_plum, R.id.palette_plum_tick),
        new Palette(R.style.Palette_phone, R.color.accent_phone, R.color.right_phone, R.color.box_phone,
                R.drawable.mode_on_phone, R.drawable.ic_bolt_phone, R.id.palette_phone, R.id.palette_phone_tick),
    };

    static Palette of(Context c) {
        int stored = c.getSharedPreferences(PodsService.PREFS, Context.MODE_PRIVATE).getInt(KEY, 0);
        return ALL[Math.max(0, Math.min(stored, ALL.length - 1))];
    }
}
