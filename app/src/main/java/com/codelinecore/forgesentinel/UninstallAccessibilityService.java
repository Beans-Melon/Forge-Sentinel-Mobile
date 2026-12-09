package com.codelinecore.forgesentinel;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Accessibility Service that digitally taps the system uninstall confirmation button ("OK" / "Uninstall")
 * ONLY while UninstallBatchState.canAutoTapNow() is true during an active FS Uninstaller batch session.
 * Covers Stock Android, Pixel, Samsung One UI, and Xiaomi/MIUI package installers.
 */
public class UninstallAccessibilityService extends AccessibilityService {

    private static final Set<String> INSTALLER_PACKAGES = new HashSet<>(Arrays.asList(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
    ));

    private static final String[] POSITIVE_BUTTON_IDS = {
            "android:id/button1",
            "com.android.packageinstaller:id/ok_button",
            "com.google.android.packageinstaller:id/ok_button",
            "com.samsung.android.packageinstaller:id/ok_button",
            "com.miui.packageinstaller:id/ok_button"
    };

    private static final Set<String> POSITIVE_LABELS = new HashSet<>(Arrays.asList(
            "ok",
            "uninstall"
    ));

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !UninstallBatchState.canAutoTapNow()) {
            return;
        }
        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null || !INSTALLER_PACKAGES.contains(pkgCs.toString())) {
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        try {
            // 1. Primary lookup by standard Android positive confirmation button resource ID
            for (String resId : POSITIVE_BUTTON_IDS) {
                List<AccessibilityNodeInfo> nodes = root.findAccessibilityNodeInfosByViewId(resId);
                if (nodes != null) {
                    for (AccessibilityNodeInfo node : nodes) {
                        if (node != null && !isCancelNode(node) && clickNodeOrParent(node)) {
                            UninstallBatchState.recordAutoTap();
                            return;
                        }
                    }
                }
            }

            // 2. Fallback lookup by button text ("OK" / "Uninstall", case-insensitive)
            AccessibilityNodeInfo matched = findPositiveButtonByText(root);
            if (matched != null && clickNodeOrParent(matched)) {
                UninstallBatchState.recordAutoTap();
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                root.recycle();
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onInterrupt() {
        // No persistent state to clean up.
    }

    private AccessibilityNodeInfo findPositiveButtonByText(AccessibilityNodeInfo node) {
        if (node == null) return null;
        CharSequence text = node.getText();
        if (text != null) {
            String normalized = text.toString().trim().toLowerCase(Locale.US);
            if (POSITIVE_LABELS.contains(normalized) && node.isEnabled()) {
                return node;
            }
        }
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo found = findPositiveButtonByText(child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isCancelNode(AccessibilityNodeInfo node) {
        CharSequence t = node.getText();
        if (t == null) return false;
        String low = t.toString().trim().toLowerCase(Locale.US);
        return low.contains("cancel") || low.contains("no");
    }

    private static boolean clickNodeOrParent(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        int depth = 0;
        while (current != null && depth < 5) {
            if (current.isClickable() && current.isEnabled()) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            current = current.getParent();
            depth++;
        }
        return false;
    }
}
