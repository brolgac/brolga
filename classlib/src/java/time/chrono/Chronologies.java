/*
 *  Copyright 2020 Alexey Andreev.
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
 *  Changed by the brolgac project: split from java.time.chrono.Chronology, whose file
 *  classlib/imported.toml records as renamed from TeaVM's org.threeten.bp.chrono.Chronology. This
 *  file holds code moved out of that file, and possibly edited since.
 */
/*
 * Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos
 *
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 *  * Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 *
 *  * Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 *  * Neither the name of JSR-310 nor the names of its contributors
 *    may be used to endorse or promote products derived from this software
 *    without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
 * CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
 * EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING
 * NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package java.time.chrono;

import java.time.DateTimeException;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.time.temporal.Temporal;
import java.time.temporal.TemporalAccessor;
import java.time.temporal.TemporalField;
import java.time.temporal.TemporalQueries;
import java.time.temporal.TemporalQuery;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToLongFunction;

/**
 * The parts of {@code Chronology} that an interface cannot hold: the registry of the built-in
 * chronologies, and the package-private helpers the chronology classes share.
 */
final class Chronologies {

    private Chronologies() {
    }

    // The built-in chronologies. Chronology.of and getAvailableChronologies add the class path's
    // chronologies through ClassPathProviders, and keep none of them here.
    /**
     * Map of available calendars by ID.
     */
    static final Map<String, Chronology> CHRONOS_BY_ID = new HashMap<>();
    /**
     * Map of available calendars by calendar type.
     */
    static final Map<String, Chronology> CHRONOS_BY_TYPE = new HashMap<>();

    static final Comparator<ChronoLocalDate> DATE_COMPARATOR =
            Comparator.comparingLong(ChronoLocalDate::toEpochDay);

    static final Comparator<ChronoLocalDateTime<?>> DATE_TIME_COMPARATOR =
            Comparator.comparingLong((ChronoLocalDateTime<?> datetime) -> datetime.toLocalDate().toEpochDay())
                    .thenComparingLong(datetime -> datetime.toLocalTime().toNanoOfDay());

    // The JDK's Javadoc compares the epoch-second and then the nano-of-second.
    static final Comparator<ChronoZonedDateTime<?>> INSTANT_COMPARATOR =
            Comparator.comparingLong((ToLongFunction<ChronoZonedDateTime<?>>) ChronoZonedDateTime::toEpochSecond)
                    .thenComparingLong(datetime -> datetime.toLocalTime().getNano());

    // Registration waits for first use, so no chronology's INSTANCE is read before its class has
    // finished initializing.
    static void init() {
        if (CHRONOS_BY_ID.isEmpty()) {
            register(IsoChronology.INSTANCE);
            register(ThaiBuddhistChronology.INSTANCE);
            register(MinguoChronology.INSTANCE);
            register(JapaneseChronology.INSTANCE);
        }
    }

    static boolean isHijrah(String id) {
        return "Hijrah".equals(id) || "Hijrah-umalqura".equals(id)
                || "islamic".equals(id) || "islamic-umalqura".equals(id);
    }

    // An era's name depends on its chronology, but an era answers the chronology query with null,
    // as on the JVM. So the era is formatted through a view that names the chronology.
    static String eraDisplayName(Era era, Chronology chrono, TextStyle style, Locale locale) {
        TemporalAccessor view = new TemporalAccessor() {
            @Override
            public boolean isSupported(TemporalField field) {
                return era.isSupported(field);
            }

            @Override
            public long getLong(TemporalField field) {
                return era.getLong(field);
            }

            @SuppressWarnings("unchecked")
            @Override
            public <R> R query(TemporalQuery<R> query) {
                return query == TemporalQueries.chronology() ? (R) chrono : era.query(query);
            }
        };
        return new DateTimeFormatterBuilder().appendText(ChronoField.ERA, style).toFormatter(locale).format(view);
    }

    private static void register(Chronology chrono) {
        CHRONOS_BY_ID.putIfAbsent(chrono.getId(), chrono);
        String type = chrono.getCalendarType();
        if (type != null) {
            CHRONOS_BY_TYPE.putIfAbsent(type, chrono);
        }
    }
    /**
     * Casts the {@code Temporal} to {@code ChronoLocalDate} with the same chronology.
     *
     * @param chrono  the chronology required, not null
     * @param temporal  a date-time to cast, not null
     * @return the date-time checked and cast to {@code ChronoLocalDate}, not null
     * @throws ClassCastException if the date-time cannot be cast to ChronoLocalDate
     *  or the chronology is not equal to {@code chrono}
     */
    static <D extends ChronoLocalDate> D ensureChronoLocalDate(Chronology chrono, Temporal temporal) {
        @SuppressWarnings("unchecked")
        D other = (D) temporal;
        if (!chrono.equals(other.getChronology())) {
            throw new ClassCastException("Chrono mismatch, expected: " + chrono.getId() + ", actual: "
                    + other.getChronology().getId());
        }
        return other;
    }
    /**
     * Casts the {@code Temporal} to {@code ChronoLocalDateTime} with the same chronology.
     *
     * @param chrono  the chronology required, not null
     * @param temporal   a date-time to cast, not null
     * @return the date-time checked and cast to {@code ChronoLocalDateTime}, not null
     * @throws ClassCastException if the date-time cannot be cast to ChronoLocalDateTimeImpl
     *  or the chronology is not equal to {@code chrono}
     */
    static <D extends ChronoLocalDate> ChronoLocalDateTimeImpl<D> ensureChronoLocalDateTime(Chronology chrono, Temporal temporal) {
        @SuppressWarnings("unchecked")
        ChronoLocalDateTimeImpl<D> other = (ChronoLocalDateTimeImpl<D>) temporal;
        if (!chrono.equals(other.toLocalDate().getChronology())) {
            throw new ClassCastException("Chrono mismatch, required: " + chrono.getId()
                    + ", supplied: " + other.toLocalDate().getChronology().getId());
        }
        return other;
    }
    /**
     * Casts the {@code Temporal} to {@code ChronoZonedDateTimeImpl} with the same chronology.
     *
     * @param chrono  the chronology required, not null
     * @param temporal  a date-time to cast, not null
     * @return the date-time checked and cast to {@code ChronoZonedDateTimeImpl}, not null
     * @throws ClassCastException if the date-time cannot be cast to ChronoZonedDateTimeImpl
     *  or the chronology is not equal to {@code chrono}
     */
    static <D extends ChronoLocalDate> ChronoZonedDateTimeImpl<D> ensureChronoZonedDateTime(Chronology chrono, Temporal temporal) {
        @SuppressWarnings("unchecked")
        ChronoZonedDateTimeImpl<D> other = (ChronoZonedDateTimeImpl<D>) temporal;
        if (!chrono.equals(other.toLocalDate().getChronology())) {
            throw new ClassCastException("Chrono mismatch, required: " + chrono.getId()
                    + ", supplied: " + other.toLocalDate().getChronology().getId());
        }
        return other;
    }

    /**
     * Updates the map of field-values during resolution.
     *
     * @param field  the field to update, not null
     * @param value  the value to update, not null
     * @throws DateTimeException if a conflict occurs
     */
    static void updateResolveMap(Map<TemporalField, Long> fieldValues, ChronoField field, long value) {
        Long current = fieldValues.get(field);
        if (current != null && current != value) {
            throw new DateTimeException("Conflict found: " + field + " " + current + " differs from "
                    + field + " " + value);
        }
        fieldValues.put(field, value);
    }
}
