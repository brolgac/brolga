# 0160: `Files.probeContentType` answers from the host's table and a short list of common types

- Status: adopted
- Date: 2026-12-19

## Decision

`Files.probeContentType` looks a file name's extension up in `/etc/mime.types`, in the table's own case. When the table has no row for the extension, it uses a list in the library of 50 common extensions (`CommonContentTypes`), in any case. Any other extension gives null.

A table that is absent, cannot be opened or is not valid UTF-8 to its end counts as empty.

It does not use the desktop's shared MIME database. Detectors that the class path lists are asked first, which decision 0161 covers.

## Context

Issue 412. The documentation leaves the last detector to the system: "If the file is not recognized by any of the installed file type detectors then a system-default file type detector is invoked to guess the content type."

## Evidence

Probes on OpenJDK 25, 2026-12-19:

- With `/etc/mime.types`, OpenJDK answers from it, and gives the type in lower case. The first row for an extension wins, and a row for `Up` answers only for `x.Up`.
- One byte that is not UTF-8 anywhere in the table, even in a comment, makes OpenJDK ignore the whole table. So does a table it may not read.
- With `/etc/mime.types` and `/usr/share/mime` hidden, it still answers for common extensions, so it has a list of its own. Of 69 extensions with a registered or customary type, it gave that type for 50, another type for 4 and null for 15.
- A container image often has no `/etc/mime.types`. Without a list here, a program in one would get null for `.html` and `.png`.

The list here was written from the registered types, and an extension is in it only where the JVM's answer agreed.

## What is given up

- A few extensions that only OpenJDK's own list has, such as `.php` (`text/plain`) and `.mv`, give null here.
- A row in the form `type=x/y exts="z"` is not read, and a type with parameters (`x/y;q=1`) is returned, where OpenJDK reads the first and skips the second. Ubuntu's table (`media-types` 14.0.0) has no such row.

## What would reopen it

- A program or library that needs one of the missing extensions.
