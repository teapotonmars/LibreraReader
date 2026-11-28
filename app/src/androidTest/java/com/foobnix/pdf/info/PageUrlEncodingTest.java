package com.foobnix.pdf.info;

import org.junit.Test;
import org.librera.LinkedJSONObject;

import static org.junit.Assert.assertEquals;

public class PageUrlEncodingTest {
    @Test public void preservesExistingGlideModelKeys() throws Exception {
        for (String path : new String[] {null, "", "content://books/a\"b\\c\n</雪>"}) {
            for (boolean enabled : new boolean[] {false, true}) {
                PageUrl url = new PageUrl(path, -1, 256, 2, enabled, enabled, 90, 384, false);
                url.setUnic(3);
                url.setCutp(7);
                url.hash = Integer.MIN_VALUE;
                url.setDouble(enabled);
                url.setDoText(enabled);
                LinkedJSONObject previous = new LinkedJSONObject();
                previous.put("path", path).put("page", -1).put("width", 256)
                        .put("number", 2).put("rotate", 90).put("invert", enabled)
                        .put("crop", enabled).put("height", 384).put("unic", 3)
                        .put("cutp", 7).put("hash", Integer.MIN_VALUE)
                        .put("isDouble", enabled).put("doText", enabled);
                assertEquals(previous.toString(), url.toString());
            }
        }
    }
}
