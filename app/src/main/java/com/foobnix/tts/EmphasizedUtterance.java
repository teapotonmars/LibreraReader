package com.foobnix.tts;

import android.graphics.Typeface;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;

import java.util.ArrayList;
import java.util.List;

/** SSML for the tested Google voice. Its range callbacks are relative to each XML text node. */
final class EmphasizedUtterance {
    final String xml;
    private final String plain;
    private final List<Integer> starts = new ArrayList<>();
    private int node;
    private int previousEnd;

    EmphasizedUtterance(Spanned text) {
        plain = text.toString();
        StringBuilder xml = new StringBuilder("<speak>");
        for (int start = 0; start < text.length();) {
            int end = text.nextSpanTransition(start, text.length(), StyleSpan.class);
            StyleSpan[] styles = text.getSpans(start, end, StyleSpan.class);
            if (styles.length > 0) {
                boolean bold = (styles[0].getStyle() & Typeface.BOLD) != 0;
                xml.append(bold ? "<emphasis level=\"strong\">" : "<emphasis level=\"moderate\">");
            }
            xml.append(TextUtils.htmlEncode(plain.substring(start, end)).replace("&#39;", "&apos;"));
            if (styles.length > 0) xml.append("</emphasis>");
            starts.add(start);
            start = end;
        }
        this.xml = xml.append("</speak>").toString();
    }

    int rangeBase(int start, int end) {
        while (node + 1 < starts.size()) {
            int base = starts.get(node);
            int limit = starts.get(node + 1) - base;
            if (start >= previousEnd && end <= limit && hasWord(base + previousEnd, base + limit)) break;
            node++;
            previousEnd = 0;
        }
        previousEnd = end;
        return starts.get(node);
    }

    private boolean hasWord(int from, int to) {
        for (int i = from; i < to; i++) {
            if (Character.isLetterOrDigit(plain.codePointAt(i))) return true;
        }
        return false;
    }
}
