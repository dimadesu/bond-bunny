package com.dimadesu.bondbunny;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.content.ContextCompat;
import java.util.Locale;

/**
 * Helpers for Android 17+ (API 37+) {@code ACCESS_LOCAL_NETWORK} permission checks and
 * local/private host classification.
 */
final class LocalNetworkPermissionHelper {

    /**
     * Stable string constant for {@code android.Manifest.permission.ACCESS_LOCAL_NETWORK}
     * (introduced in API 37 / Android 17) so references are safe without API-37 inlined-field
     * lint warnings across older SDK levels.
     */
    static final String PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";
    static final int ANDROID_17_API_LEVEL = 37;

    private LocalNetworkPermissionHelper() {}

    static boolean isLocalNetworkPermissionRequired() {
        return Build.VERSION.SDK_INT >= ANDROID_17_API_LEVEL;
    }

    static boolean hasLocalNetworkPermission(Context context) {
        if (!isLocalNetworkPermissionRequired()) {
            return true;
        }
        return ContextCompat.checkSelfPermission(context, PERMISSION_ACCESS_LOCAL_NETWORK)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Returns true when {@code host} refers to a LAN / private / link-local / mDNS address
     * that requires {@code ACCESS_LOCAL_NETWORK} on Android 17+.
     *
     * <p>Note: loopback ({@code localhost}, {@code 127.0.0.0/8}, {@code ::1}) is excluded here
     * because on-device loopback traffic is not LAN traffic; this classifier is used to warn or
     * guard when the configured remote {@code srtla_host} lives on the local network.</p>
     */
    static boolean isLanHost(String host) {
        if (host == null) {
            return false;
        }
        String cleanHost = host.trim();
        if (cleanHost.startsWith("[") && cleanHost.endsWith("]") && cleanHost.length() > 2) {
            cleanHost = cleanHost.substring(1, cleanHost.length() - 1);
        }
        cleanHost = cleanHost.toLowerCase(Locale.ROOT);
        if (cleanHost.isEmpty()
                || cleanHost.equals("localhost")
                || cleanHost.endsWith(".localhost")
                || cleanHost.equals("::1")) {
            return false;
        }
        if (cleanHost.endsWith(".local")) {
            return true;
        }
        // Strip IPv6 zone index if present (e.g. fe80::1%wlan0)
        int zoneIdx = cleanHost.indexOf('%');
        if (zoneIdx > 0) {
            cleanHost = cleanHost.substring(0, zoneIdx);
        }
        if (cleanHost.startsWith("fe80:")
                || (cleanHost.contains(":") && (cleanHost.startsWith("fc") || cleanHost.startsWith("fd")))) {
            return true;
        }

        String[] parts = cleanHost.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].isEmpty()) {
                return false;
            }
            try {
                int val = Integer.parseInt(parts[i]);
                if (val < 0 || val > 255) {
                    return false;
                }
                octets[i] = val;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        // RFC 1918 private IPv4 + RFC 3927 link-local (127.0.0.0/8 loopback excluded)
        return octets[0] == 10
                || (octets[0] == 169 && octets[1] == 254)
                || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                || (octets[0] == 192 && octets[1] == 168);
    }
}
