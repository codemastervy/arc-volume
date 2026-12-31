package io.github.codemastervy.arcvolume;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * Shows the STREAM_MUSIC index (the soundbar's own volume level reported over CEC)
 * in a short-lived overlay badge, as soon as it changes. While a key is held the badge
 * moves one step at a time and then settles on the level the soundbar reports.
 */
public class VolumeService extends Service {
    private static final String TAG = "ArcVolume";
    private static final String CHANNEL_ID = "arc_volume";
    private static final int NOTIFICATION_ID = 1;

    /** Start intent extra naming who started the service, for the log. */
    static final String EXTRA_REASON = "io.github.codemastervy.arcvolume.REASON";
    /** Start intent extra asking to show the badge once with the current level. */
    private static final String EXTRA_PREVIEW = "io.github.codemastervy.arcvolume.PREVIEW";

    static final int STOPPED = 0;
    /** Running, but the system did not accept the foreground start, so it may stop the service. */
    static final int BACKGROUND = 1;
    static final int FOREGROUND = 2;

    private static final String ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION";
    private static final String ACTION_MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION";
    private static final String EXTRA_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE";
    private static final String EXTRA_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE";
    private static final String EXTRA_PREVIOUS_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE";

    /*
     * Pause set by the position editor, which runs in this process on the main thread and
     * shows its own sample badge.
     */
    private static boolean overlayPaused;
    /** The running instance, so a pause can take the badge down at once. */
    private static VolumeService running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = this::hideOverlay;
    private final Runnable settleRunnable = this::onSettled;
    private final VolumeReceiver volumeReceiver = new VolumeReceiver(this);
    /* SharedPreferences keeps listeners weakly, so the field holds it. */
    private final SharedPreferences.OnSharedPreferenceChangeListener settingsListener =
            (prefs, key) -> onSettingChanged(key);

    private AudioManager audio;
    private WindowManager windows;
    private VolumeBadgeView badge;
    private WindowManager.LayoutParams layoutParams;
    private boolean overlayAdded;
    private final BadgeTiming timing = new BadgeTiming();
    private HaWebhook homeAssistant;

    /*
     * Static nested class instead of an anonymous one: d8 8.2.2 (build-tools 34.0.0) crashes on
     * the MethodParameters attribute that javac 21 emits for an inner class's implicit outer parameter.
     */
    private static final class VolumeReceiver extends BroadcastReceiver {
        private final VolumeService service;

        VolumeReceiver(VolumeService service) {
            this.service = service;
        }

        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getIntExtra(EXTRA_STREAM_TYPE, -1) != AudioManager.STREAM_MUSIC) {
                return;
            }
            int value = intent.getIntExtra(EXTRA_VALUE, 0);
            int previous = intent.getIntExtra(EXTRA_PREVIOUS_VALUE, value);
            service.onVolumeEvent(intent.getAction(), previous, value);
        }
    }

    /** Hides the badge at once and keeps it hidden until unpaused. Main thread only. */
    static void setOverlayPaused(boolean paused) {
        overlayPaused = paused;
        if (paused && running != null) {
            running.handler.removeCallbacks(running.hideRunnable);
            running.hideOverlay();
        }
    }

    /** Starts the service; returns false if the system refuses a start from the background. */
    static boolean start(Context context, String reason) {
        return start(context, new Intent(context, VolumeService.class).putExtra(EXTRA_REASON, reason));
    }

    /** Shows the badge briefly at its saved position and scale, with the current level. */
    static boolean preview(Context context) {
        return start(context, new Intent(context, VolumeService.class)
                .putExtra(EXTRA_REASON, "preview")
                .putExtra(EXTRA_PREVIEW, true));
    }

    private static boolean start(Context context, Intent intent) {
        try {
            context.startForegroundService(intent);
            return true;
        } catch (IllegalStateException e) {
            Log.w(TAG, "cannot start service (" + intent.getStringExtra(EXTRA_REASON) + ")", e);
            return false;
        }
    }

    /** {@link #STOPPED}, {@link #BACKGROUND} or {@link #FOREGROUND}, as the system sees it. */
    @SuppressWarnings("deprecation")
    static int state(Context context) {
        ActivityManager activities = context.getSystemService(ActivityManager.class);
        // getRunningServices still returns the caller's own services.
        for (ActivityManager.RunningServiceInfo info : activities.getRunningServices(Integer.MAX_VALUE)) {
            if (info.service.getPackageName().equals(context.getPackageName())
                    && info.service.getClassName().equals(VolumeService.class.getName())) {
                return info.foreground ? FOREGROUND : BACKGROUND;
            }
        }
        return STOPPED;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = this;
        audio = getSystemService(AudioManager.class);
        windows = getSystemService(WindowManager.class);
        homeAssistant = new HaWebhook(homeAssistantUrl(), line -> Log.i(TAG, line));
        createOverlayView();
        attachOverlay();
        AppSettings.prefs(this).registerOnSharedPreferenceChangeListener(settingsListener);
        RestartJobService.schedule(this);

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_VOLUME_CHANGED);
        filter.addAction(ACTION_MUTE_CHANGED);
        registerReceiver(volumeReceiver, filter, Context.RECEIVER_EXPORTED);
        publishLevel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String reason = intent == null ? "restarted" : intent.getStringExtra(EXTRA_REASON);
        try {
            startForeground(NOTIFICATION_ID, buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } catch (RuntimeException e) {
            Log.w(TAG, "foreground start refused (" + reason + "): " + e.getMessage());
        }
        boolean foreground = state(this) == FOREGROUND;
        if (Intent.ACTION_BOOT_COMPLETED.equals(reason)) {
            AppSettings.prefs(this).edit()
                    .putInt(AppSettings.KEY_BOOT_VERIFIED, AppSettings.bootCount(this))
                    .apply();
        }
        Log.i(TAG, "service started, volume=" + audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                + " foreground=" + foreground + " reason=" + reason
                + " autoStartScreen=" + SystemScreens.autoStartScreen(this));
        if (intent != null && intent.getBooleanExtra(EXTRA_PREVIEW, false)) {
            showPreview();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = null;
        unregisterReceiver(volumeReceiver);
        AppSettings.prefs(this).unregisterOnSharedPreferenceChangeListener(settingsListener);
        handler.removeCallbacksAndMessages(null);
        homeAssistant.close();
        removeOverlay();
        super.onDestroy();
    }

    /** The screen changed size or density: put the badge back in its place. */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyPlacement();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Shows a new level or mute at once; see {@link BadgeTiming} for the soundbar's late reports. */
    private void onVolumeEvent(String action, int previous, int value) {
        long now = SystemClock.uptimeMillis();
        long stayMs = AppSettings.seconds(this) * 1000L;
        boolean show = true;
        if (value != previous) {
            show = timing.onLevel(previous, value, now, stayMs);
        } else {
            timing.show(audio.getStreamVolume(AudioManager.STREAM_MUSIC), now, stayMs);
        }
        Log.i(TAG, action + ": " + previous + " -> " + value + " shown=" + timing.shown()
                + " hideIn=" + (timing.hideAt() - now));
        handler.removeCallbacks(settleRunnable);
        handler.postDelayed(settleRunnable, timing.settleMs());
        showLevel(show);
    }

    private void onSettled() {
        int volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        showLevel(timing.onSettled(volume, AppSettings.seconds(this) * 1000L));
        publishLevel();
    }

    /** Only called with a settled level, never with one the soundbar has not confirmed. */
    private void publishLevel() {
        homeAssistant.publish(audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                audio.isStreamMute(AudioManager.STREAM_MUSIC),
                SoundOutput.soundbarConnected(audio));
    }

    /** The address build.sh put in the manifest, or null. */
    private String homeAssistantUrl() {
        try {
            ApplicationInfo info = getPackageManager()
                    .getApplicationInfo(getPackageName(), PackageManager.GET_META_DATA);
            return info.metaData == null ? null : info.metaData.getString(HaWebhook.META_URL);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Updates the badge; {@code show} also puts it on screen if it is not there. */
    private void showLevel(boolean show) {
        badge.setState(timing.shown(), audio.isStreamMute(AudioManager.STREAM_MUSIC));
        if (!show && !badge.isOn()) {
            return;
        }
        if (AppSettings.arcOnly(this) && !SoundOutput.soundbarConnected(audio)) {
            return;
        }
        showOverlay();
    }

    private void showPreview() {
        timing.show(audio.getStreamVolume(AudioManager.STREAM_MUSIC), SystemClock.uptimeMillis(),
                AppSettings.seconds(this) * 1000L);
        badge.setState(timing.shown(), audio.isStreamMute(AudioManager.STREAM_MUSIC));
        showOverlay();
    }

    private void onSettingChanged(String key) {
        if (AppSettings.KEY_RIGHT_DP.equals(key) || AppSettings.KEY_TOP_DP.equals(key)
                || AppSettings.KEY_SCALE.equals(key)) {
            applyPlacement();
        }
    }

    private void createOverlayView() {
        badge = new VolumeBadgeView(this);
        badge.setOn(false);

        layoutParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        layoutParams.gravity = Gravity.TOP | Gravity.LEFT;
        layoutParams.setTitle("ArcVolumeOverlay");
        applyPlacement();
    }

    /** Moves and scales the badge to the saved settings, keeping it fully on screen. */
    private void applyPlacement() {
        int scale = AppSettings.scale(this);
        Rect screen = windows.getMaximumWindowMetrics().getBounds();
        Rect frame = VolumeBadgeView.frame(screen.width(), screen.height(),
                getResources().getDisplayMetrics().density,
                AppSettings.rightDp(this), AppSettings.topDp(this), scale);
        badge.setScale(scale);
        layoutParams.x = frame.left;
        layoutParams.y = frame.top;
        if (overlayAdded) {
            windows.updateViewLayout(badge, layoutParams);
        }
    }

    /**
     * Adds the badge's window, with nothing drawn on it. It stays for as long as the service runs:
     * creating a window takes up to a second on a busy TV, drawing on one takes a frame.
     */
    private boolean attachOverlay() {
        if (!overlayAdded) {
            try {
                windows.addView(badge, layoutParams);
                overlayAdded = true;
            } catch (RuntimeException e) {
                Log.e(TAG, "cannot add overlay (SYSTEM_ALERT_WINDOW not allowed?)", e);
            }
        }
        return overlayAdded;
    }

    private void showOverlay() {
        if (overlayPaused || !attachOverlay()) {
            return;
        }
        handler.removeCallbacks(hideRunnable);
        badge.setOn(true);
        handler.postAtTime(hideRunnable, timing.hideAt());
    }

    /** Not faded: the TV's own panel is cut off too. */
    private void hideOverlay() {
        badge.setOn(false);
    }

    private void removeOverlay() {
        if (overlayAdded) {
            windows.removeViewImmediate(badge);
            overlayAdded = false;
        }
    }

    private Notification buildNotification() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Volume overlay", NotificationManager.IMPORTANCE_MIN));
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentTitle("ARC Volume")
                .setOngoing(true)
                .build();
    }
}
