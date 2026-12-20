package com.wonsa.bydautodoor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Top-down car diagram that shows where auxiliary beacons are placed around the car. */
public class CarDiagramView extends View {
    public interface SlotListener {
        void onSlotPicked(String slotCode);
    }

    private static final int C_BODY = Color.parseColor("#1B2740");
    private static final int C_STROKE = Color.parseColor("#3B5175");
    private static final int C_GLASS = Color.parseColor("#0E1624");
    private static final int C_TEXT = Color.parseColor("#E8EEF7");
    private static final int C_SUB = Color.parseColor("#93A4BD");
    private static final int C_ACCENT = Color.parseColor("#4C9AFF");
    private static final int C_GREEN = Color.parseColor("#35D07F");
    private static final int C_GREY = Color.parseColor("#39465E");
    private static final int C_AMBER = Color.parseColor("#FFB020");

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private boolean pickMode = false;
    private String pickSlot = "";
    private SlotListener slotListener;
    private List<AuxBeacon> beacons = new ArrayList<>();
    private Map<String, int[]> signals = new HashMap<>();

    public CarDiagramView(Context c) {
        super(c);
        init();
    }

    public CarDiagramView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    private void init() {
        tp.setTextAlign(Paint.Align.CENTER);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setData(List<AuxBeacon> list, Map<String, int[]> sig) {
        this.beacons = list == null ? new ArrayList<>() : list;
        this.signals = sig == null ? new HashMap<>() : sig;
        invalidate();
    }

    public void setPickMode(boolean pick, String selected, SlotListener l) {
        this.pickMode = pick;
        this.pickSlot = selected == null ? "" : selected;
        this.slotListener = l;
        invalidate();
    }

    public void setPickSlot(String slot) {
        this.pickSlot = slot == null ? "" : slot;
        invalidate();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private float[] carRect(int w, int h) {
        float cw = Math.min(w * 0.42f, dp(150));
        float ch = h * 0.70f;
        float left = (w - cw) / 2f;
        float top = (h - ch) / 2f;
        return new float[]{left, top, left + cw, top + ch};
    }

    private float[] slotPoint(String slot, int w, int h) {
        float[] r = carRect(w, h);
        float cx = (r[0] + r[2]) / 2f;
        float off = dp(44);
        switch (slot) {
            case "FL":
                return new float[]{r[0] - off, r[1] + dp(30)};
            case "FC":
                return new float[]{cx, r[1] - dp(34)};
            case "FR":
                return new float[]{r[2] + off, r[1] + dp(30)};
            case "RL":
                return new float[]{r[0] - off, r[3] - dp(30)};
            case "RC":
                return new float[]{cx, r[3] + dp(34)};
            case "RR":
                return new float[]{r[2] + off, r[3] - dp(30)};
            case "TRUNK":
                return new float[]{cx, r[3] - dp(48)};
            default:
                return new float[]{cx, (r[1] + r[3]) / 2f};
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = dp(300);
        int hm = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
        super.onMeasure(widthMeasureSpec, hm);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        float[] r = carRect(w, h);
        float left = r[0], top = r[1], right = r[2], bottom = r[3];
        float cx = (left + right) / 2f;
        float cw = right - left;
        float ch = bottom - top;

        // orientation labels
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextSize(dp(11));
        tp.setColor(C_SUB);
        canvas.drawText("앞", cx, dp(16), tp);
        canvas.drawText("뒤", cx, h - dp(6), tp);

        // wheels
        p.setColor(Color.parseColor("#0A0F19"));
        float ww = dp(10), wh = ch * 0.18f;
        canvas.drawRoundRect(new RectF(left - ww * 0.5f, top + ch * 0.16f, left + ww * 0.5f, top + ch * 0.16f + wh), dp(4), dp(4), p);
        canvas.drawRoundRect(new RectF(right - ww * 0.5f, top + ch * 0.16f, right + ww * 0.5f, top + ch * 0.16f + wh), dp(4), dp(4), p);
        canvas.drawRoundRect(new RectF(left - ww * 0.5f, bottom - ch * 0.16f - wh, left + ww * 0.5f, bottom - ch * 0.16f), dp(4), dp(4), p);
        canvas.drawRoundRect(new RectF(right - ww * 0.5f, bottom - ch * 0.16f - wh, right + ww * 0.5f, bottom - ch * 0.16f), dp(4), dp(4), p);

        // body
        p.setColor(C_BODY);
        p.setStyle(Paint.Style.FILL);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), dp(24), dp(24), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.5f));
        p.setColor(C_STROKE);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), dp(24), dp(24), p);

        // windshield
        p.setStyle(Paint.Style.FILL);
        p.setColor(C_GLASS);
        path.reset();
        path.moveTo(left + cw * 0.14f, top + ch * 0.18f);
        path.lineTo(right - cw * 0.14f, top + ch * 0.18f);
        path.lineTo(right - cw * 0.22f, top + ch * 0.30f);
        path.lineTo(left + cw * 0.22f, top + ch * 0.30f);
        path.close();
        canvas.drawPath(path, p);
        // rear window
        path.reset();
        path.moveTo(left + cw * 0.20f, top + ch * 0.70f);
        path.lineTo(right - cw * 0.20f, top + ch * 0.70f);
        path.lineTo(right - cw * 0.15f, top + ch * 0.80f);
        path.lineTo(left + cw * 0.15f, top + ch * 0.80f);
        path.close();
        canvas.drawPath(path, p);
        // roof line
        p.setColor(Color.parseColor("#22304A"));
        canvas.drawRoundRect(new RectF(left + cw * 0.20f, top + ch * 0.34f, right - cw * 0.20f, top + ch * 0.66f), dp(8), dp(8), p);

        if (pickMode) {
            drawPickSlots(canvas, w, h);
            return;
        }

        if (beacons.isEmpty()) {
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(dp(12));
            tp.setColor(C_SUB);
            canvas.drawText("보조 비콘을 등록하면 설치 위치가", cx, top + ch * 0.47f, tp);
            canvas.drawText("여기에 표시됩니다", cx, top + ch * 0.47f + dp(16), tp);
            return;
        }

        // group beacons per slot with slight offset
        Map<String, List<AuxBeacon>> bySlot = new HashMap<>();
        for (AuxBeacon b : beacons) {
            String slot = b.slot == null || b.slot.isEmpty() ? "NONE" : b.slot;
            List<AuxBeacon> l = bySlot.get(slot);
            if (l == null) {
                l = new ArrayList<>();
                bySlot.put(slot, l);
            }
            l.add(b);
        }
        for (Map.Entry<String, List<AuxBeacon>> e : bySlot.entrySet()) {
            String slot = e.getKey();
            if ("NONE".equals(slot)) continue;
            float[] pt = slotPoint(slot, w, h);
            List<AuxBeacon> list = e.getValue();
            float total = list.size();
            for (int i = 0; i < list.size(); i++) {
                float dx = (i - (total - 1) / 2f) * dp(46);
                drawMarker(canvas, pt[0] + dx, pt[1], slot, list.get(i));
            }
        }
        // unplaced beacons note
        List<AuxBeacon> unplaced = bySlot.get("NONE");
        if (unplaced != null && !unplaced.isEmpty()) {
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(dp(11));
            tp.setColor(C_AMBER);
            canvas.drawText("자리 미지정 비콘 " + unplaced.size() + "개", cx, h - dp(18), tp);
        }
    }

    private void drawPickSlots(Canvas canvas, int w, int h) {
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextSize(dp(11));
        for (int i = 0; i < AuxBeacon.SLOT_CODES.length; i++) {
            String code = AuxBeacon.SLOT_CODES[i];
            String label = AuxBeacon.SLOT_LABELS[i];
            float[] pt = slotPoint(code, w, h);
            boolean sel = code.equals(pickSlot);
            float rad = dp("TRUNK".equals(code) ? 19 : 21);
            p.setStyle(Paint.Style.FILL);
            p.setColor(sel ? C_ACCENT : Color.parseColor("#28364F"));
            canvas.drawCircle(pt[0], pt[1], rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(sel ? dp(2.5f) : dp(1.2f));
            p.setColor(sel ? Color.WHITE : C_STROKE);
            canvas.drawCircle(pt[0], pt[1], rad, p);
            tp.setColor(sel ? Color.WHITE : C_SUB);
            canvas.drawText(label, pt[0], pt[1] - dp(2), tp);
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(dp(9));
            tp.setColor(sel ? Color.WHITE : C_SUB);
            canvas.drawText(code, pt[0], pt[1] + dp(10), tp);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setTextSize(dp(11));
        }
        tp.setTypeface(Typeface.DEFAULT);
        tp.setTextSize(dp(12));
        tp.setColor(C_SUB);
        float cx = w / 2f;
        canvas.drawText("그림에서 비콘을 설치한 자리를 탭하세요", cx, getHeight() - dp(6), tp);
    }

    private void drawMarker(Canvas canvas, float x, float y, String slot, AuxBeacon b) {
        int[] sig = signals.get(b.key);
        boolean live = sig != null && sig.length >= 2 && sig[1] <= 5000;
        int rssi = sig != null && sig.length >= 1 ? sig[0] : -127;
        int fill;
        if (!live) fill = C_GREY;
        else if (rssi >= -65) fill = Color.parseColor("#1E8E5A");
        else fill = Color.parseColor("#1F5FBF");

        // slot label above
        tp.setTypeface(Typeface.DEFAULT);
        tp.setTextSize(dp(9));
        tp.setColor(C_SUB);
        canvas.drawText(AuxBeacon.slotLabel(slot), x, y - dp(27), tp);

        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        canvas.drawCircle(x, y, dp(21), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1.5f));
        p.setColor(live ? Color.parseColor("#9BE8C2") : C_STROKE);
        canvas.drawCircle(x, y, dp(21), p);

        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextSize(dp(10));
        tp.setColor(Color.WHITE);
        String nm = b.displayName();
        if (nm.length() > 5) nm = nm.substring(0, 5) + "…";
        canvas.drawText(nm, x, y - dp(1), tp);
        tp.setTypeface(Typeface.DEFAULT);
        tp.setTextSize(dp(10));
        tp.setColor(live ? Color.WHITE : C_SUB);
        canvas.drawText(live ? String.format(Locale.ROOT, "%d dBm", rssi) : "신호 없음", x, y + dp(12), tp);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!pickMode) return super.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            int w = getWidth(), h = getHeight();
            for (String code : AuxBeacon.SLOT_CODES) {
                float[] pt = slotPoint(code, w, h);
                float dx = event.getX() - pt[0], dy = event.getY() - pt[1];
                if (dx * dx + dy * dy <= dp(32) * dp(32)) {
                    pickSlot = code;
                    invalidate();
                    if (slotListener != null) slotListener.onSlotPicked(code);
                    return true;
                }
            }
        }
        return true;
    }
}
