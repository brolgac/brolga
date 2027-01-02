# 0295: The tables in a program file share what repeats

- Status: adopted
- Date: 2027-01-01
- Issue: #1278

## Decision

A program file contains tables that its code doesn't need to run, but the runtime does. Three of them were large, and much in them repeated:

- **Stack maps** tell the garbage collector where the references are in each frame on the stack. There is one for each call. Most calls have a map that another call also has. Now equal maps are in the file once, and a call holds the number of its map.
- **Names of removed methods.** When the compiler proves that no call reaches a method, it removes the method. Should a program still get to one, it stops and prints the method's name. Each name was a full text with the class, the method and the parameter types. Now each of these parts is in the file once.
- **Stack traces** need the method and line for each call. The entries now hold the difference from the entry before, which is a small number and takes fewer bytes.

The runtime still reads the stack maps where they lie (0248). The messages and stack traces are the same as before.

## Evidence

Measured on 2027-01-01 on Linux x86-64, one performance core of an Intel Core i9-13900HX for running, sixteen threads for building.

| Program | Before (bytes) | Now (bytes) | Size |
| --- | ---: | ---: | ---: |
| A web shop with Avaje Jex and avaje-jsonb | 10,326,536 | 9,421,320 | −8.8% |
| snakeyaml | 3,820,824 | 3,550,488 | −7.1% |
| nbody | 1,431,360 | 1,369,920 | −4.3% |
| exp4j | 1,230,472 | 1,185,416 | −3.7% |
| Hello world | 701,984 | 693,792 | −1.2% |

What each part saves when it's built alone, in the web shop and in Hello world:

| Part | Shop | Hello world |
| --- | ---: | ---: |
| Equal stack maps are shared | 577,536 bytes | 4,096 bytes |
| The parts of names are shared | 147,456 bytes | 8,192 bytes |
| Calls in stack traces hold differences | 106,496 bytes | 0 bytes |
| Chains of inlined methods hold differences | 77,824 bytes | 0 bytes |

Files grow in steps of 4,096 bytes, so the parts don't add up exactly.

- **Garbage collection.** The median of the longest pause is 103 µs before and now for a program with 420 collections, and 154 µs before and 150 µs now for one with 4,000 collections under deep calls. Both programs run faster: 16.3 ms and 15.7 ms, 37.1 ms and 35.5 ms.
- **Start and first exception.** Hello world takes 0.47 ms and 0.46 ms. With one exception, a program takes 0.50 ms and 0.49 ms.
- **Building.** The compiler executes 0.4% to 0.8% fewer instructions. Build times differ by less than they vary from run to run.
- **Throwing 50,000 exceptions** takes 23.4 ms or 25.9 ms with either version. It depends on where the code lies in memory, which eight builds of each version with shifted code show.

## What is given up

- To find a call's references, a collection follows one more index.
- A message about a removed method is put together from three parts when it's printed.

## Left out

- **Sharing only the list of references and not the whole map.** It saves 307,200 bytes in the shop instead of 577,536, and nothing in Hello world.
- **Names and references mixed in one table.** It saves as much and is harder to check.

## What would reopen it

- A program in which collections take longer because of the extra index. Then sharing only the lists is the next thing to try.
