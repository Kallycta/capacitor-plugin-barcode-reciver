package ru.chetyrelapy.plugins.barcode;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import com.getcapacitor.JSArray;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Iterator;

@CapacitorPlugin(name = "BarcodeReceiver")
public class BarcodeReceiverPlugin extends Plugin {

    private static final String TAG = "BarcodeReceiver";
    private BroadcastReceiver barcodeReceiver;
    private boolean isReceiverRegistered = false;
    private boolean debugEnabled = true;
    // Passive mode: do not auto-register on resume; only listen to data actions
    private boolean passiveMode = true;
    // Configurable actions/categories for the IntentFilter
    private final java.util.LinkedHashSet<String> receiverActions = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashSet<String> receiverCategories = new java.util.LinkedHashSet<>();
    private int receiverPriority = -1000;
    // Block/Intercept rules: actions for which we may abort ordered broadcasts
    private final java.util.LinkedHashSet<String> blockActions = new java.util.LinkedHashSet<>();
    private boolean abortBlockedOrdered = true;
    // Auto-enable scanner after close/disable broadcasts
    private boolean autoEnableOnClose = false;
    private long autoEnableDelayMs = 200L;
    private String autoEnableTargetPackage = null;
    private String autoEnableTargetClass = null;
    private boolean autoEnableOrdered = true;
    private int autoEnableFlags = Intent.FLAG_INCLUDE_STOPPED_PACKAGES;
    private String autoEnablePermission = null;
    // Небольшой буфер последних логов, чтобы забирать ранние сообщения после поздней подписки
    private final Deque<JSObject> logBuffer = new ArrayDeque<>(200);

    @Override
    public void load() {
        super.load();
        Log.d(TAG, "BarcodeReceiver plugin loaded");
        // Не регистрируем ресивер здесь, чтобы не слушать в фоне.
        emitLog("info", "Plugin loaded", "lifecycle");
        emitLog("info", "Debug logging enabled by default", "api");
        // Set default passive actions (data broadcasts only), universal across OEMs
        receiverActions.clear();
        receiverActions.add("com.android.scanner.broadcast");
        receiverActions.add("com.barcodescanner.broadcast");
        // ZXing-based scanners used by некоторые приложения (например, 1С БИТ)
        receiverActions.add("com.zxing.scanner.BARCODE_RECEIVED");
        receiverActions.add("com.zxing.scanner.BROADCAST_ON_CLOSE_ACTION");
        receiverCategories.clear();
        receiverCategories.add(Intent.CATEGORY_DEFAULT);
        emitLog("info", "Passive mode enabled; default actions configured", "receiver");
    }

    @PluginMethod
    public void restartReceiver(PluginCall call) {
        try {
            if (barcodeReceiver != null && isReceiverRegistered) {
                try {
                    getContext().unregisterReceiver(barcodeReceiver);
                } catch (Exception ignored) {}
                isReceiverRegistered = false;
                emitLog("info", "Receiver manually unregistered", "recovery");
            }
            setupBarcodeReceiver();
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Receiver restarted");
            call.resolve(ret);
            emitLog("info", "Receiver restarted via API", "recovery");
        } catch (Exception e) {
            call.reject("Failed to restart receiver: " + e.getMessage());
            emitLog("error", "restartReceiver error: " + e.getMessage(), "recovery");
        }
    }

    @PluginMethod
    public void sendBroadcastIntent(PluginCall call) {
        String action = call.getString("action");
        if (action == null || action.isEmpty()) {
            call.reject("Missing 'action' for sendBroadcastIntent");
            return;
        }
        try {
            Intent intent = new Intent(action);
            // Опционально ограничить доставку ресиверу конкретного пакета/класса
            String targetPackage = call.getString("package");
            String targetClass = call.getString("className");
            if (targetPackage != null && !targetPackage.isEmpty()) {
                intent.setPackage(targetPackage);
            }
            if (targetClass != null && !targetClass.isEmpty()) {
                // Если задан className, используем его совместно с пакетом (если пакет не задан, используем текущий)
                intent.setClassName(
                    (targetPackage != null && !targetPackage.isEmpty()) ? targetPackage : getContext().getPackageName(),
                    targetClass
                );
            }
            // Дополнительные флаги (например, FLAG_INCLUDE_STOPPED_PACKAGES)
            int flags = call.getInt("flags", 0);
            if (flags != 0) {
                intent.addFlags(flags);
            }
            // Необязательное требуемое разрешение получателя
            String permission = call.getString("permission");
            // Категории (опционально)
            com.getcapacitor.JSArray categories = call.getArray("categories");
            if (categories != null) {
                for (int i = 0; i < categories.length(); i++) {
                    try { intent.addCategory(categories.getString(i)); } catch (Exception ignored) {}
                }
            }
            // Экстры (строки/числа/булевые)
            JSObject extras = call.getObject("extras");
            if (extras != null) {
                Iterator<String> keys = extras.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    Object val = extras.get(key);
                    if (val == null) {
                        // ignore nulls
                    } else if (val instanceof String) {
                        intent.putExtra(key, (String) val);
                    } else if (val instanceof Boolean) {
                        intent.putExtra(key, (Boolean) val);
                    } else if (val instanceof Number) {
                        // Пытаемся сохранить тип целого/вещественного
                        Number n = (Number) val;
                        if (n.doubleValue() == Math.rint(n.doubleValue())) {
                            intent.putExtra(key, n.longValue());
                        } else {
                            intent.putExtra(key, n.doubleValue());
                        }
                    } else {
                        intent.putExtra(key, String.valueOf(val));
                    }
                }
            }
            boolean ordered = call.getBoolean("ordered", false);
            if (ordered) {
                getContext().sendOrderedBroadcast(intent, permission);
            } else {
                if (permission != null && !permission.isEmpty()) {
                    getContext().sendBroadcast(intent, permission);
                } else {
                    getContext().sendBroadcast(intent);
                }
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", ordered ? "Ordered broadcast sent" : "Broadcast sent");
            call.resolve(ret);
            emitLog("info", (ordered ? "Sent ordered broadcast: " : "Sent broadcast: ") + action +
                (targetPackage != null ? (", pkg=" + targetPackage) : "") +
                (targetClass != null ? (", cls=" + targetClass) : "") +
                (permission != null ? (", perm=" + permission) : ""),
                "recovery");
        } catch (Exception e) {
            call.reject("Failed to send broadcast: " + e.getMessage());
            emitLog("error", "sendBroadcastIntent error: " + e.getMessage(), "recovery");
        }
    }

    @PluginMethod
    public void softResetScanner(PluginCall call) {
        try {
            // Обновляем ресивер на нашей стороне
            try {
                if (barcodeReceiver != null && isReceiverRegistered) {
                    try { getContext().unregisterReceiver(barcodeReceiver); } catch (Exception ignored) {}
                    isReceiverRegistered = false;
                    emitLog("info", "Receiver manually unregistered (softReset)", "recovery");
                }
                setupBarcodeReceiver();
            } catch (Exception e) {
                emitLog("warn", "Receiver refresh during softReset failed: " + e.getMessage(), "recovery");
            }

            // Часто встречающиеся действия у OEM SDK
            String[] actions = new String[] {
                "android.intent.action.SCANNER_ENABLE",
                "com.android.scanner.ENABLE",
                "com.android.scanner.broadcast",
                "com.android.scanner.action.RESET",
                "com.android.scanner.action.ENABLE",
                "com.barcodescanner.broadcast"
            };

            // Набор ключей, которые включают сканер и клавишу
            Bundle extras = new Bundle();
            extras.putBoolean("disableScanKey", false);
            extras.putBoolean("enableScanKey", true);
            extras.putBoolean("setScannerActive", true);
            extras.putBoolean("scannerActive", true);
            extras.putBoolean("autoStop", false);
            extras.putBoolean("scan_key_enable", true);
            extras.putBoolean("scan.enable", true);
            // Варианты ключей, используемые в разных ТСД
            extras.putBoolean("scanner_enable", true);
            extras.putBoolean("enable", true);

            // Дополнительные параметры таргетинга и доставки из вызова (необязательны)
            String targetPackage = call.getString("package");
            String targetClass = call.getString("className");
            boolean ordered = call.getBoolean("ordered", true); // по умолчанию отправляем упорядоченно
            int flags = call.getInt("flags", Intent.FLAG_INCLUDE_STOPPED_PACKAGES); // добавляем флаг включения остановленных пакетов по умолчанию
            String permission = call.getString("permission");

            Context ctx = getContext();
            for (String act : actions) {
                try {
                    Intent intent = new Intent(act);
                    intent.addCategory(Intent.CATEGORY_DEFAULT);
                    intent.putExtras(extras);
                    // Применяем таргетинг, если задан
                    if (targetPackage != null && !targetPackage.isEmpty()) {
                        intent.setPackage(targetPackage);
                    }
                    if (targetClass != null && !targetClass.isEmpty()) {
                        intent.setClassName(
                            (targetPackage != null && !targetPackage.isEmpty()) ? targetPackage : ctx.getPackageName(),
                            targetClass
                        );
                    }
                    // Флаги доставки
                    if (flags != 0) {
                        intent.addFlags(flags);
                    }

                    if (ordered) {
                        ctx.sendOrderedBroadcast(intent, permission);
                        emitLog("info", "softReset: ordered broadcast sent: " + act +
                            (targetPackage != null ? (", pkg=" + targetPackage) : "") +
                            (targetClass != null ? (", cls=" + targetClass) : "") +
                            (permission != null ? (", perm=" + permission) : ""),
                            "recovery");
                    } else {
                        if (permission != null && !permission.isEmpty()) {
                            ctx.sendBroadcast(intent, permission);
                        } else {
                            ctx.sendBroadcast(intent);
                        }
                        emitLog("info", "softReset: broadcast sent: " + act +
                            (targetPackage != null ? (", pkg=" + targetPackage) : "") +
                            (targetClass != null ? (", cls=" + targetClass) : "") +
                            (permission != null ? (", perm=" + permission) : ""),
                            "recovery");
                    }
                } catch (Exception be) {
                    emitLog("warn", "softReset: broadcast failed: " + act + ", " + be.getMessage(), "recovery");
                }
            }

            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Soft reset broadcasts sent");
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Failed to soft reset scanner: " + e.getMessage());
            emitLog("error", "softResetScanner error: " + e.getMessage(), "recovery");
        }
    }

    @PluginMethod
    public void enableScannerUniversal(PluginCall call) {
        try {
            String targetPackage = call.getString("package");
            String targetClass = call.getString("className");
            boolean ordered = call.getBoolean("ordered", true);
            int flags = call.getInt("flags", Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            String permission = call.getString("permission");

            // 1) android.intent.action.SCANNER_ENABLE
            Intent i1 = new Intent("android.intent.action.SCANNER_ENABLE");
            i1.addCategory(Intent.CATEGORY_DEFAULT);
            i1.putExtra("scanner_enable", true);
            // 2) com.android.scanner.ENABLE
            Intent i2 = new Intent("com.android.scanner.ENABLE");
            i2.addCategory(Intent.CATEGORY_DEFAULT);
            i2.putExtra("enable", true);
            // 3) com.android.scanner.action.ENABLE (универсальный набор флагов)
            Intent i3 = new Intent("com.android.scanner.action.ENABLE");
            i3.addCategory(Intent.CATEGORY_DEFAULT);
            i3.putExtra("scannerActive", true);
            i3.putExtra("setScannerActive", true);
            i3.putExtra("enableScanKey", true);
            i3.putExtra("scan_key_enable", true);

            Intent[] intents = new Intent[] { i1, i2, i3 };

            for (Intent intent : intents) {
                // Таргетинг по желанию
                if (targetPackage != null && !targetPackage.isEmpty()) {
                    intent.setPackage(targetPackage);
                }
                if (targetClass != null && !targetClass.isEmpty()) {
                    intent.setClassName(
                        (targetPackage != null && !targetPackage.isEmpty()) ? targetPackage : getContext().getPackageName(),
                        targetClass
                    );
                }
                if (flags != 0) intent.addFlags(flags);

                try {
                    if (ordered) {
                        getContext().sendOrderedBroadcast(intent, permission);
                        emitLog("info", "enableScannerUniversal: ordered " + intent.getAction(), "recovery");
                    } else {
                        if (permission != null && !permission.isEmpty()) {
                            getContext().sendBroadcast(intent, permission);
                        } else {
                            getContext().sendBroadcast(intent);
                        }
                        emitLog("info", "enableScannerUniversal: sent " + intent.getAction(), "recovery");
                    }
                } catch (Exception be) {
                    emitLog("warn", "enableScannerUniversal: failed for " + intent.getAction() + ": " + be.getMessage(), "recovery");
                }
            }

            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Universal enable broadcasts sent");
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("enableScannerUniversal failed: " + e.getMessage());
            emitLog("error", "enableScannerUniversal error: " + e.getMessage(), "recovery");
        }
    }

    @PluginMethod
    public void debugQueryReceivers(PluginCall call) {
        String action = call.getString("action");
        if (action == null || action.isEmpty()) {
            call.reject("Missing 'action' for debugQueryReceivers");
            return;
        }
        try {
            Intent intent = new Intent(action);
            String targetPackage = call.getString("package");
            String targetClass = call.getString("className");
            if (targetPackage != null && !targetPackage.isEmpty()) {
                intent.setPackage(targetPackage);
            }
            if (targetClass != null && !targetClass.isEmpty()) {
                intent.setClassName(
                    (targetPackage != null && !targetPackage.isEmpty()) ? targetPackage : getContext().getPackageName(),
                    targetClass
                );
            }

            PackageManager pm = getContext().getPackageManager();
            // Мы попробуем несколько стратегий: без категорий и флагов, с CATEGORY_DEFAULT, и с различными флагами сопоставления.
            List<ResolveInfo> aggregated = new java.util.ArrayList<>();

            Intent iNoCat = new Intent(intent);
            Intent iWithDefault = new Intent(intent);
            iWithDefault.addCategory(Intent.CATEGORY_DEFAULT);

            int[] flagVariants;
            try {
                // MATCH_ALL доступен с API 24
                int MATCH_ALL = (Integer) PackageManager.class.getField("MATCH_ALL").get(null);
                flagVariants = new int[] { 0, PackageManager.MATCH_DEFAULT_ONLY, MATCH_ALL };
            } catch (Exception reflectionError) {
                flagVariants = new int[] { 0, PackageManager.MATCH_DEFAULT_ONLY };
            }

            for (int f : flagVariants) {
                int flags = f;
                try { flags |= PackageManager.GET_RESOLVED_FILTER; } catch (Exception ignored) {}
                try {
                    List<ResolveInfo> a = pm.queryBroadcastReceivers(iNoCat, flags);
                    if (a != null) aggregated.addAll(a);
                } catch (Exception ignored) {}
                try {
                    List<ResolveInfo> b = pm.queryBroadcastReceivers(iWithDefault, flags);
                    if (b != null) aggregated.addAll(b);
                } catch (Exception ignored) {}
            }

            // Дедупликация по package/name
            java.util.LinkedHashMap<String, ResolveInfo> dedup = new java.util.LinkedHashMap<>();
            for (ResolveInfo ri : aggregated) {
                String key = (ri.activityInfo != null ? ri.activityInfo.packageName : "") + "#" + (ri.activityInfo != null ? ri.activityInfo.name : "");
                if (!dedup.containsKey(key)) dedup.put(key, ri);
            }

            JSArray receivers = new JSArray();
            for (ResolveInfo info : dedup.values()) {
                JSObject item = new JSObject();
                if (info.activityInfo != null) {
                    item.put("packageName", info.activityInfo.packageName);
                    item.put("receiverName", info.activityInfo.name);
                    item.put("permission", info.activityInfo.permission);
                    item.put("exported", info.activityInfo.exported);
                }
                int priority = 0;
                JSArray filterActions = new JSArray();
                try {
                    if (info.filter != null) {
                        priority = info.filter.getPriority();
                        int count = info.filter.countActions();
                        for (int i = 0; i < count; i++) {
                            filterActions.put(info.filter.getAction(i));
                        }
                    }
                } catch (Exception ignored) {}
                item.put("priority", priority);
                item.put("filterActions", filterActions);
                receivers.put(item);
            }

            JSObject ret = new JSObject();
            ret.put("receivers", receivers);
            ret.put("count", dedup.size());
            call.resolve(ret);
            emitLog("info", "debugQueryReceivers: found " + dedup.size() + " for " + action,
                    "diagnostic");
        } catch (Exception e) {
            call.reject("debugQueryReceivers failed: " + e.getMessage());
            emitLog("error", "debugQueryReceivers error: " + e.getMessage(), "diagnostic");
        }
    }

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        Log.d(TAG, "BarcodeReceiver plugin onResume");
        emitLog("info", "onResume", "lifecycle");
        // Always register on resume (passive mode listens to data-only actions with low priority)
        if (!isReceiverRegistered) {
            setupBarcodeReceiver();
        }
    }

    @Override
    protected void handleOnPause() {
        super.handleOnPause();
        Log.d(TAG, "BarcodeReceiver plugin onPause: unregistering receiver");
        emitLog("info", "onPause: unregister receiver", "lifecycle");
        if (barcodeReceiver != null && isReceiverRegistered) {
            try {
                getContext().unregisterReceiver(barcodeReceiver);
                isReceiverRegistered = false;
                Log.d(TAG, "Barcode receiver unregistered on pause");
                emitLog("debug", "Receiver unregistered on pause", "lifecycle");
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering receiver on pause: " + e.getMessage());
                emitLog("error", "Unregister on pause failed: " + e.getMessage(), "lifecycle");
            }
        }
    }

    @PluginMethod
    public void startListening(PluginCall call) {
        try {
            if (!isReceiverRegistered) {
                setupBarcodeReceiver();
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Barcode receiver started");
            call.resolve(ret);
            emitLog("info", "startListening called", "api");
        } catch (Exception e) {
            call.reject("Failed to start listener: " + e.getMessage());
            emitLog("error", "startListening error: " + e.getMessage(), "api");
        }
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        try {
            if (barcodeReceiver != null && isReceiverRegistered) {
                getContext().unregisterReceiver(barcodeReceiver);
                isReceiverRegistered = false;
                Log.d(TAG, "Barcode receiver unregistered");
                emitLog("debug", "Receiver unregistered via stopListening", "api");
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Barcode receiver stopped");
            call.resolve(ret);
            emitLog("info", "stopListening called", "api");
        } catch (Exception e) {
            call.reject("Failed to stop listener: " + e.getMessage());
            emitLog("error", "stopListening error: " + e.getMessage(), "api");
        }
    }

    @PluginMethod
    public void enableDebugLogging(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", true);
        this.debugEnabled = enabled;
        JSObject ret = new JSObject();
        ret.put("success", true);
        ret.put("enabled", enabled);
        call.resolve(ret);
        emitLog("info", "Debug logging " + (enabled ? "enabled" : "disabled"), "api");
    }

    private void setupBarcodeReceiver() {
        if (isReceiverRegistered) return;

        barcodeReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.d(TAG, "Broadcast intent received: " + intent.getAction());
                // Используем goAsync(), чтобы не блокировать упорядоченные broadcast'ы
                final BroadcastReceiver.PendingResult pendingResult = goAsync();
                final long t0 = System.nanoTime();
                final boolean ordered = isOrderedBroadcast();
                final boolean sticky = isInitialStickyBroadcast();
                emitLog("debug", "Broadcast received: " + intent.getAction() + ", ordered=" + ordered + ", sticky=" + sticky, "receiver");
                Bundle extras = intent.getExtras();
                if (extras != null) {
                    emitLogWithExtras("debug", "Intent extras captured", "receiver", extras);
                }

                final String action = intent.getAction();
                // Interception: abort ordered broadcasts for matching actions
                if (ordered && abortBlockedOrdered && action != null && blockActions.contains(action)) {
                    try {
                        abortBroadcast();
                        emitLog("warn", "Ordered broadcast aborted for action: " + action, "intercept");
                    } catch (Exception abortErr) {
                        emitLog("error", "Abort failed for action: " + action + ", " + abortErr.getMessage(), "intercept");
                    }
                }
                final String barcodeData = getBarcodeDataFromIntent(intent);
                if (barcodeData != null && !barcodeData.isEmpty()) {
                    Log.d(TAG, "Barcode data received: " + barcodeData);
                    emitLog("debug", "Barcode parsed", "receiver");
                    Handler mainHandler = new Handler(Looper.getMainLooper());
                    mainHandler.post(() -> {
                        try {
                            sendBarcodeToJS(barcodeData, action);
                        } finally {
                            // Завершаем асинхронную обработку
                            try { pendingResult.finish(); } catch (Exception ignored) {}
                        }
                    });
                } else {
                    Log.w(TAG, "Empty barcode data received");
                    emitLog("warn", "Empty barcode data", "receiver");
                    try { pendingResult.finish(); } catch (Exception ignored) {}
                }
                // Auto-enable watchdog: on known close/disable actions
                if (autoEnableOnClose && action != null) {
                    if (action.equals("com.zxing.scanner.BROADCAST_ON_CLOSE_ACTION") ||
                        action.equals("com.android.scanner.action.DISABLE") ||
                        action.equals("com.android.scanner.DISABLE") ||
                        action.equals("android.intent.action.SCANNER_DISABLE")) {
                        Handler handler = new Handler(Looper.getMainLooper());
                        handler.postDelayed(() -> {
                            try {
                                sendUniversalEnable(autoEnableTargetPackage, autoEnableTargetClass, autoEnableOrdered, autoEnableFlags, autoEnablePermission);
                                emitLog("info", "Auto-enable after close/disable action: " + action, "recovery");
                            } catch (Exception e) {
                                emitLog("error", "Auto-enable failed: " + e.getMessage(), "recovery");
                            }
                        }, Math.max(0L, autoEnableDelayMs));
                    }
                }
                final long t1 = System.nanoTime();
                final long micros = (t1 - t0) / 1000L;
                emitLog("debug", "onReceive return in " + micros + "µs", "receiver");
            }
        };

        IntentFilter filter = new IntentFilter();
        // Build filter from configured actions/categories. In passive mode we avoid control actions.
        if (receiverActions.isEmpty()) {
            // Safety: ensure at least the universal data actions
            receiverActions.add("com.android.scanner.broadcast");
            receiverActions.add("com.barcodescanner.broadcast");
        }
        for (String a : receiverActions) {
            try { filter.addAction(a); } catch (Exception ignored) {}
        }
        try { filter.setPriority(receiverPriority); } catch (Exception ignored) {}
        if (receiverCategories.isEmpty()) {
            receiverCategories.add(Intent.CATEGORY_DEFAULT);
        }
        for (String c : receiverCategories) {
            try { filter.addCategory(c); } catch (Exception ignored) {}
        }

        try {
            getContext().registerReceiver(barcodeReceiver, filter);
            isReceiverRegistered = true;
            Log.d(TAG, "Barcode receiver registered successfully");
            emitLog("info", "Receiver registered (passive=" + passiveMode + ", priority=" + receiverPriority + ", blockActions=" + blockActions.size() + ")", "receiver");
        } catch (Exception e) {
            Log.e(TAG, "Failed to register barcode receiver: " + e.getMessage());
            emitLog("error", "Register receiver failed: " + e.getMessage(), "receiver");
        }
    }

    private String getBarcodeDataFromIntent(Intent intent) {
        // BIT (com.biterp.mdt) uses ZXing and puts barcode into "BARCODE_RECEIVED"
        if (intent.hasExtra("BARCODE_RECEIVED")) {
            String data = intent.getStringExtra("BARCODE_RECEIVED");
            if (data != null && !data.isEmpty()) {
                emitLog("debug", "Using key 'BARCODE_RECEIVED'", "parser");
                return data;
            }
        }
        // Primary keys from TSD configuration
        if (intent.hasExtra("scandata")) {
            String data = intent.getStringExtra("scandata");
            if (data != null && !data.isEmpty()) {
                emitLog("debug", "Using key 'scandata'", "parser");
                return data;
            }
        }

        // Fallback to legacy keys (kept for backward compatibility)
        String[] possibleKeys = {"barcode_data", "data", "barcode", "code", "SCAN_DATA", "value"};
        for (String key : possibleKeys) {
            if (intent.hasExtra(key)) {
                String data = intent.getStringExtra(key);
                // DO NOT trim: preserve GS/FNC1 (\u001D) and other control characters
                if (data != null && !data.isEmpty()) {
                    emitLog("debug", "Using fallback key '" + key + "'", "parser");
                    return data;
                }
            }
        }

        if (intent.getData() != null) {
            return intent.getData().toString();
        }

        return null;
    }

    private void sendBarcodeToJS(String barcodeData, String action) {
        try {
            JSObject data = new JSObject();
            data.put("barcode", barcodeData);
            data.put("timestamp", System.currentTimeMillis());
            data.put("action", action);
            data.put("type", "broadcast");

            notifyListeners("onBarcodeScanned", data);
            Log.d(TAG, "Barcode data sent to JavaScript: " + barcodeData);
            emitLog("debug", "Delivered onBarcodeScanned", "receiver");
        } catch (Exception e) {
            Log.e(TAG, "Error sending data to JS: " + e.getMessage());
            emitLog("error", "sendBarcodeToJS failed: " + e.getMessage(), "receiver");
        }
    }

    @PluginMethod
    public void configureReceiverActions(PluginCall call) {
        try {
            JSArray actionsArr = call.getArray("actions");
            JSArray categoriesArr = call.getArray("categories");
            int priority = call.getInt("priority", receiverPriority);

            if (actionsArr != null) {
                receiverActions.clear();
                for (int i = 0; i < actionsArr.length(); i++) {
                    try {
                        String a = actionsArr.getString(i);
                        if (a != null && !a.isEmpty()) receiverActions.add(a);
                    } catch (Exception ignored) {}
                }
            }
            if (categoriesArr != null) {
                receiverCategories.clear();
                for (int i = 0; i < categoriesArr.length(); i++) {
                    try {
                        String c = categoriesArr.getString(i);
                        if (c != null && !c.isEmpty()) receiverCategories.add(c);
                    } catch (Exception ignored) {}
                }
            }
            receiverPriority = priority;

            // Re-register if already active
            if (barcodeReceiver != null && isReceiverRegistered) {
                try { getContext().unregisterReceiver(barcodeReceiver); } catch (Exception ignored) {}
                isReceiverRegistered = false;
            }
            setupBarcodeReceiver();

            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("actionsCount", receiverActions.size());
            ret.put("categoriesCount", receiverCategories.size());
            ret.put("priority", receiverPriority);
            call.resolve(ret);
            emitLog("info", "configureReceiverActions applied", "api");
        } catch (Exception e) {
            call.reject("configureReceiverActions failed: " + e.getMessage());
            emitLog("error", "configureReceiverActions error: " + e.getMessage(), "api");
        }
    }

    @PluginMethod
    public void configureInterception(PluginCall call) {
        try {
            JSArray blockArr = call.getArray("blockActions");
            boolean abort = call.getBoolean("abortOrdered", true);
            int priority = call.getInt("priority", receiverPriority);

            blockActions.clear();
            if (blockArr != null) {
                for (int i = 0; i < blockArr.length(); i++) {
                    try {
                        String a = blockArr.getString(i);
                        if (a != null && !a.isEmpty()) blockActions.add(a);
                    } catch (Exception ignored) {}
                }
            }
            this.abortBlockedOrdered = abort;
            this.receiverPriority = priority;

            // Ensure blocked actions are part of the filter
            if (!blockActions.isEmpty()) {
                for (String a : blockActions) {
                    receiverActions.add(a);
                }
            }

            // Re-register to apply new filter/priority
            if (barcodeReceiver != null && isReceiverRegistered) {
                try { getContext().unregisterReceiver(barcodeReceiver); } catch (Exception ignored) {}
                isReceiverRegistered = false;
            }
            setupBarcodeReceiver();

            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("blockedCount", blockActions.size());
            ret.put("priority", receiverPriority);
            ret.put("abortOrdered", abortBlockedOrdered);
            call.resolve(ret);
            emitLog("info", "configureInterception applied", "api");
        } catch (Exception e) {
            call.reject("configureInterception failed: " + e.getMessage());
            emitLog("error", "configureInterception error: " + e.getMessage(), "api");
        }
    }

    @PluginMethod
    public void setAutoEnableOnClose(PluginCall call) {
        try {
            boolean enabled = call.getBoolean("enabled", true);
            long delay = call.getInt("delayMs", (int) autoEnableDelayMs);
            String targetPackage = call.getString("package");
            String targetClass = call.getString("className");
            boolean ordered = call.getBoolean("ordered", true);
            int flags = call.getInt("flags", Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            String permission = call.getString("permission");

            this.autoEnableOnClose = enabled;
            this.autoEnableDelayMs = Math.max(0L, delay);
            this.autoEnableTargetPackage = targetPackage;
            this.autoEnableTargetClass = targetClass;
            this.autoEnableOrdered = ordered;
            this.autoEnableFlags = flags;
            this.autoEnablePermission = permission;

            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("enabled", autoEnableOnClose);
            ret.put("delayMs", autoEnableDelayMs);
            call.resolve(ret);
            emitLog("info", "Auto-enable on close set to " + enabled + " (delay=" + autoEnableDelayMs + ")", "api");
        } catch (Exception e) {
            call.reject("setAutoEnableOnClose failed: " + e.getMessage());
            emitLog("error", "setAutoEnableOnClose error: " + e.getMessage(), "api");
        }
    }

    private void sendUniversalEnable(String targetPackage, String targetClass, boolean ordered, int flags, String permission) {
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
        for (Intent intent : intents) {
            if (targetPackage != null && !targetPackage.isEmpty()) intent.setPackage(targetPackage);
            if (targetClass != null && !targetClass.isEmpty()) {
                intent.setClassName((targetPackage != null && !targetPackage.isEmpty()) ? targetPackage : getContext().getPackageName(), targetClass);
            }
            if (flags != 0) intent.addFlags(flags);
            try {
                if (ordered) {
                    getContext().sendOrderedBroadcast(intent, permission);
                } else {
                    if (permission != null && !permission.isEmpty()) {
                        getContext().sendBroadcast(intent, permission);
                    } else {
                        getContext().sendBroadcast(intent);
                    }
                }
            } catch (Exception e) {
                emitLog("warn", "sendUniversalEnable failed for " + intent.getAction() + ": " + e.getMessage(), "recovery");
            }
        }
    }

    @PluginMethod
    public void setPassiveMode(PluginCall call) {
        try {
            boolean passive = call.getBoolean("passive", true);
            this.passiveMode = passive;
            // In passive mode we only listen; no special control here beyond auto-registration behavior
            // Re-register to ensure current filter is active
            if (barcodeReceiver != null && isReceiverRegistered) {
                try { getContext().unregisterReceiver(barcodeReceiver); } catch (Exception ignored) {}
                isReceiverRegistered = false;
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("passive", passive);
            call.resolve(ret);
            emitLog("info", "Passive mode set to " + passive, "api");
        } catch (Exception e) {
            call.reject("setPassiveMode failed: " + e.getMessage());
            emitLog("error", "setPassiveMode error: " + e.getMessage(), "api");
        }
    }

    @Override
    protected void handleOnDestroy() {
        super.handleOnDestroy();
        if (barcodeReceiver != null && isReceiverRegistered) {
            try {
                getContext().unregisterReceiver(barcodeReceiver);
                isReceiverRegistered = false;
                Log.d(TAG, "Barcode receiver unregistered on destroy");
                emitLog("debug", "Receiver unregistered on destroy", "lifecycle");
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering receiver: " + e.getMessage());
                emitLog("error", "Unregister on destroy failed: " + e.getMessage(), "lifecycle");
            }
        }
    }

    private void emitLog(String level, String message, String context) {
        if (!debugEnabled) return;
        try {
            JSObject log = new JSObject();
            log.put("level", level);
            log.put("message", message);
            log.put("context", context);
            log.put("timestamp", System.currentTimeMillis());
            notifyListeners("barcodeLog", log);
            // Пишем в буфер (ограничение размера)
            synchronized (logBuffer) {
                if (logBuffer.size() >= 200) {
                    logBuffer.pollFirst();
                }
                logBuffer.addLast(log);
            }
        } catch (Exception e) {
            Log.e(TAG, "emitLog error: " + e.getMessage());
        }
    }

    private void emitLogWithExtras(String level, String message, String context, Bundle extras) {
        if (!debugEnabled) return;
        try {
            JSObject log = new JSObject();
            log.put("level", level);
            log.put("message", message);
            log.put("context", context);
            log.put("timestamp", System.currentTimeMillis());
            log.put("extras", bundleToJSObject(extras));
            notifyListeners("barcodeLog", log);
            synchronized (logBuffer) {
                if (logBuffer.size() >= 200) {
                    logBuffer.pollFirst();
                }
                logBuffer.addLast(log);
            }
        } catch (Exception e) {
            Log.e(TAG, "emitLogWithExtras error: " + e.getMessage());
        }
    }

    @PluginMethod
    public void getRecentLogs(PluginCall call) {
        boolean clear = call.getBoolean("clear", true);
        List<JSObject> copy;
        synchronized (logBuffer) {
            copy = new ArrayList<>(logBuffer);
            if (clear) {
                logBuffer.clear();
            }
        }
        JSArray logs = new JSArray(copy);
        JSObject ret = new JSObject();
        ret.put("logs", logs);
        call.resolve(ret);
    }

    private JSObject bundleToJSObject(Bundle bundle) {
        JSObject obj = new JSObject();
        if (bundle == null) return obj;
        for (String key : bundle.keySet()) {
            Object value = bundle.get(key);
            if (value == null) {
                obj.put(key, null);
            } else if (value instanceof String) {
                obj.put(key, (String) value);
            } else if (value instanceof Number) {
                obj.put(key, ((Number) value).doubleValue());
            } else if (value instanceof Boolean) {
                obj.put(key, (Boolean) value);
            } else {
                obj.put(key, String.valueOf(value));
            }
        }
        return obj;
    }
}