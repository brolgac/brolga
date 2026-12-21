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
 *  Changed by the brolgac project: renamed from TeaVM's TOptionalDouble to java.util.OptionalDouble,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util;

import java.util.NoSuchElementException;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.stream.DoubleStream;

public class OptionalDouble {
    private static OptionalDouble emptyInstance;
    private final double value;

    private OptionalDouble(double value) {
        this.value = value;
    }

    @SuppressWarnings("unchecked")
    public static OptionalDouble empty() {
        if (emptyInstance == null) {
            emptyInstance = new OptionalDouble(0);
        }
        return emptyInstance;
    }

    public static OptionalDouble of(double value) {
        return new OptionalDouble(value);
    }

    public double getAsDouble() {
        if (this == emptyInstance) {
            throw new NoSuchElementException("No value present");
        }
        return value;
    }

    public boolean isPresent() {
        return this != emptyInstance;
    }

    public boolean isEmpty() {
        return this == emptyInstance;
    }

    public void ifPresent(DoubleConsumer consumer) {
        if (this != emptyInstance) {
            consumer.accept(value);
        }
    }

    public double orElse(double other) {
        return this != emptyInstance ? value : other;
    }

    public double orElseGet(DoubleSupplier other) {
        return this != emptyInstance ? value : other.getAsDouble();
    }

    public void ifPresentOrElse(DoubleConsumer action, Runnable emptyAction) {
        if (this == emptyInstance) {
            emptyAction.run();
        } else {
            action.accept(value);
        }
    }

    public <X extends Throwable> double orElseThrow(Supplier<? extends X> exceptionSupplier) throws X {
        if (this == emptyInstance) {
            throw exceptionSupplier.get();
        }
        return value;
    }

    public double orElseThrow() {
        if (this == emptyInstance) {
            throw new NoSuchElementException("No value present");
        }
        return value;
    }

    public DoubleStream stream() {
        if (this == emptyInstance) {
            return DoubleStream.empty();
        } else {
            return DoubleStream.of(value);
        }
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (this == emptyInstance || obj == emptyInstance || !(obj instanceof OptionalDouble)) {
            return false;
        }

        return Double.compare(((OptionalDouble) obj).value, value) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(value);
    }

    @Override
    public String toString() {
        return isPresent() ? "OptionalDouble[" + value + "]" : "OptionalDouble.empty";
    }
}
