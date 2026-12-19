package com.example.yestapper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

/**
 * Accessibility service that taps one spot on the screen.
 * It does nothing on its own; ListenService calls tapAt() when it hears "yes".
 */
public class ClickService extends AccessibilityService {

    private static volatile ClickService instance;

    /** The running service, or null if it's turned off in Accessibility settings. */
    static ClickService get() {
        return instance;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    /**
     * Taps once at a position. Values from 0 to 1 are fractions of the full screen
     * (WEditor style, e.g. 0.102, 0.154); larger values are treated as pixels.
     *
     * @return the pixel position tapped, or null if the tap couldn't be sent.
     */
    int[] tapAt(double[] pos) {
        DisplayMetrics dm = new DisplayMetrics();
        Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        display.getRealMetrics(dm); // full screen incl. status/nav bars, follows rotation
        boolean fractions = pos[0] <= 1.0 && pos[1] <= 1.0;
        int x = (int) Math.round(fractions ? pos[0] * dm.widthPixels : pos[0]);
        int y = (int) Math.round(fractions ? pos[1] * dm.heightPixels : pos[1]);
        x = Math.max(0, Math.min(x, dm.widthPixels - 1));
        y = Math.max(0, Math.min(y, dm.heightPixels - 1));

        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription tap = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50))
                .build();
        return dispatchGesture(tap, null, null) ? new int[] {x, y} : null;
    }
}
