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
 *  Changed by the brolgac project: renamed from TeaVM's TStringTokenizer to java.util.StringTokenizer,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

public class StringTokenizer implements Enumeration<Object> {
    private String string;
    private String delimiters;
    private boolean returnDelimiters;
    private int position;

    public StringTokenizer(String string) {
        this(string, " \t\n\r\f", false);
    }

    public StringTokenizer(String string, String delimiters) {
        this(string, delimiters, false);
    }

    public StringTokenizer(String string, String delimiters, boolean returnDelimiters) {
        if (string != null) {
            this.string = string;
            this.delimiters = delimiters;
            this.returnDelimiters = returnDelimiters;
            this.position = 0;
        } else {
            throw new NullPointerException();
        }
    }

    public int countTokens() {
        int count = 0;
        int i = position;
        while (i < string.length()) {
            int delimiter = delimiterLength(i);
            if (delimiter > 0) {
                if (returnDelimiters) {
                    count++;
                }
                i += delimiter;
            } else {
                count++;
                i = tokenEnd(i);
            }
        }
        return count;
    }

    @Override
    public boolean hasMoreElements() {
        return hasMoreTokens();
    }

    public boolean hasMoreTokens() {
        if (delimiters == null) {
            throw new NullPointerException();
        }
        int start = returnDelimiters ? position : skipDelimiters(position);
        return start < string.length();
    }

    @Override
    public Object nextElement() {
        return nextToken();
    }

    public String nextToken() {
        if (delimiters == null) {
            throw new NullPointerException();
        }
        int start = returnDelimiters ? position : skipDelimiters(position);
        position = start;
        if (start >= string.length()) {
            throw new NoSuchElementException();
        }
        int delimiter = returnDelimiters ? delimiterLength(start) : 0;
        position = delimiter > 0 ? start + delimiter : tokenEnd(start);
        return string.substring(start, position);
    }

    /*
     * Delimiters match by code point, as on the JVM: a surrogate pair in the string matches only
     * the same pair among the delimiters, and a lone surrogate only a lone one.
     */

    /** The length in chars of the delimiter at index i, or 0 when the code point there is not one. */
    private int delimiterLength(int i) {
        int c = string.codePointAt(i);
        for (int j = 0; j < delimiters.length(); ) {
            int d = delimiters.codePointAt(j);
            if (d == c) {
                return Character.charCount(c);
            }
            j += Character.charCount(d);
        }
        return 0;
    }

    private int skipDelimiters(int i) {
        while (i < string.length()) {
            int delimiter = delimiterLength(i);
            if (delimiter == 0) {
                break;
            }
            i += delimiter;
        }
        return i;
    }

    private int tokenEnd(int i) {
        while (i < string.length() && delimiterLength(i) == 0) {
            i += Character.charCount(string.codePointAt(i));
        }
        return i;
    }

    public String nextToken(String delims) {
        this.delimiters = delims;
        return nextToken();
    }
}
