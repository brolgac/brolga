import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * A status page for a queue of jobs kept as one small file per job.
 *
 * <pre>
 * QueueStatus read [--now SECONDS] FOLDER [RESERVATION_FILE]
 * QueueStatus page [--now SECONDS] [--zone ID] OUTPUT REFRESH ([--sleeps] [--failed] LABEL=FILE)...
 * </pre>
 *
 * {@code read} lists FOLDER, where each file holds one line of tab-separated fields (job name,
 * kind {@code time}, {@code count} or {@code whole}, state {@code running} or {@code waiting},
 * the time in epoch seconds at which the job entered that state, and optionally the estimated
 * run in seconds). A whole run has an additional field naming its current step. The command
 * prints the queue in a line format of its own. A file that is empty,
 * half written, not UTF-8 or gone by the time it is read is skipped and counted.
 *
 * <p>RESERVATION_FILE, when given, marks a host kept free for one long job. A file that is there
 * and not empty means reserved, and its text is the reason; an empty or absent file means not
 * reserved. This is the test the lock script applies. The reason is untrusted, so {@code read}
 * keeps its first line, replaces control characters with spaces, and cuts it to
 * {@value #MAX_REASON} characters, marking a cut with an ellipsis. {@code page} applies the same
 * cut again to what it reads.
 *
 * <p>{@code page} reads outputs of {@code read}, one per LABEL, and writes a self-refreshing HTML
 * page to OUTPUT, or to standard output when OUTPUT is {@code -}. A source that is missing,
 * malformed or older than three refresh intervals shows as unreachable with the time of its last
 * good read, never as an empty queue. Before a source, {@code --sleeps} changes unreachable
 * to asleep and {@code --failed} signals a failed refresh even if the cache is still fresh.
 * A reserved host shows as reserved, with its reason, above
 * its queue. An output with no reservation record, such as one from an older {@code read}, shows
 * a host that is not reserved.
 *
 * <p>REFRESH is the page's refresh interval in seconds. The clock is the machine's, and every time
 * on the page is shown in the machine's time zone with the offset in force at that moment.
 * {@code --now}, in epoch seconds, and {@code --zone}, the id of a zone such as {@code UTC} or
 * {@code America/New_York}, replace them so that a test gets output that does not depend on the
 * machine. {@code read} reports instants only, so its output does not depend on the zone.
 */
public final class QueueStatus {
    private static final String FORMAT = "queue-status";
    private static final int FORMAT_VERSION = 1;
    private static final int STALE_INTERVALS = 3;
    /** The longest reason shown, in characters, before the cut mark. */
    static final int MAX_REASON = 200;
    private static final String CUT_MARK = "\u2026";
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.ROOT);

    enum State {
        RUNNING("running"), WAITING("waiting");

        final String text;

        State(String text) {
            this.text = text;
        }

        static State of(String text) {
            for (State state : values()) {
                if (state.text.equals(text)) {
                    return state;
                }
            }
            return null;
        }
    }

    enum Kind {
        TIME("time"), COUNT("count"), WHOLE("whole");

        final String text;

        Kind(String text) {
            this.text = text;
        }

        static Kind of(String text) {
            for (Kind kind : values()) {
                if (kind.text.equals(text)) {
                    return kind;
                }
            }
            return null;
        }
    }

    /** The table's columns, each with the definition shown as a tooltip on its heading. */
    enum Column {
        POSITION("Position",
                "Place in this host's queue, in the order jobs began waiting. Blank for a running job."),
        STATE("State", "Running, or waiting for this host's lock. A whole run spans its steps."),
        JOB("Job", "The name the job was started under."),
        KIND("Kind", "time: runs alone. count: runs beside other count jobs. whole: entire run."),
        FOR("For", "How long the job has been in its current state. A waiting job starts again"
                + " from zero when it starts to run."),
        ESTIMATE("Duration (est.)", "Estimated run time; a whole run includes its steps and waits."
                + " Blank if unknown.");

        final String heading;
        final String tooltip;

        Column(String heading, String tooltip) {
            this.heading = heading;
            this.tooltip = tooltip;
        }
    }

    record Job(String name, Kind kind, State state, long since, Long estimate, String step) {
    }

    /** {@code reserved} is the reason the host is reserved, or null when it is not. */
    record Snapshot(long readAt, String reserved, List<Job> jobs, int skipped) {
    }

    /** Running jobs first, then waiting ones in the order they queued; the name settles ties. */
    private static final Comparator<Job> QUEUE_ORDER = Comparator.comparing(Job::state)
            .thenComparingLong(Job::since)
            .thenComparing(Job::name)
            .thenComparing(Job::kind);

    /** The leading {@code --now} and {@code --zone} options of a command, and what follows. */
    private record Options(Long now, ZoneId zone, List<String> rest) {
        long nowSeconds() {
            return now != null ? now : Instant.now().getEpochSecond();
        }

        ZoneId zoneId() {
            return zone != null ? zone : ZoneId.systemDefault();
        }
    }

    public static void main(String[] args) throws IOException {
        int status = 2;
        List<String> words = List.of(args);
        if (!words.isEmpty() && words.get(0).equals("read")) {
            Options options = parseOptions(words.subList(1, words.size()), false);
            if (options != null && (options.rest().size() == 1 || options.rest().size() == 2)) {
                status = read(options.rest().get(0),
                        options.rest().size() == 2 ? options.rest().get(1) : null,
                        options.nowSeconds());
            }
        } else if (!words.isEmpty() && words.get(0).equals("page")) {
            Options options = parseOptions(words.subList(1, words.size()), true);
            if (options != null && options.rest().size() >= 2) {
                Long refresh = parseSeconds(options.rest().get(1));
                if (refresh != null && refresh > 0) {
                    status = page(options.rest().get(0), options.nowSeconds(), refresh,
                            options.zoneId(), options.rest().subList(2, options.rest().size()));
                }
            }
        }
        if (status == 2) {
            System.err.println("usage: QueueStatus read [--now SECONDS] FOLDER [RESERVATION_FILE]");
            System.err.println("       QueueStatus page [--now SECONDS] [--zone ID] OUTPUT REFRESH"
                    + " ([--sleeps] [--failed] LABEL=FILE)...");
        }
        System.exit(status);
    }

    /** The options at the start of {@code args}, or null when one is unknown, repeated, has no
     * valid value, or is {@code --zone} where zones are not accepted. */
    private static Options parseOptions(List<String> args, boolean zoneAllowed) {
        Long now = null;
        ZoneId zone = null;
        int next = 0;
        while (next < args.size() && args.get(next).startsWith("--")) {
            if (next + 1 == args.size()) {
                return null;
            }
            String value = args.get(next + 1);
            switch (args.get(next)) {
                case "--now" -> {
                    if (now != null || (now = parseSeconds(value)) == null) {
                        return null;
                    }
                }
                case "--zone" -> {
                    if (!zoneAllowed || zone != null || (zone = parseZone(value)) == null) {
                        return null;
                    }
                }
                default -> {
                    return null;
                }
            }
            next += 2;
        }
        return new Options(now, zone, args.subList(next, args.size()));
    }

    private static Long parseSeconds(String text) {
        try {
            long value = Long.parseLong(text);
            return value >= 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static ZoneId parseZone(String id) {
        try {
            return ZoneId.of(id);
        } catch (DateTimeException e) {
            return null;
        }
    }

    // ---- read: a queue folder to the line format

    private static int read(String folder, String reservationFile, long now) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(Path.of(folder))) {
            for (Path entry : entries) {
                files.add(entry);
            }
        } catch (IOException e) {
            System.err.println("cannot read the queue folder");
            return 1;
        }
        List<Job> jobs = new ArrayList<>();
        int skipped = 0;
        for (Path file : files) {
            if (!Files.isRegularFile(file)) {
                continue;
            }
            Job job = parseJobFile(file);
            if (job == null) {
                skipped++;
            } else {
                jobs.add(job);
            }
        }
        jobs.sort(QUEUE_ORDER);
        String reason = null;
        if (reservationFile != null) {
            try {
                byte[] bytes = Files.readAllBytes(Path.of(reservationFile));
                if (bytes.length > 0) {
                    reason = reasonText(new String(bytes, StandardCharsets.UTF_8));
                }
            } catch (NoSuchFileException e) {
                // Not reserved.
            } catch (IOException e) {
                System.err.println("cannot read the reservation file");
                return 1;
            }
        }

        StringBuilder out = new StringBuilder();
        out.append(FORMAT).append('\t').append(FORMAT_VERSION).append('\t').append(now).append('\n');
        if (reason != null) {
            out.append("reserved\t").append(reason).append('\n');
        }
        for (Job job : jobs) {
            out.append("job\t").append(job.state().text).append('\t').append(job.kind().text)
                    .append('\t').append(job.name()).append('\t').append(job.since());
            if (job.estimate() != null || job.kind() == Kind.WHOLE) {
                out.append('\t');
                if (job.estimate() != null) {
                    out.append(job.estimate());
                }
            }
            if (job.kind() == Kind.WHOLE) {
                out.append('\t').append(job.step());
            }
            out.append('\n');
        }
        out.append("skipped\t").append(skipped).append('\n');
        out.append("end\n");
        emit(out.toString());
        return 0;
    }

    /** The first line of {@code text} with control characters as spaces, trimmed, and cut to
     * {@link #MAX_REASON} characters with a cut mark when it was longer. */
    static String reasonText(String text) {
        int end = 0;
        while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
            end++;
        }
        StringBuilder line = new StringBuilder();
        text.substring(0, end).codePoints()
                .forEach(c -> line.appendCodePoint(c < 0x20 || c == 0x7f ? ' ' : c));
        String trimmed = line.toString().strip();
        if (trimmed.codePointCount(0, trimmed.length()) <= MAX_REASON) {
            return trimmed;
        }
        return trimmed.substring(0, trimmed.offsetByCodePoints(0, MAX_REASON)) + CUT_MARK;
    }

    /** The job a file describes, or null when the file is not a complete job line. */
    private static Job parseJobFile(Path file) {
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException e) {
            return null;
        }
        if (text.endsWith("\n")) {
            text = text.substring(0, text.length() - 1);
        }
        String[] fields = text.split("\t", -1);
        if ((fields.length != 4 && fields.length != 5 && fields.length != 6)
                || fields[0].isEmpty() || text.indexOf('\n') >= 0) {
            return null;
        }
        Kind kind = Kind.of(fields[1]);
        State state = State.of(fields[2]);
        Long since = parseSeconds(fields[3]);
        if (kind == null || state == null || since == null
                || (kind == Kind.WHOLE) != (fields.length == 6)) {
            return null;
        }
        return new Job(fields[0], kind, state, since,
                fields.length >= 5 ? parseSeconds(fields[4]) : null,
                kind == Kind.WHOLE ? fields[5] : null);
    }

    // ---- page: line-format outputs to HTML

    private static int page(String output, long now, long refresh, ZoneId zone,
            List<String> sources) throws IOException {
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n");
        html.append("<meta http-equiv=\"refresh\" content=\"").append(refresh).append("\">\n");
        html.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
        html.append("<title>Build queues</title>\n<style>\n").append(STYLE).append("</style>\n");
        html.append("</head>\n<body>\n<h1>Build queues</h1>\n");
        html.append("<p class=\"meta\">Page written ").append(stamp(now, zone))
                .append(", refreshes every ").append(refresh).append(" s. Times are in ")
                .append(escape(zone.getId())).append(".</p>\n");
        for (int i = 0; i < sources.size(); i++) {
            boolean sleeps = sources.get(i).equals("--sleeps");
            if (sleeps) {
                i++;
            }
            boolean failed = i < sources.size() && sources.get(i).equals("--failed");
            if (failed) {
                i++;
            }
            if (i == sources.size()) {
                return 2;
            }
            String source = sources.get(i);
            int split = source.indexOf('=');
            if (split <= 0) {
                System.err.println("a source is LABEL=FILE");
                return 2;
            }
            String label = source.substring(0, split);
            Snapshot snapshot = readSnapshot(Path.of(source.substring(split + 1)));
            section(html, label, snapshot, now, refresh, zone, sleeps, failed);
        }
        html.append("</body>\n</html>\n");

        if (output.equals("-")) {
            emit(html.toString());
            return 0;
        }
        // The page is replaced in one rename, so a browser never reads half of it.
        Path target = Path.of(output);
        Path partial = target.resolveSibling(target.getFileName() + ".partial");
        byte[] bytes = html.toString().getBytes(StandardCharsets.UTF_8);
        Files.write(partial, bytes);
        Files.move(partial, target, StandardCopyOption.ATOMIC_MOVE);
        emit("wrote " + output + " " + bytes.length + "\n");
        return 0;
    }

    /** The queue a {@code read} output holds, or null when it is missing or not a whole output. */
    private static Snapshot readSnapshot(Path file) {
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException e) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        // The output ends in a newline after its "end" line, so the last element is empty.
        if (lines.length < 4 || !lines[lines.length - 1].isEmpty()
                || !lines[lines.length - 2].equals("end")) {
            return null;
        }
        String[] head = lines[0].split("\t", -1);
        Long readAt = head.length == 3 && head[0].equals(FORMAT)
                && head[1].equals(String.valueOf(FORMAT_VERSION)) ? parseSeconds(head[2]) : null;
        if (readAt == null) {
            return null;
        }
        List<Job> jobs = new ArrayList<>();
        Integer skipped = null;
        String reserved = null;
        int first = 1;
        if (lines[1].startsWith("reserved\t")) {
            reserved = reasonText(lines[1].substring("reserved\t".length()));
            first = 2;
        }
        for (int i = first; i < lines.length - 2; i++) {
            String[] fields = lines[i].split("\t", -1);
            if ((fields.length == 5 || fields.length == 6 || fields.length == 7)
                    && fields[0].equals("job")) {
                State state = State.of(fields[1]);
                Kind kind = Kind.of(fields[2]);
                Long since = parseSeconds(fields[4]);
                if (state == null || kind == null || since == null || fields[3].isEmpty()
                        || (kind == Kind.WHOLE) != (fields.length == 7)) {
                    return null;
                }
                jobs.add(new Job(fields[3], kind, state, since,
                        fields.length >= 6 ? parseSeconds(fields[5]) : null,
                        kind == Kind.WHOLE ? fields[6] : null));
            } else if (fields.length == 2 && fields[0].equals("skipped") && skipped == null
                    && i == lines.length - 3) {
                Long count = parseSeconds(fields[1]);
                if (count == null || count > Integer.MAX_VALUE) {
                    return null;
                }
                skipped = count.intValue();
            } else {
                return null;
            }
        }
        if (skipped == null) {
            return null;
        }
        jobs.sort(QUEUE_ORDER);
        return new Snapshot(readAt, reserved, jobs, skipped);
    }

    private static void section(StringBuilder html, String label, Snapshot snapshot, long now,
            long refresh, ZoneId zone, boolean sleeps, boolean failed) {
        boolean stale = snapshot != null && now - snapshot.readAt() > STALE_INTERVALS * refresh;
        if (failed || snapshot == null || stale) {
            html.append("<section class=\"down\">\n<h2>").append(escape(label))
                    .append(" <span class=\"badge down\">").append(sleeps ? "asleep" : "unreachable")
                    .append("</span></h2>\n");
            if (snapshot == null) {
                html.append("<p class=\"meta\">No good read yet.</p>\n");
            } else {
                html.append("<p class=\"meta\">Last good read ").append(stamp(snapshot.readAt(), zone))
                        .append(".</p>\n");
            }
            html.append("</section>\n");
            return;
        }
        int running = 0;
        int waiting = 0;
        int whole = 0;
        for (Job job : snapshot.jobs()) {
            if (job.kind() == Kind.WHOLE) {
                whole++;
            } else if (job.state() == State.RUNNING) {
                running++;
            } else {
                waiting++;
            }
        }
        boolean reserved = snapshot.reserved() != null;
        html.append(reserved ? "<section class=\"reserved\">\n<h2>" : "<section>\n<h2>")
                .append(escape(label));
        if (reserved) {
            html.append(" <span class=\"badge reserved\">reserved</span>");
        }
        // A reserved host with an empty queue is busy with its reservation, so no count is shown.
        if (!reserved || !snapshot.jobs().isEmpty()) {
            html.append(" <span class=\"badge\">").append(running)
                    .append(whole == 0 ? " running, " : " other running, ")
                    .append(waiting).append(whole == 0 ? " waiting" : " other waiting, ");
            if (whole > 0) {
                html.append(whole).append(whole == 1 ? " whole run" : " whole runs");
            }
            html.append("</span>");
        }
        html.append("</h2>\n");
        if (reserved) {
            html.append("<p class=\"reason\"><strong>Reserved for one long job.</strong>")
                    .append(" This host takes no new time jobs; count jobs still run. ")
                    .append(snapshot.reserved().isEmpty() ? "No reason given."
                            : "Reason: " + escape(snapshot.reserved()))
                    .append("</p>\n");
        }
        html.append("<p class=\"meta\">Read ").append(stamp(snapshot.readAt(), zone)).append('.');
        if (snapshot.skipped() > 0) {
            html.append(" Skipped ").append(snapshot.skipped()).append(" unreadable job ")
                    .append(snapshot.skipped() == 1 ? "file" : "files").append('.');
        }
        html.append("</p>\n");
        if (snapshot.jobs().isEmpty()) {
            html.append("<p class=\"empty\">Nothing queued")
                    .append(reserved ? " at this host's lock" : "").append(".</p>\n</section>\n");
            return;
        }
        html.append("<table>\n<tr>");
        for (Column column : Column.values()) {
            html.append("<th title=\"").append(escape(column.tooltip)).append("\">")
                    .append(column.heading).append("</th>");
        }
        html.append("</tr>\n");
        int position = 0;
        for (Job job : snapshot.jobs()) {
            boolean isRunning = job.state() == State.RUNNING;
            html.append("<tr class=\"").append(job.state().text).append("\"><td>")
                    .append(isRunning ? "" : String.valueOf(++position)).append("</td><td>")
                    .append(job.state().text).append("</td><td>").append(escape(job.name()))
                    .append(job.step() == null || job.step().isEmpty() ? "" : " (" + escape(job.step()) + ")")
                    .append("</td><td>").append(job.kind().text).append("</td><td>")
                    .append(duration(now - job.since())).append("</td><td>")
                    .append(estimate(job.estimate())).append("</td></tr>\n");
        }
        html.append("</table>\n</section>\n");
    }

    // ---- text helpers

    /** Round once in the displayed unit. A rounded sixty carries into the next unit. */
    private static String estimate(Long seconds) {
        if (seconds == null || seconds == 0) {
            return "";
        }
        long unit = seconds >= 3300 ? 3600 : seconds >= 55 ? 60 : 1;
        long step = seconds / unit < 20 ? 1 : 10;
        long divisor = unit * step;
        long rounded = seconds / divisor + (seconds % divisor * 2 >= divisor ? 1 : 0);
        return rounded * step + (unit == 1 ? " s" : unit == 60 ? " min" : " h");
    }

    /** HTML text for {@code text}: markup characters and everything outside printable ASCII
     * become character references, so the page does not depend on how it is decoded. */
    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(c -> {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> {
                    if (c >= 0x20 && c < 0x7f) {
                        out.append((char) c);
                    } else {
                        out.append("&#").append(c).append(';');
                    }
                }
            }
        });
        return out.toString();
    }

    /** The wall-clock time in {@code zone} with the offset in force then, as
     * "2026-11-01 01:30:00 -05:00". */
    private static String stamp(long epochSeconds, ZoneId zone) {
        return STAMP.format(Instant.ofEpochSecond(epochSeconds).atZone(zone));
    }

    /** "3s", "5m 03s" or "1h 05m 03s"; a time in the future reads as zero. */
    static String duration(long seconds) {
        long s = Math.max(0, seconds);
        long hours = s / 3600;
        long minutes = s % 3600 / 60;
        long rest = s % 60;
        if (hours > 0) {
            return String.format("%dh %02dm %02ds", hours, minutes, rest);
        }
        if (minutes > 0) {
            return String.format("%dm %02ds", minutes, rest);
        }
        return rest + "s";
    }

    private static void emit(String text) throws IOException {
        System.out.write(text.getBytes(StandardCharsets.UTF_8));
        System.out.flush();
    }

    private static final String STYLE = """
            :root { color-scheme: light dark; --fg: #1d2330; --bg: #f6f7f9; --card: #ffffff;
                    --line: #d9dde5; --muted: #5d6677; --run: #1a7f4b; --wait: #8a6100;
                    --down: #b3261e; }
            @media (prefers-color-scheme: dark) {
              :root { --fg: #e6e9ef; --bg: #14171c; --card: #1d2128; --line: #2c323c;
                      --muted: #98a2b3; --run: #4cc38a; --wait: #e0b341; --down: #ff7b72; }
            }
            body { font: 15px/1.45 system-ui, sans-serif; margin: 2rem auto; max-width: 56rem;
                   padding: 0 1rem; color: var(--fg); background: var(--bg); }
            h1 { font-size: 1.4rem; margin: 0 0 .25rem; }
            h2 { font-size: 1.1rem; margin: 0 0 .25rem; }
            section { background: var(--card); border: 1px solid var(--line); border-radius: 8px;
                      padding: 1rem 1.25rem; margin: 1rem 0; }
            section.down { border-color: var(--down); }
            section.reserved { border-color: var(--wait); }
            .reason { margin: .1rem 0 .6rem; overflow-wrap: anywhere; }
            .badge.reserved { color: var(--wait); border-color: var(--wait); }
            .meta, .empty { color: var(--muted); margin: .1rem 0 .6rem; }
            .badge { font-size: .8rem; font-weight: 500; border: 1px solid var(--line);
                     border-radius: 999px; padding: .05rem .6rem; margin-left: .4rem;
                     color: var(--muted); }
            .badge.down { color: var(--down); border-color: var(--down); }
            table { border-collapse: collapse; width: 100%; table-layout: fixed;
                    font-variant-numeric: tabular-nums; }
            th:nth-child(1) { width: 5.5rem; }
            th:nth-child(2) { width: 6rem; }
            th:nth-child(4) { width: 5rem; }
            th:nth-child(5) { width: 8rem; }
            td:nth-child(3) { overflow-wrap: anywhere; }
            th, td { text-align: left; padding: .3rem .6rem .3rem 0; border-top: 1px solid var(--line); }
            th { color: var(--muted); font-weight: 500; border-top: 0; }
            tr.running td:nth-child(2) { color: var(--run); font-weight: 600; }
            tr.waiting td:nth-child(2) { color: var(--wait); }
            """;
}
