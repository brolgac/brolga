/*
 *  Copyright 2017 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
/*
 *  Changed by the brolgac project: renamed from TeaVM's TPropertyResourceBundle to java.util.PropertyResourceBundle,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

public class PropertyResourceBundle extends ResourceBundle {
    private final Map<String, Object> lookup = new HashMap<>();

    /**
     * Reads the whole stream as UTF-8, or as ISO-8859-1 when it is not valid UTF-8, as the JDK
     * documents since Java 9.
     */
    public PropertyResourceBundle(InputStream stream) throws IOException {
        byte[] bytes = stream.readAllBytes();
        String text = new String(bytes, validUtf8(bytes) ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
        load(new StringReader(text));
    }

    public PropertyResourceBundle(Reader reader) throws IOException {
        load(reader);
    }

    /** Entries go straight into {@code lookup} as {@code load} reads them. */
    private void load(Reader reader) throws IOException {
        Properties properties = new Properties() {
            @Override
            public synchronized Object put(Object key, Object value) {
                return lookup.put((String) key, value);
            }
        };
        properties.load(reader);
    }

    /** Whether {@code bytes} is well-formed UTF-8: no overlong forms, surrogates or values past U+10FFFF. */
    private static boolean validUtf8(byte[] bytes) {
        int i = 0;
        while (i < bytes.length) {
            int b = bytes[i] & 0xFF;
            int extra;
            int min;
            if (b < 0x80) {
                i++;
                continue;
            } else if (b >= 0xC2 && b <= 0xDF) {
                extra = 1;
                min = 0x80;
            } else if (b >= 0xE0 && b <= 0xEF) {
                extra = 2;
                min = 0x800;
            } else if (b >= 0xF0 && b <= 0xF4) {
                extra = 3;
                min = 0x10000;
            } else {
                return false;
            }
            if (i + extra >= bytes.length) {
                return false;
            }
            int value = b & (0x3F >> extra);
            for (int k = 1; k <= extra; k++) {
                int next = bytes[i + k] & 0xFF;
                if ((next & 0xC0) != 0x80) {
                    return false;
                }
                value = (value << 6) | (next & 0x3F);
            }
            if (value < min || value > 0x10FFFF || (value >= 0xD800 && value <= 0xDFFF)) {
                return false;
            }
            i += extra + 1;
        }
        return true;
    }

    @Override
    public Enumeration<String> getKeys() {
        List<String> keys = new ArrayList<>(lookup.keySet());
        if (parent != null) {
            for (Enumeration<String> e = parent.getKeys(); e.hasMoreElements();) {
                String key = e.nextElement();
                if (!lookup.containsKey(key)) {
                    keys.add(key);
                }
            }
        }
        return Collections.enumeration(keys);
    }

    @Override
    protected Set<String> handleKeySet() {
        return lookup.keySet();
    }

    @Override
    public Object handleGetObject(String key) {
        return lookup.get(Objects.requireNonNull(key));
    }
}
