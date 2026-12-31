package com.wonsa.bydautodoor;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** A user-registered auxiliary Bluetooth tag placed around the car. */
public final class AuxBeacon {
    public static final String[] SLOT_CODES = {"FL", "FC", "FR", "RL", "RC", "RR", "TRUNK"};
    public static final String[] SLOT_LABELS = {"앞 좌", "앞 중", "앞 우", "뒤 좌", "뒤 중", "뒤 우", "트렁크"};

    private static final Set<String> FACTORY_UUIDS = new HashSet<>(Arrays.asList(
            "fda50693-a4e2-4fb1-afcf-c6eb07647825",
            "e2c56db5-dffb-48d2-b060-d0f5a71096e0",
            "b9407f30-f5f8-466e-aff9-25556b57fe6d",
            "74278bda-b644-4520-8f0c-720eaf059935",
            "2f234454-cf6d-4a0f-adf2-f4911ba9ffa6",
            "8492e75f-4fd6-469d-b132-043fe94921d8",
            "23a01af0-232a-4518-9c0e-323fb773f5ef",
            "01122334-4556-6778-899a-abbccddeeff0"
    ));

    public static final class Sample {
        public long t;
        public int rssi;
        public String label = "";

        public Sample() {
        }

        public Sample(long t, int rssi, String label) {
            this.t = t;
            this.rssi = rssi;
            this.label = label == null ? "" : label;
        }
    }

    public String key = "";
    public boolean isIBeacon = false;
    public String uuid = "";
    public int major = 0;
    public int minor = 0;
    public String mac = "";
    public String name = "";
    public String slot = "";
    public String memo = "";
    public boolean factoryDefault = false;
    public final List<Sample> samples = new ArrayList<>();

    public static String ibeaconKey(String uuid, int major, int minor) {
        return "ib|" + (uuid == null ? "" : uuid.toLowerCase(Locale.ROOT)) + "|" + major + "|" + minor;
    }

    public static String macKey(String mac) {
        return "mac|" + (mac == null ? "" : mac.toUpperCase(Locale.ROOT));
    }

    public static boolean isFactoryUuid(String uuid) {
        return uuid != null && FACTORY_UUIDS.contains(uuid.toLowerCase(Locale.ROOT));
    }

    public static String slotLabel(String code) {
        if (code == null || code.isEmpty()) return "자리 미지정";
        for (int i = 0; i < SLOT_CODES.length; i++) {
            if (SLOT_CODES[i].equalsIgnoreCase(code)) return SLOT_LABELS[i];
        }
        return code;
    }

    public static boolean isFrontSlot(String code) {
        return "FL".equals(code) || "FC".equals(code) || "FR".equals(code);
    }

    public static boolean isRearSlot(String code) {
        return "RL".equals(code) || "RC".equals(code) || "RR".equals(code);
    }

    public static boolean isTrunkSlot(String code) {
        return "TRUNK".equals(code);
    }

    public String displayName() {
        return name == null || name.trim().isEmpty() ? "보조 비콘" : name.trim();
    }

    public String shortId() {
        if (isIBeacon) {
            String u = uuid == null ? "?" : uuid;
            String head = u.length() >= 8 ? u.substring(0, 8) : u;
            return head + "… · " + major + "/" + minor;
        }
        return mac == null || mac.isEmpty() ? "?" : mac;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("key", key);
            o.put("isIBeacon", isIBeacon);
            o.put("uuid", uuid == null ? "" : uuid);
            o.put("major", major);
            o.put("minor", minor);
            o.put("mac", mac == null ? "" : mac);
            o.put("name", name == null ? "" : name);
            o.put("slot", slot == null ? "" : slot);
            o.put("memo", memo == null ? "" : memo);
            o.put("factoryDefault", factoryDefault);
            JSONArray arr = new JSONArray();
            for (Sample s : samples) {
                arr.put(new JSONObject().put("t", s.t).put("rssi", s.rssi).put("label", s.label == null ? "" : s.label));
            }
            o.put("samples", arr);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static AuxBeacon fromJson(JSONObject o) {
        if (o == null) return null;
        AuxBeacon b = new AuxBeacon();
        b.key = o.optString("key", "");
        if (b.key.isEmpty()) return null;
        b.isIBeacon = o.optBoolean("isIBeacon", false);
        b.uuid = o.optString("uuid", "");
        b.major = o.optInt("major", 0);
        b.minor = o.optInt("minor", 0);
        b.mac = o.optString("mac", "");
        b.name = o.optString("name", "");
        b.slot = o.optString("slot", "");
        b.memo = o.optString("memo", "");
        b.factoryDefault = o.optBoolean("factoryDefault", isFactoryUuid(b.uuid));
        JSONArray arr = o.optJSONArray("samples");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s != null) b.samples.add(new Sample(s.optLong("t", 0), s.optInt("rssi", -127), s.optString("label", "")));
            }
        }
        return b;
    }

    public static List<AuxBeacon> load(Context ctx) {
        List<AuxBeacon> out = new ArrayList<>();
        String raw = Prefs.str(ctx, Prefs.AUX_BEACONS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                AuxBeacon b = fromJson(arr.optJSONObject(i));
                if (b != null) out.add(b);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    public static void save(Context ctx, List<AuxBeacon> list) {
        JSONArray arr = new JSONArray();
        for (AuxBeacon b : list) arr.put(b.toJson());
        Prefs.put(ctx, Prefs.AUX_BEACONS, arr.toString());
    }

    /**
     * v1.4.2 and older read iBeacon major/minor two bytes too early, so tags registered then were saved under a
     * wrong key. When such a tag is seen again, rewrite its entry with the real major/minor.
     * Returns true when the list was changed (caller should save it).
     */
    public static boolean migrateLegacy(List<AuxBeacon> list, Protocol.RawIBeacon ib) {
        if (list == null || ib == null) return false;
        String key = ibeaconKey(ib.uuidString, ib.major, ib.minor);
        if (find(list, key) != null) return false;
        String legacy = ibeaconKey(ib.uuidString, ib.legacyMajor, ib.legacyMinor);
        if (legacy.equals(key)) return false;
        AuxBeacon old = find(list, legacy);
        if (old == null || !old.isIBeacon) return false;
        old.key = key;
        old.major = ib.major;
        old.minor = ib.minor;
        return true;
    }

    public static AuxBeacon find(List<AuxBeacon> list, String key) {
        if (key == null) return null;
        for (AuxBeacon b : list) {
            if (key.equals(b.key)) return b;
        }
        return null;
    }
}
