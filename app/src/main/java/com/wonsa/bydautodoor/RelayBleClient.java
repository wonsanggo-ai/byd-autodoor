package com.wonsa.bydautodoor;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One-shot GATT client for the relay's signed command channel (service 4d18c0de, char 4d18c0d1). */
@android.annotation.SuppressLint("MissingPermission")
public final class RelayBleClient {
    public interface Callback {
        void onResult(boolean ok, String message);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static volatile boolean busy = false;

    private static final UUID SVC = UUID.fromString(Protocol.CMD_SERVICE_UUID);
    private static final UUID CHR = UUID.fromString(Protocol.CMD_CHAR_UUID);
    private static final UUID CCCD = UUID.fromString(Protocol.CCCD_UUID);

    private RelayBleClient() {
    }

    public static boolean isBusy() {
        return busy;
    }

    public static void send(Context context, String address, String json, Callback cb) {
        if (address == null || address.isEmpty()) {
            resolveAddressAndSend(context, json, cb);
            return;
        }
        start(context, address, json, cb, true);
    }

    /** @param rescanOnFail when the connection never got as far as writing, scan for the relay and try once more */
    private static void start(Context context, String address, String json, Callback cb, boolean rescanOnFail) {
        synchronized (LOCK) {
            if (busy) {
                MAIN.post(() -> cb.onResult(false, "이전 명령을 처리 중이에요"));
                return;
            }
            busy = true;
        }
        new Session(context.getApplicationContext(), address, json, cb, rescanOnFail).start();
    }

    /** Short scan for the relay's connectable advertisement (service UUID 4d18c0de), then sends. */
    public static void resolveAddressAndSend(Context context, String json, Callback cb) {
        synchronized (LOCK) {
            if (busy) {
                MAIN.post(() -> cb.onResult(false, "이전 명령을 처리 중이에요"));
                return;
            }
            busy = true;
        }
        final Context app = context.getApplicationContext();
        final BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        final BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            busy = false;
            MAIN.post(() -> cb.onResult(false, "이 폰에 블루투스가 없어요"));
            return;
        }
        final BluetoothLeScanner scanner;
        try {
            scanner = adapter.getBluetoothLeScanner();
        } catch (Throwable t) {
            busy = false;
            MAIN.post(() -> cb.onResult(false, "블루투스 스캐너를 열 수 없어요"));
            return;
        }
        if (scanner == null) {
            busy = false;
            MAIN.post(() -> cb.onResult(false, "블루투스가 꺼져 있어요"));
            return;
        }
        final boolean[] done = {false};
        final ScanCallback[] scb = new ScanCallback[1];
        final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                if (done[0]) return;
                done[0] = true;
                try {
                    if (scb[0] != null) scanner.stopScan(scb[0]);
                } catch (Throwable ignored) {
                }
                busy = false;
                cb.onResult(false, "릴레이 신호를 찾지 못했어요 — 차 근처에서 다시 시도하세요");
            }
        };
        scb[0] = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                if (done[0]) return;
                done[0] = true;
                MAIN.removeCallbacks(timeout);
                try {
                    scanner.stopScan(scb[0]);
                } catch (Throwable ignored) {
                }
                String addr = result.getDevice().getAddress();
                busy = false;
                start(app, addr, json, cb, false);
            }

            @Override
            public void onScanFailed(int errorCode) {
                if (done[0]) return;
                done[0] = true;
                MAIN.removeCallbacks(timeout);
                busy = false;
                MAIN.post(() -> cb.onResult(false, "BLE 스캔 실패(" + errorCode + ")"));
            }
        };
        try {
            List<ScanFilter> filters = new ArrayList<>();
            filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SVC)).build());
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .build();
            scanner.startScan(filters, settings, scb[0]);
            MAIN.postDelayed(timeout, 4500);
        } catch (Throwable t) {
            done[0] = true;
            busy = false;
            MAIN.post(() -> cb.onResult(false, "BLE 스캔 오류: " + t.getMessage()));
        }
    }

    private static final class Session extends BluetoothGattCallback {
        private final Context ctx;
        private final String address;
        private final String json;
        private final byte[] payload;
        private final Callback cb;
        private final boolean rescanOnFail;
        private boolean connected = false;
        private final Handler h = MAIN;

        private BluetoothGatt gatt;
        private BluetoothGattCharacteristic cmdChar;
        private boolean finished = false;
        private boolean discoverStarted = false;
        private boolean writeStarted = false;
        private boolean writeAcked = false;
        private boolean mtuDone = false;
        private int mtu = 23;

        private final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                finish(false, "BLE 응답 시간 초과 (릴레이가 가까이 있는지 확인)");
            }
        };
        private final Runnable mtuFallback = new Runnable() {
            @Override
            public void run() {
                if (!finished && !discoverStarted) discover();
            }
        };
        private final Runnable writeFallback = new Runnable() {
            @Override
            public void run() {
                if (!finished && !writeStarted) doWrite();
            }
        };
        private final Runnable notifyTimeout = new Runnable() {
            @Override
            public void run() {
                if (finished || !writeStarted) return;
                if (writeAcked) finish(true, "명령 전송됨 (릴레이 응답 없음)");
                else finish(false, "명령 전송 확인 실패 (릴레이 응답 없음)");
            }
        };

        private final Runnable connectTimeout = new Runnable() {
            @Override
            public void run() {
                if (!finished && !connected) finish(false, "릴레이에 연결하지 못했어요 (가까이에서 다시 시도)");
            }
        };

        Session(Context ctx, String address, String json, Callback cb, boolean rescanOnFail) {
            this.ctx = ctx;
            this.address = address;
            this.json = json;
            this.payload = json.getBytes(StandardCharsets.UTF_8);
            this.cb = cb;
            this.rescanOnFail = rescanOnFail;
        }

        void start() {
            h.postDelayed(timeout, 13000);
            h.postDelayed(connectTimeout, 6000);
            try {
                BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
                BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
                if (adapter == null || !adapter.isEnabled()) {
                    finish(false, "블루투스가 꺼져 있어요");
                    return;
                }
                BluetoothDevice dev = adapter.getRemoteDevice(address);
                gatt = dev.connectGatt(ctx, false, this, BluetoothDevice.TRANSPORT_LE);
                if (gatt == null) finish(false, "GATT 연결 시작 실패");
            } catch (Throwable t) {
                finish(false, "GATT 연결 오류: " + t.getMessage());
            }
        }

        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (finished) return;
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected = true;
                h.removeCallbacks(connectTimeout);
                boolean ok = false;
                try {
                    ok = g.requestMtu(512);
                } catch (Throwable ignored) {
                }
                if (!ok) {
                    try {
                        ok = g.requestMtu(247);
                    } catch (Throwable ignored) {
                    }
                }
                h.postDelayed(mtuFallback, 1500);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                if (writeAcked) {
                    h.postDelayed(() -> {
                        if (!finished) finish(true, "명령 전송됨 (릴레이 연결 종료)");
                    }, 300);
                } else {
                    finish(false, "릴레이와 연결이 끊겼어요");
                }
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int status) {
            if (finished) return;
            mtu = newMtu;
            mtuDone = status == BluetoothGatt.GATT_SUCCESS;
            h.removeCallbacks(mtuFallback);
            discover();
        }

        private void discover() {
            if (finished || discoverStarted) return;
            discoverStarted = true;
            try {
                if (!gatt.discoverServices()) finish(false, "릴레이 서비스 검색 실패");
            } catch (Throwable t) {
                finish(false, "서비스 검색 오류: " + t.getMessage());
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (finished) return;
            if (status != BluetoothGatt.GATT_SUCCESS) {
                finish(false, "서비스 검색 오류(" + status + ")");
                return;
            }
            BluetoothGattService svc = g.getService(SVC);
            if (svc == null) {
                finish(false, "릴레이 명령 채널이 없어요 (구버전/다른 기기)");
                return;
            }
            cmdChar = svc.getCharacteristic(CHR);
            if (cmdChar == null) {
                finish(false, "명령 특성을 찾지 못했어요");
                return;
            }
            try {
                g.setCharacteristicNotification(cmdChar, true);
            } catch (Throwable ignored) {
            }
            BluetoothGattDescriptor desc = cmdChar.getDescriptor(CCCD);
            boolean descOk = false;
            if (desc != null) {
                try {
                    if (Build.VERSION.SDK_INT >= 33) {
                        descOk = g.writeDescriptor(desc, new byte[]{0x01, 0x00}) == android.bluetooth.BluetoothStatusCodes.SUCCESS;
                    } else {
                        desc.setValue(new byte[]{0x01, 0x00});
                        descOk = g.writeDescriptor(desc);
                    }
                } catch (Throwable ignored) {
                }
            }
            h.postDelayed(writeFallback, descOk ? 700 : 250);
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            if (finished) return;
            if (descriptor != null && CCCD.equals(descriptor.getUuid())) {
                h.removeCallbacks(writeFallback);
                h.postDelayed(this::doWrite, 120);
            }
        }

        private void doWrite() {
            if (finished || writeStarted || cmdChar == null) return;
            writeStarted = true;
            try {
                boolean ok;
                if (Build.VERSION.SDK_INT >= 33) {
                    ok = gatt.writeCharacteristic(cmdChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == android.bluetooth.BluetoothStatusCodes.SUCCESS;
                } else {
                    cmdChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                    cmdChar.setValue(payload);
                    ok = gatt.writeCharacteristic(cmdChar);
                }
                if (!ok) {
                    finish(false, "명령 전송 실패 (GATT write 거부)");
                    return;
                }
                h.postDelayed(notifyTimeout, 4500);
            } catch (Throwable t) {
                finish(false, "명령 전송 오류: " + t.getMessage());
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
            if (finished) return;
            if (status == BluetoothGatt.GATT_SUCCESS) {
                writeAcked = true;
            } else {
                finish(false, "GATT 쓰기 오류(" + status + ")");
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
            handleResponse(value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            if (ch != null) handleResponse(ch.getValue());
        }

        private void handleResponse(byte[] value) {
            if (finished || value == null) return;
            String s = new String(value, StandardCharsets.UTF_8).trim();
            if (s.isEmpty()) return;
            if (s.equalsIgnoreCase("ok")) {
                finish(true, "ok");
            } else if (s.regionMatches(true, 0, "err:", 0, 4)) {
                String m = s.substring(4).trim();
                if (m.equalsIgnoreCase("ok") || m.startsWith("OK")) finish(true, m);
                else finish(false, m);
            } else {
                finish(s.contains("OK") || s.equalsIgnoreCase("ok"), s);
            }
        }

        private void finish(boolean ok, String msg) {
            if (finished) return;
            finished = true;
            h.removeCallbacks(timeout);
            h.removeCallbacks(connectTimeout);
            h.removeCallbacks(mtuFallback);
            h.removeCallbacks(writeFallback);
            h.removeCallbacks(notifyTimeout);
            try {
                if (gatt != null) {
                    gatt.disconnect();
                    gatt.close();
                }
            } catch (Throwable ignored) {
            }
            gatt = null;
            synchronized (LOCK) {
                busy = false;
            }
            if (!ok && rescanOnFail && !writeStarted) {
                // Nothing was sent yet (stale/rotated address, non-connectable beacon address, GATT 133...):
                // look the relay's command advertisement up again and retry once.
                h.post(() -> resolveAddressAndSend(ctx, json, cb));
            } else {
                h.post(() -> cb.onResult(ok, msg));
            }
        }
    }
}
