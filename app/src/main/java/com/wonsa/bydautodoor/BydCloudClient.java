package com.wonsa.bydautodoor;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** BYD cloud client: login + vehicle list (ported from LinkLock's BydCloud/Bangcle codec for interoperability). */
public final class BydCloudClient {
    private static final String BASE_URL = "https://dilinkappoversea-kr-ali.byd.auto";
    private static final String APP_NAME_LEGACY = "pyBYD+0.1.dev2+ge0a1f5e27";
    private static final String APP_NAME_NEW = "BYD";
    private static final String COUNTRY = "KR";
    private static final String LANG = "ko";
    private static final String TIMEZONE = "Asia/Seoul";

    private final BangcleCodec codec;
    private final Map<String, String> dp = new LinkedHashMap<>();
    public String userId = "";
    public String signToken = "";
    public String encryToken = "";
    private boolean newMethod = false;

    public static final class LoginResult {
        public final boolean ok;
        public final String userId;
        public final String error;

        LoginResult(boolean ok, String userId, String error) {
            this.ok = ok;
            this.userId = userId;
            this.error = error;
        }
    }

    public static final class Vehicle {
        public final String vin;
        public final String name;
        public final JSONObject raw;

        Vehicle(String vin, String name, JSONObject raw) {
            this.vin = vin;
            this.name = name;
            this.raw = raw;
        }
    }

    public BydCloudClient(Context ctx) {
        codec = new BangcleCodec(BangcleTables.load(ctx));
        dp.put("ostype", "and");
        dp.put("imei", "BANGCLE01234");
        dp.put("mac", "00:00:00:00:00:00");
        dp.put("model", "POCO F1");
        dp.put("sdk", "35");
        dp.put("mod", "Xiaomi");
        dp.put("imeiMD5", "00000000000000000000000000000000");
        dp.put("mobileBrand", "XIAOMI");
        dp.put("mobileModel", "POCO F1");
        dp.put("deviceType", "0");
        dp.put("networkType", "wifi");
        dp.put("osType", "15");
        dp.put("osVersion", "35");
        dp.put("appInnerVersion", "322");
        dp.put("appVersion", "3.2.2");
    }

    public static boolean isLoggedIn(Context c) {
        return !Prefs.str(c, Prefs.BYD_SIGN, "").isEmpty() && !Prefs.str(c, Prefs.BYD_ENC, "").isEmpty()
                && !Prefs.str(c, Prefs.BYD_UID, "").isEmpty();
    }

    public static BydCloudClient fromPrefs(Context c) {
        BydCloudClient cl = new BydCloudClient(c);
        cl.userId = Prefs.str(c, Prefs.BYD_UID, "");
        cl.signToken = Prefs.str(c, Prefs.BYD_SIGN, "");
        cl.encryToken = Prefs.str(c, Prefs.BYD_ENC, "");
        String email = Prefs.str(c, Prefs.BYD_EMAIL, "");
        if (!email.isEmpty()) cl.dp.put("imeiMD5", BydCrypto.md5Hex(email));
        return cl;
    }

    public static void saveSession(Context c, BydCloudClient cl, String identifier) {
        Prefs.put(c, Prefs.BYD_UID, cl.userId);
        Prefs.put(c, Prefs.BYD_SIGN, cl.signToken);
        Prefs.put(c, Prefs.BYD_ENC, cl.encryToken);
        Prefs.put(c, Prefs.BYD_EMAIL, identifier == null ? "" : identifier);
    }

    public static void clearSession(Context c) {
        Prefs.put(c, Prefs.BYD_UID, "");
        Prefs.put(c, Prefs.BYD_SIGN, "");
        Prefs.put(c, Prefs.BYD_ENC, "");
        Prefs.put(c, Prefs.BYD_EMAIL, "");
    }

    // ===================== account =====================

    public LoginResult login(String identifier, String password) {
        LoginResult r = loginOnce(identifier, password, newMethod);
        if (!r.ok && r.error != null && r.error.startsWith("1001") && !newMethod) {
            newMethod = true;
            LoginResult r2 = loginOnce(identifier, password, true);
            if (r2.ok) return r2;
            return new LoginResult(false, null, r2.error + " [legacy: " + r.error + "]");
        }
        return r;
    }

    private LoginResult loginOnce(String identifier, String password, boolean useNewAppName) {
        try {
            Map<String, String> buildDeviceMap = dp;
            buildDeviceMap.put("imeiMD5", BydCrypto.md5Hex(identifier));
            String ts = String.valueOf(System.currentTimeMillis());
            String rnd = rnd(32);
            List<Object[]> inner = new ArrayList<>();
            inner.add(new Object[]{"agreeStatus", "0"});
            inner.add(new Object[]{"agreementType", "[1,2]"});
            inner.add(new Object[]{"appInnerVersion", nn(buildDeviceMap.get("appInnerVersion"))});
            inner.add(new Object[]{"appVersion", nn(buildDeviceMap.get("appVersion"))});
            inner.add(new Object[]{"deviceName", nn(buildDeviceMap.get("mobileBrand")) + " " + nn(buildDeviceMap.get("mobileModel"))});
            inner.add(new Object[]{"deviceType", nn(buildDeviceMap.get("deviceType"))});
            inner.add(new Object[]{"imeiMD5", nn(buildDeviceMap.get("imeiMD5"))});
            inner.add(new Object[]{"isAuto", "0"});
            inner.add(new Object[]{"mobileBrand", nn(buildDeviceMap.get("mobileBrand"))});
            inner.add(new Object[]{"mobileModel", nn(buildDeviceMap.get("mobileModel"))});
            inner.add(new Object[]{"networkType", nn(buildDeviceMap.get("networkType"))});
            inner.add(new Object[]{"osType", nn(buildDeviceMap.get("osType"))});
            inner.add(new Object[]{"osVersion", nn(buildDeviceMap.get("osVersion"))});
            inner.add(new Object[]{"random", rnd});
            inner.add(new Object[]{"softType", "1"});
            inner.add(new Object[]{"timeStamp", ts});
            inner.add(new Object[]{"timeZone", TIMEZONE});
            String sortedJson = toSortedJson(inner);
            String pwdKey = BydCrypto.pwdLoginKey(password);
            String encryData = BydCrypto.aesEncryptHex(sortedJson, pwdKey);

            List<String[]> pairs = new ArrayList<>();
            for (Object[] kv : inner) {
                if (kv[1] instanceof String) pairs.add(new String[]{(String) kv[0], (String) kv[1]});
            }
            String appName = useNewAppName ? APP_NAME_NEW : APP_NAME_LEGACY;
            pairs.add(new String[]{"appName", appName});
            pairs.add(new String[]{"countryCode", COUNTRY});
            pairs.add(new String[]{"functionType", "pwdLogin"});
            pairs.add(new String[]{"identifier", identifier});
            pairs.add(new String[]{"identifierType", "0"});
            pairs.add(new String[]{"language", LANG});
            pairs.add(new String[]{"reqTimestamp", ts});
            String sign = BydCrypto.sha1Mixed(BydCrypto.buildSignString(buildSignPairs(pairs), BydCrypto.md5Hex(password)));

            List<Object[]> outer = new ArrayList<>();
            outer.add(new Object[]{"appName", appName});
            outer.add(new Object[]{"countryCode", COUNTRY});
            outer.add(new Object[]{"encryData", encryData});
            outer.add(new Object[]{"functionType", "pwdLogin"});
            outer.add(new Object[]{"identifier", identifier});
            outer.add(new Object[]{"identifierType", "0"});
            outer.add(new Object[]{"imeiMD5", nn(buildDeviceMap.get("imeiMD5"))});
            outer.add(new Object[]{"isAuto", "0"});
            outer.add(new Object[]{"language", LANG});
            outer.add(new Object[]{"reqTimestamp", ts});
            outer.add(new Object[]{"sign", sign});
            outer.add(new Object[]{"signKey", password});
            outer.add(new Object[]{"ostype", nn(buildDeviceMap.get("ostype"))});
            outer.add(new Object[]{"imei", nn(buildDeviceMap.get("imei"))});
            outer.add(new Object[]{"mac", nn(buildDeviceMap.get("mac"))});
            outer.add(new Object[]{"model", nn(buildDeviceMap.get("model"))});
            outer.add(new Object[]{"sdk", nn(buildDeviceMap.get("sdk"))});
            outer.add(new Object[]{"mod", nn(buildDeviceMap.get("mod"))});
            outer.add(new Object[]{"serviceTime", ts});
            String checkcode = BydCrypto.computeCheckcode(toSortedJson(outer));
            List<Object[]> outer2 = new ArrayList<>(outer);
            outer2.add(new Object[]{"checkcode", checkcode});
            JSONObject post = post("/app/account/login", codec.encodeEnvelope(toSortedJson(outer2)));
            String code = post.optString("code", "0");
            if (!"0".equals(code)) {
                return new LoginResult(false, null, code + ": " + post.optString("message", "Unknown error"));
            }
            String respondData = post.optString("respondData", "");
            if (respondData.isEmpty()) return new LoginResult(false, null, "No respondData");
            JSONObject token = new JSONObject(BydCrypto.aesDecryptUtf8(respondData, pwdKey)).optJSONObject("token");
            if (token == null) return new LoginResult(false, null, "No token");
            userId = token.optString("userId", "");
            signToken = token.optString("signToken", "");
            encryToken = token.optString("encryToken", "");
            dp.put("imeiMD5", BydCrypto.md5Hex(identifier));
            return new LoginResult(true, userId, null);
        } catch (Throwable t) {
            return new LoginResult(false, null, "Error: " + t.getMessage());
        }
    }

    public List<Vehicle> fetchVehicles() throws Exception {
        String ts = String.valueOf(System.currentTimeMillis());
        String rnd = rnd(16);
        List<Object[]> inner = new ArrayList<>();
        inner.add(new Object[]{"deviceType", nn(dp.get("deviceType"))});
        inner.add(new Object[]{"imeiMD5", nn(dp.get("imeiMD5"))});
        inner.add(new Object[]{"networkType", nn(dp.get("networkType"))});
        inner.add(new Object[]{"random", rnd});
        inner.add(new Object[]{"timeStamp", ts});
        inner.add(new Object[]{"version", nn(dp.get("appInnerVersion"))});
        String encKey = BydCrypto.md5Hex(encryToken);
        String aesEncryptHex = BydCrypto.aesEncryptHex(toSortedJson(inner), encKey);
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        for (Object[] kv : inner) {
            if (kv[1] instanceof String) linkedHashMap.put((String) kv[0], (String) kv[1]);
        }
        linkedHashMap.put("countryCode", COUNTRY);
        linkedHashMap.put("identifier", userId);
        linkedHashMap.put("imeiMD5", nn(dp.get("imeiMD5")));
        linkedHashMap.put("language", LANG);
        linkedHashMap.put("reqTimestamp", ts);
        List<String[]> arrayList2 = new ArrayList<>();
        for (Map.Entry<String, String> e : linkedHashMap.entrySet()) {
            arrayList2.add(new String[]{e.getKey(), e.getValue()});
        }
        String sign = BydCrypto.sha1Mixed(BydCrypto.buildSignString(buildSignPairs(arrayList2), BydCrypto.md5Hex(signToken)));
        List<Object[]> outer = new ArrayList<>();
        outer.add(new Object[]{"countryCode", COUNTRY});
        outer.add(new Object[]{"encryData", aesEncryptHex});
        outer.add(new Object[]{"identifier", userId});
        outer.add(new Object[]{"imeiMD5", nn(dp.get("imeiMD5"))});
        outer.add(new Object[]{"language", LANG});
        outer.add(new Object[]{"reqTimestamp", ts});
        outer.add(new Object[]{"sign", sign});
        outer.add(new Object[]{"ostype", nn(dp.get("ostype"))});
        outer.add(new Object[]{"imei", nn(dp.get("imei"))});
        outer.add(new Object[]{"mac", nn(dp.get("mac"))});
        outer.add(new Object[]{"model", nn(dp.get("model"))});
        outer.add(new Object[]{"sdk", nn(dp.get("sdk"))});
        outer.add(new Object[]{"mod", nn(dp.get("mod"))});
        outer.add(new Object[]{"serviceTime", ts});
        String checkcode = BydCrypto.computeCheckcode(toSortedJson(outer));
        List<Object[]> outer2 = new ArrayList<>(outer);
        outer2.add(new Object[]{"checkcode", checkcode});
        JSONObject post = post("/app/account/getAllListByUserId", codec.encodeEnvelope(toSortedJson(outer2)));
        String code = post.optString("code", "0");
        if (!"0".equals(code)) {
            throw new Exception("code=" + code + " message=" + post.optString("message", "Unknown"));
        }
        String respondData = post.optString("respondData", "");
        if (respondData.isEmpty()) throw new Exception("No respondData");
        String plain = BydCrypto.aesDecryptUtf8(respondData, encKey);
        Object next = new org.json.JSONTokener(plain).nextValue();
        if (!(next instanceof JSONArray)) throw new Exception("Expected JSONArray");
        JSONArray arr = (JSONArray) next;
        List<Vehicle> out = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String vin = o.optString("vin", "").trim().toUpperCase(Locale.ROOT);
            if (vin.isEmpty()) continue;
            String name = o.optString("modelName", "");
            if (name.isEmpty()) name = o.optString("outModelType", "");
            if (name.isEmpty()) name = o.optString("carName", "");
            if (name.isEmpty()) name = o.optString("nickname", "");
            out.add(new Vehicle(vin, name, o));
        }
        return out;
    }

    // ===================== transport =====================

    private JSONObject post(String path, String envelope) throws Exception {
        URL url = new URL(BASE_URL + path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            c.setRequestProperty("User-Agent", "okhttp/4.12.0");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setDoOutput(true);
            String body = new JSONObject().put("request", envelope).toString();
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            String readAll = readAll(code == 200 ? c.getInputStream() : c.getErrorStream());
            if (code != 200) throw new Exception("HTTP " + code + " " + readAll.substring(0, Math.min(200, readAll.length())));
            if (readAll.trim().isEmpty()) throw new Exception("HTTP " + code + " 빈 응답 (" + path + ")");
            String resp = new JSONObject(readAll).optString("response", "");
            if (resp.isEmpty()) throw new Exception("No response field");
            String trim = codec.decodeEnvelope(resp).trim();
            if (trim.startsWith("F{") || trim.startsWith("F[")) trim = trim.substring(1);
            if (trim.isEmpty()) throw new Exception("봉투 복호화 실패 (" + path + ")");
            return new JSONObject(trim);
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        try (InputStream in = is; ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // ===================== helpers =====================

    private static String nn(String s) {
        return s == null ? "" : s;
    }

    private String rnd(int len) {
        return BydCrypto.md5Hex(String.valueOf(Math.random())).toUpperCase(Locale.ROOT).substring(0, len);
    }

    private static List<String[]> buildSignPairs(List<String[]> list) {
        List<String[]> copy = new ArrayList<>(list);
        Collections.sort(copy, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[0].compareTo(b[0]);
            }
        });
        return copy;
    }

    private static String toSortedJson(List<Object[]> list) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Object[] kv : list) {
            if (!first) sb.append(",");
            first = false;
            sb.append("\"").append(((String) kv[0]).replace("\"", "\\\"")).append("\":");
            Object v = kv[1];
            if (v instanceof String) {
                sb.append("\"").append(((String) v).replace("\\", "\\\\").replace("\"", "\\\"")).append("\"");
            } else if (v instanceof Integer || v instanceof Long) {
                sb.append(v.toString());
            } else if (v == null) {
                sb.append("null");
            } else if (v instanceof List) {
                @SuppressWarnings("unchecked") List<Object[]> sub = (List<Object[]>) v;
                sb.append(toSortedJson(sub));
            } else {
                sb.append("\"\"");
            }
        }
        sb.append("}");
        return sb.toString();
    }

    // ===================== crypto =====================

    static final class BydCrypto {
        private BydCrypto() {
        }

        static String bytesToHex(byte[] b) {
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x & 255));
            return sb.toString();
        }

        static String md5Hex(String s) {
            try {
                return bytesToHex(MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8))).toUpperCase(Locale.ROOT);
            } catch (Exception e) {
                return "";
            }
        }

        static String pwdLoginKey(String pw) {
            return md5Hex(md5Hex(pw));
        }

        static byte[] hexToBytes(String s) {
            int len = s.length();
            if (len % 2 != 0) return null;
            byte[] out = new byte[len / 2];
            for (int i = 0; i < len; i += 2) {
                int a = Character.digit(s.charAt(i), 16);
                int b = Character.digit(s.charAt(i + 1), 16);
                if (a < 0 || b < 0) return null;
                out[i / 2] = (byte) ((a << 4) | b);
            }
            return out;
        }

        static String aesEncryptHex(String plain, String keyHex) {
            try {
                byte[] key = hexToBytes(keyHex);
                if (key == null) return "";
                Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
                return bytesToHex(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8))).toUpperCase(Locale.ROOT);
            } catch (Exception e) {
                return "";
            }
        }

        static String aesDecryptUtf8(String hex, String keyHex) {
            try {
                byte[] data = hexToBytes(hex);
                byte[] key = hexToBytes(keyHex);
                if (data == null || key == null) return "";
                Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
                cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
                return new String(cipher.doFinal(data), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        static String buildSignString(List<String[]> list, String password) {
            List<String> items = new ArrayList<>();
            for (String[] kv : list) {
                String v = kv[1];
                items.add(kv[0] + "=" + ((v == null || v.isEmpty()) ? "null" : v));
            }
            Collections.sort(items);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) sb.append("&");
                sb.append(items.get(i));
            }
            sb.append("&password=").append(password);
            return sb.toString();
        }

        static String sha1Mixed(String s) {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < digest.length; i++) {
                    String f = String.format("%02x", digest[i] & 255);
                    sb.append(i % 2 == 0 ? f.toUpperCase(Locale.ROOT) : f.toLowerCase(Locale.ROOT));
                }
                StringBuilder out = new StringBuilder();
                String src = sb.toString();
                for (int i = 0; i < src.length(); i++) {
                    char ch = src.charAt(i);
                    if (ch != '0' || i % 2 != 0) out.append(ch);
                }
                return out.toString();
            } catch (Exception e) {
                return "";
            }
        }

        static String computeCheckcode(String sortedJson) {
            String m = md5Hex(sortedJson).toLowerCase(Locale.ROOT);
            return m.substring(24, 32) + m.substring(8, 16) + m.substring(16, 24) + m.substring(0, 8);
        }
    }

    // ===================== Bangcle envelope codec =====================

    static final class BangcleTables {
        byte[] invRound = new byte[0];
        byte[] invXor = new byte[0];
        byte[] invFirst = new byte[0];
        byte[] round = new byte[0];
        byte[] xor = new byte[0];
        byte[] finalTable = new byte[0];
        byte[] permDecrypt = new byte[0];
        byte[] permEncrypt = new byte[0];

        private static volatile BangcleTables cached;

        static BangcleTables load(Context ctx) {
            if (cached != null) return cached;
            synchronized (BangcleTables.class) {
                if (cached != null) return cached;
                try (InputStream in = ctx.getApplicationContext().getAssets().open("bangcle_tables.bin");
                     ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    cached = loadFromBinary(bo.toByteArray());
                    return cached;
                } catch (Exception e) {
                    throw new RuntimeException("bangcle_tables.bin 로드 실패: " + e.getMessage(), e);
                }
            }
        }

        static BangcleTables loadFromBinary(byte[] b) throws Exception {
            byte[] magic = {66, 71, 84, 66};
            if (b.length < 40) throw new Exception("Data too small");
            for (int i = 0; i < 4; i++) if (b[i] != magic[i]) throw new Exception("Bad magic");
            int ver = u16le(b, 4);
            if (ver != 1) throw new Exception("Unsupported version: " + ver);
            int cnt = u16le(b, 6);
            if (cnt != 8) throw new Exception("Expected 8 tables, got " + cnt);
            long[] off = new long[8];
            long[] len = new long[8];
            int p = 8;
            for (int i = 0; i < 8; i++) {
                off[i] = u32le(b, p);
                len[i] = u32le(b, p + 4);
                p += 8;
            }
            byte[][] tables = new byte[8][];
            for (int i = 0; i < 8; i++) {
                if (off[i] + len[i] > b.length) throw new Exception("Table " + i + " out of bounds");
                int l = (int) len[i];
                tables[i] = new byte[l];
                System.arraycopy(b, (int) off[i], tables[i], 0, l);
            }
            BangcleTables t = new BangcleTables();
            t.invRound = tables[0];
            t.invXor = tables[1];
            t.invFirst = tables[2];
            t.round = tables[3];
            t.xor = tables[4];
            t.finalTable = tables[5];
            t.permDecrypt = tables[6];
            t.permEncrypt = tables[7];
            return t;
        }

        private static int u16le(byte[] b, int p) {
            return ((b[p + 1] & 255) << 8) | (b[p] & 255);
        }

        private static long u32le(byte[] b, int p) {
            return ((long) (b[p + 3] & 255) << 24) | (b[p] & 255) | ((b[p + 1] & 255) << 8) | ((b[p + 2] & 255) << 16);
        }
    }

    static final class BangcleCodec {
        private final BangcleTables t;

        BangcleCodec(BangcleTables t) {
            this.t = t;
        }

        private static byte[] addPkcs7(byte[] b) {
            int pad = 16 - (b.length % 16);
            byte[] out = new byte[b.length + pad];
            System.arraycopy(b, 0, out, 0, b.length);
            for (int i = 0; i < pad; i++) out[b.length + i] = (byte) pad;
            return out;
        }

        private static byte[] stripPkcs7(byte[] b) {
            if (b.length == 0) return b;
            int pad = b[b.length - 1] & 255;
            if (pad < 1 || pad > 16 || pad > b.length) return b;
            byte[] out = new byte[b.length - pad];
            System.arraycopy(b, 0, out, 0, out.length);
            return out;
        }

        private static void prepareAesMatrix(byte[] in, byte[] out) {
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) {
                    out[(i * 8) + j] = in[(j * 4) + i];
                }
            }
        }

        private static void xorInto(byte[] a, byte[] b, int off) {
            for (int i = 0; i < a.length; i++) a[i] = (byte) (a[i] ^ b[off + i]);
        }

        String encodeEnvelope(String plain) {
            try {
                return "F" + Base64.encodeToString(encryptCbc(addPkcs7(plain.getBytes(StandardCharsets.UTF_8)), new byte[16]), 2);
            } catch (Exception e) {
                return "";
            }
        }

        String decodeEnvelope(String s) {
            try {
                String r = s.replace(" ", "").replace("\t", "").replace("\n", "").replace("\r", "").trim()
                        .replace("-", "+").replace("_", "/");
                if (!r.isEmpty() && r.startsWith("F")) {
                    String sub = r.substring(1);
                    int pad = (4 - (sub.length() % 4)) % 4;
                    for (int i = 0; i < pad; i++) sub = sub + "=";
                    return new String(stripPkcs7(decryptCbc(Base64.decode(sub, 2), new byte[16])), StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {
            }
            return "";
        }

        byte[] encryptCbc(byte[] in, byte[] iv) {
            if (in.length % 16 != 0) return new byte[0];
            byte[] out = new byte[in.length];
            byte[] prev = iv.clone();
            byte[] block = new byte[16];
            for (int off = 0; off < in.length; off += 16) {
                System.arraycopy(in, off, block, 0, 16);
                xorInto(block, prev, 0);
                byte[] enc = encryptBlockAuth(block, 10);
                System.arraycopy(enc, 0, out, off, 16);
                prev = enc.clone();
            }
            return out;
        }

        byte[] decryptCbc(byte[] in, byte[] iv) {
            if (in.length % 16 != 0) return new byte[0];
            byte[] out = new byte[in.length];
            byte[] prev = iv.clone();
            byte[] block = new byte[16];
            for (int off = 0; off < in.length; off += 16) {
                System.arraycopy(in, off, block, 0, 16);
                byte[] dec = decryptBlockAuth(block, 1);
                xorInto(dec, prev, 0);
                System.arraycopy(dec, 0, out, off, 16);
                prev = block.clone();
            }
            return out;
        }

        byte[] encryptBlockAuth(byte[] in, int roundsArg) {
            byte[] state = new byte[32];
            byte[] tmp = new byte[64];
            byte[] out = new byte[16];
            prepareAesMatrix(in, state);
            int rounds = Math.min(9, Math.max(0, roundsArg));
            for (int r = 0; r < rounds; r++) {
                int base = r * 4;
                for (int i16 = 0; i16 < 4; i16++) {
                    int perm = t.permEncrypt[i16 * 2] & 255;
                    for (int i18 = 0; i18 < 4; i18++) {
                        int idx = (perm + i18) & 3;
                        int pos = ((((idx + base) * 4) + i16) * 256) + (state[(i16 * 8) + idx] & 255);
                        if (pos >= 0) {
                            int p0 = pos * 4;
                            if (p0 + 3 < t.round.length) {
                                int lim = Math.min(p0 + 4, t.round.length);
                                int dst = (i18 * 4) + (i16 * 16);
                                for (int k = p0; k < lim; k++) {
                                    int d = (k - p0) + dst;
                                    if (d < 64) tmp[d] = t.round[k];
                                }
                            }
                        }
                    }
                }
                for (int i27 = 0; i27 < 4; i27++) {
                    for (int i28 = 0; i28 < 4; i28++) {
                        int i29 = (i28 * 4) + i27;
                        byte b2 = tmp[i29];
                        int lo = b2 & 15;
                        int hi = b2 & 240;
                        int b16 = tmp[i29 + 16] & 255;
                        int b32 = tmp[i29 + 32] & 255;
                        int b48 = tmp[i29 + 48] & 255;
                        int mixBase = (i27 * 6) + (r * 96) + (i28 * 24);
                        for (int k = 0; k < 3; k++) {
                            int src = k == 0 ? b16 : k == 1 ? b32 : b48;
                            int i38 = (k * 2) + mixBase;
                            int p0 = (i38 * 256) + (((src << 4) & 255) | lo);
                            int p1 = ((i38 + 1) * 256) + (((hi >> 4) | ((src >> 4) << 4)) & 255);
                            lo = t.xor[p0] & 15;
                            hi = (t.xor[p1] & 15) << 4;
                        }
                        state[(i27 * 8) + i28] = (byte) ((hi | lo) & 255);
                    }
                }
            }
            if (roundsArg == 10) {
                byte[] copy = state.clone();
                for (int i43 = 0; i43 < 4; i43++) {
                    int i44 = i43 & 3;
                    state[i43] = t.finalTable[(i44 * 1024) + (copy[i44] & 255)];
                    int i45 = i43 + 1;
                    int i46 = i45 & 3;
                    state[i43 + 8] = t.finalTable[(i46 * 1024) + (copy[i46 + 8] & 255) + 256];
                    int i47 = (i43 + 2) & 3;
                    state[i43 + 16] = t.finalTable[(i47 * 1024) + (copy[i47 + 16] & 255) + 512];
                    int i48 = (i43 + 3) & 3;
                    state[i43 + 24] = t.finalTable[(i48 * 1024) + (copy[i48 + 24] & 255) + 768];
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) out[(j * 4) + i] = state[(i * 8) + j];
            }
            return out;
        }

        byte[] decryptBlockAuth(byte[] in, int roundsArg) {
            byte[] state = new byte[32];
            byte[] tmp = new byte[64];
            byte[] out = new byte[16];
            prepareAesMatrix(in, state);
            int max = Math.max(0, roundsArg);
            for (int r = 9; r >= max; r--) {
                int base = r * 4;
                for (int i15 = 0; i15 < 4; i15++) {
                    int perm = t.permDecrypt[i15 * 2] & 255;
                    for (int i17 = 0; i17 < 4; i17++) {
                        int idx = (perm + i17) & 3;
                        int pos = ((((base + idx) * 4) + i15) * 256) + (state[(i15 * 8) + idx] & 255);
                        if (pos >= 0) {
                            int p0 = pos * 4;
                            if (p0 + 3 < t.invRound.length) {
                                int lim = Math.min(p0 + 4, t.invRound.length);
                                int dst = (i17 * 4) + (i15 * 16);
                                for (int k = p0; k < lim; k++) {
                                    int d = (k - p0) + dst;
                                    if (d < 64) tmp[d] = t.invRound[k];
                                }
                            }
                        }
                    }
                }
                for (int i26 = 0; i26 < 4; i26++) {
                    for (int i27 = 0; i27 < 4; i27++) {
                        int i28 = (i27 * 4) + i26;
                        byte b2 = tmp[i28];
                        int lo = b2 & 15;
                        int hi = b2 & 240;
                        int b16 = tmp[i28 + 16] & 255;
                        int b32 = tmp[i28 + 32] & 255;
                        int b48 = tmp[i28 + 48] & 255;
                        int mixBase = (i26 * 6) + (r * 96) + (i27 * 24);
                        for (int k = 0; k < 3; k++) {
                            int src = k == 0 ? b16 : k == 1 ? b32 : b48;
                            int i38 = (k * 2) + mixBase;
                            int p0 = (i38 * 256) + (((src << 4) & 255) | lo);
                            int p1 = ((i38 + 1) * 256) + (((hi >> 4) | ((src >> 4) << 4)) & 255);
                            lo = t.invXor[p0] & 15;
                            hi = (t.invXor[p1] & 15) << 4;
                        }
                        state[(i26 * 8) + i27] = (byte) ((hi | lo) & 255);
                    }
                }
            }
            if (roundsArg == 1) {
                byte[] copy = state.clone();
                for (int i43 = 0; i43 < 4; i43++) {
                    state[i43] = t.invFirst[(i43 * 1024) + (copy[i43] & 255)];
                    int i44 = (i43 + 3) & 3;
                    state[i43 + 8] = t.invFirst[(i44 * 1024) + (copy[i44 + 8] & 255) + 256];
                    int i45 = (i43 + 2) & 3;
                    state[i43 + 16] = t.invFirst[(i45 * 1024) + (copy[i45 + 16] & 255) + 512];
                    int i47 = (i43 + 1) & 3;
                    state[i43 + 24] = t.invFirst[(i47 * 1024) + (copy[i47 + 24] & 255) + 768];
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) out[(j * 4) + i] = state[(i * 8) + j];
            }
            return out;
        }
    }
}
