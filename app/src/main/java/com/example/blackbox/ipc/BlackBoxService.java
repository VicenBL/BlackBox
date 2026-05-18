package com.example.blackbox.ipc;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Messenger;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import com.example.blackbox.adapters.bluetooth.BluetoothGateway;
import com.example.blackbox.adapters.nfc.SimulatedNfcGateway;
import com.example.blackbox.api.BlackBoxSecurity;
import com.example.blackbox.core.ActionHandler;
import com.example.blackbox.core.BlackBoxExecutor;
import com.example.blackbox.core.RequestParser;
import com.example.blackbox.core.RequestRouter;
import com.example.blackbox.handlers.auth.AuthBeginHandler;
import com.example.blackbox.handlers.auth.AuthProveHandler;
import com.example.blackbox.handlers.auth.AuthRefreshHandler;
import com.example.blackbox.handlers.bluetooth.BluetoothGetStatusHandler;
import com.example.blackbox.handlers.nfc.NfcReadSimulatedHandler;
import com.example.blackbox.handlers.ping.PingHandler;
import com.example.blackbox.security.CallerVerifier;
import com.example.blackbox.security.PermissionGuard;
import com.example.blackbox.security.auth.AuthEnforcementMode;
import com.example.blackbox.security.auth.AuthSessionService;
import com.example.blackbox.security.auth.InMemoryNonceStore;
import com.example.blackbox.security.auth.InMemorySessionStore;
import com.example.blackbox.security.auth.backend.AuthBackendConfig;
import com.example.blackbox.security.auth.backend.AuthBackendGateway;
import com.example.blackbox.security.auth.backend.HttpAuthBackendGateway;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class BlackBoxService extends Service {
    private static final String TAG_FLOW = "BlackBoxFlow";

    private HandlerThread inboundThread;
    private RequestDispatcher requestDispatcher;
    private Messenger serviceMessenger;
    private AuthBackendConfig authBackendConfig;

    @Override
    public void onCreate() {
        super.onCreate();

        // Aislamos los mensajes entrantes del hilo principal para que un cliente lento
        // o un parseo pesado no bloquee el ciclo de vida Android.
        inboundThread = new HandlerThread("BlackBox-Inbound");
        inboundThread.start();

        BlackBoxExecutor executor = new BlackBoxExecutor();
        RequestParser requestParser = new RequestParser();
        ResponseMessenger responseMessenger = new ResponseMessenger();

        List<ActionHandler> handlers = new ArrayList<>();
        AuthBackendGateway authBackendGateway = null;
        // La URL del backend se resuelve distinto en físico/emulador y la config es mutable
        // porque el entorno de desarrollo puede actualizar la IP LAN sin reiniciar el servicio.
        if (BlackBoxSecurity.AUTH_BACKEND_ENABLED) {
            String resolvedBaseUrl = resolveAuthBackendBaseUrl();
            authBackendConfig = new AuthBackendConfig(
                    resolvedBaseUrl,
                    BlackBoxSecurity.AUTH_BACKEND_CONNECT_TIMEOUT_MS,
                    BlackBoxSecurity.AUTH_BACKEND_READ_TIMEOUT_MS
            );
            authBackendGateway = new HttpAuthBackendGateway(authBackendConfig);
            Log.i(TAG_FLOW, "AUTH_BACKEND_ENABLED base_url=" + resolvedBaseUrl);
        }

        // Estado auth MVP en memoria: simple y rápido para la PoC, pero se pierde si muere
        // el proceso o el servicio se recrea.
        AuthSessionService authSessionService = new AuthSessionService(
                new InMemorySessionStore(),
                new InMemoryNonceStore(),
                System::currentTimeMillis,
                authBackendGateway,
                BlackBoxSecurity.AUTH_BACKEND_ENABLED
        );
        // Cada acción pública debe declararse en api/ y registrarse aquí con su handler;
        // así el router no conoce detalles de construcción ni dependencias Android.
        handlers.add(new AuthBeginHandler(authSessionService));
        handlers.add(new AuthProveHandler(authSessionService));
        handlers.add(new AuthRefreshHandler(authSessionService));
        handlers.add(new PingHandler());
        handlers.add(new NfcReadSimulatedHandler(new SimulatedNfcGateway()));
        handlers.add(new BluetoothGetStatusHandler(new BluetoothGateway(getApplicationContext())));

        RequestRouter requestRouter = new RequestRouter(handlers);
        PermissionGuard permissionGuard = new PermissionGuard(
                getApplicationContext(),
                BlackBoxSecurity.PERMISSION_BIND_BLACKBOX_SERVICE
        );

        Set<String> allowedPackages = new HashSet<>(BlackBoxSecurity.DEFAULT_ALLOWED_CALLERS);
        // Permitimos el propio paquete para pruebas internas y comandos de desarrollo,
        // además de los clientes explícitos definidos en la política pública.
        allowedPackages.add(getPackageName());
        CallerVerifier callerVerifier = new CallerVerifier(getApplicationContext(), allowedPackages);

        requestDispatcher = new RequestDispatcher(
                requestParser,
                requestRouter,
                executor,
                responseMessenger,
                permissionGuard,
                callerVerifier,
                authSessionService,
                AuthEnforcementMode.ENFORCED
        );

        IncomingMessageHandler incomingMessageHandler =
                new IncomingMessageHandler(inboundThread.getLooper(), requestDispatcher);
        serviceMessenger = new Messenger(incomingMessageHandler);

        Log.d(TAG_FLOW, "SERVICE_CREATED");
    }

    @Override
    public IBinder onBind(Intent intent) {
        // Aunque el manifest exige permiso signature, rechazamos acciones de bind inesperadas
        // para mantener una única entrada IPC documentada.
        if (intent == null || !BlackBoxSecurity.ACTION_BIND_BLACKBOX.equals(intent.getAction())) {
            Log.w(TAG_FLOW, "BIND_REJECTED invalid action");
            return null;
        }

        Log.d(TAG_FLOW, "BIND_ACCEPTED");
        return serviceMessenger.getBinder();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Ruta de control para desarrollo: permite apuntar al mock auth de una LAN dinámica.
        // No forma parte del contrato IPC v1 de clientes finales.
        if (intent != null && BlackBoxSecurity.ACTION_SET_AUTH_BACKEND_URL.equals(intent.getAction())) {
            String requestedUrl = intent.getStringExtra(BlackBoxSecurity.EXTRA_AUTH_BACKEND_URL);
            if (isAllowedBackendUrl(requestedUrl)) {
                persistAuthBackendUrl(requestedUrl);
                if (authBackendConfig != null) {
                    authBackendConfig.setBaseUrl(requestedUrl);
                }
                Log.i(TAG_FLOW, "AUTH_BACKEND_URL_UPDATED value=" + requestedUrl);
            } else {
                Log.w(TAG_FLOW, "AUTH_BACKEND_URL_REJECTED invalid_url=" + requestedUrl);
            }
            return START_NOT_STICKY;
        }

        return super.onStartCommand(intent, flags, startId);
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

    private String resolveAuthBackendBaseUrl() {
        // El override persistido gana prioridad; si no existe, elegimos una URL útil para
        // emulador o dispositivo físico según el entorno detectado.
        SharedPreferences preferences = getSharedPreferences(
                BlackBoxSecurity.AUTH_BACKEND_PREFS,
                Context.MODE_PRIVATE
        );
        String overrideUrl = preferences.getString(BlackBoxSecurity.AUTH_BACKEND_PREFS_URL_KEY, null);
        if (isAllowedBackendUrl(overrideUrl)) {
            return overrideUrl;
        }

        if (isProbablyEmulator()) {
            return BlackBoxSecurity.AUTH_BACKEND_EMULATOR_BASE_URL;
        }

        return BlackBoxSecurity.AUTH_BACKEND_BASE_URL;
    }

    private void persistAuthBackendUrl(String url) {
        SharedPreferences preferences = getSharedPreferences(
                BlackBoxSecurity.AUTH_BACKEND_PREFS,
                Context.MODE_PRIVATE
        );
        preferences.edit().putString(BlackBoxSecurity.AUTH_BACKEND_PREFS_URL_KEY, url).apply();
    }

    private boolean isAllowedBackendUrl(String value) {
        // Solo aceptamos http://host:port explícito porque el network config actual permite
        // cleartext y no queremos persistir valores ambiguos o esquemas inesperados.
        if (TextUtils.isEmpty(value)) {
            return false;
        }

        try {
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            int port = uri.getPort();
            if (!"http".equalsIgnoreCase(scheme)) {
                return false;
            }
            if (TextUtils.isEmpty(host)) {
                return false;
            }
            return port > 0;
        } catch (Exception exception) {
            return false;
        }
    }

    private boolean isProbablyEmulator() {
        // En emulador, 10.0.2.2 apunta al host de desarrollo; en físico se usa la URL LAN
        // configurada para el mock backend.
        String fingerprint = Build.FINGERPRINT != null ? Build.FINGERPRINT : "";
        String model = Build.MODEL != null ? Build.MODEL : "";
        String product = Build.PRODUCT != null ? Build.PRODUCT : "";

        return fingerprint.startsWith("generic")
                || fingerprint.contains("emulator")
                || model.contains("Emulator")
                || model.contains("Android SDK built for x86")
                || product.contains("sdk_gphone")
                || product.contains("emulator");
    }
}
