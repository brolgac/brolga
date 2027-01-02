package relay;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.Iterator;
import java.util.TreeSet;

/**
 * The relay with one thread, which serves all client connections at once through a
 * {@link Selector}, each with an upstream connection of its own. See {@link Settings}.
 */
public final class RelaySelector implements Closeable {
    /** How a connection is taken from the listener. */
    interface Accepting {
        SocketChannel accept(ServerSocketChannel server) throws IOException;
    }

    /** A time limit that never comes. */
    private static final long NEVER = Long.MAX_VALUE;

    private final Settings settings;
    private final Accepting accepting;
    private final Selector selector;
    private final ServerSocketChannel server;
    private final SelectionKey listening;
    /** Every open connection, the one whose time limit comes first at the front. */
    private final TreeSet<Session> sessions = new TreeSet<>(Comparator
            .comparingLong((Session session) -> session.deadline)
            .thenComparingInt(session -> session.number));
    private final ByteBuffer chunk = ByteBuffer.allocate(16384);
    private final long born = System.nanoTime();
    private long acceptAgain = NEVER;
    private int accepted;
    private volatile boolean stopping;

    RelaySelector(Settings settings, Accepting accepting) throws IOException {
        this.settings = settings;
        this.accepting = accepting;
        selector = Selector.open();
        server = ServerSocketChannel.open();
        server.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), settings.backlog());
        server.configureBlocking(false);
        listening = server.register(selector, SelectionKey.OP_ACCEPT);
    }

    public static void main(String[] args) throws IOException {
        try (RelaySelector relay =
                new RelaySelector(Settings.of(args), ServerSocketChannel::accept)) {
            relay.run();
        }
    }

    /** Serves until the listener has been closed and the last connection has ended. */
    void run() throws IOException {
        int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
        Files.writeString(settings.portFile(), port + "\n");
        while (server.isOpen() || !sessions.isEmpty()) {
            select();
            if (stopping) {
                server.close();
            }
            for (Iterator<SelectionKey> keys = selector.selectedKeys().iterator(); keys.hasNext();) {
                SelectionKey key = keys.next();
                keys.remove();
                // What was done for an earlier key can have closed this one.
                if (!key.isValid()) {
                    continue;
                }
                if (key.attachment() instanceof Session session) {
                    session.ready();
                } else {
                    accept();
                }
            }
            expire();
        }
    }

    /** Has {@link #run} close the listener. Any thread may call it. */
    void stop() {
        stopping = true;
        selector.wakeup();
    }

    @Override
    public void close() throws IOException {
        try (selector) {
            server.close();
        }
    }

    /** Waits until a channel is ready or the nearest time limit comes. */
    private void select() throws IOException {
        long next = sessions.isEmpty() ? acceptAgain
                : Math.min(acceptAgain, sessions.first().deadline);
        if (next == NEVER) {
            selector.select();
            return;
        }
        // One reading of the clock: a second could make the wait zero, which is no limit.
        long left = next - now();
        if (left >= 0) {
            // A limit is over once the clock is past it.
            selector.select(left + 1);
        } else {
            selector.selectNow();
        }
    }

    private void expire() {
        long now = now();
        if (acceptAgain < now) {
            acceptAgain = NEVER;
            listen();
        }
        while (!sessions.isEmpty() && sessions.first().deadline < now) {
            sessions.first().timedOut();
        }
    }

    /** Milliseconds since the relay began. */
    private long now() {
        return (System.nanoTime() - born) / 1_000_000;
    }

    private void accept() {
        while (sessions.size() < settings.connections()) {
            SocketChannel client;
            try {
                client = accepting.accept(server);
            } catch (IOException failed) {
                // Waits a little before another accept, so that a failure that lasts does not
                // spin, and serves the others meanwhile.
                settings.log("accept failed");
                acceptAgain = now() + 100;
                break;
            }
            if (client == null) {
                break;
            }
            try {
                client.configureBlocking(false);
                client.setOption(StandardSocketOptions.TCP_NODELAY, true);
                new Session(++accepted, client).serve();
            } catch (IOException gone) {
                settings.log("client gone");
                drop(client);
            }
        }
        listen();
    }

    /** At the connection limit the next client waits in the backlog until a connection ends. */
    private void listen() {
        if (listening.isValid()) {
            boolean open = acceptAgain == NEVER && sessions.size() < settings.connections();
            listening.interestOps(open ? SelectionKey.OP_ACCEPT : 0);
        }
    }

    private static void drop(Closeable channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // Nothing is left to do with it.
        }
    }

    /** What a connection waits for. */
    private enum State {
        /** More of a request from the client. */
        REQUEST,
        /** The connection to upstream. */
        CONNECT,
        /** Upstream to take the rest of the request. */
        SEND,
        /** More of the reply from upstream. */
        REPLY,
        /** The client to take the rest of the answer. */
        ANSWER,
        /** The client's end of the stream, after a last answer. */
        LINGER,
        CLOSED
    }

    /** One client connection and the upstream connection kept for it. */
    private final class Session {
        private final int number;
        private final SocketChannel client;
        private final SelectionKey clientKey;
        private final HttpReader requests = new HttpReader(false, Connection.BODY_LIMIT);
        private SocketChannel upstream;
        private SelectionKey upstreamKey;
        private HttpReader replies;

        private State state = State.REQUEST;
        private long deadline;
        /** The part of a request that is arriving. */
        private HttpReader.Part part = HttpReader.Part.NONE;
        /** Whether the reply that is arriving has got to its body. */
        private boolean inBody;
        /** When the part that is arriving began, or the reading after a last answer. */
        private long since;

        private Message request;
        private byte[] forwarded;
        /** What is still to be written, upstream or to the client. */
        private ByteBuffer out;
        /** Whether the upstream connection was kept from before, and has said anything. */
        private boolean reused;
        private boolean heard;
        private boolean last;
        private int drained;
        /** Whether this client has asked the relay to stop. */
        private boolean quit;

        Session(int number, SocketChannel client) throws IOException {
            this.number = number;
            this.client = client;
            clientKey = client.register(selector, 0, this);
        }

        /** Goes on with what was waited for. */
        void ready() {
            switch (state) {
                case REQUEST -> readRequest();
                case CONNECT -> finishConnect();
                case SEND -> writeRequest();
                case REPLY -> readReply();
                case ANSWER -> writeAnswer();
                case LINGER -> drain();
                case CLOSED -> {}
            }
            serve();
        }

        void timedOut() {
            switch (state) {
                case REQUEST -> {
                    if (requests.started()) {
                        refuse(408);
                    } else {
                        settings.log("idle");
                        end();
                    }
                }
                case CONNECT, SEND, REPLY -> {
                    dropUpstream();
                    fail(504);
                }
                // The client did not take the answer in time.
                case ANSWER -> gone();
                case LINGER -> end();
                case CLOSED -> {}
            }
            serve();
        }

        /** Takes up the requests that have arrived, until something has to be waited for. */
        void serve() {
            while (state == State.REQUEST) {
                Message next;
                try {
                    next = requests.next();
                } catch (HttpError bad) {
                    refuse(bad.status);
                    continue;
                }
                if (next == null) {
                    awaitRequest();
                    return;
                }
                part = HttpReader.Part.NONE;
                handle(next);
            }
        }

        private void awaitRequest() {
            if (requests.part() != part) {
                part = requests.part();
                since = now();
            }
            long until = switch (part) {
                case NONE -> settings.idle() == 0 ? NEVER : now() + settings.idle();
                case HEAD -> within(settings.head(), settings.idle());
                case BODY -> within(settings.body(), settings.idle());
            };
            await(until, SelectionKey.OP_READ, 0);
        }

        /**
         * The time limit of one read for a part that began at {@link #since} and may take
         * {@code whole} milliseconds, with {@code each} for the read. As with a socket, an
         * {@code each} of zero sets no limit.
         */
        private long within(int whole, int each) {
            long now = now();
            if (now - since >= whole) {
                return now;
            }
            return each == 0 ? NEVER : Math.min(since + whole, now + each);
        }

        /** Sets the time limit and what the selector watches for on both sides. */
        private void await(long until, int clientOps, int upstreamOps) {
            // The set is ordered by the deadline, so the session is out of it while that changes.
            sessions.remove(this);
            deadline = until;
            sessions.add(this);
            clientKey.interestOps(clientOps);
            if (upstreamKey != null) {
                upstreamKey.interestOps(upstreamOps);
            }
        }

        private void readRequest() {
            int got;
            try {
                got = client.read(chunk.clear());
            } catch (IOException left) {
                // A client that resets between requests has just left.
                if (requests.started()) {
                    gone();
                } else {
                    end();
                }
                return;
            }
            if (got < 0) {
                if (requests.started()) {
                    settings.log("client left mid request");
                }
                end();
            } else {
                requests.add(chunk.array(), 0, got);
            }
        }

        private void handle(Message next) {
            request = next;
            if (next.first.equals("POST") && next.second.equals("/quit")) {
                quit = true;
                reply(Handling.error(200, true));
                return;
            }
            try {
                forwarded = Handling.upstreamRequest(next);
            } catch (HttpError refused) {
                fail(refused.status);
                return;
            }
            call();
        }

        /** Refuses what is no request, and ends the connection. */
        private void refuse(int status) {
            settings.log("refused " + status);
            answer(Handling.error(status, true));
        }

        /** Answers the request in hand with an error. */
        private void fail(int status) {
            boolean close = !request.keepAlive(request.third);
            reply(Handling.error(status, close, !request.first.equals("HEAD")));
        }

        private void reply(Handling.Reply reply) {
            settings.log(request.first + " " + request.second + " " + reply.status());
            answer(reply);
        }

        private void answer(Handling.Reply reply) {
            last = reply.close();
            out = ByteBuffer.wrap(reply.bytes());
            state = State.ANSWER;
            writeAnswer();
            if (state == State.ANSWER) {
                // The limit is for the whole answer: later writes leave it as it is.
                await(now() + settings.idle(), SelectionKey.OP_WRITE, 0);
            }
        }

        private void writeAnswer() {
            try {
                client.write(out);
                if (out.hasRemaining()) {
                    return;
                }
                out = null;
                if (last) {
                    linger();
                } else {
                    state = State.REQUEST;
                }
            } catch (IOException failed) {
                gone();
            }
        }

        /** Reads off what the client still sends, so that closing does not reset the answer away. */
        private void linger() throws IOException {
            client.shutdownOutput();
            state = State.LINGER;
            since = now();
            await(within(settings.drain(), 500), SelectionKey.OP_READ, 0);
        }

        private void drain() {
            int got;
            try {
                got = client.read(chunk.clear());
            } catch (IOException ignored) {
                // The answer is sent; how the connection ends changes nothing.
                end();
                return;
            }
            drained += Math.max(got, 0);
            if (got < 0 || drained >= Connection.DRAIN_LIMIT) {
                end();
            } else {
                await(within(settings.drain(), 500), SelectionKey.OP_READ, 0);
            }
        }

        /** Sends the request in hand upstream, over the kept connection or a new one. */
        private void call() {
            reused = upstream != null;
            heard = false;
            out = ByteBuffer.wrap(forwarded);
            if (reused) {
                send();
                return;
            }
            try {
                upstream = SocketChannel.open();
                upstream.configureBlocking(false);
                upstreamKey = upstream.register(selector, 0, this);
                replies = new HttpReader(true, Connection.UPSTREAM_LIMIT);
                if (upstream.connect(settings.upstream())) {
                    connected();
                } else {
                    state = State.CONNECT;
                    await(now() + settings.waitLimit(), 0, SelectionKey.OP_CONNECT);
                }
            } catch (IOException failed) {
                upstreamFailed();
            }
        }

        private void finishConnect() {
            try {
                if (upstream.finishConnect()) {
                    connected();
                }
            } catch (IOException failed) {
                upstreamFailed();
            }
        }

        private void connected() throws IOException {
            upstream.setOption(StandardSocketOptions.TCP_NODELAY, true);
            send();
        }

        private void send() {
            state = State.SEND;
            writeRequest();
            if (state == State.SEND) {
                await(now() + settings.waitLimit(), 0, SelectionKey.OP_WRITE);
            }
        }

        private void writeRequest() {
            try {
                upstream.write(out);
                if (!out.hasRemaining()) {
                    out = null;
                    state = State.REPLY;
                    inBody = false;
                    since = now();
                    awaitReply();
                }
            } catch (IOException failed) {
                upstreamFailed();
            }
        }

        private void awaitReply() {
            if (!inBody && replies.part() == HttpReader.Part.BODY) {
                inBody = true;
                since = now();
            }
            int whole = inBody ? settings.body() : settings.waitLimit();
            await(within(whole, settings.waitLimit()), 0, SelectionKey.OP_READ);
        }

        private void readReply() {
            Message reply;
            try {
                int got = upstream.read(chunk.clear());
                if (got >= 0) {
                    heard |= got > 0;
                    replies.add(chunk.array(), 0, got);
                    reply = replies.next();
                    if (reply == null) {
                        awaitReply();
                        return;
                    }
                    if (!reply.keepAlive(reply.first) || replies.started()) {
                        dropUpstream();
                    }
                } else {
                    reply = replies.end();
                    if (reply == null) {
                        upstreamFailed();
                        return;
                    }
                    dropUpstream();
                }
            } catch (HttpError bad) {
                dropUpstream();
                fail(502);
                return;
            } catch (IOException failed) {
                upstreamFailed();
                return;
            }
            try {
                reply(Handling.reply(request, reply));
            } catch (HttpError failed) {
                fail(failed.status);
            }
        }

        /**
         * A connection kept from before may have been closed since: a request that may be
         * repeated, and has had nothing back, gets a new one, once.
         */
        private void upstreamFailed() {
            boolean again = reused && !heard && request.first.equals("GET");
            dropUpstream();
            if (again) {
                call();
            } else {
                fail(502);
            }
        }

        private void dropUpstream() {
            if (upstream != null) {
                drop(upstream);
                upstream = null;
                upstreamKey = null;
            }
        }

        /** Closes a connection that has run its course. */
        private void end() {
            close();
            if (quit) {
                drop(server);
            }
        }

        private void gone() {
            settings.log("client gone");
            close();
        }

        private void close() {
            state = State.CLOSED;
            sessions.remove(this);
            dropUpstream();
            drop(client);
            listen();
        }
    }
}
