package com.xlythe.sms.voice;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;

import com.xlythe.sms.R;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.Objects;

/** A conversation row or draft preview. Only one note can play at a time. */
public final class VoiceNoteButton extends AppCompatButton {
    private static WeakReference<VoiceNoteButton> active = new WeakReference<>(null);
    private MediaPlayer player;
    private Uri source;
    VoiceMessageView row;
    private boolean prepared;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (row == null || !prepared) return;
            row.render(player.getCurrentPosition(), player.getDuration());
            postDelayed(this, 100);
        }
    };
    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change < 0) stop();
    };

    public VoiceNoteButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        updateLabel(false);
        setEnabled(false);
        setOnClickListener(view -> toggle());
    }

    private void updateLabel(boolean playing) {
        int label = playing ? R.string.voice_stop_playing : R.string.voice_play;
        boolean inThread = getId() == R.id.voice_transport;
        if (playing && inThread) label = R.string.voice_pause;
        setContentDescription(getContext().getString(label));
        setAllCaps(false);
        setTextColor(ContextCompat.getColor(getContext(), R.color.titleText));
        setBackgroundResource(inThread ? R.drawable.voice_control : R.drawable.voice_quiet);
        Drawable icon = ContextCompat.getDrawable(getContext(),
                playing ? (inThread ? R.drawable.voice_pause : R.drawable.voice_stop) : R.drawable.voice_play).mutate();
        icon.setTint(ContextCompat.getColor(getContext(), inThread ? R.color.scheme_on_primary : R.color.scheme_primary));
        if (inThread || getId() == R.id.voice_preview) {
            setText(null);
            setForeground(icon);
            setForegroundGravity(Gravity.CENTER);
        } else {
            setText(label);
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null);
            int padding = Math.round(16 * getResources().getDisplayMetrics().density);
            setPadding(padding, 0, padding, 0);
        }
    }

    public void bind(Uri uri) {
        if (!Objects.equals(source, uri)) stop();
        source = uri;
        setEnabled(uri != null);
    }

    static void stopActive() {
        VoiceNoteButton button = active.get();
        if (button != null) button.stop();
    }

    private void toggle() {
        if (player != null) {
            int position = prepared ? player.getCurrentPosition() : (row == null ? 0 : row.position());
            stop();
            if (row != null) row.render(position, 0);
            return;
        }
        if (source == null) return;
        stopActive();
        AudioManager audio = getContext().getSystemService(AudioManager.class);
        if (audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Toast.makeText(getContext(), R.string.voice_play_error, Toast.LENGTH_SHORT).show();
            return;
        }
        active = new WeakReference<>(this);
        player = new MediaPlayer();
        try {
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            player.setOnPreparedListener(ready -> {
                if (ready != player) return;
                prepared = true;
                if (row != null && row.position() > 0) seek(row.position());
                ready.start();
                if (row != null) postDelayed(tick, 100);
            });
            player.setOnCompletionListener(done -> { if (done == player) stop(); });
            player.setOnErrorListener((failed, what, extra) -> {
                if (failed == player) playbackFailed();
                return true;
            });
            player.setDataSource(getContext(), source);
            player.prepareAsync();
            updateLabel(true);
        } catch (IOException | RuntimeException e) {
            playbackFailed();
        }
    }

    void seek(int position) {
        if (!prepared) return;
        if (android.os.Build.VERSION.SDK_INT >= 26) player.seekTo(position, MediaPlayer.SEEK_CLOSEST);
        else player.seekTo(position);
    }

    private void playbackFailed() {
        stop();
        Toast.makeText(getContext(), R.string.voice_play_error, Toast.LENGTH_SHORT).show();
    }

    private void stop() {
        if (player == null) return;
        removeCallbacks(tick);
        prepared = false;
        player.release();
        player = null;
        if (active.get() == this) active.clear();
        getContext().getSystemService(AudioManager.class).abandonAudioFocus(focusListener);
        updateLabel(false);
        if (row != null) row.render(0, 0);
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE) stop();
    }
}
