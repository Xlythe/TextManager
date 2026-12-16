package com.xlythe.sms.adapter;

import com.xlythe.sms.voice.VoiceMessageView;
import com.xlythe.messaging.theme.MessagingTheme;
import com.xlythe.messaging.theme.ThemedMessagingActivity;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.util.LruCache;
import android.util.SparseIntArray;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.R;
import com.xlythe.sms.SmsReaction;
import com.xlythe.sms.codes.VerificationCode;
import com.xlythe.sms.drawable.ProfileDrawable;
import com.xlythe.sms.util.ColorUtils;
import com.xlythe.sms.util.DateFormatter;
import com.xlythe.sms.view.PhotoGridView;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Contact;
import com.xlythe.textmanager.text.Status;
import com.xlythe.textmanager.text.Text;
import com.xlythe.textmanager.text.TextManager;
import com.xlythe.view.camera.viewer.MediaListener;
import com.xlythe.view.camera.viewer.MediaView;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class MessageAdapter extends SelectableAdapter<Text, MessageAdapter.MessageViewHolder> {
    private static final int CACHE_SIZE = 50;
    private static final int CACHE_SIZE_NUMBER = 100;
    private static final Object TEXT_SCALE = new Object();

    // Duration between considering a text to be part of the same message, or split into different messages
    private static final long SPLIT_DURATION = 60 * 1000;
    private static final long TIMEOUT = 120 * 1000;

    private static final int TYPE_TOP_RIGHT                 = 0;
    private static final int TYPE_MIDDLE_RIGHT              = 1;
    private static final int TYPE_BOTTOM_RIGHT              = 2;
    private static final int TYPE_SINGLE_RIGHT              = 3;
    private static final int TYPE_TOP_LEFT                  = 4;
    private static final int TYPE_MIDDLE_LEFT               = 5;
    private static final int TYPE_BOTTOM_LEFT               = 6;
    private static final int TYPE_SINGLE_LEFT               = 7;
    private static final int TYPE_ATTACHMENT_TOP_LEFT       = 8;
    private static final int TYPE_ATTACHMENT_MIDDLE_LEFT    = 9;
    private static final int TYPE_ATTACHMENT_BOTTOM_LEFT    = 10;
    private static final int TYPE_ATTACHMENT_TOP_RIGHT      = 11;
    private static final int TYPE_ATTACHMENT_MIDDLE_RIGHT   = 12;
    private static final int TYPE_ATTACHMENT_BOTTOM_RIGHT   = 13;
    private static final int TYPE_ATTACHMENT_SINGLE_LEFT    = 17;
    private static final int TYPE_ATTACHMENT_SINGLE_RIGHT   = 18;

    private static final SparseIntArray LAYOUT_MAP = new SparseIntArray();

    static {
        LAYOUT_MAP.put(TYPE_TOP_RIGHT, R.layout.right_top);
        LAYOUT_MAP.put(TYPE_MIDDLE_RIGHT, R.layout.right_middle);
        LAYOUT_MAP.put(TYPE_BOTTOM_RIGHT, R.layout.right_bottom);
        LAYOUT_MAP.put(TYPE_SINGLE_RIGHT, R.layout.right_single);
        LAYOUT_MAP.put(TYPE_TOP_LEFT, R.layout.left_top);
        LAYOUT_MAP.put(TYPE_MIDDLE_LEFT, R.layout.left_middle);
        LAYOUT_MAP.put(TYPE_BOTTOM_LEFT, R.layout.left_bottom);
        LAYOUT_MAP.put(TYPE_SINGLE_LEFT, R.layout.left_single);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_TOP_LEFT, R.layout.left_attachment_top);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_MIDDLE_LEFT, R.layout.left_attachment_middle);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_BOTTOM_LEFT, R.layout.left_attachment_bottom);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_SINGLE_LEFT, R.layout.left_attachment_single);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_TOP_RIGHT, R.layout.right_attachment_top);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_MIDDLE_RIGHT, R.layout.right_attachment_middle);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_BOTTOM_RIGHT, R.layout.right_attachment_bottom);
        LAYOUT_MAP.put(TYPE_ATTACHMENT_SINGLE_RIGHT, R.layout.right_attachment_single);
    }

    private Text.TextCursor mCursor;
    private SmsReaction.Index mReactions;
    private final Context mContext;
    private MessageAdapter.OnClickListener mClickListener;
    private final LruCache<Integer, Text> mTextLruCache = new LruCache<>(CACHE_SIZE);
    private final LruCache<String, Contact> mNumberLruCache = new LruCache<>(CACHE_SIZE_NUMBER);
    private int mMemberSize = -1;
    private float mTextScale = 1f;

    public static boolean hasFailed(Text text) {
        // This is kinda hacky because if the app force closes then the message status isn't updated
        return text.getStatus() == Status.FAILED
                || (text.getStatus() == Status.PENDING
                && System.currentTimeMillis() - text.getTimestamp() > TIMEOUT);
    }

    public static boolean showAsSingle(Text text) {
        return text.getStatus() == Status.FAILED || (text.getStatus() == Status.PENDING);
    }

    public static class MessageViewHolder extends RecyclerView.ViewHolder implements View.OnClickListener, View.OnLongClickListener {
        private Text mText;
        private Context mContext;
        MessageAdapter.OnClickListener mListener;
        @Nullable private TextView reactionBadge;
        @Nullable private SmsReaction ownReaction;

        public SmsReaction ownReaction() {
            return ownReaction;
        }

        private void bindReactions(@Nullable String emoji, @Nullable SmsReaction own) {
            ownReaction = own;
            if (emoji == null) {
                if (reactionBadge != null) reactionBadge.setVisibility(View.GONE);
                return;
            }
            if (reactionBadge == null) {
                android.widget.LinearLayout row = (android.widget.LinearLayout) itemView;
                reactionBadge = new TextView(row.getContext());
                reactionBadge.setTextSize(17);
                reactionBadge.setBackgroundResource(R.drawable.reaction_badge);
                android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                params.gravity = mText.isIncoming() ? android.view.Gravity.START : android.view.Gravity.END;
                params.setMarginStart(mText.isIncoming() ? row.getResources()
                        .getDimensionPixelSize(R.dimen.message_sender_column) : 0);
                params.topMargin = -Math.round(4 * row.getResources().getDisplayMetrics().density);
                row.addView(reactionBadge, row.indexOfChild(mDate), params);
            }
            reactionBadge.setText(emoji);
            reactionBadge.setVisibility(View.VISIBLE);
        }

        public TextView mDate;
        public TextView mTextView;
        public FrameLayout mFrame;
        private final float mDefaultTextSize;
        private final GradientDrawable mBubble = new GradientDrawable();
        @Nullable private final ImageView mTail;
        @Nullable private final View failedSendActions;
        @Nullable private final View retrySend;
        @Nullable private final View deleteFailedSend;

        public MessageViewHolder(View v, MessageAdapter.OnClickListener listener) {
            super(v);
            mListener = listener;
            v.setOnClickListener(this);
            v.setOnLongClickListener(this);
            mDate = v.findViewById(R.id.date);
            mFrame = v.findViewById(R.id.frame);
            mTail = v.findViewById(R.id.incoming_bubble_tail);
            mTextView = v.findViewById(R.id.message);
            failedSendActions = v.findViewById(R.id.failed_send_actions);
            retrySend = v.findViewById(R.id.retry_send);
            deleteFailedSend = v.findViewById(R.id.delete_failed_send);
            if (retrySend != null) retrySend.setOnClickListener(view -> {
                if (mListener != null) {
                    view.setEnabled(false);
                    mListener.onItemClicked(getMessage());
                }
            });
            if (deleteFailedSend != null) deleteFailedSend.setOnClickListener(view -> {
                if (mListener != null) mListener.onDeleteFailedSend(getMessage());
            });
            mDefaultTextSize = mTextView.getTextSize();
            mBubble.setCornerRadius(v.getResources().getDimension(R.dimen.message_bubble_corner));
            mFrame.setBackground(mBubble);
            mFrame.setPadding(0, 0, 0, 0);
        }

        public void setMessage(Context context, Text text, boolean selected) {
            mText = text;
            mContext = context;
            if (mText.getStatus() == Status.PENDING) {
                setDateText(getContext().getString(R.string.message_pending));
            } else {
                setDateText(DateFormatter.getFormattedDate(context, text));
            }

            boolean failed = hasFailed(text);
            mTextView.setLinksClickable(!failed || !text.isIncoming());

            if (mDate != null) {
                if (failed) {
                    mDate.setTextColor(ContextCompat.getColor(context, R.color.scheme_error));
                    mDate.setText(text.isIncoming() ? R.string.message_failed_to_receive : R.string.message_send_failed);
                } else {
                    mDate.setTextColor(context.getResources().getColor(R.color.date_text_color));
                }
            }

            setBodyText(text.getBody());

            mFrame.setAlpha(failed && text.isIncoming() ? 0.4f : 1f);
            if (failedSendActions != null) {
                failedSendActions.setVisibility(failed ? View.VISIBLE : View.GONE);
                retrySend.setEnabled(true);
                deleteFailedSend.setVisibility(getManager().isDefaultSmsPackage() ? View.VISIBLE : View.GONE);
            }
        }

        private void shapeBubble(int type, boolean incoming) {
            boolean joinsAbove = !startsRun(type);
            boolean joinsBelow = !endsRun(type);
            float round = itemView.getResources().getDimension(R.dimen.message_bubble_corner);
            float joined = itemView.getResources().getDimension(R.dimen.message_bubble_joined_corner);
            boolean rtl = itemView.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            boolean joinAtLeft = incoming != rtl;
            float top = mTail != null ? 0 : joinsAbove ? joined : round;
            float topLeft = joinAtLeft ? top : round;
            float topRight = joinAtLeft ? round : top;
            float bottomLeft = joinsBelow && joinAtLeft ? joined : round;
            float bottomRight = joinsBelow && !joinAtLeft ? joined : round;
            mBubble.setCornerRadii(new float[] {topLeft, topLeft, topRight, topRight,
                    bottomRight, bottomRight, bottomLeft, bottomLeft});
        }

        private void colorBubble(int color, boolean incoming) {
            mBubble.setColor(color);
            if (mFrame.getBackground() != mBubble) mFrame.setBackground(mBubble);
            int ink = incoming ? ColorUtils.readableInk(color) : Color.WHITE;
            mTextView.setTextColor(ink);
            mTextView.setLinkTextColor(ink);
            colorTail(color);
        }

        private void colorTail(int color) {
            if (mTail == null) return;
            mTail.setVisibility(mFrame.getVisibility());
            mTail.setImageTintList(android.content.res.ColorStateList.valueOf(color));
        }

        public void setBodyText(String body) {
            if (body == null) {
                mFrame.setVisibility(View.GONE);
            } else {
                mFrame.setVisibility(View.VISIBLE);
                mTextView.setText(body);
            }
        }

        private void setTextScale(float scale) {
            mTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, mDefaultTextSize * scale);
        }

        public void setDateText(String dateText) {
            if (mDate != null) {
                mDate.setText(dateText);
            }
        }

        @Override
        public void onClick(View v) {
            if (mListener != null && getMessage().isIncoming()) {
                mListener.onItemClicked(getMessage());
            }
        }

        @Override
        public boolean onLongClick(View v) {
            // The row's press ripple would otherwise linger behind the lifted message.
            v.setPressed(false);
            v.jumpDrawablesToCurrentState();
            return mListener != null && mListener.onItemLongClicked(getMessage(), lifted(v));
        }

        /** What a long-press lifts out of the conversation: the bubble, or else what was pressed. */
        View[] lifted(View pressed) {
            return new View[] {pressed == itemView && mFrame != null && mFrame.getVisibility() == View.VISIBLE
                    ? mFrame : pressed};
        }

        public View[] bubbleViews() {
            return lifted(itemView);
        }

        public Text getMessage() {
            return mText;
        }

        public Context getContext() {
            return mContext;
        }

        public TextManager getManager() {
            return TextManager.getInstance(mContext);
        }
    }

    public static class LeftViewHolder extends MessageViewHolder {
        private final ImageView mProfile;
        private final View copyVerificationCode;

        public LeftViewHolder(View v, MessageAdapter.OnClickListener listener) {
            super(v, listener);
            mProfile = v.findViewById(R.id.profile_image);
            copyVerificationCode = v.findViewById(R.id.copy_verification_code);
        }

        @Override
        public void setMessage(Context context, Text text, boolean selected) {
            super.setMessage(context, text, selected);
            VerificationCode code = VerificationCode.from(text);
            copyVerificationCode.setVisibility(code == null ? View.GONE : View.VISIBLE);
            if (code != null) {
                SpannableString contents = new SpannableString(text.getBody());
                contents.setSpan(new StyleSpan(Typeface.BOLD), code.start, code.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                mTextView.setText(contents);
                copyVerificationCode.setOnClickListener(view -> code.copy(context));
            } else {
                copyVerificationCode.setOnClickListener(null);
            }

            // This is if a message failed to download
            if (mDate != null) {
                if (hasFailed(text)) {
                    mDate.setText(R.string.message_failed_to_receive);
                }
            }

            if (mProfile != null) {
                mProfile.setImageDrawable(new ProfileDrawable(getContext(), getManager().getSender(getMessage()).get()));
            }
        }

        public void setBodyText(String body) {
            if (body == null) {
                if (hasFailed(getMessage())) {
                    mFrame.setVisibility(View.VISIBLE);
                    mTextView.setText(R.string.message_tap_to_retry);
                } else {
                    mFrame.setVisibility(View.GONE);
                }
            } else {
                mFrame.setVisibility(View.VISIBLE);
                mTextView.setText(body);
            }
        }
    }

    public static class AttachmentViewHolder extends MessageViewHolder {
        // The picture or video, cropped to the bubble's square. A tap opens it full screen.
        private final MediaView mImageView;
        private final VoiceMessageView voice;
        private final ImageButton mShare;
        private final ImageView mVideoLabel;
        // The picture or video last given to the view, which keeps its state while it stays.
        @Nullable private Uri mShown;
        /** In the photo's place when the message has several photos or videos. */
        private final PhotoGridView mPhotoGrid;

        public AttachmentViewHolder(View v, MessageAdapter.OnClickListener listener) {
            super(v, listener);
            mImageView = v.findViewById(R.id.image);
            voice = v.findViewById(R.id.voice_playback);
            voice.setOnLongClickListener(this);
            mImageView.setOnLongClickListener(this);
            mShare = v.findViewById(R.id.share);
            mVideoLabel = v.findViewById(R.id.video_label);

            mImageView.setOutlineProvider(new RoundedCorners(
                    v.getResources().getDimension(R.dimen.message_attachment_radius)));
            mImageView.setClipToOutline(true);
            // A hold selects the message, as it does anywhere else on it.
            mImageView.setOnLongClickListener(this);
            // The grey square stands in for the file until it shows, and stays if it can't.
            mImageView.setMediaListener(new MediaListener() {
                @Override
                public void onMediaLoaded(@MediaView.MediaType int type) {
                    mImageView.setBackground(null);
                }
            });

            mShare.setOnClickListener(view -> {
                if (mListener != null) {
                    mListener.onShareClicked(getMessage());
                }
            });

            mImageView.setOnClickListener(view -> {
                if (mListener != null) {
                    mListener.onAttachmentClicked(getMessage());
                }
            });

            mPhotoGrid = v.findViewById(R.id.photo_grid);
            mPhotoGrid.setListener(part -> {
                if (mListener != null) {
                    mListener.onAttachmentClicked(getMessage(), part);
                }
            });
            mPhotoGrid.setOnTileLongClickListener(this);
        }

        @Override
        public void setMessage(Context context, Text text, boolean selected) {
            super.setMessage(context, text, selected);
            setImage();
            if (selected) {
                tintMedia(context.getResources().getColor(R.color.select_tint));
            } else {
                mImageView.setLayerType(View.LAYER_TYPE_NONE, null);
                mPhotoGrid.setTint(Color.TRANSPARENT);
            }

        }

        /** A photo, or a grid of them, lifts with its caption, so the text that Copy takes is shown with it. */
        @Override
        View[] lifted(View pressed) {
            View media = mPhotoGrid.getVisibility() == View.VISIBLE ? mPhotoGrid
                    : mImageView.getVisibility() == View.VISIBLE ? mImageView : null;
            if (media != null && (pressed == itemView || pressed == media)) {
                return mFrame.getVisibility() == View.VISIBLE
                        ? new View[] {media, mFrame} : new View[] {media};
            }
            return super.lifted(pressed);
        }

        @Override
        public View[] bubbleViews() {
            return voice.getVisibility() == View.VISIBLE ? new View[] {voice} : super.bubbleViews();
        }

        private void tintMedia(int color) {
            // Tints only what shows, so a sticker's clear corners stay clear.
            Paint paint = new Paint();
            paint.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_ATOP));
            mImageView.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
            mPhotoGrid.setTint(color);
        }

        public void setImage() {
            List<Attachment> photos = PhotoGridView.photosAndVideos(getMessage().getAttachments());
            if (photos.size() > 1) {
                voice.bind(null);
                voice.setVisibility(View.GONE);
                mImageView.setVisibility(View.GONE);
                mVideoLabel.setVisibility(View.GONE);
                show(null);
                mShare.setVisibility(View.VISIBLE);
                mPhotoGrid.setVisibility(View.VISIBLE);
                String id = getMessage().getId();
                mPhotoGrid.setParts(id != null ? id : getMessage(), photos);
                return;
            }
            mPhotoGrid.setVisibility(View.GONE);
            mPhotoGrid.setParts(null, Collections.emptyList());

            Attachment attachment = getMessage().getAttachment();
            boolean isVoice = attachment.getType() == Attachment.Type.VOICE;
            voice.bind(isVoice ? attachment.getUri() : null);
            voice.setVisibility(isVoice ? View.VISIBLE : View.GONE);
            mShare.setVisibility(isVoice ? View.GONE : View.VISIBLE);
            mImageView.setVisibility(isVoice ? View.GONE : View.VISIBLE);
            if (isVoice) {
                mVideoLabel.setVisibility(View.GONE);
                show(null);
                return;
            }
            if (attachment.getType() == Attachment.Type.VIDEO){
                mVideoLabel.setVisibility(View.VISIBLE);
            } else {
                mVideoLabel.setVisibility(View.GONE);
            }
            show(attachment.getUri());
        }

        /** Shows a file in the square, or clears it. Showing the same one again keeps it as it is. */
        private void show(@Nullable Uri uri) {
            if (uri == null ? mShown == null : uri.equals(mShown)) {
                return;
            }
            mShown = uri;
            mImageView.setBackgroundColor(ContextCompat.getColor(getContext(), R.color.loading));
            mImageView.setUri(uri);
        }
    }

    /** Rounds a view's corners to a radius, clipping what it draws. */
    private static final class RoundedCorners extends ViewOutlineProvider {
        // The corners' radius, in pixels.
        private final float mRadius;

        RoundedCorners(float radius) {
            mRadius = radius;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), mRadius);
        }
    }

    public static class LeftAttachmentViewHolder extends AttachmentViewHolder {
        private final ImageView mProfile;

        public LeftAttachmentViewHolder(View v, MessageAdapter.OnClickListener listener) {
            super(v, listener);
            mProfile = v.findViewById(R.id.profile_image);
        }

        @Override
        public void setMessage(Context context, Text text, boolean selected) {
            super.setMessage(context, text, selected);

            if (mProfile != null) {
                mProfile.setImageDrawable(new ProfileDrawable(getContext(), getManager().getSender(getMessage()).get()));
            }
        }

    }

    public MessageAdapter(Context context, Text.TextCursor cursor) {
        mCursor = cursor;
        mReactions = SmsReaction.index(cursor);
        mContext = context;
        // A message keeps its bubble when the list changes, so its picture isn't loaded again.
        setHasStableIds(true);
    }

    public void setOnClickListener(MessageAdapter.OnClickListener onClickListener) {
        mClickListener = onClickListener;
    }

    // Create new views (invoked by the layout manager)
    @NonNull
    @Override
    public MessageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View layout = LayoutInflater.from(mContext).inflate(LAYOUT_MAP.get(viewType), parent, false);
        switch(viewType) {
            case TYPE_TOP_RIGHT:
            case TYPE_MIDDLE_RIGHT:
            case TYPE_BOTTOM_RIGHT:
            case TYPE_SINGLE_RIGHT:
                return new MessageViewHolder(layout, mClickListener);
            case TYPE_TOP_LEFT:
            case TYPE_MIDDLE_LEFT:
            case TYPE_BOTTOM_LEFT:
            case TYPE_SINGLE_LEFT:
                return new LeftViewHolder(layout, mClickListener);
            case TYPE_ATTACHMENT_TOP_LEFT:
            case TYPE_ATTACHMENT_MIDDLE_LEFT:
            case TYPE_ATTACHMENT_BOTTOM_LEFT:
            case TYPE_ATTACHMENT_SINGLE_LEFT:
                return new LeftAttachmentViewHolder(layout, mClickListener);
            case TYPE_ATTACHMENT_TOP_RIGHT:
            case TYPE_ATTACHMENT_MIDDLE_RIGHT:
            case TYPE_ATTACHMENT_BOTTOM_RIGHT:
            case TYPE_ATTACHMENT_SINGLE_RIGHT:
                return new AttachmentViewHolder(layout, mClickListener);
            default:
                return new MessageViewHolder(layout, mClickListener);
        }
    }

    private Contact getSender(Text text) {
        String key = (text.isMms() ? "mms:" : "sms:") + text.getId();
        Contact contact = mNumberLruCache.get(key);
        if (contact == null) {
            TextManager manager = TextManager.getInstance(mContext);
            contact = manager.getSender(text).get();
            mNumberLruCache.put(key, contact);
        }
        return contact;
    }

    @Override
    public long getItemId(int position) {
        Text text = getText(position);
        return stableId(text.getIdAsLong(), text.isMms());
    }

    public static long stableId(long id, boolean mms) {
        // SMS and MMS are numbered apart, so one of each can share a number.
        return id * 2 + (mms ? 1 : 0);
    }

    public int findMessagePosition(long id) {
        int rowId = mCursor.getColumnIndexOrThrow(android.provider.BaseColumns._ID);
        for (int position = 0; position < getItemCount(); position++) {
            if (mCursor.moveToPosition(position) && mCursor.getLong(rowId) == id / 2
                    && getItemId(position) == id) return position;
        }
        return RecyclerView.NO_POSITION;
    }

    @Override
    public int getItemViewType(int position) {
        TextManager manager = TextManager.getInstance(mContext);
        Text text = getText(position);

        if (mMemberSize == -1) {
            mMemberSize = manager.getMembers(text).get().size();
        }

        Text previous = position > 0 ? getText(position - 1) : null;
        Text next = position + 1 < getItemCount() ? getText(position + 1) : null;
        boolean largeTopGap = !joins(previous, text);
        boolean smallBottomGap = joins(text, next);

        // If the message isn't incoming its you and should be on the right
        if (!text.isIncoming()) {
            if (showAsSingle(text)) {
                if (text.getAttachment() != null) {
                    return TYPE_ATTACHMENT_SINGLE_RIGHT;
                }
                return TYPE_SINGLE_RIGHT;
            }

            if (largeTopGap) {
                if (smallBottomGap) {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_TOP_RIGHT;
                    }
                    return TYPE_TOP_RIGHT;
                } else {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_SINGLE_RIGHT;
                    }
                    return TYPE_SINGLE_RIGHT;
                }
            } else {
                if (smallBottomGap) {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_MIDDLE_RIGHT;
                    }
                    return TYPE_MIDDLE_RIGHT;
                } else {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_BOTTOM_RIGHT;
                    }
                    return TYPE_BOTTOM_RIGHT;
                }
            }
        }

        // Otherwise it should be on the left
        else {
            if (showAsSingle(text)) {
                if (text.getAttachment() != null) {
                    return TYPE_ATTACHMENT_SINGLE_LEFT;
                }
                return TYPE_SINGLE_LEFT;
            }

            if (largeTopGap) {
                if (smallBottomGap) {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_TOP_LEFT;
                    }
                    return TYPE_TOP_LEFT;
                }
                else {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_SINGLE_LEFT;
                    }
                    return TYPE_SINGLE_LEFT;
                }
            } else {
                if (smallBottomGap) {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_MIDDLE_LEFT;
                    }
                    return TYPE_MIDDLE_LEFT;
                } else {
                    if (text.getAttachment() != null) {
                        return TYPE_ATTACHMENT_BOTTOM_LEFT;
                    }
                    return TYPE_BOTTOM_LEFT;
                }
            }
        }
    }

    private boolean joins(@Nullable Text earlier, @Nullable Text later) {
        if (earlier == null || later == null || earlier.isIncoming() != later.isIncoming()
                || showAsSingle(earlier) || showAsSingle(later)
                || later.getTimestamp() - earlier.getTimestamp() > SPLIT_DURATION) {
            return false;
        }
        return !earlier.isIncoming() || mMemberSize <= 2
                || Objects.equals(getSender(earlier), getSender(later));
    }

    private static boolean startsRun(int type) {
        switch (type) {
            case TYPE_TOP_LEFT: case TYPE_TOP_RIGHT: case TYPE_SINGLE_LEFT: case TYPE_SINGLE_RIGHT:
            case TYPE_ATTACHMENT_TOP_LEFT: case TYPE_ATTACHMENT_TOP_RIGHT:
            case TYPE_ATTACHMENT_SINGLE_LEFT: case TYPE_ATTACHMENT_SINGLE_RIGHT:
                return true;
            default:
                return false;
        }
    }

    private static boolean endsRun(int type) {
        switch (type) {
            case TYPE_BOTTOM_LEFT: case TYPE_BOTTOM_RIGHT: case TYPE_SINGLE_LEFT: case TYPE_SINGLE_RIGHT:
            case TYPE_ATTACHMENT_BOTTOM_LEFT: case TYPE_ATTACHMENT_BOTTOM_RIGHT:
            case TYPE_ATTACHMENT_SINGLE_LEFT: case TYPE_ATTACHMENT_SINGLE_RIGHT:
                return true;
            default:
                return false;
        }
    }

    @Nullable
    public Text getLatestMessage() {
        return mCursor.isClosed() || getItemCount() == 0 ? null : getText(getItemCount() - 1);
    }

    private Text getText(int position) {
        Text text = mTextLruCache.get(position);
        if (text == null) {
            mCursor.moveToPosition(mReactions.row(position));
            text = mCursor.getText();
            mTextLruCache.put(position, text);
        }
        return text;
    }

    @Override
    public void onBindViewHolder(MessageViewHolder holder, int position) {
        Text text = getText(position);
        boolean selected = isSelected(text);
        holder.setMessage(mContext, text, selected);
        holder.bindReactions(mReactions.emojiAt(position), mReactions.mineAt(position));
        holder.setTextScale(mTextScale);
        holder.shapeBubble(holder.getItemViewType(), text.isIncoming());
        int color;
        if (text.isIncoming()) {
            color = ContextCompat.getColor(mContext, R.color.scheme_surface_container_high);
        } else {
            color = ColorUtils.conversationFill(mContext, text.getThreadIdAsLong());
        }
        holder.colorBubble(selected ? tintColor(color) : color, text.isIncoming());
        if (mContext instanceof ThemedMessagingActivity) {
            ThemedMessagingActivity activity = (ThemedMessagingActivity) mContext;
            MessagingTheme theme = activity.messagingTheme();
            if (theme != null) {
                activity.styleMessage(holder.itemView, null);
                activity.styleBubble(holder.mFrame, !text.isIncoming(), holder.mTail != null);
                if (holder.mTail != null) {
                    if (holder.mFrame.getBackground() == holder.mBubble) {
                        holder.colorTail(theme.color("incoming"));
                    } else {
                        holder.mTail.setVisibility(View.INVISIBLE);
                    }
                }
            }
        }
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(payload -> payload == TEXT_SCALE)) {
            holder.setTextScale(mTextScale);
            return;
        }
        onBindViewHolder(holder, position);
    }

    public void setMessageTextScale(float scale) {
        if (mTextScale == scale) return;
        mTextScale = scale;
        notifyItemRangeChanged(0, getItemCount(), TEXT_SCALE);
    }

    @Override
    public int getItemCount() {
        return mReactions.size();
    }

    public Text.TextCursor getCursor() {
        return mCursor;
    }

    public void destroy() {
        if (!mCursor.isClosed()) {
            mCursor.close();
        }
    }

    public static int tintColor(int color) {
        int red = color >> 16 & 0x0000ff;
        int green = color >> 8 & 0x0000ff;
        int blue = color & 0x0000ff;
        red = (int)((double)red * 0.7);
        green = (int)((double)green * 0.7);
        blue = (int)((double)blue * 0.7);
        return Color.argb(255, red, green, blue);
    }

    public void swapCursor(Text.TextCursor cursor) {
        if (!mCursor.isClosed()) {
            mCursor.close();
        }

        mCursor = cursor;
        mReactions = SmsReaction.index(cursor);
        mTextLruCache.evictAll();
        notifyDataSetChanged();
    }

    public void refreshContacts() {
        mTextLruCache.evictAll();
        mNumberLruCache.evictAll();
        notifyDataSetChanged();
    }

    public interface OnClickListener {
        void onItemClicked(Text text);
        default void onDeleteFailedSend(Text text) {}
        /**
         * A message was long-pressed.
         *
         * @param lifted the parts of its row to lift out of the conversation
         * @return true if the long-press did something
         */
        boolean onItemLongClicked(Text text, View... lifted);
        void onAttachmentClicked(Text text);
        /** One of the photos or videos of a message that has several was tapped. */
        void onAttachmentClicked(Text text, Attachment attachment);
        void onShareClicked(Text text);
    }
}
