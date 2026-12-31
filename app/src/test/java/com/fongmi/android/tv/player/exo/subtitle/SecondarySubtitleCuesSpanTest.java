package com.fongmi.android.tv.player.exo.subtitle;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.media3.common.text.Cue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SecondarySubtitleCuesSpanTest {

    @Test public void preservingPathKeepsStyleSpansAndPlainPathStillStripsThem() {
        SpannableStringBuilder source = new SpannableStringBuilder();
        source.append("Hello world");
        source.setSpan(new StyleSpan(Typeface.BOLD), 0, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        Cue cue = new Cue.Builder().setText(source).build();

        Cue preserved = SecondarySubtitleCues.atTopPreservingSpans(List.of(cue)).get(0);
        assertTrue(preserved.text instanceof Spanned);
        StyleSpan[] spans = ((Spanned) preserved.text).getSpans(0, preserved.text.length(), StyleSpan.class);
        assertEquals(1, spans.length);
        assertEquals(0, ((Spanned) preserved.text).getSpanStart(spans[0]));
        assertEquals(5, ((Spanned) preserved.text).getSpanEnd(spans[0]));

        Cue plain = SecondarySubtitleCues.atTop(List.of(cue)).get(0);
        assertFalse(plain.text instanceof Spanned);
        assertEquals("Hello world", plain.text.toString());
    }
}
