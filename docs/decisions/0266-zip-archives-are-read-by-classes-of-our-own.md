# 0266: Zip archives are read and written by classes of our own

- Status: adopted
- Date: 2026-12-29
- Issue: #398

## Decision

`ZipFile`, `ZipInputStream`, `ZipOutputStream` and `ZipEntry` are written for this project and not imported from TeaVM. They use the `Inflater` and the `Deflater` we already have.

- `ZipFile` reads the central directory once, when it opens the file, and keeps it in memory. An entry's data is read when the program asks for it.
- A length from the archive is checked against the bytes that are really there before memory is set aside for it.
- What a header field means is taken from the format's description (APPNOTE.TXT), also in a damaged archive.

`ZipOutputStream` writes the same bytes as OpenJDK for the same calls, times and time zone. It differs in two places, on purpose:

- **After a failed write.** Once the output has thrown in the middle of an archive, `finish` throws a `ZipException` and writes no directory. With a directory, the damaged archive would look whole.
- **A name that the stream's charset can't write.** The entry is refused before any byte of it goes out.

`java.util.jar` is #423.

## Why not TeaVM's classes

We start from TeaVM where it has a class. Its three classes for reading were compiled and run beside the JDK's, and they differ in what programs rely on:

- A name such as `ä.txt` comes out garbled, because names are always read as ISO-8859-1. There is no constructor with a `Charset`.
- An archive with bytes in front of it, such as a self-extracting one, is refused.
- Zip64 is missing, and so are archives over 4 GB.
- An entry's times lose the milliseconds, and the `FileTime` methods don't exist.
- `ZipInputStream` depends on fields of TeaVM's `InflaterInputStream`, which we replaced earlier.

Repairing all of this would have left little of the original. The writer shares the entry class and the header fields with the readers, so it is ours too.

## What is given up

- An archive whose central directory is larger than 2 GiB can't be opened.
- A `ZipFile` that the program doesn't close keeps its file open until the program ends, as our `RandomAccessFile` does.
- Large deflated entries take about 1.6 times as long as on the JVM, because our decompressor is written in Java (decision 0172). Since decision [0279](0279-decompressing-uses-zlib-rs.md) they take less. Writing takes 1.4 to 1.5 times as long.

## What would reopen it

- A `Cleaner` for open files. Then an unclosed `ZipFile` could let go of its file.
