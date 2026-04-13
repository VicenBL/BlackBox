package com.example.blackbox.handlers.bluetooth;

import com.example.blackbox.adapters.bluetooth.BluetoothGateway;
import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

public class BluetoothGetStatusHandler implements ActionHandler {
    private final BluetoothGateway bluetoothGateway;

    public BluetoothGetStatusHandler(BluetoothGateway bluetoothGateway) {
        this.bluetoothGateway = bluetoothGateway;
    }

    @Override
    public String action() {
        return BlackBoxActions.BLUETOOTH_GET_STATUS;
    }

    @Override
    public BlackBoxResult handle(BlackBoxRequest request) {
        return BlackBoxResult.success(
                request.getRequestId(),
                "Estado Bluetooth obtenido",
                bluetoothGateway.getStatusJson(),
                0L
        );
    }
}
