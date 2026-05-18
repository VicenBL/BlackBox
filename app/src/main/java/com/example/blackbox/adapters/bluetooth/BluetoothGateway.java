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

        // null significa que el dispositivo o perfil Android no expone Bluetooth.
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        supported = adapter != null;

        try {
            enabled = supported && adapter.isEnabled();
        } catch (SecurityException exception) {
            // Si faltan permisos runtime de Bluetooth, degradamos a disabled en vez de
            // romper el contrato IPC con una excepción Android.
            enabled = false;
        }

        try {
            data.put("supported", supported);
            data.put("enabled", enabled);
            // MVP: todavía no inspecciona dispositivos conectados, solo estado general.
            data.put("connected", false);
            data.put("connected_device_name", JSONObject.NULL);
            data.put("package", appContext.getPackageName());
        } catch (Exception ignored) {
        }

        return data.toString();
    }
}
