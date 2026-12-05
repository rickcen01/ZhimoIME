package dev.zhimo.ime;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.database.ContentObserver;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;
import java.io.IOException;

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
    private VibrationEffect lightTap, strongClick, strongPulse, longPulse;
    private int motorAmplitude, vibrationMillis;
    private long nextRepeatPulseAt;
    private boolean attached, normalRinger, systemSounds, systemHaptics, appHaptics, systemKeySound;
    private int style;
    private float volume;
    private SoundPool pool;
    private int keySample, repeatSample;
    private boolean keyReady, repeatReady, poolFailed;
    private MediaPlayer fallbackClick;
    private boolean fallbackReady, fallbackFailed;
    private final Runnable fallbackLoad = this::prepareFallback;
    private long pendingSoundAt;
    private boolean pendingDelete;
    private float pendingPitch;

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
        prepareHaptics();
        readPreferences();
    }

    private void prepareHaptics() {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        boolean canScale = vibrator.hasAmplitudeControl();
        if (Build.VERSION.SDK_INT >= 31 && vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)) {
            lightTap = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, .40f).compose();
        } else if (Build.VERSION.SDK_INT >= 30 && vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_TICK)
                == Vibrator.VIBRATION_EFFECT_SUPPORT_YES) {
            lightTap = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK);
        } else if (canScale) {
            lightTap = VibrationEffect.createOneShot(8, 64);
        }
        motorAmplitude = canScale ? 255 : VibrationEffect.DEFAULT_AMPLITUDE;
        strongPulse = VibrationEffect.createOneShot(canScale ? 26 : 30, motorAmplitude);
        if (Build.VERSION.SDK_INT >= 30 && vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_HEAVY_CLICK)
                == Vibrator.VIBRATION_EFFECT_SUPPORT_YES) {
            strongClick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK);
        } else if (Build.VERSION.SDK_INT >= 31 && vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK)) {
            // Android 12+ reports support for each individual primitive.
            strongClick = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f).compose();
        } else {
            strongClick = VibrationEffect.createOneShot(canScale ? 18 : 22, motorAmplitude);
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
                || key.equals("haptic") || key.equals("feedbackStyle") || key.equals("vibrationMillis"))
            readPreferences();
    }
    private void readPreferences() {
        appHaptics = prefs.haptic();
        systemKeySound = prefs.systemKeySound();
        style = prefs.feedbackStyle();
        int duration = prefs.vibrationMillis();
        if (strongPulse != null && (vibrationMillis != duration || longPulse == null)) {
            vibrationMillis = duration;
            longPulse = VibrationEffect.createOneShot(duration, motorAmplitude);
        }
        volume = prefs.sound() ? prefs.soundVolume() / 100f : 0f;
        if (attached && volume > 0f) warmSoundPreview();
        if (volume == 0f || systemKeySound) pendingSoundAt = 0;
    }

    private void preload() {
        try {
            pool = new SoundPool.Builder().setAudioAttributes(SONIFICATION).setMaxStreams(3).build();
            pool.setOnLoadCompleteListener((source, sample, status) -> {
                if (source != pool) return;
                boolean delete = sample == repeatSample;
                if (delete) repeatReady = status == 0;
                else if (sample == keySample) keyReady = status == 0;
                else return;
                if (status != 0) prepareFallback();
                if (delete == pendingDelete && freshSound() && audible() && !systemKeySound) {
                    if (status == 0) playLocal(delete, pendingPitch);
                    else if (fallbackReady) startFallback();
                }
            });
            keySample = pool.load(keyboard.getContext(), R.raw.key_click, 1);
            repeatSample = pool.load(keyboard.getContext(), R.raw.delete_tick, 1);
            if (keySample == 0 || repeatSample == 0) prepareFallback();
        } catch (RuntimeException unavailable) {
            releaseSamples();
            poolFailed = true;
            prepareFallback();
        }
    }

    void warmSoundPreview() {
        if (attached && audio != null && pool == null && !poolFailed) preload();
    }

    void release() {
        if (!attached) return;
        attached = false;
        Context context = keyboard.getContext();
        prefs.data.unregisterOnSharedPreferenceChangeListener(this);
        context.getContentResolver().unregisterContentObserver(systemSettings);
        context.unregisterReceiver(ringerChanges);
        lightTap = strongClick = strongPulse = longPulse = null;
        nextRepeatPulseAt = 0;
        releaseSamples();
    }
    private void releaseSamples() {
        keyboard.removeCallbacks(fallbackLoad);
        keyReady = repeatReady = poolFailed = false;
        if (pool != null) { pool.release(); pool = null; }
        if (fallbackClick != null) { fallbackClick.release(); fallbackClick = null; }
        fallbackReady = fallbackFailed = false;
        pendingSoundAt = 0;
    }

    void play(String action) {
        if (!attached) return;
        boolean pick = "PICK".equals(action), hold = "HOLD".equals(action);
        playHaptic(pick, hold);
        if (!hold) playKeySound(action);
    }

    private void playHaptic(boolean pick, boolean hold) {
        if (!appHaptics || !systemHaptics || (style == 2 && !pick)) return;
        if (style == Prefs.LIGHT_TAP) {
            if (lightTap != null) vibrate(lightTap);
            else keyboard.performHapticFeedback(Build.VERSION.SDK_INT >= 34
                    ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK : HapticFeedbackConstants.CLOCK_TICK);
            // Throttle only automatic repeats. Each new finger-down gets immediate feedback.
            nextRepeatPulseAt = SystemClock.uptimeMillis() + 110;
        } else if (style == Prefs.LONG_FEEDBACK && longPulse != null) {
            vibrate(longPulse);
            // Leave a perceptible gap between repeats without delaying the next deletion.
            nextRepeatPulseAt = SystemClock.uptimeMillis() + vibrationMillis + 20;
        } else if (hold) {
            keyboard.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        } else if (style >= Prefs.FIRM_FEEDBACK && strongClick != null) {
            VibrationEffect effect = style == Prefs.PULSE_FEEDBACK || pick ? strongPulse : strongClick;
            vibrate(effect);
        } else if (pick) {
            keyboard.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
        } else keyboard.performHapticFeedback(style == 0 && Build.VERSION.SDK_INT >= 34
                ? HapticFeedbackConstants.SEGMENT_FREQUENT_TICK : HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void vibrate(VibrationEffect effect) {
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, TouchVibration.ATTRIBUTES);
        else vibrator.vibrate(effect, SONIFICATION);
    }

    String playHapticPreview() {
        if (!attached) return null;
        if (strongPulse == null) return "设备未报告可用的振动马达";
        if (!systemHaptics) return "请在系统设置中开启触感和键盘振动";
        playHaptic(style == 2, false);
        return null;
    }

    private void playKeySound(String action) {
        if (!audible()) return;
        boolean pick = "PICK".equals(action), delete = "BACKSPACE".equals(action);
        boolean space = "SPACE".equals(action), confirm = pick || "ENTER".equals(action);
        float pitch = space ? .78f : confirm ? 1.12f : 1f;
        if (!systemKeySound) { playLocal(delete, pitch); return; }
        int sound = delete ? AudioManager.FX_KEYPRESS_DELETE : space ? AudioManager.FX_KEYPRESS_SPACEBAR :
                confirm ? AudioManager.FX_KEYPRESS_RETURN : AudioManager.FX_KEYPRESS_STANDARD;
        audio.playSoundEffect(sound, volume);
    }

    private boolean audible() {
        return attached && audio != null && volume > 0f && normalRinger && (!systemKeySound || systemSounds);
    }

    private void playLocal(boolean delete, float pitch) {
        boolean ready = delete ? repeatReady : keyReady;
        if (ready && pool.play(delete ? repeatSample : keySample, volume, volume, 1, 0, pitch) != 0) {
            pendingSoundAt = 0;
            return;
        }
        // One recent click can be completed by the async loader. Never queue a
        // burst of delayed key sounds or construct a player inside a touch event.
        pendingSoundAt = SystemClock.uptimeMillis();
        pendingDelete = delete;
        pendingPitch = pitch;
        if (fallbackReady) { startFallback(); return; }
        if (fallbackFailed) { playSystemFallback(); return; }
        if (ready) {
            keyboard.removeCallbacks(fallbackLoad);
            keyboard.post(fallbackLoad);
        }
    }
    private void prepareFallback() {
        if (!attached || fallbackClick != null || fallbackFailed) return;
        try (AssetFileDescriptor fd = keyboard.getResources().openRawResourceFd(R.raw.key_click)) {
            fallbackClick = new MediaPlayer();
            fallbackClick.setAudioAttributes(SONIFICATION);
            fallbackClick.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            fallbackClick.setOnPreparedListener(player -> {
                if (player != fallbackClick) return;
                fallbackReady = true;
                if (freshSound() && audible() && !systemKeySound) startFallback();
            });
            fallbackClick.setOnErrorListener((player, what, extra) -> {
                if (player == fallbackClick) discardFallback();
                return true;
            });
            fallbackClick.prepareAsync();
        } catch (IOException | RuntimeException unavailable) { discardFallback(); }
    }
    private void startFallback() {
        try {
            fallbackClick.setVolume(volume, volume);
            if (fallbackClick.isPlaying()) fallbackClick.seekTo(0);
            fallbackClick.start();
            pendingSoundAt = 0;
        } catch (IllegalStateException unavailable) { discardFallback(); }
    }
    private void discardFallback() {
        if (fallbackClick != null) fallbackClick.release();
        fallbackClick = null;
        fallbackReady = false;
        fallbackFailed = true;
        if (freshSound() && audible() && !systemKeySound) playSystemFallback();
    }
    private boolean freshSound() {
        return pendingSoundAt != 0 && SystemClock.uptimeMillis() - pendingSoundAt < 150;
    }
    private void playSystemFallback() {
        pendingSoundAt = 0;
        if (systemSounds) audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, volume);
    }

    String previewSound() {
        readPreferences();
        if (!prefs.sound()) return "按键音已关闭。";
        if (volume == 0f) return "按键音量为 0，请调高知墨的按键音量。";
        if (audio == null) return "设备音频服务不可用。";
        if (!normalRinger) return "手机处于静音或振动模式，切换到响铃模式即可试听。";
        if (systemKeySound && !systemSounds) return "系统触摸音效已关闭，可选「清脆短音」或开启系统触摸音效。";
        NotificationManager notifications = keyboard.getContext().getSystemService(NotificationManager.class);
        int filter = notifications == null ? NotificationManager.INTERRUPTION_FILTER_UNKNOWN : notifications.getCurrentInterruptionFilter();
        if (filter == NotificationManager.INTERRUPTION_FILTER_NONE || filter == NotificationManager.INTERRUPTION_FILTER_ALARMS)
            return "手机的勿扰模式已静音系统音效。";
        if (audio.getStreamVolume(SONIFICATION.getVolumeControlStream()) == 0) return "手机的系统音效音量为 0，请在系统设置中调高音量。";
        playKeySound("");
        if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) return "勿扰模式已开启。能否听到键音取决于手机的勿扰设置。";
        return "";
    }

    void playDeleteRepeat() {
        if (!attached) return;
        if ((style == Prefs.LIGHT_TAP || style == Prefs.LONG_FEEDBACK) && SystemClock.uptimeMillis() >= nextRepeatPulseAt)
            playHaptic(false, false);
        if (!audible()) return;
        if (!systemKeySound) { playLocal(true, 1f); return; }
        if (repeatReady && pool.play(repeatSample, volume, volume, 1, 0, 1f) != 0) return;
        audio.playSoundEffect(AudioManager.FX_KEYPRESS_DELETE, volume);
    }
}
