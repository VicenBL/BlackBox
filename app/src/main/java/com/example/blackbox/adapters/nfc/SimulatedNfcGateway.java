package com.example.blackbox.adapters.nfc;

import org.json.JSONObject;

public class SimulatedNfcGateway implements NfcGateway {
    @Override
    public String readSimulated(int delayMs) throws InterruptedException {
        if (delayMs > 0) {
            Thread.sleep(delayMs);
        }

        JSONObject data = new JSONObject();
        try {
            data.put("uid", "04:A1:B2:C3:D4");
            data.put("tag_type", "MIFARE_CLASSIC");
            data.put("payload", "SIMULATED_NFC_PAYLOAD");
            data.put("read_at_ms", System.currentTimeMillis());
        } catch (Exception ignored) {
        }
        return data.toString();
    }
}
