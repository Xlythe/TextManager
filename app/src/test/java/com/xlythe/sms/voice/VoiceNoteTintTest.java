package com.xlythe.sms.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.content.res.ColorStateList;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.ColorRes;
import androidx.annotation.IdRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.xlythe.sms.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The voice note panel's discard and record icons keep their tints when inflated the way the
 * conversation inflates them, through AppCompat, on every SDK the app supports.
 */
@RunWith(RobolectricTestRunner.class)
@Config(minSdk = 24)
public class VoiceNoteTintTest {
    @Test
    public void theDiscardAndRecordIconsAreTinted() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        View panel = activity.getLayoutInflater().inflate(R.layout.composer_voice_note, null);

        assertTint(activity, panel, R.id.voice_discard, R.color.icon_color);
        assertTint(activity, panel, R.id.voice_record, R.color.scheme_primary);
    }

    private static void assertTint(AppCompatActivity activity, View panel, @IdRes int id, @ColorRes int color) {
        ColorStateList tint = ImageViewCompat.getImageTintList((ImageView) panel.findViewById(id));
        assertNotNull(tint);
        assertEquals(ContextCompat.getColor(activity, color), tint.getDefaultColor());
    }
}
