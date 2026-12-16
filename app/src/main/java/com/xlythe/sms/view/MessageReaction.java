package com.xlythe.sms.view;

import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.xlythe.sms.R;
import com.xlythe.sms.SmsReaction;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Text;

/** Emojis offered by the card and their readable SMS fallback. */
public enum MessageReaction {
    LOVE(R.string.reaction_love),
    LIKE(R.string.reaction_like),
    LAUGH(R.string.reaction_laugh),
    SURPRISE(R.string.reaction_surprise),
    SAD(R.string.reaction_sad),
    THANKS(R.string.reaction_thanks),
    DISLIKE(R.string.reaction_dislike),
    EMPHASIZE(R.string.reaction_emphasize),
    QUESTION(R.string.reaction_question),
    CELEBRATE(R.string.reaction_celebrate),
    FIRE(R.string.reaction_fire),
    EYES(R.string.reaction_eyes);

    final String emoji;
    @StringRes final int label;
    final SmsReaction wire;

    MessageReaction(@StringRes int label) {
        this.label = label;
        wire = SmsReaction.valueOf(name());
        emoji = wire.emoji;
    }

    public String smsBody(Text text) {
        return smsBody(text, null);
    }

    /** Choosing your current reaction a second time removes it. */
    public String smsBody(Text text, @Nullable SmsReaction current) {
        String target = text.getBody();
        if (TextUtils.isEmpty(target)) return wire.target(mediaDescription(text.getAttachment()));
        return current == wire ? wire.removal(target) : wire.message(target);
    }

    private static String mediaDescription(@Nullable Attachment attachment) {
        if (attachment == null) return "a message";
        switch (attachment.getType()) {
            case IMAGE:
            case HIGH_RES_IMAGE:
                return "an image";
            case VIDEO:
                return "a video";
            case VOICE:
                return "an audio message";
            default:
                return "an attachment";
        }
    }
}
