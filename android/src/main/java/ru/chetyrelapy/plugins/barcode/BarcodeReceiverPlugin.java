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
import android.util.Log;

@CapacitorPlugin(name = "BarcodeReceiver")
public class BarcodeReceiverPlugin extends Plugin {

    private static final String TAG = "BarcodeReceiver";
    private BroadcastReceiver barcodeReceiver;
    private boolean isReceiverRegistered = false;

    @Override
    public void load() {
        super.load();
        Log.d(TAG, "BarcodeReceiver plugin loaded");
        setupBarcodeReceiver();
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
        } catch (Exception e) {
            call.reject("Failed to start listener: " + e.getMessage());
        }
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        try {
            if (barcodeReceiver != null && isReceiverRegistered) {
                getActivity().unregisterReceiver(barcodeReceiver);
                isReceiverRegistered = false;
                Log.d(TAG, "Barcode receiver unregistered");
            }
            JSObject ret = new JSObject();
            ret.put("success", true);
            ret.put("message", "Barcode receiver stopped");
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Failed to stop listener: " + e.getMessage());
        }
    }

    private void setupBarcodeReceiver() {
        if (isReceiverRegistered) return;

        barcodeReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.d(TAG, "Broadcast intent received: " + intent.getAction());

                String barcodeData = getBarcodeDataFromIntent(intent);

                if (barcodeData != null && !barcodeData.isEmpty()) {
                    Log.d(TAG, "Barcode data received: " + barcodeData);
                    sendBarcodeToJS(barcodeData, intent.getAction());
                } else {
                    Log.w(TAG, "Empty barcode data received");
                }
            }
        };

        IntentFilter filter = new IntentFilter();
        filter.addAction("com.mertech.barcode.SCAN");
        filter.addAction("android.intent.action.VIEW");
        filter.addAction("ru.chetyrelapy.live.app");
        filter.addCategory(Intent.CATEGORY_DEFAULT);

        try {
            getActivity().registerReceiver(barcodeReceiver, filter);
            isReceiverRegistered = true;
            Log.d(TAG, "Barcode receiver registered successfully");
        } catch (Exception e) {
            Log.e(TAG, "Failed to register barcode receiver: " + e.getMessage());
        }
    }

    private String getBarcodeDataFromIntent(Intent intent) {
        String[] possibleKeys = {"barcode_data", "data", "barcode", "code", "SCAN_DATA", "value"};

        for (String key : possibleKeys) {
            if (intent.hasExtra(key)) {
                String data = intent.getStringExtra(key);
                // DO NOT trim: preserve GS/FNC1 (\u001D) and other control characters
                if (data != null && !data.isEmpty()) {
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
        } catch (Exception e) {
            Log.e(TAG, "Error sending data to JS: " + e.getMessage());
        }
    }

    @Override
    protected void handleOnDestroy() {
        super.handleOnDestroy();
        if (barcodeReceiver != null && isReceiverRegistered) {
            try {
                getActivity().unregisterReceiver(barcodeReceiver);
                isReceiverRegistered = false;
                Log.d(TAG, "Barcode receiver unregistered on destroy");
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering receiver: " + e.getMessage());
            }
        }
    }
}