package com.example.blackbox.security.auth.backend;

import com.example.blackbox.api.BlackBoxSecurity;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class HttpAuthBackendGateway implements AuthBackendGateway {
    private final AuthBackendConfig config;

    public HttpAuthBackendGateway(AuthBackendConfig config) {
        this.config = config;
    }

    // Solicita al backend el desafío inicial; la respuesta se convertirá en sesión y nonce
    // locales para mantener replay y expiración bajo control del servicio.
    @Override
    public AuthBackendModels.ChallengeResponse challenge(AuthBackendModels.ChallengeRequest request) throws IOException {
        JSONObject payload = new JSONObject();
        putOrThrow(payload, "client_instance_id", request.clientInstanceId);
        putOrThrow(payload, "caller_package", request.callerPackage);
        putOrThrow(payload, "requested_at_ms", request.requestedAtMs);

        JSONObject body = postJson("/auth/challenge", payload);
        return new AuthBackendModels.ChallengeResponse(
                body.optBoolean("ok"),
                body.optString("session_id", null),
                body.optString("nonce", null),
                body.optLong("nonce_ttl_ms", 0L),
                body.optLong("session_ttl_ms", 0L)
        );
    }

    // Verifica el proof contra el backend durante auth.prove y devuelve next_seq/TTL
    // para alinear el estado local con la autoridad remota.
    @Override
    public AuthBackendModels.VerifyResponse verify(AuthBackendModels.VerifyRequest request) throws IOException {
        JSONObject payload = new JSONObject();
        putOrThrow(payload, "session_id", request.sessionId);
        putOrThrow(payload, "client_instance_id", request.clientInstanceId);
        putOrThrow(payload, "nonce", request.nonce);
        putOrThrow(payload, "proof", request.proof);
        putOrThrow(payload, "seq", request.seq);
        putOrThrow(payload, "requested_at_ms", request.requestedAtMs);

        JSONObject body = postJson("/auth/verify", payload);
        return new AuthBackendModels.VerifyResponse(
                body.optBoolean("ok"),
                body.optString("auth_state", null),
                body.optString("session_id", null),
                body.optLong("next_seq", 0L),
                body.optLong("session_expires_at_ms", 0L),
                body.optString("error_code", null)
        );
    }

    // Extiende una sesión autenticada existente; no crea identidad nueva, solo confirma
    // que el seq actual sigue siendo válido para el backend.
    @Override
    public AuthBackendModels.RefreshResponse refresh(AuthBackendModels.RefreshRequest request) throws IOException {
        JSONObject payload = new JSONObject();
        putOrThrow(payload, "session_id", request.sessionId);
        putOrThrow(payload, "seq", request.seq);
        putOrThrow(payload, "requested_at_ms", request.requestedAtMs);

        JSONObject body = postJson("/auth/refresh", payload);
        return new AuthBackendModels.RefreshResponse(
                body.optBoolean("ok"),
                body.optString("session_id", null),
                body.optLong("session_expires_at_ms", 0L),
                body.optLong("next_seq", 0L),
                body.optString("error_code", null)
        );
    }

    private JSONObject postJson(String path, JSONObject payload) throws IOException {
        // Normalizamos errores de red, JSON y HTTP como IOException para que la capa auth
        // los traduzca a status codes públicos sin filtrar detalles internos.
        IOException lastException = null;
        for (String baseUrl : resolveBaseUrlCandidates()) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(baseUrl + path);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(config.getConnectTimeoutMs());
                connection.setReadTimeout(config.getReadTimeoutMs());
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);

                try (OutputStream os = connection.getOutputStream()) {
                    os.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                }

                int status = connection.getResponseCode();
                // Respuestas no-2xx pueden traer JSON de error estructurado, por eso leemos
                // errorStream antes de decidir cómo mapear el fallo.
                InputStream stream = status >= 200 && status < 300
                        ? connection.getInputStream()
                        : connection.getErrorStream();
                String responseBody = readAll(stream);

                if (responseBody == null || responseBody.trim().isEmpty()) {
                    throw new IOException("Respuesta vacía del backend auth");
                }

                return new JSONObject(responseBody);
            } catch (Exception exception) {
                if (exception instanceof IOException) {
                    lastException = (IOException) exception;
                } else {
                    lastException = new IOException("Error al invocar backend auth", exception);
                }
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }

        if (lastException != null) {
            throw lastException;
        }
        throw new IOException("No fue posible invocar backend auth");
    }

    private List<String> resolveBaseUrlCandidates() {
        // Orden de recuperación para desarrollo: override/config actual, URL física,
        // emulador y localhost, sin duplicados para no repetir intentos.
        Set<String> ordered = new LinkedHashSet<>();
        ordered.add(config.getBaseUrl());

        ordered.add(BlackBoxSecurity.AUTH_BACKEND_BASE_URL);
        ordered.add(BlackBoxSecurity.AUTH_BACKEND_EMULATOR_BASE_URL);
        ordered.add(BlackBoxSecurity.AUTH_BACKEND_LOCALHOST_BASE_URL);

        return new ArrayList<>(ordered);
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return null;
        }

        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
        }
        return builder.toString();
    }

    private static void putOrThrow(JSONObject payload, String key, Object value) throws IOException {
        // Construir el JSON forma parte del contrato del gateway; si falla, se informa
        // como problema de integración igual que una llamada HTTP fallida.
        try {
            payload.put(key, value);
        } catch (Exception exception) {
            throw new IOException("No se pudo construir payload JSON para clave=" + key, exception);
        }
    }
}
