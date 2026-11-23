package com.frankies.bootcamp.util;

/**
 * Escaping for text that people typed (competition names, display names) before it is written into a page, so a name
 * like {@code <script>...</script>} is shown as text instead of running in other people's browsers.
 */
public final class HtmlText {
    private HtmlText() {
    }

    /** For text between tags and inside quoted HTML attributes. */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * For a value placed inside a JavaScript string that sits inside an HTML attribute, for example
     * {@code onclick="return confirm('End <here>?')"}. The browser decodes the HTML first and then runs the JavaScript, so
     * the value is escaped for JavaScript first (a quote cannot end the string) and then for HTML.
     */
    public static String jsInAttribute(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder js = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\' -> js.append("\\\\");
                case '\'' -> js.append("\\'");
                case '"' -> js.append("\\\"");
                case '\n' -> js.append("\\n");
                case '\r' -> js.append("\\r");
                case '<' -> js.append("\\u003c");
                case '>' -> js.append("\\u003e");
                case '&' -> js.append("\\u0026");
                case '/' -> js.append("\\/");
                default -> {
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                        js.append(String.format("\\u%04x", (int) c));
                    } else {
                        js.append(c);
                    }
                }
            }
        }
        return escape(js.toString());
    }
}
