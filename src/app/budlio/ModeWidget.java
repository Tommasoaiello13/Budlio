// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

public class ModeWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        Surfaces.updateWidget(c);
    }
}
