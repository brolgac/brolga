// Parses fixed argument arrays with Apache Commons CLI string getters, prints results, help text, and errors.

import java.io.IOException;
import java.util.Arrays;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.MissingOptionException;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.apache.commons.cli.UnrecognizedOptionException;
import org.apache.commons.cli.help.HelpFormatter;
import org.apache.commons.cli.help.TextHelpAppendable;

public final class ParseOptions {
    private static Options buildOptions() {
        Options options = new Options();
        options.addOption(Option.builder("v")
                .longOpt("verbose")
                .desc("Enable verbose output")
                .get());
        options.addOption(Option.builder("o")
                .longOpt("output")
                .hasArg()
                .argName("FILE")
                .required()
                .desc("Output path")
                .get());
        options.addOption(Option.builder("n")
                .longOpt("count")
                .hasArg()
                .argName("NUM")
                .desc("Repeat count")
                .get());
        options.addOption(Option.builder("t")
                .longOpt("tag")
                .hasArg()
                .argName("TAG")
                .desc("Tag to attach (repeatable)")
                .get());
        return options;
    }

    private static void runCase(String label, Options options, CommandLineParser parser, String[] args) {
        System.out.println("== " + label + " ==");
        try {
            CommandLine cmd = parser.parse(options, args);
            System.out.println("verbose=" + cmd.hasOption("verbose"));
            System.out.println("output=" + cmd.getOptionValue("output"));
            String rawCount = cmd.getOptionValue("count");
            Integer count = rawCount == null ? null : Integer.parseInt(rawCount);
            System.out.println("count=" + count);
            String[] tags = cmd.getOptionValues("tag");
            System.out.println("tagCount=" + cmd.getOptionCount("tag"));
            System.out.println("tags=" + Arrays.toString(tags == null ? new String[0] : tags));
            System.out.println("args=" + cmd.getArgList());
        } catch (MissingOptionException e) {
            System.out.println("missing: " + e.getMessage());
        } catch (UnrecognizedOptionException e) {
            System.out.println("unknown: " + e.getMessage());
        } catch (NumberFormatException e) {
            System.out.println("bad-number: " + e.getMessage());
        } catch (ParseException e) {
            System.out.println("parse-error: " + e.getMessage());
        }
    }

    public static void main(String[] args) throws IOException {
        Options options = buildOptions();
        CommandLineParser parser = new DefaultParser();

        runCase("short-and-space", options, parser,
                new String[] { "-v", "-o", "out.txt", "--count", "3", "-t", "alpha", "--tag", "beta", "in1", "in2" });
        runCase("long-equals", options, parser,
                new String[] { "--output=report.txt", "--count=7", "--tag=one", "--tag=two", "only" });
        runCase("missing-required", options, parser,
                new String[] { "-v", "in1" });
        runCase("unknown-option", options, parser,
                new String[] { "-o", "out.txt", "--bogus" });
        runCase("bad-int", options, parser,
                new String[] { "-o", "out.txt", "--count=abc" });

        System.out.println("== help ==");
        StringBuilder help = new StringBuilder();
        HelpFormatter formatter = HelpFormatter.builder()
                .setHelpAppendable(new TextHelpAppendable(help))
                .setShowSince(false)
                .get();
        formatter.printHelp("tool", "Process inputs.", options, "End of help.", true);
        System.out.print(help);
    }
}
