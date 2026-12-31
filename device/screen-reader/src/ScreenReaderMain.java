import android.app.UiAutomation;
import android.graphics.Point;
import android.hardware.display.DisplayManagerGlobal;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import com.android.uiautomator.core.AccessibilityNodeInfoDumper;
import com.android.uiautomator.core.UiAutomationShellWrapper;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.concurrent.TimeoutException;

/**
 * Does what `uiautomator dump` does, with the same system classes, but stays connected between reads.
 * An empty line on stdin asks for one read, and the answer is the XML. "TYPE <base64>" replaces the text of the
 * focused field, and the answer is what the field holds after that, exactly.
 * Every answer is "OK <bytes>" and the bytes, or "ERROR <reason>".
 * Ends when stdin closes, so it cannot outlive the backend.
 */
public final class ScreenReaderMain {
    /** The screen counts as settled after this long without a change. */
    private static final long QUIET_MS = 500;
    /** An animation that never stops must not block the read. */
    private static final long MAX_WAIT_MS = 5000;
    private static final String TYPE = "TYPE ";

    public static void main(String[] args) throws Exception {
        PrintStream out = System.out;
        System.setOut(System.err); // only answers may go to stdout
        UiAutomationShellWrapper wrapper = new UiAutomationShellWrapper();
        wrapper.connect();
        File file = File.createTempFile("screen-reader", ".xml", new File("/data/local/tmp"));
        try {
            answer(out, "READY", new byte[0]);
            BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                try {
                    byte[] body = line.startsWith(TYPE)
                            ? type(wrapper, new String(Base64.getDecoder().decode(line.substring(TYPE.length())), StandardCharsets.UTF_8))
                            : read(wrapper, file);
                    answer(out, "OK " + body.length, body);
                } catch (Exception e) {
                    answer(out, "ERROR " + String.valueOf(e).replace('\n', ' '), new byte[0]);
                }
            }
        } finally {
            file.delete();
            wrapper.disconnect();
        }
        System.exit(0);
    }

    private static byte[] read(UiAutomationShellWrapper wrapper, File file) throws IOException {
        UiAutomation automation = wrapper.getUiAutomation();
        // waitForIdle counts from the last change, however long ago, so on its own it would not wait for
        // an app that has yet to react to a tap.
        SystemClock.sleep(QUIET_MS);
        try {
            automation.waitForIdle(QUIET_MS, MAX_WAIT_MS);
        } catch (TimeoutException e) {
            // Still moving: read it as it is.
        }
        // Also empties the node cache, which would otherwise return an earlier screen.
        wrapper.setCompressedLayoutHierarchy(false);
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IOException("no active window");
        Display display = DisplayManagerGlobal.getInstance().getRealDisplay(Display.DEFAULT_DISPLAY);
        Point size = new Point();
        display.getRealSize(size);
        Files.write(file.toPath(), new byte[0]); // so a failed dump cannot return an earlier screen
        AccessibilityNodeInfoDumper.dumpWindowToFile(root, file, display.getRotation(), size.x, size.y);
        byte[] xml = Files.readAllBytes(file.toPath());
        if (xml.length == 0) throw new IOException("empty dump");
        return xml;
    }

    private static byte[] type(UiAutomationShellWrapper wrapper, String text) throws IOException {
        // Empties the node cache, like in read().
        wrapper.setCompressedLayoutHierarchy(false);
        AccessibilityNodeInfo field = wrapper.getUiAutomation().findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (field == null) throw new IOException("no field is in focus");
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) throw new IOException("the field refused the text");
        field.refresh();
        return String.valueOf(field.getText()).getBytes(StandardCharsets.UTF_8);
    }

    private static void answer(PrintStream out, String header, byte[] body) {
        out.write((header + "\n").getBytes(StandardCharsets.UTF_8), 0, header.getBytes(StandardCharsets.UTF_8).length + 1);
        out.write(body, 0, body.length);
        out.flush();
    }
}
