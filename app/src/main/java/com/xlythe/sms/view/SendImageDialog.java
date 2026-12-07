package com.xlythe.sms.view;

import android.app.Dialog;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.Window;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.xlythe.sms.R;

/**
 * Shows an image the composer was handed, pasted or dropped, with Send and Cancel. It looks like
 * the sticker preview. Anything but Send, including back or a tap outside, cancels.
 */
public class SendImageDialog extends Dialog {
    /** The image, a copy in the cache. */
    private final Uri mImage;
    /** Runs when Send is pressed. */
    private final Runnable mOnSend;
    /** Runs when the dialog closes any other way. */
    private final Runnable mOnCancel;
    /** True once Send was pressed, so closing doesn't also cancel. */
    private boolean mSent;

    public SendImageDialog(@NonNull Context context, @NonNull Uri image,
                           @NonNull Runnable onSend, @NonNull Runnable onCancel) {
        super(context, R.style.SendImageDialog);
        mImage = image;
        mOnSend = onSend;
        mOnCancel = onCancel;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCancelable(true);
        setContentView(R.layout.dialog_image_send);
        Glide.with(getContext()).load(mImage).into((ImageView) findViewById(R.id.image));
        findViewById(R.id.cancel).setOnClickListener(v -> dismiss());
        findViewById(R.id.send).setOnClickListener(v -> {
            mSent = true;
            dismiss();
        });
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Every way of closing the dialog ends here, once.
        (mSent ? mOnSend : mOnCancel).run();
    }
}
