package com.android.uiautomator.core;

/** Compile-time stand-in for the class in /system/framework/uiautomator.jar. */
public class AccessibilityNodeInfoDumper {
    public static native void dumpWindowToFile(
        android.view.accessibility.AccessibilityNodeInfo root, java.io.File file, int rotation, int width, int height);
}
