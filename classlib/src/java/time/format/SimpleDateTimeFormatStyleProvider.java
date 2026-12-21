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
 *  Changed by the brolgac project: renamed from TeaVM's org.threeten.bp.format.SimpleDateTimeFormatStyleProvider to java.time.format.SimpleDateTimeFormatStyleProvider,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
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
package java.time.format;

import brolga.internal.LocaleSupport;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.time.chrono.Chronology;

/**
 * The Service Provider Implementation to obtain date-time formatters for a style.
 * <p>
 * Patterns exist for the locales that have date-time text: the root locale, English, US English
 * and British English. Any other locale throws {@code UnsupportedOperationException}.
 *
 * <h3>Specification for implementors</h3>
 * This class is immutable and thread-safe.
 */
final class SimpleDateTimeFormatStyleProvider extends DateTimeFormatStyleProvider {

    // BEGIN generated: localized-patterns
    // Written by scripts/text_tables.py; do not edit.
    // CLDR 47 (Unicode License v3): main/root.xml, main/en.xml, main/en_001.xml, main/en_GB.xml,
    // supplemental/supplementalData.xml, supplemental/dayPeriods.xml
    // cldr-common-47.zip sha256 d5ee2abac64158c04884a722f8ef4830ea22b6c74aac20185be2838db8eda788
    // Rows are the root locale, English and British English. Columns are FULL, LONG, MEDIUM,
    // SHORT. The generic dates are those of every calendar that names its era.
    private static final String[][] ISO_DATES = {
        {"y MMMM d, EEEE", "y MMMM d", "y MMM d", "y-MM-dd"},
        {"EEEE, MMMM d, y", "MMMM d, y", "MMM d, y", "M/d/yy"},
        {"EEEE, d MMMM y", "d MMMM y", "d MMM y", "dd/MM/y"},
    };
    private static final String[][] GENERIC_DATES = {
        {"G y MMMM d, EEEE", "G y MMMM d", "G y MMM d", "GGGGG y-MM-dd"},
        {"EEEE, MMMM d, y G", "MMMM d, y G", "MMM d, y G", "M/d/y GGGGG"},
        {"EEEE, d MMMM y G", "d MMMM y G", "d MMM y G", "dd/MM/y GGGGG"},
    };
    private static final String[][] TIMES = {
        {"HH:mm:ss zzzz", "HH:mm:ss z", "HH:mm:ss", "HH:mm"},
        {"h:mm:ss\u202fa zzzz", "h:mm:ss\u202fa z", "h:mm:ss\u202fa", "h:mm\u202fa"},
        {"HH:mm:ss zzzz", "HH:mm:ss z", "HH:mm:ss", "HH:mm"},
    };
    private static final String[] DATE_TIME_SEPARATORS = {" ", ", ", ", "};
    // END generated: localized-patterns

    /** Cache of formatters by pattern. Their locale is unused: printing takes the caller's. */
    private static final Map<String, DateTimeFormatter> FORMATTER_CACHE = new HashMap<>();

    @Override
    public DateTimeFormatter getFormatter(
            FormatStyle dateStyle, FormatStyle timeStyle, Chronology chrono, Locale locale) {
        String pattern = getPattern(dateStyle, timeStyle, chrono, locale);
        DateTimeFormatter formatter = FORMATTER_CACHE.get(pattern);
        if (formatter == null) {
            formatter = new DateTimeFormatterBuilder().appendPattern(pattern).toFormatter();
            FORMATTER_CACHE.put(pattern, formatter);
        }
        return formatter;
    }

    @Override
    public String getPattern(
            FormatStyle dateStyle, FormatStyle timeStyle, Chronology chrono, Locale locale) {
        LocaleSupport.requireNoUnicodeKey(locale, "rg", "localized date and time formatting");
        if (!SimpleDateTimeTextProvider.hasProbedText(locale)) {
            throw LocaleSupport.missing("Localized date-time formats for locale " + locale
                    + " need locale data, which is not in this build yet", locale);
        }
        int row = locale.getLanguage().isEmpty() ? 0 : locale.getCountry().equals("GB") ? 2 : 1;
        String[][] dates = namesEra(chrono.getCalendarType()) ? GENERIC_DATES : ISO_DATES;
        String pattern = dateStyle == null ? TIMES[row][timeStyle.ordinal()]
                : timeStyle == null ? dates[row][dateStyle.ordinal()]
                : dates[row][dateStyle.ordinal()] + DATE_TIME_SEPARATORS[row] + TIMES[row][timeStyle.ordinal()];
        String root = dateStyle == null ? TIMES[0][timeStyle.ordinal()]
                : timeStyle == null ? dates[0][dateStyle.ordinal()]
                : dates[0][dateStyle.ordinal()] + DATE_TIME_SEPARATORS[0] + TIMES[0][timeStyle.ordinal()];
        if (!LocaleSupport.hasDateTimePattern(locale, pattern, root)) {
            throw LocaleSupport.missing("Localized date-time formats for locale " + locale
                    + " need locale data, which is not in this build yet", locale);
        }
        return pattern;
    }

    /**
     * Whether dates of this calendar type are written with their era, as OpenJDK 25 decides it for
     * a chronology of any type.
     */
    private static boolean namesEra(String calendarType) {
        return switch (calendarType) {
            case "japanese", "buddhist", "roc", "generic" -> true;
            default -> calendarType.startsWith("islamic");
        };
    }
}
