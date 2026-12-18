package com.gl4a.utils;

import android.graphics.Rect;
import android.graphics.drawable.ShapeDrawable;

import androidx.appcompat.graphics.drawable.DrawableWrapperCompat;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A note's pictures and GIFs fit the comment's width (#378), also when loaded again into the
 * placeholder they were shown in (its note shown again, e.g. scrolled back to): the
 * placeholder then keeps its size, and a GIF loaded again kept its own full size, running
 * past the card and over the text below.
 */
@RunWith(RobolectricTestRunner.class)
public class HttpImageGetterFitTest {
    private static final int TEXT_WIDTH = 800;

    /** A loaded image as HttpImageGetter makes one: at its own size. */
    private static ShapeDrawable loaded(int width, int height) {
        ShapeDrawable image = new ShapeDrawable();
        image.setIntrinsicWidth(width);
        image.setIntrinsicHeight(height);
        image.setBounds(0, 0, width, height);
        return image;
    }

    @Test
    public void wideImage_fitsTheText_inItsPlaceholder() {
        DrawableWrapperCompat placeholder = new DrawableWrapperCompat(loaded(24, 24));
        placeholder.setBounds(0, 0, 24, 24);
        ShapeDrawable gif = loaded(1200, 600);
        placeholder.setDrawable(gif);
        assertTrue(HttpImageGetter.fitToWidth(placeholder, gif, TEXT_WIDTH));
        assertEquals(new Rect(0, 0, 800, 400), placeholder.getBounds());
        assertEquals(new Rect(0, 0, 800, 400), gif.getBounds());
    }

    @Test
    public void loadedAgain_intoTheSamePlaceholder_stillFitsTheText() {
        DrawableWrapperCompat placeholder = new DrawableWrapperCompat(loaded(24, 24));
        placeholder.setBounds(0, 0, 24, 24);
        ShapeDrawable first = loaded(1200, 600);
        placeholder.setDrawable(first);
        HttpImageGetter.fitToWidth(placeholder, first, TEXT_WIDTH);
        // The note shown again: its pictures loaded again into the same placeholders
        ShapeDrawable again = loaded(1200, 600);
        placeholder.setDrawable(again);
        // The placeholder's size doesn't change...
        assertFalse(HttpImageGetter.fitToWidth(placeholder, again, TEXT_WIDTH));
        assertEquals(new Rect(0, 0, 800, 400), placeholder.getBounds());
        // ...and the image it shows has it too, not its own 1200 by 600
        assertEquals(new Rect(0, 0, 800, 400), again.getBounds());
    }

    @Test
    public void narrowImage_keepsItsSize_andWiderText_refitsIt() {
        ShapeDrawable picture = loaded(500, 300);
        assertFalse(HttpImageGetter.fitToWidth(picture, picture, TEXT_WIDTH));
        assertEquals(new Rect(0, 0, 500, 300), picture.getBounds());
        // Turned: a narrower text, then a wider one again
        DrawableWrapperCompat placeholder = new DrawableWrapperCompat(loaded(24, 24));
        ShapeDrawable gif = loaded(1200, 600);
        placeholder.setDrawable(gif);
        HttpImageGetter.fitToWidth(placeholder, gif, 600);
        assertEquals(new Rect(0, 0, 600, 300), gif.getBounds());
        HttpImageGetter.fitToWidth(placeholder, gif, 1000);
        assertEquals(new Rect(0, 0, 1000, 500), gif.getBounds());
        assertEquals(new Rect(0, 0, 1000, 500), placeholder.getBounds());
    }
}
