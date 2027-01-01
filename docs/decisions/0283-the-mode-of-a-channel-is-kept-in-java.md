# 0283: The blocking mode of a channel is kept in Java, and the socket itself never blocks

- Status: adopted
- Date: 2027-01-01
- Issue: #106

## Decision

`configureBlocking` changes what a call on a `SocketChannel` or `ServerSocketChannel` does when nothing can happen yet. In blocking mode the call waits. In non-blocking mode it returns at once, with 0, null or false.

- **Only a field of the channel changes.** Every socket of a brolga program is non-blocking for the system already, because one thread of the system runs all Java threads (decision 0090) and must not wait for a single socket (decision 0182). A call in blocking mode waits in the scheduler.
- **Each call reads the mode once,** after it has the lock for its direction. That one value decides the checks, the waiting and the result.
- **A mode change waits for the calls that are under way.** A thread that changes the mode waits as long as another thread is blocked in a read, a write or an accept of the same channel. The documentation of `SelectableChannel` allows that, and OpenJDK does it too. Closing the channel, closing one direction or an interrupt ends the wait.
- **A call in non-blocking mode lets other tasks run first.** Without that, a loop that only asks a channel again and again would keep timers and all other threads of the program from running.
- **A connection that was started without blocking can be finished in blocking mode.** `finishConnect` then looks every millisecond whether the connection is there.

## Evidence

Programs on OpenJDK 25 settled what the documentation leaves open, such as which of two exceptions comes first. The fixtures `ChannelModes`, `ChannelModeThreads` and `ChannelPollingProxy` compare both.

Twelve programs that use no channels, among them four with sockets, have the same bytes as before when they are built with the same library.

Blocking calls are as fast as before. An echo program that sends one byte there and back 350,000 times takes 1.51 s with channels, against 1.52 s before, and 1.47 s with ordinary sockets before and after (one run each, on Linux x86-64).

## What is given up

- Each call in non-blocking mode costs one visit to the scheduler.
- A loop that only reads fields, or asks for the state of a channel, still keeps other threads from running, as any loop does (decision 0090).
- `finishConnect` in blocking mode can notice the connection up to a millisecond late. Only a program that changes the mode between `connect` and `finishConnect` sees this.

## What would reopen it

- Selectors. They wait for several channels at once, and `finishConnect` could then use the same wait instead of looking every millisecond.
