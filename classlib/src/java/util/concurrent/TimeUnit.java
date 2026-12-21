/*
 *  Copyright 2018 konsoletyper.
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
 *  Changed by the brolgac project: renamed from TeaVM's TTimeUnit to java.util.concurrent.TimeUnit,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util.concurrent;

import java.time.Duration;

public enum TimeUnit {
    NANOSECONDS(1),
    MICROSECONDS(1_000),
    MILLISECONDS(1_000_000),
    SECONDS(1_000_000_000),
    MINUTES(60_000_000_000L),
    HOURS(3_600_000_000_000L),
    DAYS(24 * 3_600_000_000_000L);

    private long nanoseconds;

    TimeUnit(long nanoseconds) {
        this.nanoseconds = nanoseconds;
    }

    public long convert(long sourceDuration, TimeUnit sourceUnit) {
        long sourceNanos = sourceUnit.nanoseconds;
        long targetNanos = nanoseconds;
        if (sourceNanos < targetNanos) {
            return sourceDuration / (targetNanos / sourceNanos);
        } else {
            // As in the JDK, a conversion that overflows saturates to Long.MAX_VALUE or Long.MIN_VALUE.
            long ratio = sourceNanos / targetNanos;
            long max = Long.MAX_VALUE / ratio;
            if (sourceDuration > max) {
                return Long.MAX_VALUE;
            } else if (sourceDuration < -max) {
                return Long.MIN_VALUE;
            }
            return sourceDuration * ratio;
        }
    }

    public long toNanos(long duration) {
        return NANOSECONDS.convert(duration, this);
    }

    public long toMicros(long duration) {
        return MICROSECONDS.convert(duration, this);
    }

    public long toMillis(long duration) {
        return MILLISECONDS.convert(duration, this);
    }

    public long toSeconds(long duration) {
        return SECONDS.convert(duration, this);
    }

    public long toMinutes(long duration) {
        return MINUTES.convert(duration, this);
    }

    public long toHours(long duration) {
        return HOURS.convert(duration, this);
    }

    public long toDays(long duration) {
        return DAYS.convert(duration, this);
    }

    // A timeout of zero or less does not wait. A positive one shorter than a millisecond must reach
    // wait and join as nanoseconds, because they take 0 milliseconds and 0 nanoseconds as no limit.
    public void timedWait(Object obj, long timeout) throws InterruptedException {
        if (timeout > 0) {
            obj.wait(toMillis(timeout), nanosPastMillis(timeout));
        }
    }

    public void timedJoin(Thread thread, long timeout) throws InterruptedException {
        if (timeout > 0) {
            thread.join(toMillis(timeout), nanosPastMillis(timeout));
        }
    }

    /** What {@link #toMillis} drops from a positive duration. Only units below it drop anything. */
    private int nanosPastMillis(long duration) {
        long nanos = this == NANOSECONDS ? duration : this == MICROSECONDS ? duration % 1_000 * 1_000 : 0;
        return (int) (nanos % 1_000_000);
    }

    // As in the JDK, a timeout of zero or less does not sleep.
    public void sleep(long timeout) throws InterruptedException {
        if (timeout > 0) {
            Thread.sleep(Duration.ofNanos(toNanos(timeout)));
        }
    }
}
