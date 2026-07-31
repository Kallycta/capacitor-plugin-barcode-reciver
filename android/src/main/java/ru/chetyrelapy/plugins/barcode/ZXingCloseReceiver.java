package ru.chetyrelapy.plugins.barcode;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

/**
 * Manifest-declared receiver to catch explicit close/disable broadcasts
 * from BIT (com.zxing.scanner.BROADCAST_ON_CLOSE_ACTION) and common OEM
 * disable actions. It schedules a universal enable sequence to revive
 * the scanner shortly after the close event.
 */
public class ZXingCloseReceiver extends BroadcastReceiver {

    private static final long DEFAULT_DELAY_MS = 300L;

    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent != null ? intent.getAction() : null;
        if (action == null) return;

        if ("com.zxing.scanner.BROADCAST_ON_CLOSE_ACTION".equals(action)
                || "com.android.scanner.action.DISABLE".equals(action)
                || "com.android.scanner.DISABLE".equals(action)
                || "android.intent.action.SCANNER_DISABLE".equals(action)) {
            Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(() -> {
                try {
                    sendUniversalEnable(context);
                } catch (Exception ignored) {}
            }, DEFAULT_DELAY_MS);
        }
    }

    private void sendUniversalEnable(Context ctx) {
        // 1) android.intent.action.SCANNER_ENABLE
        Intent i1 = new Intent("android.intent.action.SCANNER_ENABLE");
        i1.addCategory(Intent.CATEGORY_DEFAULT);
        i1.putExtra("scanner_enable", true);

        // 2) com.android.scanner.ENABLE
        Intent i2 = new Intent("com.android.scanner.ENABLE");
        i2.addCategory(Intent.CATEGORY_DEFAULT);
        i2.putExtra("enable", true);

        // 3) com.android.scanner.action.ENABLE
        Intent i3 = new Intent("com.android.scanner.action.ENABLE");
        i3.addCategory(Intent.CATEGORY_DEFAULT);
        i3.putExtra("scannerActive", true);
        i3.putExtra("setScannerActive", true);
        i3.putExtra("enableScanKey", true);
        i3.putExtra("scan_key_enable", true);

        Intent[] intents = new Intent[] { i1, i2, i3 };
        for (Intent i : intents) {
            try {
                // Use ordered delivery for robustness, include stopped packages
                i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                ctx.sendOrderedBroadcast(i, null);
            } catch (Exception ignored) {}
        }
    }
}