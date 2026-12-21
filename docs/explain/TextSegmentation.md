# TextSegmentation

This library lacks `BreakIterator`, `Collator` and `Normalizer`.

For a fixed literal delimiter, `text.split(",")` can split text. It does not identify language-dependent word boundaries. There is no Unicode normalization or locale collation replacement here; those uses need a JVM.

```java
static void exampleTextSegmentation() throws Exception {
    String textToSplit = "a,b"; System.out.println(Arrays.toString(textToSplit.split(",")));
}
```
