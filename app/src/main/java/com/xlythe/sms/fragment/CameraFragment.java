package com.xlythe.sms.fragment;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.xlythe.sms.R;
import com.xlythe.sms.util.InteractionHaptics;
import com.xlythe.textmanager.text.ImageAttachment;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.textmanager.text.VideoAttachment;
import com.xlythe.view.camera.CameraError;
import com.xlythe.view.camera.CaptureResult;

import java.io.File;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

/**
 * Shows a camera in place of the keyboard. Photos and videos taken are sent to the conversation.
 *
 * <p>The library's capture button files what it takes into the gallery, so the conversation drives
 * its own shutter: a tap takes a picture and a hold records, both into private files that are sent
 * as attachments.</p>
 */
public class CameraFragment extends com.xlythe.fragment.camera.CameraFragment
        implements ShutterGesture.Callback {
    private static final String TAG = "CameraFragment";

    public static final String ARG_MESSAGE = "message";

    /**
     * The longest a hold records, in milliseconds. The fragment ends the recording itself rather than
     * setting it as the camera's maximum: on Android 9 the recorder stopping at its own limit
     * crashes the media server and leaves a file with no index, which plays nowhere.
     */
    private static final int VIDEO_MAX_DURATION = 10 * 1000;

    /** The progress bar's range, fine enough that a ten second fill moves every frame. */
    private static final int PROGRESS_MAX = 10000;

    /** The key {@link #mMicrophoneRationaleBeforeAsking} is saved under across a rotation. */
    private static final String KEY_MICROPHONE_RATIONALE = "microphone_rationale_before_asking";

    /** Brings the shutter back once a capture is done with. */
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    /** Asks for the microphone when a hold finds it missing. */
    private final ActivityResultLauncher<String> mMicrophoneRequest = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), this::onMicrophoneResult);

    /** The conversation captures are sent to. */
    private Text mText;
    /** Sends captures; held so that one finishing after the fragment has gone is still sent. */
    private TextManager mManager;

    /** The camera, which writes every capture to a private file. Null outside the view's life. */
    @Nullable private ConversationCameraView mCamera;
    /** A tap takes a picture, a hold records. Null outside the view's life. */
    @Nullable private View mShutter;
    /** Fills while a hold records, over the longest a video can be. */
    @Nullable private ProgressBar mRecordProgress;
    /** How long the hold has recorded for. */
    @Nullable private TextView mRecordDuration;
    /** Drives the progress bar and duration while a hold records. */
    @Nullable private ValueAnimator mRecordAnimator;
    /** Ends a hold's recording once it reaches {@link #VIDEO_MAX_DURATION}. */
    private final Runnable mStopAtLimit = this::onHoldEnded;

    /** Whether the hold under way asked for the microphone instead of recording. */
    private boolean mHoldAskedForMicrophone;
    /**
     * Whether Android would have explained the microphone just before the last hold asked for it.
     * A refusal with no explanation before or after is one the person never saw, as Android answers
     * every request itself after the second refusal, so the hold takes a picture instead.
     */
    private boolean mMicrophoneRationaleBeforeAsking;

    public static CameraFragment newInstance(Text text) {
        CameraFragment fragment = new CameraFragment();
        Bundle args = new Bundle();
        args.putParcelable(ARG_MESSAGE, text);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        mManager = TextManager.getInstance(context.getApplicationContext());
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            mMicrophoneRationaleBeforeAsking = savedInstanceState.getBoolean(KEY_MICROPHONE_RATIONALE);
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_MICROPHONE_RATIONALE, mMicrophoneRationaleBeforeAsking);
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        mText = requireArguments().getParcelable(ARG_MESSAGE);
        return inflater.inflate(R.layout.fragment_camera, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mCamera = view.findViewById(com.xlythe.view.camera.R.id.camera);
        mCamera.setOnCaptureResultListener(this::onCaptureResult);
        mShutter = view.findViewById(R.id.shutter);
        mShutter.setOnTouchListener(new ShutterGesture(this, ViewConfiguration.getLongPressTimeout()));
        mShutter.setOnClickListener(v -> takePicture());
        mRecordProgress = view.findViewById(R.id.record_progress);
        mRecordProgress.setMax(PROGRESS_MAX);
        mRecordDuration = view.findViewById(R.id.record_duration);
        mRecordDuration.setVisibility(View.GONE);
    }

    @Override
    public void onDestroyView() {
        stopRecordingProgress();
        mCamera = null;
        mShutter = null;
        mRecordProgress = null;
        mRecordDuration = null;
        super.onDestroyView();
    }

    private void takePicture() {
        if (mCamera != null && mCamera.isOpen()) {
            mCamera.takePicture();
        }
    }

    @Override
    public void onHoldStarted() {
        ConversationCameraView camera = mCamera;
        if (camera == null || !camera.isOpen()) {
            return;
        }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            mHoldAskedForMicrophone = true;
            mMicrophoneRationaleBeforeAsking =
                    shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
            mMicrophoneRequest.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        mHoldAskedForMicrophone = false;
        camera.startRecording();
        if (camera.isRecording()) {
            if (mShutter != null) {
                mShutter.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
            startRecordingProgress();
            mMainHandler.postDelayed(mStopAtLimit, VIDEO_MAX_DURATION);
        }
    }

    @Override
    public void onHoldEnded() {
        if (mHoldAskedForMicrophone) {
            // Nothing was recorded, so there is nothing to stop.
            mHoldAskedForMicrophone = false;
            return;
        }
        stopRecordingProgress();
        if (mCamera != null && mCamera.isRecording()) {
            mCamera.stopRecording();
        }
    }

    /** A refusal Android gave without asking means a hold can't record, so it takes a picture. */
    private void onMicrophoneResult(boolean granted) {
        if (granted || mCamera == null) {
            return;
        }
        if (!mMicrophoneRationaleBeforeAsking
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            takePicture();
        }
    }

    private void startRecordingProgress() {
        stopRecordingProgress();
        long maxDuration = VIDEO_MAX_DURATION;
        if (mRecordDuration != null) {
            mRecordDuration.setText(DateUtils.formatElapsedTime(0));
            mRecordDuration.setVisibility(View.VISIBLE);
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f).setDuration(maxDuration);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(animation -> {
            float fraction = (float) animation.getAnimatedValue();
            if (mRecordProgress != null) {
                mRecordProgress.setProgress((int) (fraction * PROGRESS_MAX));
            }
            if (mRecordDuration != null) {
                mRecordDuration.setText(DateUtils.formatElapsedTime((long) (fraction * maxDuration) / 1000));
            }
        });
        animator.start();
        mRecordAnimator = animator;
    }

    private void stopRecordingProgress() {
        mMainHandler.removeCallbacks(mStopAtLimit);
        if (mRecordAnimator != null) {
            mRecordAnimator.cancel();
            mRecordAnimator = null;
        }
        if (mRecordProgress != null) {
            mRecordProgress.setProgress(0);
        }
        if (mRecordDuration != null) {
            mRecordDuration.setVisibility(View.GONE);
        }
    }

    @Override
    public void onImageConfirmation() {
        super.onImageConfirmation();
        // The confirm button takes the shutter's place until the picture is sent or thrown away.
        if (mShutter != null) {
            mShutter.setVisibility(View.GONE);
        }
    }

    @Override
    public void onVideoConfirmation() {
        super.onVideoConfirmation();
        if (mShutter != null) {
            mShutter.setVisibility(View.GONE);
        }
    }

    private void showShutter() {
        if (mShutter != null) {
            mShutter.setVisibility(View.VISIBLE);
        }
    }

    /** Sends a confirmed capture, and brings the shutter back whatever came of it. */
    private void onCaptureResult(@NonNull CaptureResult result) {
        // Once the library has put its confirmation buttons away, so the two never overlap.
        mMainHandler.post(this::showShutter);
        if (result instanceof CaptureResult.Failure) {
            CameraError error = ((CaptureResult.Failure) result).getError();
            if (!(error instanceof CameraError.Cancelled)) {
                Log.w(TAG, "Failed to capture", error);
            }
            return;
        }
        File file = ((CaptureResult.Success) result).getFile();
        if (file == null) {
            return;
        }
        Uri uri = Uri.fromFile(file);
        if (file.getName().endsWith(".mp4")) {
            mManager.send(new VideoAttachment(uri)).to(mText);
        } else {
            mManager.send(new ImageAttachment(uri)).to(mText);
        }
        mMainHandler.post(() -> InteractionHaptics.confirm(mShutter));
    }
}
