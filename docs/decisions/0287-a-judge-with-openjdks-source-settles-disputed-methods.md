# 0287: A judge with OpenJDK's source settles disputed methods

- Status: adopted
- Date: 2027-01-01
- Changes: 0002, 0177

## Decision

The comparison with OpenJDK (0177) flags methods of our library that look like OpenJDK's. Three models judge each of them without OpenJDK's source. When one or two of the three want a method written again, a fourth judge decides. It sees our file and the OpenJDK file that the comparison matched.

- **"Keep":** the method may stay, once the owner approves its verdict. The owner is told that the judges disagreed.
- **"Write again":** someone who hasn't seen the method writes a new one.

The fourth judge works under these rules:

1. It runs on the machine and under the account that keeps the source. Its container shows it no other files, and its only network is its model's own service.
2. Its answer is a form with a verdict, reasons from a fixed list and line numbers of our method. `scripts/guards/source_judge.py` refuses everything else and prints only the form. It refuses methods of more than 400 lines and prints at most three runs of lines, so that line numbers can't carry text.
3. Its session log stays in that account. Only the owner can read it. No author, reviewer or other judge does.
4. It never writes or reviews code, and it starts anew for each method.
5. Its model comes from another company than the method's author.

It decides nothing until it has passed a test with 60 methods, disguised in the same way: other names, added statements and, in half of them, changed steps and branches.

- 20 are OpenJDK's own.
- 20 come from independent programs, and the comparison flags them.
- 20 come from TeaVM's class library, and the comparison flags them. This library has the same classes as OpenJDK's and other authors.

It has to get at least 18 of each group right.

## Context

A judge without the source can only say whether it remembers OpenJDK's structure. It can remember something that isn't there, or miss something that is. A script reads the source, but it compares words and can't tell whether the documentation forces a likeness.

## Evidence

From 2026-12-23 to 2027-01-01 the three judges read 1,468 texts of methods:

| Votes for "write again" | Methods |
| ---: | ---: |
| 0 of 3 | 1,385 |
| 1 of 3 | 61 |
| 2 of 3 | 17 |
| 3 of 3 | 5 |

47 of the 61 single votes came from one of the three models. Nobody could tell how many were right.

## Options

| Option | Why, or why not |
| --- | --- |
| A fourth judge with the source, for disputed methods | Chosen |
| Every single vote leads to a new version | It was the rule until now. It is safe, but it also throws away independent code, and each new version is tested and judged again |
| Two of three votes decide | 61 doubts would have been overruled without a look at the source |
| The source for all judges | They also read and judge other code of ours, so what they saw could reach it |

## What is given up

- Until now, no person or model of this project had OpenJDK's source open. Now it is that nobody who writes or reviews our code has.
- The source goes to the service of the judge's model as part of the question.
- A method of TeaVM's library could itself come from OpenJDK without anyone knowing. Then the test counts a right answer as wrong.
- The test's copies are made by a program. A model that recalls OpenJDK changes more than a program does, so the real judgement is harder than the test.

## What would reopen it

A test that the judge fails, a verdict that turns out wrong, or text of OpenJDK that leaves the account. In the last case the judge stops at once.
