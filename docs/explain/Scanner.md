# Scanner

This library has only part of `java.util.Scanner`; the error names the missing method.

| Missing | Use instead |
| --- | --- |
| `findInLine`, `findAll` | `nextLine()`, then `Pattern` and `Matcher` |
| `tokens()` | a loop over `hasNext()` and `next()` |
| `nextBigInteger()`, `nextBigDecimal()` | `new BigInteger(s.next())`, `new BigDecimal(s.next())` |
| `nextInt(16)`, `useRadix(16)` | `Integer.parseInt(s.next(), 16)` |
| `new Scanner(path)` | `new Scanner(Files.newBufferedReader(path))` |

Line-based search consumes the whole line and cannot match across lines. The number constructors do not accept Scanner’s localized forms. Unlike `nextInt` and the big-number methods, parsing after `s.next()` consumes a bad token and throws `NumberFormatException` instead of leaving it for recovery after `InputMismatchException`. `useRadix` changes later reads, while one `parseInt` call does not. The reader form needs valid UTF-8; `Files.newBufferedReader` reports decoding errors. Close the `Scanner` with try-with-resources, which also closes its reader. `skip` and `findWithinHorizon` have no short replacement; some locale number formats are missing too.

```java
static void exampleScanner() throws Exception {
    try (Scanner s = new Scanner("one two")) {
        while (s.hasNext()) System.out.println(s.next());
    }
    try (Scanner s = new Scanner("123 4.5 ff")) {
        System.out.println(new BigInteger(s.next()));
        System.out.println(new BigDecimal(s.next()));
        System.out.println(Integer.parseInt(s.next(), 16));
    }
    try (Scanner s = new Scanner("ab12cd")) {
        Matcher matcher = Pattern.compile("[0-9]+").matcher(s.nextLine());
        System.out.println(matcher.find() ? matcher.group() : "none");
    }
    Path path = Files.createTempFile("explain", ".txt");
    try {
        Files.writeString(path, "from file");
        try (Scanner s = new Scanner(Files.newBufferedReader(path))) {
            System.out.println(s.next());
        }
    } finally { Files.deleteIfExists(path); }
}
```
