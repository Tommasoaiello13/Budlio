// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile. Each tap moves to the next mode; a long press opens the app. */
public class ModeTile extends TileService {
    static void refresh(Context c) {
        requestListeningState(c, new ComponentName(c, ModeTile.class));
    }

    @Override public void onStartListening() {
        Tile t = getQsTile();
        if (t == null) return;
        Aap.State s = PodsService.state;
        t.setState(s.ready && s.mode > Aap.OFF ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setIcon(Icon.createWithResource(this, Surfaces.modeIcon(s)));
        t.setLabel(getString(Surfaces.modeName(s)));
        t.setSubtitle(Surfaces.status(this));
        t.updateTile();
    }

    @Override public void onClick() {
        PodsService.start(this, PodsService.intent(this, -1).putExtra(PodsService.NEXT, true));
    }
}
