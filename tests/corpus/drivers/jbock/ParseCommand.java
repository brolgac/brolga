// Parses fixed argument arrays with the generated jbock parser, prints the results, help text, and errors.

import java.util.List;
import net.jbock.ColorMode;
import net.jbock.contrib.StandardErrorHandler;
import net.jbock.util.Either;
import net.jbock.util.ParsingFailed;

public final class ParseCommand {
    private static void runCase(String label, List<String> args) {
        System.out.println("== " + label + " ==");
        Either<ParsingFailed, ToolCommand> result = ToolCommandParser.parse(args);
        if (result.getRight().isPresent()) {
            ToolCommand cmd = result.getRight().orElseThrow();
            System.out.println("verbose=" + cmd.verbose());
            System.out.println("output=" + cmd.output());
            System.out.println("count=" + (cmd.count().isPresent() ? cmd.count().getAsInt() : "none"));
            System.out.println("tags=" + cmd.tags());
            System.out.println("inputs=" + cmd.inputs());
        } else {
            ParsingFailed failure = result.getLeft().orElseThrow();
            System.out.println("error: " + failure.message());
        }
    }

    public static void main(String[] args) {
        runCase("short-and-space",
                List.of("-v", "-o", "out.txt", "--count", "3", "-t", "alpha", "--tag", "beta", "in1", "in2"));
        runCase("long-equals",
                List.of("--output=report.txt", "--count=7", "--tag=one", "--tag=two", "only"));
        runCase("missing-required",
                List.of("-v", "in1"));
        runCase("unknown-option",
                List.of("-o", "out.txt", "--bogus"));
        runCase("bad-int",
                List.of("-o", "out.txt", "--count=abc"));

        System.out.println("== help ==");
        StandardErrorHandler.builder()
                .withColorMode(ColorMode.NO_COLOR)
                .withOutputStream(System.out)
                .build()
                .printUsageDocumentation(ToolCommandParser.createModel());
    }
}
