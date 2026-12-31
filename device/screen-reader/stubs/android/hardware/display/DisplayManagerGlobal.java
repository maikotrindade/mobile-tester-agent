package android.hardware.display;

/** Compile-time stand-in for a system class that the SDK leaves out. */
public class DisplayManagerGlobal {
    public static native DisplayManagerGlobal getInstance();
    public native android.view.Display getRealDisplay(int displayId);
}
