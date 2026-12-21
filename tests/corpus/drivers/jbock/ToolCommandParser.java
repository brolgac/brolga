// Generated from ToolCommand.java with jbock-compiler 6.3.1 (for jbock 6.3) inside a container:
// docker run --rm --network none --read-only --cap-drop ALL --security-opt no-new-privileges \
//   --pids-limit 256 --memory 2g --user 65534:65534 \
//   --tmpfs /tmp:rw,noexec,nosuid,nodev,size=64m \
//   -v <jars>:/jars:ro -v <src>:/src:ro -v <out>:/out:rw -v <jdk>:<jdk>:ro \
//   ubuntu@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd \
//   <jdk>/bin/javac -cp /jars/jbock-6.3.jar \
//   -processorpath /jars/jbock-compiler-6.3.1.jar:/jars/either-1.5.3.jar:/jars/javapoet-0.18.0.jar:/jars/auto-common-1.2.3.jar:/jars/jbock-6.3.jar \
//   -proc:only -s /out -d /tmp /src/ToolCommand.java

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import javax.annotation.processing.Generated;
import net.jbock.ColorMode;
import net.jbock.contrib.StandardConverters;
import net.jbock.contrib.StandardErrorHandler;
import net.jbock.model.CommandModel;
import net.jbock.model.ItemType;
import net.jbock.model.Multiplicity;
import net.jbock.model.Option;
import net.jbock.model.Parameter;
import net.jbock.parse.AbstractParser;
import net.jbock.parse.OptionState;
import net.jbock.parse.OptionStateModeFlag;
import net.jbock.parse.OptionStateNonRepeatable;
import net.jbock.parse.OptionStateRepeatable;
import net.jbock.parse.VarargsParameterParser;
import net.jbock.util.Either;
import net.jbock.util.ExConvert;
import net.jbock.util.ExFailure;
import net.jbock.util.ExMissingItem;
import net.jbock.util.ParsingFailed;

@Generated(
    value = "net.jbock.processor.JbockProcessor",
    comments = "https://github.com/jbock-java/jbock 6.3.1"
)
final class ToolCommandParser {
  private ToolCommandParser() {
  }

  static Either<ParsingFailed, ToolCommand> parse(List<String> tokens) {
    Map<String, Integer> optionNames = new HashMap<>(16);
    optionNames.put("-v", 0);
    optionNames.put("--verbose", 0);
    optionNames.put("-o", 1);
    optionNames.put("--output", 1);
    optionNames.put("-n", 2);
    optionNames.put("--count", 2);
    optionNames.put("-t", 3);
    optionNames.put("--tag", 3);
    OptionState[] optionStates = new OptionState[4];
    optionStates[0] = new OptionStateModeFlag();
    optionStates[1] = new OptionStateNonRepeatable();
    optionStates[2] = new OptionStateNonRepeatable();
    optionStates[3] = new OptionStateRepeatable();
    VarargsParameterParser parser = VarargsParameterParser.create(optionNames, optionStates, 0);
    try {
      parser.parse(tokens);
      return Either.right(createImpl(parser));
    } catch (ExFailure e) {
      return Either.left(e.toError(createModel()));
    }
  }

  static ToolCommand parseOrExit(String[] args) {
    if (args.length > 0 && "--help".equals(args[0])) {
      StandardErrorHandler.builder().withColorMode(ColorMode.NO_COLOR).build()
        .printUsageDocumentation(createModel());
      System.exit(0);
    }
    return parse(List.of(args)).orElseThrow(failure -> {
      StandardErrorHandler.builder().withColorMode(ColorMode.NO_COLOR).build()
        .printErrorMessage(failure);
      System.exit(1);
      return new RuntimeException();
    });
  }

  private static ToolCommand createImpl(AbstractParser parser) throws ExFailure {
    boolean verbose = !parser.option(0).isEmpty();
    String output = parser.option(1).stream().findAny().orElseThrow(() -> new ExMissingItem(ItemType.OPTION, 1));
    OptionalInt count = parser.option(2).stream()
        .map(StandardConverters::asInteger)
        .collect(Either.firstFailure())
        .orElseThrow(failure -> new ExConvert(failure, ItemType.OPTION, 2))
        .stream().findAny()
        .map(OptionalInt::of).orElse(OptionalInt.empty());
    List<String> tags = parser.option(3);
    List<String> inputs = parser.rest();
    return new ToolCommand_Impl(verbose, output, count, tags, inputs);
  }

  static CommandModel createModel() {
    return CommandModel.builder()
        .withColorMode(ColorMode.NO_COLOR)
        .addDescriptionLine("Process inputs.")
        .withProgramName("tool")
        .addOption(Option.nullaryBuilder()
          .withNames("-v", "--verbose")
          .addDescriptionLine("Enable verbose output")
          .build())
        .addOption(Option.unaryBuilder(Multiplicity.REQUIRED)
          .withParamLabel("FILE")
          .withNames("-o", "--output")
          .addDescriptionLine("Output path")
          .build())
        .addOption(Option.unaryBuilder(Multiplicity.OPTIONAL)
          .withParamLabel("NUM")
          .withNames("-n", "--count")
          .addDescriptionLine("Repeat count")
          .build())
        .addOption(Option.unaryBuilder(Multiplicity.REPEATABLE)
          .withParamLabel("TAG")
          .withNames("-t", "--tag")
          .addDescriptionLine("Tag to attach (repeatable)")
          .build())
        .addParameter(Parameter.builder(Multiplicity.REPEATABLE)
          .withParamLabel("INPUT")
          .addDescriptionLine("Positional inputs")
          .build())
        .build();
  }

  private record ToolCommand_Impl(boolean verbose, String output, OptionalInt count,
      List<String> tags, List<String> inputs) implements ToolCommand {
  }
}
