package com.example.blackbox.ipc;

import android.os.Bundle;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;

import com.example.blackbox.api.BlackBoxBundleKeys;
import com.example.blackbox.api.BlackBoxMessageCodes;
import com.example.blackbox.api.BlackBoxStatuses;
import com.example.blackbox.model.BlackBoxResult;

public class ResponseMessenger {
    private static final String TAG_FLOW = "BlackBoxFlow";

    public void sendResult(Messenger replyTo, BlackBoxResult result) {
        if (replyTo == null || result == null) {
            return;
        }

        int responseCode = BlackBoxStatuses.ERROR.equals(result.getStatus())
                ? BlackBoxMessageCodes.RESPONSE_ERROR
                : BlackBoxMessageCodes.RESPONSE_RESULT;

        send(replyTo, result, responseCode);
    }

    public void sendAck(Messenger replyTo, String requestId, String message, String dataJson) {
        if (replyTo == null) {
            return;
        }
        send(replyTo, BlackBoxResult.ack(requestId, message, dataJson), BlackBoxMessageCodes.RESPONSE_ACK);
    }

    private void send(Messenger replyTo, BlackBoxResult result, int what) {
        Message message = Message.obtain(null, what);
        Bundle bundle = new Bundle();
        bundle.putString(BlackBoxBundleKeys.REQUEST_ID, result.getRequestId());
        bundle.putString(BlackBoxBundleKeys.STATUS, result.getStatus());
        bundle.putInt(BlackBoxBundleKeys.STATUS_CODE, result.getStatusCode());
        bundle.putString(BlackBoxBundleKeys.MESSAGE, result.getMessage());
        bundle.putString(BlackBoxBundleKeys.DATA_JSON, result.getDataJson());
        bundle.putLong(BlackBoxBundleKeys.ELAPSED_MS, result.getElapsedMs());
        message.setData(bundle);

        try {
            replyTo.send(message);
        } catch (RemoteException exception) {
            Log.e(TAG_FLOW, "RESPONSE_SEND_FAILED", exception);
        }
    }
}
