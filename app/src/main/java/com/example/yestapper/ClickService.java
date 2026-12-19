package com.example.yestapper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Accessibility service that presses a button in whatever app is on screen.
 * It does nothing on its own; ListenService calls clickTarget() when it hears "yes".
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
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Not needed: we only look at the screen when asked to press something.
    }

    @Override
    public void onInterrupt() {}

    /**
     * Presses the on-screen element whose text (or label) matches {@code text}.
     * If it can't be found and {@code fallbackXY} is set, taps that spot instead.
     *
     * @return what was done, or null if nothing could be pressed.
     */
    String clickTarget(String text, int[] fallbackXY) {
        if (text != null && !text.trim().isEmpty()) {
            String wanted = text.trim();
            AccessibilityNodeInfo node = findNode(wanted);
            if (node != null) {
                AccessibilityNodeInfo clickable = node;
                while (clickable != null && !clickable.isClickable()) {
                    clickable = clickable.getParent();
                }
                if (clickable != null
                        && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return "Pressed \"" + wanted + "\"";
                }
                // Some apps (games, custom views) ignore click actions; tap its centre instead.
                Rect r = new Rect();
                node.getBoundsInScreen(r);
                if (!r.isEmpty() && tap(r.centerX(), r.centerY())) {
                    return "Tapped \"" + wanted + "\"";
                }
            }
        }
        if (fallbackXY != null && tap(fallbackXY[0], fallbackXY[1])) {
            return "Tapped backup spot " + fallbackXY[0] + "," + fallbackXY[1];
        }
        return null;
    }

    private AccessibilityNodeInfo findNode(String wanted) {
        List<AccessibilityNodeInfo> roots = new ArrayList<>();
        AccessibilityNodeInfo active = getRootInActiveWindow();
        if (active != null) roots.add(active);
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo r = w.getRoot();
            if (r != null) roots.add(r);
        }

        String me = getPackageName();
        AccessibilityNodeInfo partialMatch = null;
        for (AccessibilityNodeInfo root : roots) {
            CharSequence pkg = root.getPackageName();
            if (pkg != null && me.contentEquals(pkg)) continue; // never press our own buttons
            // Matches text and content descriptions, case-insensitive, "contains".
            List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(wanted);
            if (hits == null) continue;
            for (AccessibilityNodeInfo n : hits) {
                if (!n.isVisibleToUser() || !n.isEnabled()) continue;
                if (exactMatch(n.getText(), wanted) || exactMatch(n.getContentDescription(), wanted)) {
                    return n;
                }
                if (partialMatch == null) partialMatch = n;
            }
        }
        return partialMatch;
    }

    private static boolean exactMatch(CharSequence cs, String wanted) {
        return cs != null && cs.toString().trim().equalsIgnoreCase(wanted);
    }

    private boolean tap(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        return dispatchGesture(gesture, null, null);
    }
}
