/*
 *  Copyright 2015 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TFormatter to java.util.logging.Formatter,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util.logging;

import java.text.MessageFormat;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.logging.LogRecord;

public abstract class Formatter {
    protected Formatter() {
    }

    public abstract String format(LogRecord record);

    public String getHead(Handler h) {
        return "";
    }

    public String getTail(Handler h) {
        return "";
    }

    /**
     * The record's message, first replaced by its entry in the record's bundle when it has one
     * and the bundle has the key, then with its parameters substituted by {@link MessageFormat}
     * when it has parameters and a brace followed by a digit; unchanged otherwise, or when it is
     * not a valid pattern. A parameter that needs locale data the library lacks throws, so the
     * parameter is never dropped without a report, and so does a date or time element.
     */
    public synchronized String formatMessage(LogRecord record) {
        String format = record.getMessage();
        ResourceBundle bundle = record.getResourceBundle();
        if (bundle != null && format != null) {
            try {
                format = bundle.getString(format);
            } catch (MissingResourceException e) {
                // The message is not a key; it is used as written.
            }
        }
        Object[] parameters = record.getParameters();
        if (format == null || parameters == null || parameters.length == 0) {
            return format;
        }
        if (!hasArgumentReference(format)) {
            return format;
        }
        try {
            // brolgac: an entry that builds no date subformats, so logging links no date formatting.
            return MessageFormat.__jrtFormatLogMessage(format, parameters);
        } catch (UnsupportedOperationException e) {
            throw e;
        } catch (Exception e) {
            return format;
        }
    }

    private static boolean hasArgumentReference(String format) {
        for (int i = format.indexOf('{'); i >= 0 && i + 1 < format.length(); i = format.indexOf('{', i + 1)) {
            char next = format.charAt(i + 1);
            if (next >= '0' && next <= '9') {
                return true;
            }
        }
        return false;
    }
}
