// Calls getParsedOptionValue on a typed option; typed values reach Class.forName and Constructor.newInstance through TypeHandler's default table.

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;

public final class TypedOptions {
    private static void runCase(String label, Options options, CommandLineParser parser, String[] args) {
        System.out.println("== " + label + " ==");
        try {
            CommandLine cmd = parser.parse(options, args);
            Integer count = cmd.getParsedOptionValue("count");
            System.out.println("count=" + count);
        } catch (ParseException e) {
            System.out.println("parse-error: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        Options options = new Options();
        options.addOption(Option.builder("n")
                .longOpt("count")
                .hasArg()
                .argName("NUM")
                .type(Integer.class)
                .desc("Repeat count")
                .get());
        CommandLineParser parser = new DefaultParser();

        runCase("valid-int", options, parser, new String[] { "--count=7" });
        runCase("bad-int", options, parser, new String[] { "--count=abc" });
    }
}
