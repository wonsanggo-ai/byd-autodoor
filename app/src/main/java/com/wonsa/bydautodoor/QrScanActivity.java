package com.wonsa.bydautodoor;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@SuppressWarnings("deprecation")
public class QrScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    public static final String EXTRA_RAW = "raw";
    private static final int REQ_CAMERA = 301;

    private SurfaceView surfaceView;
    private TextView tvStatus;
    private Camera camera;
    private boolean decoded = false;
    private long lastDecodeAt = 0;
    private Handler ui;
    private MultiFormatReader reader;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Handler(Looper.getMainLooper());
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surfaceView = new SurfaceView(this);
        root.addView(surfaceView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        tvStatus = new TextView(this);
        tvStatus.setText("헤드유닛 화면의 '폰과 동기화 (QR)' 코드를 비춰 주세요");
        tvStatus.setTextColor(Color.WHITE);
        tvStatus.setTextSize(14);
        tvStatus.setGravity(Gravity.CENTER);
        tvStatus.setPadding(36, 36, 36, 36);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#CC0B111C"));
        bg.setCornerRadius(28);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        slp.setMargins(28, 0, 28, 56);
        tvStatus.setLayoutParams(slp);
        tvStatus.setBackground(bg);
        root.addView(tvStatus);
        setContentView(root);

        surfaceView.getHolder().addCallback(this);
        reader = new MultiFormatReader();
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        List<BarcodeFormat> formats = new ArrayList<>();
        formats.add(BarcodeFormat.QR_CODE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, formats);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        reader.setHints(hints);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCameraIfPossible();
            } else {
                setResult(RESULT_CANCELED);
                finish();
            }
        }
    }

    private void startCameraIfPossible() {
        if (camera != null || surfaceView == null || surfaceView.getHolder().getSurface() == null || !surfaceView.getHolder().getSurface().isValid()) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            camera = Camera.open();
            if (camera == null) return;
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;
            try {
                for (Camera.Size s : p.getSupportedPreviewSizes()) {
                    if (s.width <= 1280 && s.height <= 960) {
                        if (best == null || (long) s.width * s.height > (long) best.width * best.height) best = s;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            try {
                List<String> focusModes = p.getSupportedFocusModes();
                if (focusModes != null) {
                    if (focusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                        p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                    } else if (focusModes.contains(Camera.Parameters.FOCUS_MODE_AUTO)) {
                        p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                    }
                }
            } catch (Throwable ignored) {
            }
            camera.setParameters(p);
            Camera.Size sz = camera.getParameters().getPreviewSize();
            int bufSize = sz.width * sz.height * 3 / 2;
            camera.addCallbackBuffer(new byte[bufSize]);
            camera.setPreviewCallbackWithBuffer(this);
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(surfaceView.getHolder());
            camera.startPreview();
        } catch (Throwable t) {
            tvStatus.setText("카메라를 열 수 없어요: " + t.getMessage());
            releaseCamera();
        }
    }

    private void releaseCamera() {
        try {
            if (camera != null) {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
                camera.release();
            }
        } catch (Throwable ignored) {
        }
        camera = null;
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera cam) {
        if (data == null || cam == null) return;
        try {
            if (!decoded) {
                long now = System.currentTimeMillis();
                if (now - lastDecodeAt >= 220) {
                    lastDecodeAt = now;
                    Camera.Size sz = cam.getParameters().getPreviewSize();
                    if (sz != null) tryDecode(data, sz.width, sz.height);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                cam.addCallbackBuffer(data);
            } catch (Throwable ignored) {
            }
        }
    }

    private void tryDecode(byte[] data, int w, int h) {
        Result r;
        try {
            PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false);
            BinaryBitmap bmp = new BinaryBitmap(new HybridBinarizer(src));
            r = reader.decodeWithState(bmp);
        } catch (Throwable t) {
            r = null;
        } finally {
            try {
                reader.reset();
            } catch (Throwable ignored) {
            }
        }
        if (r == null || r.getText() == null) return;
        final String text = r.getText().trim();
        RelayPairing.Result pr = RelayPairing.parsePairCode(text);
        if (!pr.ok) {
            decoded = true;
            ui.post(() -> tvStatus.setText("QR 내용이 릴레이 연동 코드가 아니에요\n(" + (text.length() > 60 ? text.substring(0, 60) + "…" : text) + ")\n헤드유닛의 '폰과 동기화' QR을 비춰 주세요"));
            ui.postDelayed(() -> decoded = false, 1500);
            return;
        }
        decoded = true;
        Intent out = new Intent();
        out.putExtra(EXTRA_RAW, text);
        ui.post(() -> {
            setResult(RESULT_OK, out);
            finish();
        });
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        startCameraIfPossible();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        releaseCamera();
    }

    @Override
    protected void onPause() {
        super.onPause();
        releaseCamera();
    }

    @Override
    protected void onDestroy() {
        releaseCamera();
        super.onDestroy();
    }
}
