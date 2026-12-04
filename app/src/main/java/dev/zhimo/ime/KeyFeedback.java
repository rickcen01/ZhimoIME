package dev.zhimo.ime;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Main-thread feedback for the attached IME. No settings-provider reads or sample loads on key-down. */
final class KeyFeedback implements SharedPreferences.OnSharedPreferenceChangeListener {
    // AOSP Settings.System marks this setting @Readable, starting with Android 15.
    private static final String KEYBOARD_VIBRATION = "keyboard_vibration_enabled";
    private static final AudioAttributes SONIFICATION = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
    private static class TouchVibration {
        static final VibrationAttributes ATTRIBUTES = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH);
    }
    private final Prefs prefs;
    private final View keyboard;
    private final AudioManager audio;
    private final Vibrator vibrator;
    private VibrationEffect strongClick;
    private boolean attached, normalRinger, systemSounds, systemHaptics, appHaptics, systemKeySound;
    private int style;
    private float volume;
    private SoundPool pool;
    private int keySample, repeatSample;
    private boolean keyReady, repeatReady;

    private final ContentObserver systemSettings = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { if (attached) readSystemSettings(); }
    };
    private final BroadcastReceiver ringerChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (attached) normalRinger = audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
        }
    };

    KeyFeedback(View keyboard, Prefs prefs) {
        this.keyboard = keyboard;
        this.prefs = prefs;
        Context context = keyboard.getContext();
        audio = context.getSystemService(AudioManager.class);
        vibrator = context.getSystemService(Vibrator.class);
    }

    void attach() {
        if (attached) return;
        attached = true;
        Context context = keyboard.getContext();
        ContentResolver resolver = context.getContentResolver();
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SOUND_EFFECTS_ENABLED), false, systemSettings);
        resolver.registerContentObserver(Settings.System.getUriFor(Settings.System.HAPTIC_FEEDBACK_ENABLED), false, systemSettings);
        if (Build.VERSION.SDK_INT >= 35)
            resolver.registerContentObserver(Settings.System.getUriFor(KEYBOARD_VIBRATION), false, systemSettings);
        IntentFilter filter = new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(ringerChanges, filter, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(ringerChanges, filter);
        normalRinger = audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
        readSystemSettings();
        prefs.data.registerOnSharedPreferenceChangeListener(this);
        readPreferences();
        // Request a motor-tuned pulse only where Android reports native support.
        if (Build.VERSION.SDK_INT >= 30 && vibrator != null && vibrator.hasVibrator()) {
            if (vibrator.areEffectsSupported(VibrationEffect.EFFECT_HEAVY_CLICK)[0] == Vibrator.VIBRATION_EFFECT_SUPPORT_YES)
                strongClick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK);
            else if (vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK))
                strongClick = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f).compose();
        }
    }

    private void readSystemSettings() {
        ContentResolver resolver = keyboard.getContext().getContentResolver();
        systemSounds = Settings.System.getInt(resolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0;
        systemHaptics = Settings.System.getInt(resolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
                && (Build.VERSION.SDK_INT < 35 || Settings.System.getInt(resolver, KEYBOARD_VIBRATION, 1) != 0);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences data, String key) {
        if (key == null || key.equals("keySound") || key.equals("systemKeySound") || key.equals("soundVolume")
                || key.equals("haptic") || key.equals("feedbackStyle"))
            readPreferences();
    }
    private void readPreferences() {
        appHaptics = prefs.haptic();
        systemKeySound = prefs.systemKeySound();
        style = prefs.feedbackStyle();
        volume = prefs.sound() ? prefs.soundVolume() / 100f : 0f;
        if (attached && volume > 0f && audio != null && pool == null) preload();
    }

    private void preload() {
        try {
            pool = new SoundPool.Builder().setAudioAttributes(SONIFICATION).setMaxStreams(3).build();
            pool.setOnLoadCompleteListener((source, sample, status) -> {
                if (source != pool || status != 0) return;
                if (sample == keySample) keyReady = true;
                if (sample == repeatSample) repeatReady = true;
            });
            keySample = pool.load(keyboard.getContext(), R.raw.key_click, 1);
            repeatSample = pool.load(keyboard.getContext(), R.raw.delete_tick, 1);
        } catch (RuntimeException unavailable) {
            releaseSamples();
        }
    }

    void release() {
        if (!attached) return;
        attached = false;
        Context context = keyboard.getContext();
        prefs.data.unregisterOnSharedPreferenceChangeListener(this);
        context.getContentResolver().unregisterContentObserver(systemSettings);
        context.unregisterReceiver(ringerChanges);
        strongClick = null;
        releaseSamples();
    }
    private void releaseSamples() {
        keyReady = repeatReady = false;
        if (pool != null) { pool.release(); pool = null; }
    }

    void play(String action) {
        if (!attached) return;
        boolean pick = "PICK".equals(action), hold = "HOLD".equals(action);
        if (appHaptics && systemHaptics && (style != 2 || pick)) {
            if (hold) keyboard.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            else if (pick) keyboard.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
            else if (style == Prefs.FIRM_FEEDBACK && strongClick != null) {
                if (Build.VERSION.SDK_INT >= 33)
                    vibrator.vibrate(strongClick, TouchVibration.ATTRIBUTES);
                else vibrator.vibrate(strongClick, SONIFICATION);
            } else keyboard.performHapticFeedback(style == 0 && Build.VERSION.SDK_INT >= 34
                    ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK : HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (hold || !audible()) return;
        if ("BACKSPACE".equals(action)) { audio.playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, volume); return; }
        boolean space = "SPACE".equals(action), confirm = pick || "ENTER".equals(action);
        float pitch = space ? .78f : confirm ? 1.12f : 1f;
        if (!systemKeySound && keyReady && pool.play(keySample, volume, volume, 1, 0, pitch) != 0) return;
        int sound = space ? AudioManager.FX_KEYPRESS_SPACEBAR : confirm ? AudioManager.FX_KEYPRESS_RETURN : AudioManager.FX_KEYPRESS_STANDARD;
        audio.playSoundEffect(sound, volume);
    }

    private boolean audible() { return attached && audio != null && volume > 0f && normalRinger && systemSounds; }

    void playDeleteRepeat() {
        if (!audible()) return;
        if (repeatReady && pool.play(repeatSample, volume, volume, 1, 0, 1f) != 0) return;
        audio.playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, volume);
    }
}
