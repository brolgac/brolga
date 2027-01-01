# 0286: A selector only takes hints from the poller and asks for readiness itself

- Status: adopted
- Date: 2027-01-01
- Issue: #106
- Extends: 0182, 0283

## Decision

A program has one poller (`epoll` on Linux, `kqueue` on macOS), which all its sockets share (decision 0182). A `Selector` uses this poller too. It has no thread and no descriptor of its own.

- **A report goes to everyone who waits for the socket.** That can be several selectors and a blocked call at the same time. None of them takes it away from the others.
- **A report is only a hint.** It puts the channel on the list of channels to check. Before a selection returns or sleeps, it asks the system with `poll` which of these are ready. So data that the program hasn't read is reported again each time, as the documentation asks, and an outdated report does no harm.
- **A selection costs time for the channels on that list,** and not for all registered ones. There is one exception. The poller gives at most 64 reports at once. When it gives that many, the selection checks all channels of its selector, because more reports may be waiting.
- **Only the built-in provider is supported.** If a service file lists another one and the program opens a channel or a selector, the build fails. A JVM would use the listed provider there, and running ours instead would change the program silently.

## Differences from OpenJDK 25

Three results of OpenJDK 25 contradict the documentation, and brolga follows the documentation (decision 0210). Each has a test that allows this one difference.

| Case | The documentation | OpenJDK 25 |
| --- | --- | --- |
| A key is cancelled, and `configureBlocking(true)` follows before the next selection | A channel "may not be returned to blocking mode until it has been deregistered" (`SelectableChannel`) | The call works |
| A thread removes an operation from a key's interest set while another waits in `select` | Such changes "have no effect upon that operation" (`Selector`, "Concurrency") | The running selection can leave the operation out |
| The action given to `select` cancels a key | The key is processed "as in step (1)", so its channel is deregistered in the same call (`Selector`, "Selection") | The channel can stay registered until the next selection |

## Measured

On one performance core of an Intel Core i9-13900HX on Linux, in instructions:

| Registered channels, one of them ready | Instructions for one selection |
| ---: | ---: |
| 10 | 2,072 |
| 1,000 | 2,144 |
| 10,000 | 2,133 |

A socket of another selector with unread data adds nothing to this.

Programs without threads have the same bytes as before. Programs with threads or sockets in them grow by 304 to 704 bytes of code. Switching between two threads costs the same number of instructions. Blocking calls need between 1.1% fewer and 0.5% more.

## What is given up

- Each selection makes at least one extra system call when a channel is on the list.
- A program with many thousands of busy connections can often reach the limit of 64 reports, and then each selection checks all channels.
- On macOS it compiles, but it hasn't run there. It isn't listed as supported there until it has.

## What would reopen it

- A measurement with many busy connections in which checking all channels costs noticeable time.
- A real program that depends on one of the three differences.
