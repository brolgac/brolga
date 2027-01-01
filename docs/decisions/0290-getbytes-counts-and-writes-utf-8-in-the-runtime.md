# 0290: `String.getBytes` counts and writes UTF-8 in the runtime, from 16 characters on

- Status: adopted
- Date: 2027-01-01
- Issue: #1285

## Decision

- From 16 characters on, `String.getBytes` in UTF-8 writes its bytes with the runtime step that the encoders already use (`jrt_utf8_encode_prefix`, #1254).
- A second step, `jrt_string_utf8_length`, counts the bytes first, because the array has to have exactly the right length.
- Shorter texts keep the loops in Java. So do the last characters of a longer text when fewer than 16 are left.

## Evidence

Cycles for one call, on one performance core of an Intel Core i9-13900HX on Linux. Each figure is the lowest of 9 rounds for 10 characters and of 5 rounds for the others, or of 3 for OpenJDK.

| Text | Characters | Before | Now | OpenJDK 25 |
| --- | ---: | ---: | ---: | ---: |
| ASCII | 10,000 | 3,068 | 2,991 | 8,140 |
| Latin with accents | 100 | 902 | 653 | 561 |
| Latin with accents | 10,000 | 68,184 | 52,439 | 24,778 |
| One to four bytes mixed | 10,000 | 72,755 | 65,962 | 44,507 |
| Chinese and Japanese | 10 | 209 | 183 | 72 |
| Chinese and Japanese | 10,000 | 104,632 | 76,120 | 36,985 |

Hello World keeps its size. A program that calls `getBytes` grows by 4 to 8 KB.

## What is given up

- **Text full of lone surrogates** takes 20% more instructions at 10,000 characters (450,499 instead of 375,771), and 2% more cycles at 10 characters. Each lone surrogate ends the step and goes back to Java. Such text isn't valid, and it is rare.
- **The goal of the issue is nearly met.** `getBytes` takes 0.5 to 1.3 more instructions for each character than `PrintStream.print`, which doesn't have to count.

## What was tried and not taken

- **The step for short texts too.** One call for 10 characters takes 6% to 8% more instructions.
- **The step for writing and the loop in Java for counting.** Mixed text gains nothing.
- **Writing short runs of ASCII one character at a time inside the step**, up to 4, 8 or 16 characters. Up to 4, Latin and mixed text take 16% to 20% fewer cycles. But Chinese and Japanese text takes 12% more, and ASCII with an accent in every 40th place takes 9% more. Longer limits cost the latter about 60%.

## What would reopen it

A way to write short runs of ASCII that doesn't slow down Chinese and Japanese text.
