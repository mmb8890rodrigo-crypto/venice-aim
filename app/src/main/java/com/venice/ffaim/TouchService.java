package com.venice.ffaim;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

public class TouchService extends AccessibilityService {

    public static volatile TouchService I;
    private static volatile long lastAt = 0L;

    public static boolean ready() { return I != null; }

    public static TouchService get() { return I; }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        I = this;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override public void onInterrupt() {}

    @Override
    public boolean onUnbind(Intent intent) {
        I = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        I = null;
        super.onDestroy();
    }

    public static Path line(float x1, float y1, float x2, float y2) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        return p;
    }

    public boolean send(GestureDescription g) {
        if (g == null || g.getStrokeCount() == 0) return false;
        try {
            long now = SystemClock.uptimeMillis();
            if (now - lastAt < 8) return false;
            lastAt = now;
            return dispatchGesture(g, null, null);
        } catch (Exception e) {
            return false;
        }
    }

    public boolean send(GestureDescription.Builder b) {
        if (b == null) return false;
        return send(b.build());
    }

    public boolean tap(float x, float y) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(line(x, y, x, y), 0, 40));
        return send(b);
    }

    public boolean swipe(float x1, float y1, float x2, float y2, int dur) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(
                line(x1, y1, x2, y2), 0, Math.max(20, dur)));
        return send(b);
    }

    public boolean longPress(float x, float y, int dur) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(
                line(x, y, x, y), 0, Math.max(120, dur)));
        return send(b);
    }
}
