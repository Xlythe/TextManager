package com.xlythe.sms.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.net.Uri;
import android.view.ContextThemeWrapper;

import com.xlythe.sms.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class VoiceNoteButtonTest {
    @Test
    public void recycledRowCannotPlayItsPreviousAttachment() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                androidx.appcompat.R.style.Theme_AppCompat);
        VoiceNoteButton button = new VoiceNoteButton(context, null);
        assertFalse(button.isEnabled());
        button.bind(Uri.parse("content://example/audio/1"));
        assertTrue(button.isEnabled());
        button.bind(null);
        assertFalse(button.isEnabled());
        assertEquals(context.getString(R.string.voice_play), button.getText().toString());
    }
}
