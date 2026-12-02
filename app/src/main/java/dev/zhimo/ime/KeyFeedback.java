package dev.zhimo.ime;

import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Use the phone's keyboard effects and the user's system sound and vibration settings. */
final class KeyFeedback {
    private final Prefs prefs;
    private final View keyboard;
    private final AudioManager audio;

    KeyFeedback(View keyboard, Prefs prefs) {
        this.keyboard = keyboard;
        this.prefs = prefs;
        audio = keyboard.getContext().getSystemService(AudioManager.class);
    }

    void play(String action) {
        boolean pick = "PICK".equals(action);
        int feel = prefs.feedbackStyle();
        if (prefs.haptic() && (feel != 2 || pick)) {
            int effect = HapticFeedbackConstants.KEYBOARD_TAP;
            if (pick) effect = Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY;
            else if ("HOLD".equals(action)) effect = HapticFeedbackConstants.LONG_PRESS;
            else if (feel == 0 && Build.VERSION.SDK_INT >= 34) effect = HapticFeedbackConstants.SEGMENT_FREQUENT_TICK;
            keyboard.performHapticFeedback(effect);
        }
        if (!"HOLD".equals(action)) playSound(action);
    }

    void playSound(String action) {
        int volume = prefs.soundVolume();
        if (!prefs.sound() || volume == 0 || audio == null
                || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
                || Settings.System.getInt(keyboard.getContext().getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0) return;
        int sound = "BACKSPACE".equals(action) ? AudioManager.FX_KEYPRESS_DELETE
                : "SPACE".equals(action) ? AudioManager.FX_KEYPRESS_SPACEBAR
                : "ENTER".equals(action) || "PICK".equals(action) ? AudioManager.FX_KEYPRESS_RETURN : AudioManager.FX_KEYPRESS_STANDARD;
        audio.playSoundEffect(sound, volume / 100f);
    }
}
