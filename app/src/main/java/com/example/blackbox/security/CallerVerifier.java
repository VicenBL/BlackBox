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

        for (String packageName : packageNames) {
            if (allowedPackages.contains(packageName)) {
                return true;
            }
        }

        return false;
    }

    public String describeCaller(int uid) {
        PackageManager packageManager = appContext.getPackageManager();
        String[] packageNames = packageManager.getPackagesForUid(uid);
        if (packageNames == null || packageNames.length == 0) {
            return "desconocido";
        }
        return String.join(",", packageNames);
    }
}
