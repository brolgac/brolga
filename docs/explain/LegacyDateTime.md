# LegacyDateTime

This library has part of `Date` and `TimeZone` but lacks `Date.toLocaleString` and some non-English display names.

For English or US English, use `DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.US).format(date)`. It gives the JVM's `Date.toLocaleString()` text for US English, including the narrow space before AM or PM. Pass `Locale.ENGLISH` for English. `Locale.ROOT` also formats dates here. Other locales, including `Locale.UK`, French and German, lack date-formatting data and throw. Use a JVM when their localized output matters.

```java
static void exampleLegacyDateTime() throws Exception {
    Date epoch = new Date(0);
    DateFormat usDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.US);
    usDate.setTimeZone(TimeZone.getTimeZone("UTC"));
    System.out.println(usDate.format(epoch));
    DateFormat englishDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.ENGLISH);
    englishDate.setTimeZone(TimeZone.getTimeZone("UTC"));
    System.out.println(englishDate.format(epoch));
    DateFormat rootDate = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, Locale.ROOT);
    rootDate.setTimeZone(TimeZone.getTimeZone("UTC"));
    System.out.println(rootDate.format(epoch));
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0062-date-and-timezone-on-java-time.md
