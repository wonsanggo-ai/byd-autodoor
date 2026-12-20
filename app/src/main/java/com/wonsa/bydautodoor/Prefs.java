package com.wonsa.bydautodoor;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String FILE = "autodoor_prefs";

    public static final String PAIR_DEV = "pair_dev";
    public static final String PAIR_KEY = "pair_key";
    public static final String VIN = "vin";
    public static final String PAIRED_AT = "paired_at";
    public static final String SERVICE_ON = "service_on";

    public static final String AUTO_UNLOCK = "auto_unlock";
    public static final String AUTO_LOCK = "auto_lock";
    public static final String ONLY_IF_LOCKED = "only_if_locked";
    public static final String SKIP_DRIVING = "skip_driving";
    public static final String SKIP_LOCK_WHEN_BT = "skip_lock_when_bt";

    public static final String NEAR_RSSI = "near_rssi";
    public static final String FAR_RSSI = "far_rssi";
    public static final String NEAR_HOLD_MS = "near_hold_ms";
    public static final String FAR_TIMEOUT_S = "far_timeout_s";
    public static final String UNLOCK_DELAY_MS = "unlock_delay_ms";
    public static final String LOCK_DELAY_S = "lock_delay_s";
    public static final String COOLDOWN_S = "cooldown_s";

    public static final String LAST_RELAY_IP = "last_relay_ip";
    public static final String PAIR_MODE = "pair_mode";
    public static final String PAIR_VIN_SAVED = "pair_vin_saved";
    public static final String PAIR_LAST_DEBUG = "pair_last_debug";

    public static final String AUX_BEACONS = "aux_beacons";
    public static final String AUX_APPROACH_ON = "aux_approach_on";
    public static final String AUX_NEAR_RSSI = "aux_near_rssi";
    public static final String AUX_BOOST_DB = "aux_boost_db";
    public static final String AUX_HOLD_ON = "aux_hold_on";
    public static final String AUX_HOLD_RSSI = "aux_hold_rssi";

    public static final String BYD_UID = "byd_uid";
    public static final String BYD_SIGN = "byd_sign";
    public static final String BYD_ENC = "byd_enc";
    public static final String BYD_EMAIL = "byd_email";

    public static final String UPDATE_LAST_CHECK = "update_last_check";
    public static final String UPDATE_LAST_NOTIFIED = "update_last_notified";
    public static final String UPDATE_CACHE_JSON = "update_cache_json";
    public static final String UPDATE_PENDING_JSON = "update_pending_json";

    private Prefs() {
    }

    public static SharedPreferences sp(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String str(Context c, String k, String def) {
        return sp(c).getString(k, def);
    }

    public static int integer(Context c, String k, int def) {
        return sp(c).getInt(k, def);
    }

    public static boolean bool(Context c, String k, boolean def) {
        return sp(c).getBoolean(k, def);
    }

    public static void put(Context c, String k, String v) {
        sp(c).edit().putString(k, v).apply();
    }

    public static void putInt(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    public static void putBool(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    public static boolean isPaired(Context c) {
        return !str(c, PAIR_KEY, "").isEmpty();
    }

    public static boolean serviceOn(Context c) {
        return bool(c, SERVICE_ON, false);
    }
}
