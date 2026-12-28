# 0250: An embedded file has a `resource:` address

- Status: adopted
- Date: 2026-12-27
- Issue: #416

## Decision

`Class.getResource` and its relatives give `resource:/name` for a file that the build embedded. A later file of the same name, which only `getResources` and `findResources` find, is `resource://N/name`, where `N` counts the folders and jars of the class path from 1.

Opening the address gives the same stream as `getResourceAsStream`. It opens no file and links no other protocol. Where the JVM's documentation says nothing about the connection, it is a plain `URLConnection`: the settings of a jar connection aren't copied.

A lookup by a name that is known only at run time follows the rules of the stream lookups: the build warns, and finds what the class path rules embed.

## Context

A built program is one file and holds its class path files itself. On the JVM the address is `file:/…` or `jar:file:/…!/name`, and both name a file on the disk. A program that has moved to another machine has no such file.

GraalVM Native Image uses `resource:` addresses for the same purpose (its [change log](https://github.com/oracle/graal/blob/master/substratevm/CHANGELOG.md)).

## Evidence

- Eight members of `Class` and `ClassLoader` were missing for lack of an address.
- Hello World and a program that reads a stream keep their size. One that opens an address of an embedded file is 1,501,040 bytes. One that only takes a `URL` apart grows by 1,352 bytes in memory and one page in the file, from 1,234,512 to 1,238,608 bytes (release compiler, x86-64 Linux).

## What is given up

- Code that takes the address apart as `file:` or `jar:`, or makes a `File` or `Path` of it.
- Folders and class files have no address.
- A lookup of a stream doesn't ask an overridden `getResource` or `findResource`, as it does on the JVM. Asking would link `URL` into every program that reads an embedded file.

The status page lists the rest.

## What would reopen it

Support for `jar:` addresses or zip file systems, if it makes an address possible that more programs can use.
