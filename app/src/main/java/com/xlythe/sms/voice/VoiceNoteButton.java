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
        setContentDescription(getContext().getString(label));
        setAllCaps(false);
        setTextColor(0xff164e46);
        setBackgroundResource(R.drawable.voice_quiet);
        Drawable icon = ContextCompat.getDrawable(getContext(),
                playing ? R.drawable.voice_stop : R.drawable.voice_play).mutate();
        icon.setTint(0xff00695c);
        if (getId() == R.id.voice_preview) {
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
            stop();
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
            player.setOnPreparedListener(ready -> { if (ready == player) ready.start(); });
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

    private void playbackFailed() {
        stop();
        Toast.makeText(getContext(), R.string.voice_play_error, Toast.LENGTH_SHORT).show();
    }

    private void stop() {
        if (player == null) return;
        player.release();
        player = null;
        if (active.get() == this) active.clear();
        getContext().getSystemService(AudioManager.class).abandonAudioFocus(focusListener);
        updateLabel(false);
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
