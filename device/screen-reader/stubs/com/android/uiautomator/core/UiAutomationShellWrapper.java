package com.android.uiautomator.core;

/** Compile-time stand-in for the class in /system/framework/uiautomator.jar. */
public class UiAutomationShellWrapper {
    public native void connect();
    public native void disconnect();
    public native android.app.UiAutomation getUiAutomation();
    public native void setCompressedLayoutHierarchy(boolean compressed);
}
