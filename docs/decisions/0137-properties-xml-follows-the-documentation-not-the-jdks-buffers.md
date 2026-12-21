# 0137: `Properties` store and XML follow the documentation, not the JDK's buffers

- Status: adopted
- Date: 2026-12-14

## Decision

`Properties.store`, `save`, `storeToXML`, `loadFromXML` and `list` do what the API documentation promises and what is natural beyond it. They do not reproduce the JDK's write buffering, its decoder's block size or its tolerance of malformed UTF-8.

- `store`, `save` and `storeToXML` copy the entries to string pairs under the table's monitor, release it, then encode and write. No stream callback runs while the table is being read.
- `loadFromXML` sets each entry when its end tag is read. After an error every entry before it stays and none after it is set.
- The input is closed once, after the last setter. When the document failed, that failure escapes, and what `close` throws is added to it as suppressed unless it is the same object.
- Malformed UTF-8 is refused with `InvalidPropertiesFormatException`. A valid four-byte character is read.
- `list` prints from one copy of the mappings and does not call `get` again.

The rule this sets for library reviews: a review asks for documented behaviour, and names the limit when it asks for more. It does not ask for the JVM's monitor state or buffer boundaries as observed through probes.

## Why

A first version followed the JVM further. To hold the monitor exactly where the JVM does during a write, it carried a model of two buffers fitted to 85 probed documents. To keep what the JVM keeps after a failed load, it staged entries by 512-character block. It decoded malformed UTF-8 loosely because the JVM does. The reviewer had asked for that fidelity without saying where to stop.

## Evidence

Measured in review of the pull request for issue 284, by probes run on OpenJDK 25 and on the library's Java sources relocated to a JVM.

| Fitted behaviour | Lines serving it | What went wrong |
| --- | --- | --- |
| Write buffering | 170 | Three single-entry documents disagreed with the JVM's monitor state anyway, and a stream that inserted during a write got `ConcurrentModificationException` |
| Staged publication by block | 81 | A setter that threw made earlier setters run twice and installed later entries; a format error closed the input before completed entries were set |
| Loose UTF-8 | 30, with 23 shared | None found; XML 1.0 section 4.3.3 calls an illegal byte sequence fatal |

After the change the reader is 797 lines where it was 1,080, all earlier probe sets match the JVM outside the differences listed, and 150 byte prefixes of a test document each end in a format exception.

## What is given up

A program can observe each difference, and the status row lists them: stream callbacks run with the table's monitor free; after a failed load the table can hold more or fewer entries than on a JVM; malformed UTF-8 that a JVM reads is refused; a raw four-byte character that a JVM refuses is read; the stream is closed once where a JVM closes it twice, once or not at all; and a `close` that throws an unchecked exception after a failed read does not replace the read's failure. The fixture `PropertiesXmlDifferences` pins our side of each.

## What would reopen it

A real program that depends on one of the differences. It would then be matched for that case alone, from the documentation or a probe, without a fitted model.
