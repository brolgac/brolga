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
 *  Changed by the brolgac project: renamed from TeaVM's TLevel to java.util.logging.Level,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.util.logging;

import java.io.Serializable;
import java.util.Objects;

public class Level extends Object implements Serializable {
    public static final Level OFF = new Level("OFF", Integer.MAX_VALUE);
    public static final Level SEVERE = new Level("SEVERE", 1000);
    public static final Level WARNING = new Level("WARNING", 900);
    public static final Level INFO = new Level("INFO", 800);
    public static final Level CONFIG = new Level("CONFIG", 700);
    public static final Level FINE = new Level("FINE", 500);
    public static final Level FINER = new Level("FINER", 400);
    public static final Level FINEST = new Level("FINEST", 300);
    public static final Level ALL = new Level("ALL", Integer.MIN_VALUE);
    private String name;
    private int value;

    protected Level(String name, int value) {
        this.name = name;
        this.value = value;
    }

    public String getName() {
        return name;
    }

    @Override
    public final String toString() {
        return name;
    }

    public final int intValue() {
        return value;
    }

    /** The name, since only the root locale's level names ship. */
    public String getLocalizedName() {
        return name;
    }

    /**
     * The predefined level with this exact name, or the level with this integer value, which is
     * a new level named by the string when no predefined level has the value.
     */
    public static synchronized Level parse(String name) throws IllegalArgumentException {
        Objects.requireNonNull(name);
        Level[] known = { OFF, SEVERE, WARNING, INFO, CONFIG, FINE, FINER, FINEST, ALL };
        for (Level level : known) {
            if (level.name.equals(name)) {
                return level;
            }
        }
        int value;
        try {
            value = Integer.parseInt(name);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Bad level \"" + name + "\"");
        }
        for (Level level : known) {
            if (level.value == value) {
                return level;
            }
        }
        return new Level(name, value);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Level level && level.value == value;
    }

    @Override
    public int hashCode() {
        return value;
    }
}
