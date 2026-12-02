package dev.zhimo.ime;

import android.app.UiAutomation;
import android.content.Context;
import android.media.AudioManager;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Count the real IME's AudioManager playback requests on the Android 8 userdebug test emulator. */
final class DeleteAudioTrace {
    private final UiAutomation ui;
    private final Pattern imeCall;

    DeleteAudioTrace(UiAutomation ui, Context context) throws Exception {
        this.ui = ui;
        java.lang.reflect.Field rpc = Class.forName("android.media.IAudioService$Stub")
                .getDeclaredField("TRANSACTION_playSoundEffectVolume");
        rpc.setAccessible(true);
        String code = " code=0x" + Integer.toHexString(rpc.getInt(null)) + "$";
        String imePid = shell("pidof dev.zhimo.ime").trim();
        if (!imePid.matches("[0-9]+")) throw new AssertionError("IME process unavailable");
        // Resolve the actual audio-service Binder node in this boot. A different service
        // may use the same numeric transaction code.
        start();
        context.getSystemService(AudioManager.class).playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, 0f);
        String calibration = shell("atrace --async_stop");
        Matcher node = Pattern.compile("-" + Process.myTid() + "\\s+\\([^\n]*?binder_transaction: [^\n]*?dest_node=(\\d+) [^\n]*?" + code,
                Pattern.MULTILINE).matcher(calibration);
        if (!node.find()) throw new AssertionError("Missing calibration call to Android audio service");
        imeCall = Pattern.compile("-" + imePid + "\\s+\\([^\n]*?binder_transaction: [^\n]*?dest_node="
                + node.group(1) + " [^\n]*?reply=0 [^\n]*?" + code, Pattern.MULTILINE);
    }

    void systemSounds(boolean enabled) throws Exception {
        shell("settings put system sound_effects_enabled " + (enabled ? "1" : "0"));
    }
    void start() throws Exception { shell("atrace --async_start -b 4096 binder_driver"); }
    int stop() throws Exception {
        Matcher events = imeCall.matcher(shell("atrace --async_stop"));
        int count = 0;
        while (events.find()) count++;
        return count;
    }
    private String shell(String command) throws Exception {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command))))) {
            StringBuilder output = new StringBuilder();
            for (String line; (line = in.readLine()) != null;) output.append(line).append('\n');
            return output.toString();
        }
    }
}
