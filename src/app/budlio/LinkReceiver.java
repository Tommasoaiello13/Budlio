// SPDX-FileCopyrightText: 2026 TommasoAiello13
// SPDX-License-Identifier: GPL-3.0-only
// Additional terms under GPL-3.0 section 7(b), 7(c) and 7(e): see NOTICE.
package app.budlio;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the session when the earbuds connect to the phone or the app is updated, and ends it when they leave. */
public class LinkReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String action = i.getAction();
        if (action == null || !PodsService.allowed(c)) return;
        // An update closes the app while the earbuds stay connected, so no connection event would start it.
        if (action.equals(Intent.ACTION_MY_PACKAGE_REPLACED)) {
            PodsService.connect(c);
            return;
        }
        BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        int transport = i.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_BREDR);
        if (transport == BluetoothDevice.TRANSPORT_LE || !PodsService.isPods(d)) return;
        if (action.equals(BluetoothDevice.ACTION_ACL_CONNECTED)) {
            PodsService.connect(c);
        } else if (action.equals(BluetoothDevice.ACTION_ACL_DISCONNECTED)) {
            // Another pair that leaves must not end the session of the one in use.
            BluetoothDevice inUse = PodsService.inUse;
            if (inUse != null && !inUse.equals(d)) return;
            c.stopService(new Intent(c, PodsService.class));
            PodsService.linkFailed = false;
            if (PodsService.onChange != null) PodsService.onChange.run();
        }
    }
}
