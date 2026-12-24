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
                            Path p = new Path();
                                    p.moveTo(x1, y1);
                                            p.lineTo(x2, y2);
                                                    GestureDescription.StrokeDescription s =
                                                                    new GestureDescription.StrokeDescription(p, 0, Math.max(20, dur));
                                                                            dispatchGesture(new GestureDescription.Builder().addStroke(s).build(), null, null);
                                                                                }

                                                                                    public void tap(float x, float y) {
                                                                                            Path p = new Path();
                                                                                                    p.moveTo(x, y);
                                                                                                            GestureDescription.StrokeDescription s =
                                                                                                                            new GestureDescription.StrokeDescription(p, 0, 40);
                                                                                                                                    dispatchGesture(new GestureDescription.Builder().addStroke(s).build(), null, null);
                                                                                                                                        }
                                                                                                                                        }