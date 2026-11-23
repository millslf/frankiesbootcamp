package com.frankies.bootcamp.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HtmlTextTest {

    @Test
    void markupIsShownAsTextNotRun() {
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt;", HtmlText.escape("<script>alert(1)</script>"));
        assertEquals("&lt;img src=x onerror=alert(1)&gt;", HtmlText.escape("<img src=x onerror=alert(1)>"));
        assertEquals("&quot;&gt; &lt;svg onload=x&gt;", HtmlText.escape("\"> <svg onload=x>"));
    }

    @Test
    void ordinaryNamesComeThroughUnchanged() {
        assertEquals("Fun with Friends 2026", HtmlText.escape("Fun with Friends 2026"));
        assertEquals("Fran&#39;s Bootcamp &amp; Friends", HtmlText.escape("Fran's Bootcamp & Friends"));
        assertEquals("Wêreld Kampioenskap", HtmlText.escape("Wêreld Kampioenskap"));
        assertEquals("", HtmlText.escape(null));
    }

    @Test
    void ampersandsAreEscapedOnlyOnce() {
        assertEquals("&amp;lt;", HtmlText.escape("&lt;"));
    }

    @Test
    void aQuoteCannotBreakOutOfAConfirmDialog() {
        String hostile = "x');alert(1);//";
        String result = HtmlText.jsInAttribute(hostile);
        // the quote is backslash-escaped for JavaScript, then HTML-escaped, so the attribute and the string both stay intact
        assertEquals("x\\&#39;);alert(1);\\/\\/", result);
        assertFalse(result.contains("'"), "no raw single quote may survive");
        assertFalse(result.contains("\""), "no raw double quote may survive");
        assertFalse(result.contains("<") || result.contains(">"));
    }

    @Test
    void jsEscapingHandlesBackslashesNewlinesAndTags() {
        assertEquals("a\\\\b", HtmlText.jsInAttribute("a\\b"));
        assertEquals("line1\\nline2", HtmlText.jsInAttribute("line1\nline2"));
        assertEquals("\\u003c\\/script\\u003e", HtmlText.jsInAttribute("</script>"));
        assertEquals("", HtmlText.jsInAttribute(null));
        assertEquals("Fran\\&#39;s", HtmlText.jsInAttribute("Fran's"));
    }
}
