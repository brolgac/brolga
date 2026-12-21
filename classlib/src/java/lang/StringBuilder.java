/*
 *  Copyright 2013 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TStringBuilder to java.lang.StringBuilder,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.lang;

public final class StringBuilder extends AbstractStringBuilder
        implements Appendable, java.io.Serializable, Comparable<StringBuilder>, CharSequence {
    public StringBuilder(int capacity) {
        super(capacity);
    }

    public StringBuilder() {
        super();
    }

    public StringBuilder(String value) {
        super(value);
    }

    public StringBuilder(CharSequence value) {
        super(value);
    }

    @Override
    public StringBuilder append(Object obj) {
        return append(String.valueOf(obj));
    }

    @Override
    public StringBuilder append(String string) {
        super.append(string);
        return this;
    }

    @Override
    public StringBuilder append(int value) {
        super.append(value);
        return this;
    }

    @Override
    public StringBuilder append(long value) {
        super.append(value);
        return this;
    }

    @Override
    public StringBuilder append(float value) {
        super.append(value);
        return this;
    }

    @Override
    public StringBuilder append(double value) {
        super.append(value);
        return this;
    }

    @Override
    public StringBuilder append(char c) {
        super.append(c);
        return this;
    }

    @Override
    public StringBuilder append(char[] chars, int offset, int len) {
        super.append(chars, offset, len);
        return this;
    }

    @Override
    public StringBuilder append(char[] chars) {
        super.append(chars);
        return this;
    }

    @Override
    public StringBuilder appendCodePoint(int codePoint) {
        super.appendCodePoint(codePoint);
        return this;
    }

    @Override
    public StringBuilder append(CharSequence s, int start, int end) {
        super.append(s, start, end);
        return this;
    }

    @Override
    public StringBuilder append(CharSequence s) {
        super.append(s);
        return this;
    }

    @Override
    public StringBuilder append(StringBuffer s) {
        super.append(s);
        return this;
    }

    @Override
    public StringBuilder append(boolean b) {
        super.append(b);
        return this;
    }

    @Override
    public StringBuilder insert(int target, long value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public StringBuilder insert(int target, float value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public StringBuilder insert(int target, double value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public StringBuilder insert(int index, CharSequence s, int start, int end) {
        super.insert(index, s, start, end);
        return this;
    }

    @Override
    public StringBuilder insert(int index, CharSequence s) {
        super.insert(index, s);
        return this;
    }

    @Override
    public StringBuilder insert(int index, int value) {
        super.insert(index, value);
        return this;
    }

    @Override
    public StringBuilder insert(int index, char[] chars, int offset, int len) {
        super.insert(index, chars, offset, len);
        return this;
    }

    @Override
    public StringBuilder insert(int index, Object obj) {
        super.insert(index, obj);
        return this;
    }

    @Override
    public StringBuilder insert(int index, char[] chars) {
        super.insert(index, chars);
        return this;
    }

    @Override
    public StringBuilder insert(int index, boolean b) {
        super.insert(index, b);
        return this;
    }

    @Override
    public StringBuilder insert(int index, char c) {
        super.insert(index, c);
        return this;
    }

    @Override
    public StringBuilder delete(int start, int end) {
        super.delete(start, end);
        return this;
    }

    @Override
    public StringBuilder replace(int start, int end, String str) {
        super.replace(start, end, str);
        return this;
    }

    @Override
    public StringBuilder deleteCharAt(int index) {
        super.deleteCharAt(index);
        return this;
    }

    @Override
    public StringBuilder insert(int index, String string) {
        super.insert(index, string);
        return this;
    }

    @Override
    public StringBuilder reverse() {
        super.reverse();
        return this;
    }

    @Override
    public int compareTo(StringBuilder another) {
        return super.compareTo(another);
    }

    @Override
    public StringBuilder repeat(int codePoint, int count) {
        super.repeat(codePoint, count);
        return this;
    }

    @Override
    public StringBuilder repeat(CharSequence cs, int count) {
        super.repeat(cs, count);
        return this;
    }

    @Override
    public String toString() {
        return new String(buffer, 0, length());
    }
}
