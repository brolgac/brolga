/*
 *  Copyright 2020 konsoletyper.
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
 *  Changed by the brolgac project: renamed from TeaVM's TThreadLocalRandom to java.util.concurrent.ThreadLocalRandom,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util.concurrent;

import java.util.Random;

/**
 * {@link #current()} returns the same object in every thread, as on the JVM. It draws
 * {@link Random}'s sequence from a seed that differs on each run. In a program with threads this
 * object holds no sequence: {@link Random} draws each of its values from a generator that belongs
 * to the running thread.
 */
public final class ThreadLocalRandom extends Random {
    private static final ThreadLocalRandom current = new ThreadLocalRandom();

    private ThreadLocalRandom() {
    }

    public static ThreadLocalRandom current() {
        return current;
    }

    // Random's constructor seeds through this method, before `current` is set.
    @Override
    public void setSeed(long seed) {
        if (current != null) {
            throw new UnsupportedOperationException();
        }
        super.setSeed(seed);
    }
}
