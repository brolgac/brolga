# Scanner

This library has every member of `java.util.Scanner`. What is missing is the number format of locales it has no data for: numbers use the US English forms, and under another locale reading a number with separators throws `UnsupportedOperationException`.

Call `useLocale(Locale.US)` to read US English forms whatever the machine's locale. Input written in another locale's format, such as `1.000,5`, needs its separators rewritten before the number is parsed.

```java
static void exampleScanner() throws Exception {
    try (Scanner s = new Scanner("1,000.5 7").useLocale(Locale.US)) {
        System.out.println(s.nextDouble());
        System.out.println(s.nextInt());
    }
    try (Scanner s = new Scanner("1.000,5")) {
        String german = s.next();
        System.out.println(Double.parseDouble(german.replace(".", "").replace(',', '.')));
    }
}
```
