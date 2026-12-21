/*
 *  Copyright 2014 Alexey Andreev.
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
 *  Changed by the brolgac project: renamed from TeaVM's TStringBuffer to java.lang.StringBuffer,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.lang;

/**
 * A string builder whose methods lock the buffer, as the JVM's do: each one the lock map shows
 * waiting for the buffer's monitor is {@code synchronized}, the inherited readers included. A
 * callback into an argument, such as a {@code CharSequence}'s {@code charAt}, runs under the
 * lock, so a call that switches threads inside it never shows another thread a half-made append.
 */
public final class StringBuffer extends AbstractStringBuilder
        implements Appendable, java.io.Serializable, Comparable<StringBuffer>, CharSequence {
    public StringBuffer(int capacity) {
        super(capacity);
    }

    public StringBuffer() {
        super();
    }

    public StringBuffer(String value) {
        super(value);
    }

    public StringBuffer(CharSequence value) {
        super(value);
    }

    @Override
    public synchronized StringBuffer append(Object obj) {
        return append(String.valueOf(obj));
    }

    @Override
    public synchronized StringBuffer append(String string) {
        super.append(string);
        return this;
    }

    @Override
    public synchronized StringBuffer append(int value) {
        super.append(value);
        return this;
    }

    @Override
    public synchronized StringBuffer append(long value) {
        super.append(value);
        return this;
    }

    @Override
    public synchronized StringBuffer append(float value) {
        super.append(value);
        return this;
    }

    @Override
    public synchronized StringBuffer append(double value) {
        super.append(value);
        return this;
    }

    @Override
    public synchronized StringBuffer append(char c) {
        super.append(c);
        return this;
    }

    @Override
    public synchronized StringBuffer append(char[] chars, int offset, int len) {
        super.append(chars, offset, len);
        return this;
    }

    @Override
    public synchronized StringBuffer append(char[] chars) {
        super.append(chars);
        return this;
    }

    @Override
    public synchronized StringBuffer appendCodePoint(int codePoint) {
        super.appendCodePoint(codePoint);
        return this;
    }

    @Override
    public synchronized StringBuffer append(CharSequence s, int start, int end) {
        super.append(s, start, end);
        return this;
    }

    @Override
    public synchronized StringBuffer append(CharSequence s) {
        super.append(s);
        return this;
    }

    @Override
    public synchronized StringBuffer append(StringBuffer s) {
        super.append(s);
        return this;
    }

    @Override
    public synchronized StringBuffer append(boolean b) {
        super.append(b);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int target, long value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int target, float value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int target, double value) {
        super.insert(target, value);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, CharSequence s, int start, int end) {
        super.insert(index, s, start, end);
        return this;
    }

    // The JVM asks the sequence for its length before it takes the lock (the lock map's
    // callback column), then copies the characters under it.
    @Override
    public StringBuffer insert(int index, CharSequence s) {
        CharSequence text = s == null ? "null" : s;
        return insert(index, text, 0, text.length());
    }

    @Override
    public synchronized StringBuffer insert(int index, int value) {
        super.insert(index, value);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, char[] chars, int offset, int len) {
        super.insert(index, chars, offset, len);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, Object obj) {
        super.insert(index, obj);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, char[] chars) {
        super.insert(index, chars);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, boolean b) {
        super.insert(index, b);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, char c) {
        super.insert(index, c);
        return this;
    }

    @Override
    public synchronized StringBuffer delete(int start, int end) {
        super.delete(start, end);
        return this;
    }

    @Override
    public synchronized StringBuffer replace(int start, int end, String str) {
        super.replace(start, end, str);
        return this;
    }

    @Override
    public synchronized StringBuffer deleteCharAt(int index) {
        super.deleteCharAt(index);
        return this;
    }

    @Override
    public synchronized StringBuffer insert(int index, String string) {
        super.insert(index, string);
        return this;
    }

    @Override
    public synchronized StringBuffer reverse() {
        super.reverse();
        return this;
    }

    @Override
    public synchronized int compareTo(StringBuffer another) {
        return super.compareTo(another);
    }

    @Override
    public synchronized StringBuffer repeat(int codePoint, int count) {
        super.repeat(codePoint, count);
        return this;
    }

    @Override
    public synchronized StringBuffer repeat(CharSequence cs, int count) {
        super.repeat(cs, count);
        return this;
    }

    // The readers inherited from AbstractStringBuilder, each under the lock.

    @Override
    public synchronized int length() {
        return super.length();
    }

    @Override
    public synchronized int capacity() {
        return super.capacity();
    }

    @Override
    public synchronized void ensureCapacity(int capacity) {
        super.ensureCapacity(capacity);
    }

    @Override
    public synchronized void trimToSize() {
        super.trimToSize();
    }

    @Override
    public synchronized void setLength(int newLength) {
        super.setLength(newLength);
    }

    @Override
    public synchronized char charAt(int index) {
        return super.charAt(index);
    }

    @Override
    public synchronized void setCharAt(int index, char ch) {
        super.setCharAt(index, ch);
    }

    @Override
    public synchronized int codePointAt(int index) {
        return super.codePointAt(index);
    }

    @Override
    public synchronized int codePointBefore(int index) {
        return super.codePointBefore(index);
    }

    @Override
    public synchronized int codePointCount(int beginIndex, int endIndex) {
        return super.codePointCount(beginIndex, endIndex);
    }

    @Override
    public synchronized int offsetByCodePoints(int index, int codePointOffset) {
        return super.offsetByCodePoints(index, codePointOffset);
    }

    @Override
    public synchronized void getChars(int srcBegin, int srcEnd, char[] dst, int dstBegin) {
        super.getChars(srcBegin, srcEnd, dst, dstBegin);
    }

    @Override
    public synchronized int indexOf(String str) {
        return super.indexOf(str);
    }

    @Override
    public synchronized int indexOf(String str, int fromIndex) {
        return super.indexOf(str, fromIndex);
    }

    @Override
    public synchronized int lastIndexOf(String str) {
        return super.lastIndexOf(str);
    }

    @Override
    public synchronized int lastIndexOf(String str, int fromIndex) {
        return super.lastIndexOf(str, fromIndex);
    }

    @Override
    public synchronized CharSequence subSequence(int start, int end) {
        return super.subSequence(start, end);
    }

    @Override
    public synchronized String substring(int from) {
        return super.substring(from);
    }

    @Override
    public synchronized String substring(int from, int to) {
        return super.substring(from, to);
    }

    @Override
    public synchronized String toString() {
        return new String(buffer, 0, length());
    }
}
