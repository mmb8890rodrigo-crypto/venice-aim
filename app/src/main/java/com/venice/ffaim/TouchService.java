package com.venice.ffaim;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.view.accessibility.AccessibilityEvent;

public class TouchService extends AccessibilityService {
    public static TouchService I;

    @Override public void onServiceConnected() { I = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}

    public void swipe(float x1, float y1, float x2, float y2, int dur) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(
                line(x1, y1, x2, y2), 0, Math.max(20, dur)));
        dispatchGesture(b.build(), null, null);
    }

    public void send(GestureDescription g) {
        dispatchGesture(g, null, null);
    }

    public void tap(float x, float y) {
        GestureDescription.Builder b = new GestureDescription.Builder();
        b.addStroke(new GestureDescription.StrokeDescription(line(x, y, x, y), 0, 40));
        dispatchGesture(b.build(), null, null);
    }

    public static Path line(float x1, float y1, float x2, float y2) {
        Path p = new Path();
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        return p;
    }
}
