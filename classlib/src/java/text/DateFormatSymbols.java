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
 *  Changed by the brolgac project: renamed from TeaVM's TDateFormatSymbols to java.text.DateFormatSymbols,
 *  and possibly edited since. classlib/imported.toml records the upstream file and commit.
 */
package java.text;

import java.util.Arrays;
import java.util.Objects;
import java.io.Serializable;
import java.util.Locale;
import brolga.internal.LocaleSupport;
import brolga.internal.ZoneStrings;

public class DateFormatSymbols implements Serializable, Cloneable {
    private Locale locale;
    private String localPatternChars;
    String[] ampms;
    String[] eras;
    String[] months;
    String[] shortMonths;
    String[] shortWeekdays;
    String[] weekdays;
    String[][] zoneStrings;
    private boolean ampmsSet;
    private boolean erasSet;
    private boolean monthsSet;
    private boolean shortMonthsSet;
    private boolean shortWeekdaysSet;
    private boolean weekdaysSet;

    public DateFormatSymbols() {
        this(Locale.getDefault(Locale.Category.FORMAT));
    }

    public DateFormatSymbols(Locale locale) {
        this.locale = locale;
        // BEGIN generated: symbols
        // Written by scripts/text_tables.py; do not edit.
        // CLDR 47 (Unicode License v3): main/root.xml, main/en.xml, main/en_001.xml, main/en_GB.xml,
        // supplemental/supplementalData.xml, supplemental/dayPeriods.xml
        // cldr-common-47.zip sha256 d5ee2abac64158c04884a722f8ef4830ea22b6c74aac20185be2838db8eda788
        // brolgac: the root and English names, in place of TeaVM's CLDR tables. Other locales have
        // no data. The root locale has only the short names.
        boolean root = isRoot(locale);
        shortMonths = new String[] {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
            "Nov", "Dec", ""};
        shortWeekdays = new String[] {"", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
        months = root ? shortMonths.clone() : new String[] {"January", "February", "March", "April", "May",
            "June", "July", "August", "September", "October", "November", "December", ""};
        weekdays = root ? shortWeekdays.clone() : new String[] {"", "Sunday", "Monday", "Tuesday",
            "Wednesday", "Thursday", "Friday", "Saturday"};
        eras = root ? new String[] {"BCE", "CE"} : new String[] {"BC", "AD"};
        ampms = new String[] {"AM", "PM"};
        // END generated: symbols
        localPatternChars = "GyMdkHmsSEDFwWahKzZ";
    }

    /**
     * Whether the locale is the root locale. Throws UnsupportedOperationException unless it is the
     * root locale, English or US English, the locales this library has date formatting data for.
     */
    static boolean isRoot(Locale locale) {
        if (!LocaleSupport.hasFormattingData(locale)) {
            throw LocaleSupport.missing("date formatting data for locale " + locale, locale);
        }
        return locale.getLanguage().isEmpty();
    }

    @Override
    public Object clone() {
        DateFormatSymbols symbols = new DateFormatSymbols(locale);
        symbols.localPatternChars = localPatternChars;
        symbols.ampmsSet = ampmsSet;
        symbols.erasSet = erasSet;
        symbols.monthsSet = monthsSet;
        symbols.shortMonthsSet = shortMonthsSet;
        symbols.shortWeekdaysSet = shortWeekdaysSet;
        symbols.weekdaysSet = weekdaysSet;
        if (ampms != null) {
            symbols.ampms = Arrays.copyOf(ampms, ampms.length);
        }
        if (eras != null) {
            symbols.eras = Arrays.copyOf(eras, eras.length);
        }
        if (months != null) {
            symbols.months = Arrays.copyOf(months, months.length);
        }
        if (shortMonths != null) {
            symbols.shortMonths = Arrays.copyOf(shortMonths, shortMonths.length);
        }
        if (shortWeekdays != null) {
            symbols.shortWeekdays = Arrays.copyOf(shortWeekdays.clone(), shortWeekdays.length);
        }
        if (weekdays != null) {
            symbols.weekdays = Arrays.copyOf(weekdays, weekdays.length);
        }
        if (zoneStrings != null) {
            symbols.zoneStrings = new String[zoneStrings.length][];
            for (int i = 0; i < zoneStrings.length; i++) {
                symbols.zoneStrings[i] = Arrays.copyOf(zoneStrings[i], zoneStrings[i].length);
            }
        }
        return symbols;
    }

    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof DateFormatSymbols)) {
            return false;
        }

        DateFormatSymbols obj = (DateFormatSymbols) object;
        if (!Objects.equals(localPatternChars, obj.localPatternChars)) {
            return false;
        }
        if (!Arrays.equals(ampms, obj.ampms)) {
            return false;
        }
        if (!Arrays.equals(eras, obj.eras)) {
            return false;
        }
        if (!Arrays.equals(months, obj.months)) {
            return false;
        }
        if (!Arrays.equals(shortMonths, obj.shortMonths)) {
            return false;
        }
        if (!Arrays.equals(shortWeekdays, obj.shortWeekdays)) {
            return false;
        }
        if (!Arrays.equals(weekdays, obj.weekdays)) {
            return false;
        }
        return Arrays.deepEquals(zoneStrings, obj.zoneStrings) && isRoot(locale) == isRoot(obj.locale);
    }

    boolean hasData(LocaleSupport.DateTimeItem item) {
        boolean replaced = switch (item) {
            case AM_PM -> ampmsSet;
            case ERA_SHORT, LEGACY_ERA_PARSE, SYMBOLS_ERA_SHORT -> erasSet;
            case MONTH_FULL, LEGACY_MONTH_FULL, SYMBOLS_MONTH_FULL -> monthsSet;
            case MONTH_SHORT -> shortMonthsSet;
            case DAY_SHORT -> shortWeekdaysSet;
            case DAY_FULL, LEGACY_DAY_FULL, SYMBOLS_DAY_FULL -> weekdaysSet;
            default -> false;
        };
        return replaced || LocaleSupport.hasDateTimeItem(locale, item);
    }

    boolean hasValue(LocaleSupport.DateTimeItem item, long value) {
        return hasData(item) || LocaleSupport.hasDateTimeValue(locale, item, value);
    }

    void requireData(LocaleSupport.DateTimeItem item) {
        if (!hasData(item)) {
            LocaleSupport.requireDateTimeItem(locale, item);
        }
    }

    void requireValue(LocaleSupport.DateTimeItem item, long value) {
        if (!hasValue(item, value)) {
            LocaleSupport.requireDateTimeValue(locale, item, value);
        }
    }

    public String[] getAmPmStrings() {
        requireData(LocaleSupport.DateTimeItem.AM_PM);
        return ampms.clone();
    }

    public String[] getEras() {
        requireData(LocaleSupport.DateTimeItem.SYMBOLS_ERA_SHORT);
        return eras.clone();
    }

    public String getLocalPatternChars() {
        return localPatternChars;
    }

    public String[] getMonths() {
        requireData(LocaleSupport.DateTimeItem.SYMBOLS_MONTH_FULL);
        return months.clone();
    }

    public String[] getShortMonths() {
        requireData(LocaleSupport.DateTimeItem.MONTH_SHORT);
        return shortMonths.clone();
    }

    public String[] getShortWeekdays() {
        requireData(LocaleSupport.DateTimeItem.DAY_SHORT);
        return shortWeekdays.clone();
    }

    public String[] getWeekdays() {
        requireData(LocaleSupport.DateTimeItem.SYMBOLS_DAY_FULL);
        return weekdays.clone();
    }

    public String[][] getZoneStrings() {
        // brolgac: unless set, the rows OpenJDK 25 gives for English, from a generated table. The
        // root locale's zone names are not in this build.
        String[][] zoneStrings = this.zoneStrings;
        if (zoneStrings == null) {
            requireZoneNames(locale);
            if (isRoot(locale)) {
                throw new UnsupportedOperationException("time zone names for the root locale");
            }
            zoneStrings = ZoneStrings.rows();
        }
        String[][] clone = new String[zoneStrings.length][];
        for (int i = zoneStrings.length; --i >= 0;) {
            clone[i] = zoneStrings[i].clone();
        }
        return clone;
    }

    void requireZoneNames(Locale formatLocale) {
        if (zoneStrings != null) {
            return;
        }
        Locale missing = LocaleSupport.hasUnmatchedDateScript(locale) ? locale : formatLocale;
        if (LocaleSupport.hasUnmatchedDateScript(missing)) {
            throw LocaleSupport.missing("Time zone names for locale " + missing
                    + " need locale data, which is not in this build yet", missing);
        }
    }

    boolean usesRootZoneNames() {
        return zoneStrings == null && isRoot(locale);
    }

    /** The locale whose zone names these symbols stand for, whatever the formatter's locale is. */
    Locale zoneNameLocale() {
        return locale;
    }

    @Override
    public int hashCode() {
        int hashCode;
        hashCode = localPatternChars.hashCode();
        for (String element : ampms) {
            hashCode += element.hashCode();
        }
        for (String element : eras) {
            hashCode += element.hashCode();
        }
        for (String element : months) {
            hashCode += element.hashCode();
        }
        for (String element : shortMonths) {
            hashCode += element.hashCode();
        }
        for (String element : shortWeekdays) {
            hashCode += element.hashCode();
        }
        for (String element : weekdays) {
            hashCode += element.hashCode();
        }
        for (String[] element : zoneStrings == null ? new String[0][] : zoneStrings) {
            for (int j = 0; j < element.length; j++) {
                if (element[j] != null) {
                    hashCode += element[j].hashCode();
                }
            }
        }
        return hashCode;
    }

    public void setAmPmStrings(String[] data) {
        ampms = data.clone();
        ampmsSet = true;
    }

    public void setEras(String[] data) {
        eras = data.clone();
        erasSet = true;
    }

    public void setLocalPatternChars(String data) {
        if (data == null) {
            throw new NullPointerException();
        }
        localPatternChars = data;
    }

    public void setMonths(String[] data) {
        months = data.clone();
        monthsSet = true;
    }

    public void setShortMonths(String[] data) {
        shortMonths = data.clone();
        shortMonthsSet = true;
    }

    public void setShortWeekdays(String[] data) {
        shortWeekdays = data.clone();
        shortWeekdaysSet = true;
    }

    public void setWeekdays(String[] data) {
        weekdays = data.clone();
        weekdaysSet = true;
    }

    public void setZoneStrings(String[][] data) {
        String[][] copy = new String[data.length][];
        for (int i = data.length; --i >= 0;) {
            copy[i] = data[i].clone();
        }
        zoneStrings = copy;
    }

    public static DateFormatSymbols getInstance(Locale locale) {
        return new DateFormatSymbols(locale);
    }

    public static final DateFormatSymbols getInstance() {
        return getInstance(Locale.getDefault(Locale.Category.FORMAT));
    }

    public static Locale[] getAvailableLocales() {
        return Locale.getAvailableLocales();
    }
}
