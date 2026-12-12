package com.xlythe.sms.view;

import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.xlythe.sms.R;
import com.xlythe.textmanager.text.Attachment;
import com.xlythe.textmanager.text.Text;

/** Emojis offered by the card and their readable SMS fallback. */
public enum MessageReaction {
    LOVE("❤️", R.string.reaction_love, "Loved"),
    LIKE("👍", R.string.reaction_like, "Liked"),
    LAUGH("😂", R.string.reaction_laugh, "Laughed at"),
    SURPRISE("😮", R.string.reaction_surprise),
    SAD("😢", R.string.reaction_sad),
    THANKS("🙏", R.string.reaction_thanks),
    DISLIKE("👎", R.string.reaction_dislike, "Disliked"),
    EMPHASIZE("‼️", R.string.reaction_emphasize, "Emphasized"),
    QUESTION("❓", R.string.reaction_question, "Questioned"),
    CELEBRATE("🎉", R.string.reaction_celebrate),
    FIRE("🔥", R.string.reaction_fire),
    EYES("👀", R.string.reaction_eyes);

    final String emoji;
    @StringRes final int label;
    @Nullable private final String verb;

    MessageReaction(String emoji, @StringRes int label) {
        this(emoji, label, null);
    }

    MessageReaction(String emoji, @StringRes int label, @Nullable String verb) {
        this.emoji = emoji;
        this.label = label;
        this.verb = verb;
    }

    /** Sends the quoted message in the SMS reaction text, with a type description for media. */
    public String smsBody(Text text) {
        String target = text.getBody();
        if (!TextUtils.isEmpty(target)) {
            target = "“" + target + "”";
        } else {
            target = mediaDescription(text.getAttachment());
        }
        // The six standard tapbacks use their English wire phrases, regardless of the UI language.
        return verb == null ? "Reacted " + emoji + " to " + target : verb + " " + target;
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
