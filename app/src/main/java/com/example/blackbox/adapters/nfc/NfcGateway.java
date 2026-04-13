package com.example.blackbox.adapters.nfc;

public interface NfcGateway {
    String readSimulated(int delayMs) throws InterruptedException;
}
