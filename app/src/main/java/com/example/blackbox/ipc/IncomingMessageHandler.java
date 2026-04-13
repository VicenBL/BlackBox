package com.example.blackbox.ipc;

import android.os.Handler;
import android.os.Looper;
import android.os.Message;

public class IncomingMessageHandler extends Handler {
    private final RequestDispatcher requestDispatcher;

    public IncomingMessageHandler(Looper looper, RequestDispatcher requestDispatcher) {
        super(looper);
        this.requestDispatcher = requestDispatcher;
    }

    @Override
    public void handleMessage(Message msg) {
        requestDispatcher.dispatch(msg);
    }
}
