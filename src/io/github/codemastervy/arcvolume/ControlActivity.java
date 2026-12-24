package io.github.codemastervy.arcvolume;

import android.app.Activity;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** D-pad panel for the soundbar. Each row uses the first transport that really supports it. */
public class ControlActivity extends Activity {
    /* The soundbar's report arrives a moment after a press, so the level is read again while the panel is open. */
    private static final long REFRESH_MS = 300;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshRunnable = this::refresh;
    private Transport[] transports;
    private AudioManager audio;
    private TextView level;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        audio = getSystemService(AudioManager.class);
        transports = new Transport[] {
                new CecTransport(audio), new IrHaTransport()};
        LinearLayout column = Ui.screen(this);
        Ui.add(column, Ui.title(this, "Soundbar control"), 0);
        level = Ui.add(column, Ui.heading(this, ""), 8);
        Ui.Row first = null;
        for (ControlTable.Entry entry : ControlTable.ENTRIES) {
            Transport transport = transportFor(entry.id);
            Ui.Row row = Ui.row(this, entry.label, v -> press(entry, transport));
            row.setSummary(transport == null ? "NOT SUPPORTED over CEC" : transport.name());
            Ui.add(column, row.view, first == null ? 16 : 8);
            if (first == null) {
                first = row;
            }
        }
        first.view.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshRunnable);
        super.onPause();
    }

    private void refresh() {
        String text = SoundOutput.describe(audio.getStreamVolume(AudioManager.STREAM_MUSIC),
                audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                audio.isStreamMute(AudioManager.STREAM_MUSIC));
        if (!text.contentEquals(level.getText())) {
            level.setText(text);
        }
        handler.postDelayed(refreshRunnable, REFRESH_MS);
    }

    private Transport transportFor(String id) {
        for (Transport transport : transports) {
            if (transport.supports(id)) {
                return transport;
            }
        }
        return null;
    }

    private void press(ControlTable.Entry entry, Transport transport) {
        if (transport == null || !ControlTable.known(entry.id)) {
            Toast.makeText(this, entry.label + ": not supported over CEC", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            transport.send(entry.id);
        } catch (SecurityException e) {
            // Android refuses a change that would end Do Not Disturb.
            Toast.makeText(this, "The TV refused: Do Not Disturb is on", Toast.LENGTH_SHORT).show();
        }
    }
}
