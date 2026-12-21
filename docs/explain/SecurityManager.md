# SecurityManager

This compiler does not provide `SecurityManager`.

Recent JDKs disable it too. If the program relies on it for isolation, use operating-system controls around the process. A check that only expects no manager can follow that branch without calling the missing method.

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
