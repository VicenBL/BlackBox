package com.example.blackbox.handlers.nfc;

import com.example.blackbox.adapters.nfc.NfcGateway;
import com.example.blackbox.api.BlackBoxActions;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.model.BlackBoxRequest;
import com.example.blackbox.model.BlackBoxResult;

import org.json.JSONObject;

public class NfcReadSimulatedHandler implements ActionHandler {
    private static final int DEFAULT_DELAY_MS = 300;

    private final NfcGateway nfcGateway;

    public NfcReadSimulatedHandler(NfcGateway nfcGateway) {
        this.nfcGateway = nfcGateway;
    }

    @Override
    public String action() {
        return BlackBoxActions.NFC_READ_SIMULATED;
    }

    @Override
    public BlackBoxResult handle(BlackBoxRequest request) throws Exception {
        JSONObject payload = new JSONObject(request.getPayloadJson());
        // El delay viene del cliente solo para simular latencia; se acota para evitar
        // sleeps negativos o ocupar workers durante demasiado tiempo.
        int delayMs = payload.optInt("simulate_delay_ms", DEFAULT_DELAY_MS);
        if (delayMs < 0) {
            delayMs = 0;
        }
        if (delayMs > 5_000) {
            delayMs = 5_000;
        }

        // El handler no fabrica la lectura: delega la simulación al gateway y solo
        // adapta el resultado al contrato BlackBoxResult.
        String dataJson = nfcGateway.readSimulated(delayMs);
        return BlackBoxResult.success(
                request.getRequestId(),
                "Lectura NFC simulada correcta",
                dataJson,
                0L
        );
    }
}
