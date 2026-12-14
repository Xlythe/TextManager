package com.xlythe.sms.voice;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.HapticFeedbackConstantsCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import com.xlythe.sms.R;
import com.xlythe.sms.util.InteractionHaptics;
import java.io.File;
import java.io.IOException;
import java.util.function.IntConsumer;

public final class VoiceNoteComposer extends Fragment {
    public interface Listener {
        void chooseSendSubscription(View origin, IntConsumer send);
        boolean sendVoiceNote(File file, int subscriptionId);
    }

    private static final int MICROPHONE = 1;
    private MediaRecorder recorder;
    private File draft;
    private ImageButton record;
    private View sendButton;
    private VoiceWaveform wave;
    private VoiceNoteButton preview;
    private Chronometer elapsed;
    private TextView status;
    private long duration;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle state) {
        if (state != null && state.getString("draft") != null) {
            File saved = new File(requireContext().getCacheDir(), state.getString("draft"));
            if (saved.isFile() && saved.length() > 0) draft = saved;
            if (draft != null) duration = state.getLong("duration");
        }
        View panel = inflater.inflate(R.layout.composer_voice_note, container, false);
        record = panel.findViewById(R.id.voice_record);
        preview = panel.findViewById(R.id.voice_preview);
        elapsed = panel.findViewById(R.id.voice_elapsed);
        status = panel.findViewById(R.id.voice_status);
        wave = panel.findViewById(R.id.voice_wave);
        if (state != null) wave.restore(state.getFloatArray("levels"));
        sendButton = panel.findViewById(R.id.voice_send);
        sendButton.setOnClickListener(v -> send());
        panel.findViewById(R.id.voice_discard).setOnClickListener(v -> {
            if (recorder != null) {
                discardRecording();
                feedback(HapticFeedbackConstantsCompat.GESTURE_END);
            }
            close();
        });
        if (draft != null) status.setText(R.string.voice_ready);
        record.setOnClickListener(v -> {
            if (recorder != null) finishRecording();
            else if (requireContext().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording();
            else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
        });
        render();
        if (state == null) {
            panel.post(() -> {
                if (isResumed() && draft == null) record.performClick();
            });
        }
        return panel;
    }

    private void close() {
        getParentFragmentManager().popBackStack();
    }

    @Override public void onRequestPermissionsResult(int code, @NonNull String[] permissions, @NonNull int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != MICROPHONE || getView() == null) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startRecording();
        else status.setText(R.string.voice_permission);
    }

    private void feedback(int effect) {
        // A lifecycle save may stop the recorder without a user action.
        if (isResumed() && record != null) ViewCompat.performHapticFeedback(record, effect);
    }

    private void startRecording() {
        VoiceNoteButton.stopActive();
        File previous = draft;
        File output = null;
        MediaRecorder next = new MediaRecorder();
        try {
            output = File.createTempFile("voice-", ".amr", requireContext().getCacheDir());
            next.setAudioSource(MediaRecorder.AudioSource.MIC);
            next.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB);
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            next.setOutputFile(output.getAbsolutePath());
            next.setMaxDuration(90000);
            next.setOnInfoListener((r, what, extra) -> {
                if (r == recorder && what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) finishRecording();
            });
            next.setOnErrorListener((r, what, extra) -> {
                if (r != recorder) return;
                discardRecording();
                render();
                status.setText(R.string.voice_record_error);
                feedback(HapticFeedbackConstantsCompat.REJECT);
            });
            next.prepare();
            next.start();
            if (previous != null) previous.delete();
            recorder = next;
            wave.clear();
            wave.post(sampleLevel);
            draft = output;
            elapsed.setBase(SystemClock.elapsedRealtime());
            elapsed.start();
            status.setText(R.string.voice_recording);
            feedback(HapticFeedbackConstantsCompat.GESTURE_START);
        } catch (RuntimeException | IOException e) {
            next.release();
            if (output != null) output.delete();
            status.setText(R.string.voice_record_error);
            feedback(HapticFeedbackConstantsCompat.REJECT);
        }
        render();
    }

    private void finishRecording() {
        if (recorder == null) return;
        wave.removeCallbacks(sampleLevel);
        duration = SystemClock.elapsedRealtime() - elapsed.getBase();
        elapsed.stop();
        try {
            recorder.stop();
            status.setText(R.string.voice_ready);
            feedback(HapticFeedbackConstantsCompat.GESTURE_END);
        } catch (RuntimeException e) {
            draft.delete();
            draft = null;
            duration = 0;
            status.setText(R.string.voice_record_error);
            feedback(HapticFeedbackConstantsCompat.REJECT);
        } finally {
            recorder.release();
            recorder = null;
        }
        render();
    }

    private void discardRecording() {
        wave.removeCallbacks(sampleLevel);
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        elapsed.stop();
        if (draft != null) draft.delete();
        draft = null;
        duration = 0;
    }

    private final Runnable sampleLevel = new Runnable() {
        @Override public void run() {
            if (recorder == null) return;
            try {
                wave.append(recorder.getMaxAmplitude());
            } catch (IllegalStateException stopped) {
                // The media service can stop before its error callback reaches the UI thread.
                discardRecording();
                render();
                status.setText(R.string.voice_record_error);
                feedback(HapticFeedbackConstantsCompat.REJECT);
                return;
            }
            wave.postDelayed(this, 100);
        }
    };

    private void render() {
        boolean ready = draft != null && recorder == null;
        record.setImageResource(recorder != null ? R.drawable.voice_stop : R.drawable.voice_mic);
        record.setContentDescription(getString(recorder != null ? R.string.voice_stop : ready ? R.string.voice_again : R.string.voice_record));
        preview.bind(ready ? Uri.fromFile(draft) : null);
        preview.setVisibility(ready ? View.VISIBLE : View.GONE);
        if (recorder == null) elapsed.setBase(SystemClock.elapsedRealtime() - duration);
        sendButton.setVisibility(ready ? View.VISIBLE : View.GONE);
    }

    private void send() {
        if (draft == null || recorder != null) return;
        Listener listener = (Listener) requireActivity();
        listener.chooseSendSubscription(sendButton, subscriptionId -> send(listener, subscriptionId));
    }

    private void send(Listener listener, int subscriptionId) {
        if (draft == null || !isAdded() || getView() == null || recorder != null) return;
        Context context = requireContext();
        VoiceNoteButton.stopActive();
        File directory = new File(context.getCacheDir(), "voice-notes");
        File note = new File(directory, draft.getName());
        if ((!directory.isDirectory() && !directory.mkdirs()) || !draft.renameTo(note)) {
            status.setText(R.string.voice_send_error);
            InteractionHaptics.reject(sendButton);
            return;
        }
        if (!listener.sendVoiceNote(note, subscriptionId)) {
            if (!note.renameTo(draft)) { note.delete(); draft = null; }
            render();
            status.setText(R.string.voice_send_error);
            InteractionHaptics.reject(sendButton);
            return;
        }
        InteractionHaptics.confirm(sendButton);
        draft = null;
        close();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        finishRecording();
        super.onSaveInstanceState(state);
        if (draft != null) state.putString("draft", draft.getName());
        state.putLong("duration", duration);
        state.putFloatArray("levels", wave.levels());
    }

    @Override public void onStop() {
        finishRecording();
        VoiceNoteButton.stopActive();
        super.onStop();
    }

    @Override public void onDestroy() {
        if (getActivity() != null && !getActivity().isChangingConfigurations() && draft != null) discardRecording();
        super.onDestroy();
    }
}
