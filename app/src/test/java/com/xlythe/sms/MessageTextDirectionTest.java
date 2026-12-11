package com.xlythe.sms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "iw-ldrtl-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MessageTextDirectionTest {
    private static final int WIDTH = 404;
    private static final String ENGLISH = "Hello";
    private static final String HEBREW = "שלום, מה שלומך?";

    private ActivityController<AppCompatActivity> controller;
    private AppCompatActivity activity;

    @Before
    public void setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity.class);
        activity = controller.get();
        activity.setTheme(R.style.AppTheme);
        controller.setup();
    }

    @After
    public void tearDown() {
        controller.close();
    }

    @Test
    public void everyMessageFieldAlignsEachParagraphToItsOwnStartInHebrew() {
        assertParagraphsFollowText();
    }

    @Test
    @Config(qualifiers = "en-ldltr-mdpi")
    public void everyMessageFieldAlignsEachParagraphToItsOwnStartInEnglish() {
        assertParagraphsFollowText();
    }

    @Test
    public void aPreviewWithOnlyDigitsAndPunctuationUsesTheInterfaceDirection() {
        ViewGroup row = inflate(R.layout.list_item);
        TextView preview = row.findViewById(R.id.message);
        preview.setText("123?!");
        layOut(row);

        Layout text = preview.getLayout();
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, text.getParagraphDirection(0));
        assertEquals((float) text.getWidth(), text.getLineRight(0), 1f);
    }

    @Test
    public void messageDirectionDoesNotMoveTheBubbleToTheOtherSide() {
        ViewGroup received = inflate(R.layout.left_single);
        ViewGroup sent = inflate(R.layout.right_single);

        for (String body : new String[] {ENGLISH, HEBREW}) {
            received.<TextView>findViewById(R.id.message).setText(body);
            sent.<TextView>findViewById(R.id.message).setText(body);
            layOut(received);
            layOut(sent);

            assertTrue("Received at the start of the Hebrew layout", bubbleCenter(received) > WIDTH / 2);
            assertTrue("Sent at the end of the Hebrew layout", bubbleCenter(sent) < WIDTH / 2);
        }
    }

    private void assertParagraphsFollowText() {
        assertParagraphs(R.layout.left_single, R.id.message);
        assertParagraphs(R.layout.right_single, R.id.message);
        assertParagraphs(R.layout.list_item, R.id.message);
        assertParagraphs(R.layout.conversation_composer_row, R.id.edit_text);
        assertParagraphs(R.layout.content_compose, R.id.message);
        assertParagraphs(R.layout.activity_share_media, R.id.message);
    }

    private void assertParagraphs(int layoutId, int textId) {
        ViewGroup row = inflate(layoutId);
        TextView field = row.findViewById(textId);
        field.setText(ENGLISH + "\n" + HEBREW);
        layOut(row);

        String name = activity.getResources().getResourceEntryName(layoutId);
        Layout text = field.getLayout();
        assertEquals(name, View.TEXT_ALIGNMENT_TEXT_START, field.getTextAlignment());
        assertEquals(name, 2, text.getLineCount());
        assertEquals(name, Layout.DIR_LEFT_TO_RIGHT, text.getParagraphDirection(0));
        assertEquals(name, 0f, text.getLineLeft(0), 1f);
        assertEquals(name, Layout.DIR_RIGHT_TO_LEFT, text.getParagraphDirection(1));
        assertEquals(name, (float) text.getWidth(), text.getLineRight(1), 1f);
    }

    private ViewGroup inflate(int layout) {
        FrameLayout parent = new FrameLayout(activity);
        ViewGroup row = (ViewGroup) LayoutInflater.from(activity).inflate(layout, parent, false);
        row.setLayoutDirection(activity.getResources().getConfiguration().getLayoutDirection());
        return row;
    }

    private static void layOut(View row) {
        row.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.AT_MOST));
        row.layout(0, 0, WIDTH, row.getMeasuredHeight());
    }

    private static int bubbleCenter(ViewGroup row) {
        View bubble = row.findViewById(R.id.frame);
        Rect bounds = new Rect(0, 0, bubble.getWidth(), bubble.getHeight());
        row.offsetDescendantRectToMyCoords(bubble, bounds);
        return bounds.centerX();
    }
}
