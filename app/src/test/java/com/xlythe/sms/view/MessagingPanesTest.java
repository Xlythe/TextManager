package com.xlythe.sms.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Rect;
import android.view.View;
import android.widget.LinearLayout;

import androidx.window.layout.FoldingFeature;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {29, 37}, qualifiers = "mdpi")
public class MessagingPanesTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final View rail = new View(context);
    private final View inbox = new View(context);
    private final View conversation = new View(context);
    private final MessagingPanes panes = new MessagingPanes(context, rail, inbox, conversation, conversation);

    @Test
    public void listGets360DpWithRailAtTheMinimumWideWidth() {
        layout(panes, 600, 700);
        assertTrue(panes.isSplit());
        assertEquals(80, rail.getWidth());
        assertEquals(360, inbox.getWidth());
        assertEquals(440, conversation.getLeft());
        assertEquals(600, conversation.getRight());

        layout(panes, 599, 700);
        assertFalse(panes.isSplit());
        assertEquals(View.GONE, inbox.getVisibility());
        assertEquals(View.GONE, rail.getVisibility());
        assertEquals(599, conversation.getWidth());
    }

    @Test
    public void splitTracksBothEdgesOfTheHingeInEitherLayoutDirection() {
        panes.acceptFold(new Feature(new Rect(390, 0, 410, 700),
                FoldingFeature.Orientation.VERTICAL, FoldingFeature.State.FLAT));
        layout(panes, 800, 700);
        assertEquals(390, inbox.getRight());
        assertEquals(410, conversation.getLeft());

        panes.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        layout(panes, 800, 700);
        assertEquals(410, inbox.getLeft());
        assertEquals(390, conversation.getRight());
        assertEquals(800, rail.getRight());
    }

    @Test
    public void tabletopKeepsOnlyTheConversationAndMovesItsComposerBelowTheHinge() {
        Feature fold = new Feature(new Rect(0, 350, 800, 368),
                FoldingFeature.Orientation.HORIZONTAL, FoldingFeature.State.HALF_OPENED);
        panes.acceptFold(fold);
        layout(panes, 800, 700);
        assertFalse(panes.isSplit());
        assertEquals(800, conversation.getWidth());

        TabletopConversation tabletop = new TabletopConversation(context, null);
        tabletop.setOrientation(LinearLayout.VERTICAL);
        View transcript = new View(context);
        View composer = new View(context);
        View voice = new View(context);
        voice.setVisibility(View.GONE);
        tabletop.addView(transcript, new LinearLayout.LayoutParams(-1, 0, 1f));
        tabletop.addView(composer, new LinearLayout.LayoutParams(-1, 300));
        tabletop.addView(voice, new LinearLayout.LayoutParams(-1, 190));
        layout(tabletop, 800, 700);
        tabletop.acceptFold(fold);
        layout(tabletop, 800, 700);
        assertEquals(350, transcript.getBottom());
        assertEquals(400, composer.getTop());
        assertEquals(700, composer.getBottom());

        composer.setVisibility(View.GONE);
        voice.setVisibility(View.VISIBLE);
        layout(tabletop, 800, 700);
        assertEquals(350, transcript.getBottom());
        assertEquals(510, voice.getTop());
        assertEquals(700, voice.getBottom());

        tabletop.acceptFold(null);
        layout(tabletop, 800, 700);
        assertEquals(510, transcript.getBottom());
    }

    private static void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class Feature implements FoldingFeature {
        private final Rect bounds;
        private final Orientation orientation;
        private final State state;

        Feature(Rect bounds, Orientation orientation, State state) {
            this.bounds = bounds;
            this.orientation = orientation;
            this.state = state;
        }

        @Override public Rect getBounds() { return new Rect(bounds); }
        @Override public Orientation getOrientation() { return orientation; }
        @Override public State getState() { return state; }
        @Override public OcclusionType getOcclusionType() { return OcclusionType.FULL; }
        @Override public boolean isSeparating() { return true; }
    }
}
