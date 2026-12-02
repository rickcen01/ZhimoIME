package dev.zhimo.ime;

import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Keyboard feedback follows the device's touch-sound, ringer and haptic settings. */
final class KeyFeedback {
    private final Prefs prefs;
    private final View keyboard;
    private final AudioManager audio;
    private SoundPool repeatPool;
    private int repeatSample;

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

    void prepareDeleteRepeat() {
        if (repeatPool != null || audio == null || !prefs.sound() || prefs.soundVolume() == 0) return;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            repeatPool = new SoundPool.Builder().setAudioAttributes(attributes).setMaxStreams(1).build();
            repeatPool.setOnLoadCompleteListener((pool, sample, status) -> {
                // A detached keyboard may still have a load-complete message queued.
                if (pool != repeatPool) return;
                if (status == 0) repeatSample = sample;
                else release();
            });
            if (repeatPool.load(keyboard.getContext(), R.raw.delete_tick, 1) == 0) release();
        } catch (RuntimeException unavailable) {
            release();
        }
    }

    void release() {
        repeatSample = 0;
        if (repeatPool != null) {
            repeatPool.release();
            repeatPool = null;
        }
    }

    private float enabledVolume() {
        int volume = prefs.soundVolume();
        if (!prefs.sound() || volume == 0 || audio == null
                || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL
                || Settings.System.getInt(keyboard.getContext().getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1) == 0) return 0f;
        return volume / 100f;
    }

    void playDeleteRepeat() {
        float level = enabledVolume();
        if (level == 0f) return;
        // Each actual repeat starts one short sample. Nothing queues up after release.
        if (repeatSample != 0 && repeatPool.play(repeatSample, level, level, 1, 0, 1f) != 0) return;
        audio.playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, level);
    }

    private void playSound(String action) {
        float level = enabledVolume();
        if (level == 0f) return;
        int sound = "BACKSPACE".equals(action) ? AudioManager.FX_KEYPRESS_DELETE
                : "SPACE".equals(action) ? AudioManager.FX_KEYPRESS_SPACEBAR
                : "ENTER".equals(action) || "PICK".equals(action) ? AudioManager.FX_KEYPRESS_RETURN : AudioManager.FX_KEYPRESS_STANDARD;
        // Also covers enabling sound while an existing keyboard is attached.
        if (sound == AudioManager.FX_KEYPRESS_DELETE) prepareDeleteRepeat();
        audio.playSoundEffect(sound, level);
    }
}
