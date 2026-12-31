package com.wonsa.bydautodoor;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * Runtime permissions needed to receive the relay's iBeacon.
 *
 * Android 12+ drops iBeacon/Eddystone advertisements from scan results for apps that declare
 * BLUETOOTH_SCAN with "neverForLocation", so the app must hold real location permission instead,
 * and the system location switch must be on.
 */
public final class Perms {
    public static final String BG_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION";

    private Perms() {
    }

    private static boolean has(Context c, String p) {
        return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean bluetooth(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return has(c, "android.permission.BLUETOOTH_SCAN") && has(c, "android.permission.BLUETOOTH_CONNECT");
    }

    public static boolean fineLocation(Context c) {
        return has(c, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    /** Everything a BLE scan needs to actually deliver beacon results. */
    public static boolean scan(Context c) {
        return bluetooth(c) && fineLocation(c);
    }

    public static boolean notifications(Context c) {
        return Build.VERSION.SDK_INT < 33 || has(c, "android.permission.POST_NOTIFICATIONS");
    }

    /** "Allow all the time" — needed for detection after reboot / when the app was not opened first. */
    public static boolean backgroundLocation(Context c) {
        return Build.VERSION.SDK_INT < 29 || has(c, BG_LOCATION);
    }

    /** False when the system-wide location switch is off (scans then return nothing). */
    public static boolean locationEnabled(Context c) {
        if (Build.VERSION.SDK_INT < 28) return true;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            return lm == null || lm.isLocationEnabled();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Permissions to request in one dialog round (background location must be asked separately). */
    public static String[] missing(Context c, boolean withNotifications) {
        List<String> l = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (!has(c, "android.permission.BLUETOOTH_SCAN")) l.add("android.permission.BLUETOOTH_SCAN");
            if (!has(c, "android.permission.BLUETOOTH_CONNECT")) l.add("android.permission.BLUETOOTH_CONNECT");
        }
        if (!fineLocation(c)) {
            // Android 12+ ignores a FINE request unless COARSE is requested with it.
            l.add(Manifest.permission.ACCESS_FINE_LOCATION);
            l.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (withNotifications && !notifications(c)) l.add("android.permission.POST_NOTIFICATIONS");
        return l.toArray(new String[0]);
    }
}
