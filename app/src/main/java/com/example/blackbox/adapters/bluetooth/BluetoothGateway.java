package com.example.blackbox.adapters.bluetooth;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;

import org.json.JSONObject;

public class BluetoothGateway {
    private final Context appContext;

    public BluetoothGateway(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public String getStatusJson() {
        JSONObject data = new JSONObject();

        boolean supported;
        boolean enabled;

        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        supported = adapter != null;

        try {
            enabled = supported && adapter.isEnabled();
        } catch (SecurityException exception) {
            enabled = false;
        }

        try {
            data.put("supported", supported);
            data.put("enabled", enabled);
            data.put("connected", false);
            data.put("connected_device_name", JSONObject.NULL);
            data.put("package", appContext.getPackageName());
        } catch (Exception ignored) {
        }

        return data.toString();
    }
}
