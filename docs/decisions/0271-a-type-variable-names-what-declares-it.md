# 0271: A type variable names what declares it

- Status: adopted
- Date: 2026-12-30
- Issue: #1032

## Decision

`TypeVariable.getGenericDeclaration` is supported for every variable. A variable of a class gives the `Class`. A variable of a method or constructor gives a `Method` or `Constructor`.

Such a `Method` or `Constructor` answers for its name, its class, its type parameters, `toString`, `equals` and `hashCode`. It has no other member, so a program that calls `invoke` or `getParameterTypes` on one does not build. Decision 0154 on reflective access to members stands.

## Context

Decision 0229 left the method out and named a library that needs it as the reason to look again. avaje-jsonb is one (decision 0256). It calls the method for variables of classes.

A program meets a method's variable only through a class that is declared inside the generic method, because generic types of members are not supported. The call must still be right for these variables (principle 15). Three answers were possible:

- A stand-in object that is no `Method`. `getClass` and `instanceof` would be wrong.
- An exception. The call would then work for some variables only.
- A `Method` with few members. Everything it answers is right, and a call to what is missing is reported by the build.

## Evidence

Release builds on Linux x86-64, in bytes.

| Program | Before | After |
| --- | ---: | ---: |
| `Hello` | 751,136 | 751,136, the same bytes |
| Reads the type arguments of a generic superclass | 939,600 | 939,600 |
| Asks a type variable for its name and its declaration | did not build | 951,888 |

avaje-jsonb 3.17 builds with its jars unchanged.

## Consequences

- A program that asks for a declaration carries the name and the `toString` text of each method that declares a variable it can meet.
- A type variable is one object wherever a program meets it, as on the JVM. That costs programs that read generic types 2 to 8 KB of code.
- A program may name `Method`, `Constructor`, `Executable`, `Member` and `AccessibleObject` in `instanceof` or as a type.
- `AccessibleObject` and its subclasses take their class numbers from a range of their own. Otherwise they would shift the numbers of every other class, and programs that never use them would change.

## What would reopen it

A library that needs another member of these objects which can be answered from the class file, such as the parameter types.
