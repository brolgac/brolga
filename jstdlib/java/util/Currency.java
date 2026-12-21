package java.util;

import brolga.internal.LocaleSupport;
import brolga.internal.LocaleData;

/**
 * An ISO 4217 currency. The environment chooses the default locale (decision 0089), but the data
 * comes from the CLDR tables built into the library (decision 0074), which cover the root locale
 * and English. So data exists only for the currencies of those locales, US dollars and the
 * "no currency" code XXX, and other valid codes throw UnsupportedOperationException. A symbol or a
 * name for a locale without data is the currency code, as the API documents for a symbol or name
 * that cannot be determined.
 */
public final class Currency implements java.io.Serializable {
    private static final Currency USD = new Currency("USD", LocaleData.USD_FRACTION_DIGITS,
            LocaleData.USD_NUMERIC_CODE, LocaleData.USD_NAME);
    private static final Currency XXX = new Currency("XXX", LocaleData.XXX_FRACTION_DIGITS,
            LocaleData.XXX_NUMERIC_CODE, LocaleData.XXX_NAME);

    private final String code;
    private final int fractionDigits;
    private final int isoNumber;
    private final String displayName;

    private Currency(String code, int fractionDigits, int numericCode, String displayName) {
        this.code = code;
        this.fractionDigits = fractionDigits;
        this.isoNumber = numericCode;
        this.displayName = displayName;
    }

    public static Currency getInstance(String currencyCode) {
        if (currencyCode.length() != 3) {
            throw new IllegalArgumentException("The input currency code: \"" + currencyCode
                    + "\" must have a length of 3 characters");
        }
        if (!letter(currencyCode.charAt(0)) || !letter(currencyCode.charAt(1))) {
            throw new IllegalArgumentException("The country code: \"" + currencyCode.substring(0, 2)
                    + "\" is not a valid ISO 3166 code");
        }
        if (!letter(currencyCode.charAt(2))) {
            throw new IllegalArgumentException("The input currency code: \"" + currencyCode
                    + "\" is not a valid ISO 4217 code");
        }
        return switch (currencyCode) {
            case "USD" -> USD;
            case "XXX" -> XXX;
            default -> throw new UnsupportedOperationException("currency data for " + currencyCode);
        };
    }

    private static boolean letter(char c) {
        return c >= 'A' && c <= 'Z';
    }

    public static Currency getInstance(Locale locale) {
        String cu = LocaleSupport.currencyOverride(locale);
        if (cu != null) {
            return switch (cu) {
                case "USD" -> USD;
                case "XXX" -> XXX;
                default -> throw LocaleSupport.missingCurrency(locale, "currency selection");
            };
        }
        String region = LocaleSupport.regionOverride(locale);
        if (region != null && !region.equals("001") && !region.equals("419")) {
            if (LocaleData.USD_CURRENCY_REGIONS.contains(" " + region + " ")) {
                return USD;
            }
            if (region.equals("zz")) {
                throw new IllegalArgumentException("The country of the input locale: \"ZZ\" is not a valid ISO 3166 country code");
            }
            throw LocaleSupport.missingCurrency(locale, "currency selection");
        }
        String country = locale.getCountry();
        if (country.length() != 2) {
            throw new IllegalArgumentException("The country of the input locale: \"" + country
                    + "\" is not a valid ISO 3166 country code");
        }
        if (country.equals("US")) {
            return USD;
        }
        throw LocaleSupport.missing("currency data for "
                + (LocaleSupport.hasUnmatchedDateScript(locale) ? locale : country), locale);
    }

    public static Set<Currency> getAvailableCurrencies() {
        return new HashSet<>(List.of(USD, XXX));
    }

    public String getCurrencyCode() {
        return code;
    }

    public String getSymbol() {
        return getSymbol(Locale.getDefault(Locale.Category.DISPLAY));
    }

    /**
     * The symbol for the supported locales and the root form for other English scripts; the
     * currency code for a locale without data.
     */
    public String getSymbol(Locale locale) {
        if (!LocaleSupport.hasFormattingData(locale)) {
            return code;
        }
        if (this == XXX) {
            return LocaleData.XXX_SYMBOL;
        }
        String symbol = LocaleSupport.usdSymbol(locale);
        if (symbol != null) {
            return symbol;
        }
        return locale.getLanguage().equals("en") && !LocaleSupport.hasUnmatchedDateScript(locale)
                ? LocaleData.USD_SYMBOL : LocaleData.USD_ROOT_SYMBOL;
    }

    public int getDefaultFractionDigits() {
        return fractionDigits;
    }

    public int getNumericCode() {
        return isoNumber;
    }

    public String getNumericCodeAsString() {
        return Integer.toString(isoNumber);
    }

    public String getDisplayName() {
        return getDisplayName(Locale.getDefault(Locale.Category.DISPLAY));
    }

    /** The English name, in a display locale that shows English names; otherwise the code. */
    public String getDisplayName(Locale locale) {
        if (!LocaleSupport.showsEnglishNames(locale)) {
            return code;
        }
        return displayName;
    }

    @Override
    public String toString() {
        return code;
    }
}
