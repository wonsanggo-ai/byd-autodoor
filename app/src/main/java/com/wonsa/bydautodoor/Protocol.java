package com.wonsa.bydautodoor;

import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Protocol {
    public static final String CMD_SERVICE_UUID = "4d18c0de-0f04-4fcc-8c24-75f4ca8cbe91";
    public static final String CMD_CHAR_UUID = "4d18c0d1-0f04-4fcc-8c24-75f4ca8cbe91";
    public static final String CMD_STATUS_UUID = "4d18c0d2-0f04-4fcc-8c24-75f4ca8cbe91";
    public static final String CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb";
    public static final UUID FALLBACK_BEACON_UUID = UUID.fromString("4d181ce0-0f04-4fcc-8c24-75f4ca8cbe91");

    private static final byte[] UUID_NAMESPACE = {
            (byte) 0xE4, (byte) 0xB2, (byte) 0xB7, (byte) 0xA0, 0x3F, 0x54, 0x4B, 0x0E,
            (byte) 0x9C, 0x1A, 0x6D, 0x1B, (byte) 0x8A, 0x2F, 0x4C, 0x33
    };

    private Protocol() {
    }

    public static UUID beaconUuidForVin(String vin) {
        if (vin == null || vin.isEmpty()) {
            return FALLBACK_BEACON_UUID;
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(UUID_NAMESPACE);
            md.update(("BYD-AUTODOOR:" + vin.toUpperCase(Locale.ROOT)).getBytes(StandardCharsets.UTF_8));
            byte[] d = md.digest();
            d[6] = (byte) ((d[6] & 0x0F) | 0x50);
            d[8] = (byte) ((d[8] & 0x3F) | 0x80);
            ByteBuffer bb = ByteBuffer.wrap(d, 0, 16);
            return new UUID(bb.getLong(), bb.getLong());
        } catch (Exception e) {
            return FALLBACK_BEACON_UUID;
        }
    }

    public static boolean isValidVin(String vin) {
        if (vin == null) return false;
        String v = vin.trim().toUpperCase(Locale.ROOT);
        if (v.length() != 17) return false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z')) || c == 'I' || c == 'O' || c == 'Q') {
                return false;
            }
        }
        return true;
    }

    public static String buildCommandJson(String pairKey, String authUuid, String action, String paramsJson) throws Exception {
        String nonce = randomHex(16);
        long ts = System.currentTimeMillis();
        String praw = (paramsJson == null || paramsJson.isEmpty()) ? "{}" : paramsJson;
        String csig = hmacHex(pairKey, action + "|" + praw + "|" + nonce + "|" + ts);
        JSONObject o = new JSONObject();
        o.put("auth", authUuid.toLowerCase(Locale.ROOT));
        o.put("action", action);
        o.put("praw", praw);
        o.put("nonce", nonce);
        o.put("ts", ts);
        o.put("csig", csig);
        return o.toString();
    }

    public static String hmacHex(String key, String message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return toHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
    }

    public static String keyFingerprint(String key) {
        if (key == null || key.isEmpty()) return "";
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format(Locale.ROOT, "%02x", h[i]));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    public static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return toHex(b);
    }

    public static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
        return sb.toString();
    }

    public static final class Beacon {
        public final UUID uuid;
        public final String uuidString;
        public final int major;
        public final int minor;
        public final int txPower;
        public final int rssi;

        Beacon(UUID uuid, int major, int minor, int txPower, int rssi) {
            this.uuid = uuid;
            this.uuidString = uuid.toString();
            this.major = major;
            this.minor = minor;
            this.txPower = txPower;
            this.rssi = rssi;
        }

        public boolean locked() {
            return (minor & 0x0C) == 0x0C;
        }

        public boolean unlocked() {
            return (minor & 0x0C) == 0x08;
        }

        public boolean driving() {
            return (minor & 0x02) != 0;
        }

        public boolean anyDoorOpen() {
            return (minor & 0x01) != 0;
        }
    }

    /** Any valid iBeacon advertisement payload (manufacturer id 0x004C already stripped). */
    public static final class RawIBeacon {
        public final UUID uuid;
        public final String uuidString;
        public final int major;
        public final int minor;
        public final int txPower;
        public final int rssi;
        /** major/minor as v1.4.2 and older mis-read them (2 bytes too early); only for migrating saved aux keys. */
        public final int legacyMajor;
        public final int legacyMinor;

        RawIBeacon(UUID uuid, int major, int minor, int txPower, int rssi, int legacyMajor, int legacyMinor) {
            this.uuid = uuid;
            this.uuidString = uuid.toString();
            this.major = major;
            this.minor = minor;
            this.txPower = txPower;
            this.rssi = rssi;
            this.legacyMajor = legacyMajor;
            this.legacyMinor = legacyMinor;
        }

        /**
         * The relay's status word (bit15 always set), or -1 when this is not a relay-style payload.
         * The relay puts it in minor; major is accepted too so a relay build that uses major keeps working.
         */
        public int relayStatus() {
            if ((minor & 0x8000) != 0) return minor;
            if ((major & 0x8000) != 0) return major;
            return -1;
        }

        /** True when the advertisement looks like the head-unit relay beacon rather than an aux tag. */
        public boolean isRelayLike(String vin) {
            if (relayStatus() < 0) return false;
            boolean uuidMatch = uuid.equals(FALLBACK_BEACON_UUID) || uuid.equals(beaconUuidForVin(vin));
            return txPower == 0xC5 || uuidMatch;
        }
    }

    /**
     * Parses an iBeacon manufacturer payload.
     * Layout: 02 15 <uuid16> <major2> <minor2> <txPower1>  (uuid = d[2..17], major = d[18..19], minor = d[20..21], tx = d[22]).
     */
    public static RawIBeacon parseAnyIBeacon(byte[] d, int rssi) {
        if (d == null || d.length < 22) return null;
        if ((d[0] & 0xFF) != 0x02 || (d[1] & 0xFF) != 0x15) return null;
        ByteBuffer bb = ByteBuffer.wrap(d, 2, 16);
        UUID uuid = new UUID(bb.getLong(), bb.getLong());
        int major = ((d[18] & 0xFF) << 8) | (d[19] & 0xFF);
        int minor = ((d[20] & 0xFF) << 8) | (d[21] & 0xFF);
        int tx = d.length >= 23 ? (d[22] & 0xFF) : -1;
        int legacyMajor = ((d[16] & 0xFF) << 8) | (d[17] & 0xFF);
        return new RawIBeacon(uuid, major, minor, tx, rssi, legacyMajor, major);
    }

    /**
     * Parses the relay's iBeacon manufacturer payload (company id 0x004C excluded already).
     * The returned Beacon.minor is the relay status word (bit15 set, lock/driving/door bits below).
     */
    public static Beacon parseIBeacon(byte[] d, String vin, int rssi) {
        RawIBeacon r = parseAnyIBeacon(d, rssi);
        if (r == null || !r.isRelayLike(vin)) return null;
        int status = r.relayStatus();
        int other = status == r.minor ? r.major : r.minor;
        return new Beacon(r.uuid, other, status, r.txPower, rssi);
    }

    public static String describeLockState(int minor, boolean recent) {
        if (!recent) return "잠금 상태 알 수 없음";
        if ((minor & 0x0C) == 0x0C) return "잠김";
        if ((minor & 0x0C) == 0x08) return "열림";
        return "잠금 상태 알 수 없음";
    }
}
