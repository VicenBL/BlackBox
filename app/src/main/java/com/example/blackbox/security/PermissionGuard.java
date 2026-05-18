package com.example.blackbox.security;

import android.content.Context;
import android.content.pm.PackageManager;

public class PermissionGuard {
    private final Context appContext;
    private final String requiredPermission;

    public PermissionGuard(Context context, String requiredPermission) {
        this.appContext = context.getApplicationContext();
        this.requiredPermission = requiredPermission;
    }

    public boolean hasPermissionForUid(int uid) {
        if (uid <= 0) {
            return false;
        }

        PackageManager packageManager = appContext.getPackageManager();
        // Un UID puede agrupar varios paquetes; validar uno solo podría autorizar
        // o rechazar incorrectamente aplicaciones que comparten identidad Linux.
        String[] packageNames = packageManager.getPackagesForUid(uid);
        if (packageNames == null || packageNames.length == 0) {
            return false;
        }

        // Aceptamos el UID si cualquiera de sus paquetes posee el permiso signature requerido.
        for (String packageName : packageNames) {
            if (packageManager.checkPermission(requiredPermission, packageName)
                    == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
        }

        return false;
    }
}
