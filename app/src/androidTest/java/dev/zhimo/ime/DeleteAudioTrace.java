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
    private final Pattern trackCall;
    private final int setRinger;
    private final AudioManager audio;
    int trackStarts;

    DeleteAudioTrace(UiAutomation ui, Context context) throws Exception {
        this.ui = ui;
        audio = context.getSystemService(AudioManager.class);
        java.lang.reflect.Field ringer = Class.forName("android.media.IAudioService$Stub")
                .getDeclaredField("TRANSACTION_setRingerModeExternal");
        ringer.setAccessible(true); setRinger = ringer.getInt(null);
        java.lang.reflect.Field rpc = Class.forName("android.media.IAudioService$Stub")
                .getDeclaredField("TRANSACTION_playSoundEffectVolume");
        rpc.setAccessible(true);
        String code = " code=0x" + Integer.toHexString(rpc.getInt(null)) + "$";
        String imePid = shell("pidof dev.zhimo.ime").trim();
        if (!imePid.matches("[0-9]+")) throw new AssertionError("IME process unavailable");
        // Resolve the actual audio-service Binder node in this boot. A different service
        // may use the same numeric transaction code.
        String mixerPid = shell("pidof audioserver").trim();
        if (!mixerPid.matches("[0-9]+")) throw new AssertionError("AudioFlinger process unavailable");
        // On API 26 IAudioTrack::START is Binder transaction 2. Count only nodes that
        // also receive a STOP (3) from a thread in this IME process during the recording.
        trackCall = Pattern.compile("-(\\d+)\\s+\\(\\s*([^)]*)\\) [^\n]*?binder_transaction: [^\n]*?dest_node=(\\d+) dest_proc="
                + mixerPid + " [^\n]*?reply=0 [^\n]*?code=0x([23])$", Pattern.MULTILINE);
        this.imePid = imePid;
        start();
        context.getSystemService(AudioManager.class).playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, 0f);
        String calibration = shell("atrace --async_stop");
        Matcher node = Pattern.compile("-" + Process.myTid() + "\\s+\\([^\n]*?binder_transaction: [^\n]*?dest_node=(\\d+) [^\n]*?" + code,
                Pattern.MULTILINE).matcher(calibration);
        if (!node.find()) throw new AssertionError("Missing calibration call to Android audio service");
        imeCall = Pattern.compile("-" + imePid + "\\s+\\([^\n]*?binder_transaction: [^\n]*?dest_node="
                + node.group(1) + " [^\n]*?reply=0 [^\n]*?" + code, Pattern.MULTILINE);
    }

    private final String imePid;
    int ringer() { return audio.getRingerMode(); }
    void ringer(int mode) throws Exception {
        shell("service call audio " + setRinger + " i32 " + mode + " s16 com.android.shell");
        if (ringer() != mode) throw new AssertionError("Ringer mode did not change to " + mode);
    }
    void systemSounds(boolean enabled) throws Exception {
        shell("settings put system sound_effects_enabled " + (enabled ? "1" : "0"));
    }
    void start() throws Exception { shell("atrace --async_start -b 4096 binder_driver"); }
    int stop() throws Exception {
        String trace = shell("atrace --async_stop");
        Matcher tracks = trackCall.matcher(trace);
        java.util.HashMap<String, Integer> starts = new java.util.HashMap<>();
        java.util.HashSet<String> stopped = new java.util.HashSet<>();
        while (tracks.find()) {
            if (!imePid.equals(tracks.group(1)) && !imePid.equals(tracks.group(2).trim())) continue;
            String node = tracks.group(3);
            if ("2".equals(tracks.group(4))) starts.put(node, starts.getOrDefault(node, 0) + 1);
            else stopped.add(node);
        }
        trackStarts = 0;
        for (String node : stopped) trackStarts += starts.getOrDefault(node, 0);
        Matcher events = imeCall.matcher(trace);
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
