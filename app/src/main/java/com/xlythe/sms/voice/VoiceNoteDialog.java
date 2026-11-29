package com.xlythe.sms.voice;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.xlythe.sms.R;
import java.io.File;
import java.io.IOException;

public final class VoiceNoteDialog extends DialogFragment {
    public interface Listener {
        boolean sendVoiceNote(File file);
    }

    private static final int MICROPHONE = 1;
    private MediaRecorder recorder;
    private File draft;
    private Button record;
    private VoiceNoteButton preview;
    private Chronometer elapsed;
    private TextView status;
    private long duration;

    @NonNull @Override public Dialog onCreateDialog(Bundle state) {
        if (state != null && state.getString("draft") != null) {
            File saved = new File(requireContext().getCacheDir(), state.getString("draft"));
            if (saved.isFile() && saved.length() > 0) draft = saved;
            if (draft != null) duration = state.getLong("duration");
        }
        View panel = View.inflate(requireContext(), R.layout.dialog_voice_note, null);
        record = panel.findViewById(R.id.voice_record);
        preview = panel.findViewById(R.id.voice_preview);
        elapsed = panel.findViewById(R.id.voice_elapsed);
        status = panel.findViewById(R.id.voice_status);
        if (draft != null) status.setText(R.string.voice_ready);
        record.setOnClickListener(v -> {
            if (recorder != null) finishRecording();
            else if (requireContext().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording();
            else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
        });
        return new AlertDialog.Builder(requireContext()).setTitle(R.string.voice_note)
                .setView(panel).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.voice_send, null).create();
    }

    @Override public void onStart() {
        super.onStart();
        sendButton().setOnClickListener(v -> send());
        render();
    }

    private Button sendButton() {
        return ((AlertDialog) requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE);
    }

    @Override public void onRequestPermissionsResult(int code, @NonNull String[] permissions, @NonNull int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code != MICROPHONE || getDialog() == null) return;
        if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) startRecording();
        else status.setText(R.string.voice_permission);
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
            });
            next.prepare();
            next.start();
            if (previous != null) previous.delete();
            recorder = next;
            draft = output;
            elapsed.setBase(SystemClock.elapsedRealtime());
            elapsed.start();
            status.setText(R.string.voice_recording);
        } catch (RuntimeException | IOException e) {
            next.release();
            if (output != null) output.delete();
            status.setText(R.string.voice_record_error);
        }
        render();
    }

    private void finishRecording() {
        if (recorder == null) return;
        duration = SystemClock.elapsedRealtime() - elapsed.getBase();
        elapsed.stop();
        try {
            recorder.stop();
            status.setText(R.string.voice_ready);
        } catch (RuntimeException e) {
            draft.delete();
            draft = null;
            duration = 0;
            status.setText(R.string.voice_record_error);
        } finally {
            recorder.release();
            recorder = null;
        }
        render();
    }

    private void discardRecording() {
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        elapsed.stop();
        if (draft != null) draft.delete();
        draft = null;
        duration = 0;
    }

    private void render() {
        boolean ready = draft != null && recorder == null;
        record.setText(recorder != null ? R.string.voice_stop : ready ? R.string.voice_again : R.string.voice_record);
        preview.bind(ready ? Uri.fromFile(draft) : null);
        preview.setVisibility(ready ? View.VISIBLE : View.GONE);
        if (recorder == null) elapsed.setBase(SystemClock.elapsedRealtime() - duration);
        if (getDialog() != null && sendButton() != null) sendButton().setEnabled(ready);
    }

    private void send() {
        if (draft == null || recorder != null) return;
        Context context = requireContext();
        VoiceNoteButton.stopActive();
        File directory = new File(context.getCacheDir(), "voice-notes");
        File note = new File(directory, draft.getName());
        if ((!directory.isDirectory() && !directory.mkdirs()) || !draft.renameTo(note)) {
            status.setText(R.string.voice_send_error);
            return;
        }
        if (!((Listener) requireActivity()).sendVoiceNote(note)) {
            if (!note.renameTo(draft)) { note.delete(); draft = null; }
            render();
            status.setText(R.string.voice_send_error);
            return;
        }
        draft = null;
        dismiss();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        finishRecording();
        super.onSaveInstanceState(state);
        if (draft != null) state.putString("draft", draft.getName());
        state.putLong("duration", duration);
    }

    @Override public void onStop() {
        finishRecording();
        super.onStop();
    }

    @Override public void onDestroy() {
        if (getActivity() != null && !getActivity().isChangingConfigurations() && draft != null) discardRecording();
        super.onDestroy();
    }
}
