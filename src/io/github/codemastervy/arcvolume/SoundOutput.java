package io.github.codemastervy.arcvolume;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

/** Whether the TV says its sound goes to a soundbar on HDMI ARC or eARC. */
final class SoundOutput {
    private SoundOutput() {
    }

    static boolean soundbarConnected(AudioManager audio) {
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (isArc(device.getType())) {
                return true;
            }
        }
        return false;
    }

    static boolean isArc(int type) {
        return type == AudioDeviceInfo.TYPE_HDMI_ARC || type == AudioDeviceInfo.TYPE_HDMI_EARC;
    }

    /** What the control panel says about the current level. */
    static String describe(int level, int max, boolean muted) {
        return muted ? "Muted (level " + level + ")" : "Level " + level + " of " + max;
    }
}
