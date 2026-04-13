package com.example.blackbox.ipc;

import android.app.Service;
import android.content.Intent;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Messenger;
import android.util.Log;

import com.example.blackbox.adapters.bluetooth.BluetoothGateway;
import com.example.blackbox.adapters.nfc.SimulatedNfcGateway;
import com.example.blackbox.api.BlackBoxSecurity;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.core.BlackBoxExecutor;
import com.example.blackbox.core.RequestParser;
import com.example.blackbox.core.RequestRouter;
import com.example.blackbox.handlers.bluetooth.BluetoothGetStatusHandler;
import com.example.blackbox.handlers.nfc.NfcReadSimulatedHandler;
import com.example.blackbox.handlers.ping.PingHandler;
import com.example.blackbox.security.CallerVerifier;
import com.example.blackbox.security.PermissionGuard;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BlackBoxService extends Service {
    private static final String TAG_FLOW = "BlackBoxFlow";

    private HandlerThread inboundThread;
    private RequestDispatcher requestDispatcher;
    private Messenger serviceMessenger;

    @Override
    public void onCreate() {
        super.onCreate();

        inboundThread = new HandlerThread("BlackBox-Inbound");
        inboundThread.start();

        BlackBoxExecutor executor = new BlackBoxExecutor();
        RequestParser requestParser = new RequestParser();
        ResponseMessenger responseMessenger = new ResponseMessenger();

        List<ActionHandler> handlers = new ArrayList<>();
        handlers.add(new PingHandler());
        handlers.add(new NfcReadSimulatedHandler(new SimulatedNfcGateway()));
        handlers.add(new BluetoothGetStatusHandler(new BluetoothGateway(getApplicationContext())));

        RequestRouter requestRouter = new RequestRouter(handlers);
        PermissionGuard permissionGuard = new PermissionGuard(
                getApplicationContext(),
                BlackBoxSecurity.PERMISSION_BIND_BLACKBOX_SERVICE
        );

        Set<String> allowedPackages = new HashSet<>(BlackBoxSecurity.DEFAULT_ALLOWED_CALLERS);
        allowedPackages.add(getPackageName());
        CallerVerifier callerVerifier = new CallerVerifier(getApplicationContext(), allowedPackages);

        requestDispatcher = new RequestDispatcher(
                requestParser,
                requestRouter,
                executor,
                responseMessenger,
                permissionGuard,
                callerVerifier
        );

        IncomingMessageHandler incomingMessageHandler =
                new IncomingMessageHandler(inboundThread.getLooper(), requestDispatcher);
        serviceMessenger = new Messenger(incomingMessageHandler);

        Log.d(TAG_FLOW, "SERVICE_CREATED");
    }

    @Override
    public IBinder onBind(Intent intent) {
        if (intent == null || !BlackBoxSecurity.ACTION_BIND_BLACKBOX.equals(intent.getAction())) {
            Log.w(TAG_FLOW, "BIND_REJECTED invalid action");
            return null;
        }

        Log.d(TAG_FLOW, "BIND_ACCEPTED");
        return serviceMessenger.getBinder();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (requestDispatcher != null) {
            requestDispatcher.shutdown();
        }

        if (inboundThread != null) {
            inboundThread.quitSafely();
        }
        Log.d(TAG_FLOW, "SERVICE_DESTROYED");
    }
}
