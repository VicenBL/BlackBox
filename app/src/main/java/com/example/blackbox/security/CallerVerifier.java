package com.example.blackbox.security;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class CallerVerifier {
    private final Context appContext;
    private final Set<String> allowedPackages;

    public CallerVerifier(Context context, Set<String> allowedPackages) {
        this.appContext = context.getApplicationContext();
        // Congelamos la allowlist para que la política de confianza no cambie
        // accidentalmente después de construir el servicio.
        this.allowedPackages = allowedPackages == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new HashSet<>(allowedPackages));
    }

    public boolean isCallerAllowed(int uid) {
        if (uid <= 0 || allowedPackages.isEmpty()) {
            return false;
        }

        PackageManager packageManager = appContext.getPackageManager();
        String[] packageNames = packageManager.getPackagesForUid(uid);
        if (packageNames == null || packageNames.length == 0) {
            return false;
        }

        return resolveAllowedCallerPackage(uid) != null;
    }

    public String resolveAllowedCallerPackage(int uid) {
        // Este paquete resuelto via PackageManager es el que se propaga al backend auth;
        // no depende de datos enviados por el cliente.
        if (uid <= 0 || allowedPackages.isEmpty()) {
            return null;
        }

        PackageManager packageManager = appContext.getPackageManager();
        String[] packageNames = packageManager.getPackagesForUid(uid);
        if (packageNames == null || packageNames.length == 0) {
            return null;
        }

        for (String packageName : packageNames) {
            if (allowedPackages.contains(packageName)) {
                return packageName;
            }
        }

        return null;
    }

    public String describeCaller(int uid) {
        // Para diagnóstico mostramos todos los paquetes bajo el UID, porque el rechazo
        // puede venir de identidad compartida y no de un único packageName.
        PackageManager packageManager = appContext.getPackageManager();
        String[] packageNames = packageManager.getPackagesForUid(uid);
        if (packageNames == null || packageNames.length == 0) {
            return "desconocido";
        }
        return String.join(",", packageNames);
    }
}
