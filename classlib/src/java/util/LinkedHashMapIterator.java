/*
 *  Copyright 2023 ihromant.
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
 *  Changed by the brolgac project: renamed from TeaVM's TLinkedHashMapIterator to java.util.LinkedHashMapIterator,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

class LinkedHashMapIterator<K, V> {
    private final LinkedHashMap<K, V> base;
    private final boolean reversed;
    private int expectedModCount;
    private LinkedHashMap.LinkedHashMapEntry<K, V> futureEntry;
    LinkedHashMap.LinkedHashMapEntry<K, V> currentEntry;

    LinkedHashMapIterator(LinkedHashMap<K, V> base, boolean reversed) {
        this.base = base;
        this.reversed = reversed;
        expectedModCount = base.modCount;
        futureEntry = reversed ? base.tail : base.head;
    }

    public boolean hasNext() {
        return futureEntry != null;
    }

    final void checkConcurrentMod() throws ConcurrentModificationException {
        if (expectedModCount != base.modCount) {
            throw new ConcurrentModificationException();
        }
    }

    final void makeNext() {
        checkConcurrentMod();
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        currentEntry = futureEntry;
        futureEntry = reversed ? futureEntry.chainBackward : futureEntry.chainForward;
    }

    public void remove() {
        if (currentEntry == null) {
            throw new IllegalStateException();
        }
        checkConcurrentMod();
        base.removeEntry(currentEntry);
        currentEntry = null;
        expectedModCount++;
    }

    static class EntryIterator<K, V> extends LinkedHashMapIterator<K, V> implements Iterator<Map.Entry<K, V>> {
        EntryIterator(LinkedHashMap<K, V> map, boolean reversed) {
            super(map, reversed);
        }

        @Override
        public Map.Entry<K, V> next() {
            makeNext();
            return currentEntry;
        }
    }

    static class KeyIterator<K, V> extends LinkedHashMapIterator<K, V> implements Iterator<K> {
        KeyIterator(LinkedHashMap<K, V> map, boolean reversed) {
            super(map, reversed);
        }

        @Override
        public K next() {
            makeNext();
            return currentEntry.key;
        }
    }

    static class ValueIterator<K, V> extends LinkedHashMapIterator<K, V> implements Iterator<V> {
        ValueIterator(LinkedHashMap<K, V> map, boolean reversed) {
            super(map, reversed);
        }

        @Override
        public V next() {
            makeNext();
            return currentEntry.value;
        }
    }
}
