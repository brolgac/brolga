// Runs snakeyaml-engine over YAML documents this driver holds as strings. For each it parses the
// events, composes the node graph, loads Java objects, dumps them in several styles and loads each
// dump again. Malformed documents print the engine's error messages. A generated document of
// `args[0]` records (default 40) goes through the same round trip. The last line is a checksum of
// everything printed, and a summary of what was counted.

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.snakeyaml.engine.v2.api.ConstructNode;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.StreamDataWriter;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.api.lowlevel.Parse;
import org.snakeyaml.engine.v2.api.lowlevel.Present;
import org.snakeyaml.engine.v2.api.lowlevel.Serialize;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.common.SpecVersion;
import org.snakeyaml.engine.v2.env.EnvConfig;
import org.snakeyaml.engine.v2.events.Event;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.NodeTuple;
import org.snakeyaml.engine.v2.nodes.ScalarNode;
import org.snakeyaml.engine.v2.nodes.SequenceNode;
import org.snakeyaml.engine.v2.nodes.Tag;
import org.snakeyaml.engine.v2.schema.CoreSchema;
import org.snakeyaml.engine.v2.schema.FailsafeSchema;
import org.snakeyaml.engine.v2.schema.JsonSchema;
import org.snakeyaml.engine.v2.schema.Schema;

public final class YamlRoundTrip {
    private static final String SERVICE = String.join("\n",
            "# A service description with anchors, merge keys and both collection styles.",
            "%YAML 1.2",
            "---",
            "name: catalog",
            "version: 3",
            "defaults: &defaults",
            "  timeout: 2.5",
            "  retries: 3",
            "  verbose: false",
            "routes:",
            "  - path: /items",
            "    methods: [GET, HEAD]",
            "    <<: *defaults",
            "  - path: /items/{id}",
            "    methods: [GET, PUT, DELETE]",
            "    limits: {burst: 20, per_minute: 600}",
            "    <<: *defaults",
            "    retries: 0      # overrides the merged value",
            "  - {path: /health, methods: [GET], public: true}",
            "owners: &owners",
            "  - ops",
            "  - catalog-team",
            "backup_owners: *owners",
            "empty_map: {}",
            "empty_list: []",
            "nothing:",
            "tilde: ~",
            "...",
            "");

    private static final String SCALARS = String.join("\n",
            "plain: hello world",
            "multi plain: this plain scalar",
            "  continues on a second line",
            "single: 'it''s quoted: # not a comment'",
            "double: \"tab\\there, newline\\n, hex \\x41, e-acute \\u00e9, smile \\U0001F600\"",
            "unicode: caf\u00e9 \u4e16\u754c",
            "literal: |",
            "  line one",
            "    indented line",
            "  line three",
            "folded: >",
            "  folded text",
            "  joins lines",
            "",
            "  but keeps paragraphs",
            "keep: |+",
            "  trailing",
            "",
            "strip: |-",
            "  no newline",
            "ints: [0, -17, +42, 0o17, 0x1F, 12345678901, 123456789012345678901234567890]",
            "floats: [3.25, -.5, 1e3, 6.02E+23, .inf, -.Inf, .NaN, 0.1]",
            "bools: [true, False, TRUE, yes, no, on]",
            "nulls: [null, Null, ~, '']",
            "not numbers: [1_000, 0b101, 12:30, 1.2.3, 0x, +]",
            "? complex key",
            ": complex value",
            "\"quoted key\": 1",
            "");

    private static final String TAGGED = String.join("\n",
            "%TAG !e! tag:example.com,2026:",
            "---",
            "forced string: !!str 123",
            "forced float: !!float 7",
            "binary: !!binary |",
            "  SGVsbG8sIFlBTUwgd29ybGQhIEJ5dGVzOiAAAQL/",
            "set: !!set {red, green, blue}",
            "points: [!point 3;4, !point -1;0, !e!point 10;20]",
            "env: ${YAML_DRIVER_NAME:-fallback}",
            "env default: ${YAML_DRIVER_UNSET_VARIABLE:-fallback}",
            "");

    private static final String STREAM = String.join("\n",
            "--- first",
            "--- [second, 2]",
            "---",
            "third: {a: 1}",
            "...",
            "--- |",
            "  fourth",
            "");

    private static final String COMMENTED = String.join("\n",
            "# leading comment",
            "key: value  # inline comment",
            "# between keys",
            "list:",
            "  - one   # first",
            "  - two",
            "# trailing comment",
            "");

    private static final String[][] MALFORMED = {
        {"bad indentation", "a:\n  b: 1\n c: 2\n"},
        {"unclosed quote", "a: \"never closed\nb: 2\n"},
        {"duplicate key", "a: 1\nb: 2\na: 3\n"},
        {"undefined alias", "a: *missing\n"},
        {"tab indentation", "a:\n\tb: 1\n"},
        {"bad escape", "a: \"\\q\"\n"},
        {"unknown tag", "a: !nobody 1\n"},
        {"flow without end", "a: [1, 2\n"},
        {"version too new", "%YAML 2.0\n---\na: 1\n"},
        {"alias count", "a: &x [1]\nb: [*x, *x, *x, *x, *x]\n"},
    };

    private static long checksum = 0xcbf29ce484222325L;
    private static int lines;
    private static final Map<String, Integer> counts = new TreeMap<>();

    public static void main(String[] args) {
        int records = args.length > 0 ? Integer.parseInt(args[0]) : 40;

        roundTrip("service", SERVICE, coreSettings());
        roundTrip("scalars", SCALARS, coreSettings());
        roundTrip("tagged", TAGGED, taggedSettings());
        for (Map.Entry<String, Schema> schema : schemas().entrySet()) {
            loadScalars(schema.getKey(), schema.getValue());
        }
        stream();
        comments();
        lowLevelRoundTrip("service", SERVICE);
        lowLevelRoundTrip("scalars", SCALARS);
        for (String[] bad : MALFORMED) {
            malformed(bad[0], bad[1]);
        }
        generated(records);

        StringBuilder summary = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            summary.append(' ').append(e.getKey()).append('=').append(e.getValue());
        }
        System.out.println("summary:" + summary);
        System.out.println("lines " + lines + ", checksum " + Long.toHexString(checksum));
    }

    // -----------------------------------------------------------------------------------------
    // Output

    private static void out(String text) {
        System.out.println(text);
        lines++;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                lines++;
            }
            checksum = (checksum ^ c) * 0x100000001b3L;
        }
        checksum = (checksum ^ '\n') * 0x100000001b3L;
    }

    private static void count(String what, int n) {
        counts.merge(what, n, Integer::sum);
    }

    private static void section(String title) {
        out("== " + title);
    }

    // -----------------------------------------------------------------------------------------
    // Settings

    private static LoadSettings coreSettings() {
        return LoadSettings.builder().setLabel("driver").build();
    }

    private static LoadSettings taggedSettings() {
        Map<Tag, ConstructNode> constructors = new HashMap<>();
        ConstructNode point = node -> {
            String[] parts = ((ScalarNode) node).getValue().split(";");
            return new Point(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()));
        };
        constructors.put(new Tag("!point"), point);
        constructors.put(new Tag("tag:example.com,2026:point"), point);
        EnvConfig env = new EnvConfig() {
            @Override
            public Optional<String> getValueFor(String name, String separator, String value, String environment) {
                return name.equals("YAML_DRIVER_NAME") ? Optional.of("from-config") : Optional.empty();
            }
        };
        return LoadSettings.builder()
                .setTagConstructors(constructors)
                .setEnvConfig(Optional.of(env))
                .build();
    }

    private static Map<String, Schema> schemas() {
        Map<String, Schema> schemas = new LinkedHashMap<>();
        schemas.put("core", new CoreSchema());
        schemas.put("json", new JsonSchema());
        schemas.put("failsafe", new FailsafeSchema());
        return schemas;
    }

    private static Map<String, DumpSettings> dumpStyles() {
        Map<String, DumpSettings> styles = new LinkedHashMap<>();
        styles.put("block", DumpSettings.builder().build());
        styles.put("flow", DumpSettings.builder().setDefaultFlowStyle(FlowStyle.FLOW).build());
        styles.put("canonical", DumpSettings.builder().setCanonical(true).build());
        styles.put("narrow", DumpSettings.builder()
                .setExplicitStart(true).setExplicitEnd(true).setIndent(4).setIndicatorIndent(2)
                .setIndentWithIndicator(true).setWidth(24).setYamlDirective(Optional.of(new SpecVersion(1, 2)))
                .build());
        styles.put("double-quoted", DumpSettings.builder()
                .setDefaultScalarStyle(ScalarStyle.DOUBLE_QUOTED).setUseUnicodeEncoding(false).build());
        styles.put("literal", DumpSettings.builder().setDefaultScalarStyle(ScalarStyle.LITERAL).build());
        return styles;
    }

    // -----------------------------------------------------------------------------------------
    // Round trips

    private static void roundTrip(String name, String yaml, LoadSettings settings) {
        section(name + ": events");
        Map<Event.ID, Integer> events = new TreeMap<>();
        int shown = 0;
        for (Event event : new Parse(settings).parseString(yaml)) {
            events.merge(event.getEventId(), 1, Integer::sum);
            if (shown++ < 12) {
                out("  " + event);
            }
        }
        out("  counts " + events);
        count("events", shown);

        section(name + ": nodes");
        Node root = new Compose(settings).composeString(yaml).orElseThrow();
        NodeStats stats = new NodeStats();
        stats.visit(root, 1);
        out("  " + stats);

        section(name + ": objects");
        Object loaded = new Load(settings).loadFromString(yaml);
        StringBuilder shape = new StringBuilder();
        describe(loaded, shape, "  ");
        out(shape.toString().stripTrailing());

        for (Map.Entry<String, DumpSettings> style : dumpStyles().entrySet()) {
            if (name.equals("tagged")) {
                // Points and sets have no representer; the default one refuses them.
                break;
            }
            section(name + ": dump " + style.getKey());
            String dumped = new Dump(style.getValue()).dumpToString(loaded);
            out(dumped.stripTrailing());
            count("dumped chars", dumped.length());
            Object again = new Load(settings).loadFromString(dumped);
            out("  reloads equal: " + deepEquals(loaded, again));
        }
    }

    private static void loadScalars(String schemaName, Schema schema) {
        section("scalars with the " + schemaName + " schema");
        LoadSettings settings = LoadSettings.builder().setSchema(schema).build();
        @SuppressWarnings("unchecked")
        Map<Object, Object> map = (Map<Object, Object>) new Load(settings).loadFromString(SCALARS);
        for (String key : new String[] {"ints", "floats", "bools", "nulls", "not numbers"}) {
            StringBuilder line = new StringBuilder("  ").append(key).append(':');
            for (Object item : (List<?>) map.get(key)) {
                line.append(' ').append(typeName(item)).append('(').append(item).append(')');
            }
            out(line.toString());
        }
        String dumped = new Dump(DumpSettings.builder().setSchema(schema).build()).dumpToString(map);
        out("  dump length " + dumped.length() + ", reloads equal: "
                + deepEquals(map, new Load(settings).loadFromString(dumped)));
    }

    private static void stream() {
        section("stream of documents");
        LoadSettings settings = coreSettings();
        int index = 0;
        List<Object> documents = new ArrayList<>();
        for (Object document : new Load(settings).loadAllFromString(STREAM)) {
            out("  document " + index++ + ": " + typeName(document) + " " + document);
            documents.add(document);
        }
        count("documents", index);
        DumpSettings dumpSettings = DumpSettings.builder().setExplicitStart(true).build();
        String dumped = new Dump(dumpSettings).dumpAllToString(documents.iterator());
        out(dumped.stripTrailing());
        List<Object> again = new ArrayList<>();
        new Load(settings).loadAllFromString(dumped).forEach(again::add);
        out("  reloads equal: " + deepEquals(documents, again));
        int nodes = 0;
        for (Node node : new Compose(settings).composeAllFromString(STREAM)) {
            nodes++;
            out("  composed " + node.getNodeType() + " " + node.getTag());
        }
        count("documents", nodes);
    }

    private static void comments() {
        section("comments kept");
        LoadSettings settings = LoadSettings.builder().setParseComments(true).build();
        Node root = new Compose(settings).composeString(COMMENTED).orElseThrow();
        StringBuilderWriter writer = new StringBuilderWriter();
        new Dump(DumpSettings.builder().setDumpComments(true).build()).dumpNode(root, writer);
        out(writer.text().stripTrailing());
        int comments = 0;
        for (Event event : new Parse(settings).parseString(COMMENTED)) {
            if (event.getEventId() == Event.ID.Comment) {
                comments++;
            }
        }
        out("  comment events " + comments);
        count("comments", comments);
    }

    private static void lowLevelRoundTrip(String name, String yaml) {
        section(name + ": serialize and present");
        LoadSettings loadSettings = coreSettings();
        Node root = new Compose(loadSettings).composeString(yaml).orElseThrow();
        DumpSettings dumpSettings = DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build();
        List<Event> events = new Serialize(dumpSettings).serializeOne(root);
        String presented = new Present(dumpSettings).emitToString(events.iterator());
        out(presented.stripTrailing());
        Node again = new Compose(loadSettings).composeString(presented).orElseThrow();
        NodeStats before = new NodeStats();
        before.visit(root, 1);
        NodeStats after = new NodeStats();
        after.visit(again, 1);
        out("  events " + events.size() + ", same kinds and tags: " + before.shape().equals(after.shape()));
    }

    private static void malformed(String name, String yaml) {
        LoadSettings settings = LoadSettings.builder()
                .setLabel(name).setAllowDuplicateKeys(false).setMaxAliasesForCollections(3).build();
        try {
            Object loaded = new Load(settings).loadFromString(yaml);
            out("malformed " + name + ": loaded " + loaded);
        } catch (YamlEngineException e) {
            out("malformed " + name + ": " + e.getClass().getSimpleName());
            for (String line : String.valueOf(e.getMessage()).split("\n")) {
                out("  | " + line);
            }
            count("errors", 1);
        }
    }

    private static void generated(int records) {
        section("generated document of " + records + " records");
        Map<String, Object> root = new LinkedHashMap<>();
        List<Object> items = new ArrayList<>();
        for (int i = 0; i < records; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", i);
            item.put("name", "item-" + i + (i % 5 == 0 ? ": with colon" : ""));
            item.put("price", i * 0.75 - 3);
            item.put("big", 1L << (i % 63));
            item.put("active", i % 3 == 0);
            item.put("note", i % 4 == 0 ? null : "line one\nline two " + i);
            item.put("tags", Arrays.asList("t" + (i % 7), "x\ty\"" + i, i % 2 == 0 ? "yes" : "123"));
            Map<String, Object> nested = new LinkedHashMap<>();
            nested.put("depth", i % 6);
            nested.put("path", "/a/" + i + "/b");
            item.put("nested", nested);
            items.add(item);
        }
        root.put("count", records);
        root.put("items", items);

        LoadSettings settings = coreSettings();
        for (Map.Entry<String, DumpSettings> style : dumpStyles().entrySet()) {
            String text = new Dump(style.getValue()).dumpToString(root);
            Object again = new Load(settings).loadFromString(text);
            int events = 0;
            for (Event ignored : new Parse(settings).parseString(text)) {
                events++;
            }
            out("  " + style.getKey() + ": " + text.length() + " chars, " + events + " events, first line "
                    + text.substring(0, text.indexOf('\n')) + ", reloads equal: " + deepEquals(root, again));
            count("generated chars", text.length());
            count("events", events);
        }
    }

    // -----------------------------------------------------------------------------------------
    // Inspection

    private static String typeName(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof byte[]) {
            return "bytes";
        }
        if (value instanceof Map) {
            return "map";
        }
        if (value instanceof Set) {
            return "set";
        }
        if (value instanceof List) {
            return "list";
        }
        return value.getClass().getSimpleName();
    }

    private static void describe(Object value, StringBuilder text, String indent) {
        if (value instanceof Map) {
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                text.append(indent).append(e.getKey()).append(" (").append(typeName(e.getValue())).append(')');
                if (e.getValue() instanceof Map || e.getValue() instanceof List || e.getValue() instanceof Set) {
                    text.append('\n');
                    describe(e.getValue(), text, indent + "  ");
                } else {
                    text.append(" = ").append(scalarText(e.getValue())).append('\n');
                }
            }
        } else if (value instanceof Iterable) {
            int i = 0;
            for (Object item : (Iterable<?>) value) {
                text.append(indent).append('[').append(i++).append("] (").append(typeName(item)).append(')');
                if (item instanceof Map || item instanceof List || item instanceof Set) {
                    text.append('\n');
                    describe(item, text, indent + "  ");
                } else {
                    text.append(" = ").append(scalarText(item)).append('\n');
                }
            }
        } else {
            text.append(indent).append(scalarText(value)).append('\n');
        }
    }

    private static String scalarText(Object value) {
        if (value instanceof byte[]) {
            byte[] bytes = (byte[]) value;
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return bytes.length + " bytes " + hex;
        }
        if (value instanceof String) {
            StringBuilder quoted = new StringBuilder("\"");
            ((String) value).codePoints().forEach(c -> {
                if (c == '\n') {
                    quoted.append("\\n");
                } else if (c == '\t') {
                    quoted.append("\\t");
                } else if (c < 0x20 || c > 0x7e) {
                    quoted.append("\\u{").append(Integer.toHexString(c)).append('}');
                } else {
                    quoted.appendCodePoint(c);
                }
            });
            return quoted.append('"').toString();
        }
        return String.valueOf(value);
    }

    private static boolean deepEquals(Object a, Object b) {
        if (a instanceof byte[] && b instanceof byte[]) {
            return Arrays.equals((byte[]) a, (byte[]) b);
        }
        if (a instanceof Double && b instanceof Double) {
            return ((Double) a).equals(b);
        }
        if (isIntegral(a) && isIntegral(b)) {
            // The engine loads the smallest of Integer, Long and BigInteger that holds the value.
            return a.toString().equals(b.toString());
        }
        if (a instanceof Map && b instanceof Map) {
            Map<?, ?> x = (Map<?, ?>) a;
            Map<?, ?> y = (Map<?, ?>) b;
            if (x.size() != y.size()) {
                return false;
            }
            Iterator<? extends Map.Entry<?, ?>> xs = x.entrySet().iterator();
            Iterator<? extends Map.Entry<?, ?>> ys = y.entrySet().iterator();
            while (xs.hasNext()) {
                Map.Entry<?, ?> ex = xs.next();
                Map.Entry<?, ?> ey = ys.next();
                if (!deepEquals(ex.getKey(), ey.getKey()) || !deepEquals(ex.getValue(), ey.getValue())) {
                    return false;
                }
            }
            return true;
        }
        if (a instanceof List && b instanceof List) {
            List<?> x = (List<?>) a;
            List<?> y = (List<?>) b;
            if (x.size() != y.size()) {
                return false;
            }
            for (int i = 0; i < x.size(); i++) {
                if (!deepEquals(x.get(i), y.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return a == null ? b == null : a.equals(b);
    }

    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long || value instanceof BigInteger;
    }

    private static final class NodeStats {
        private final Map<String, Integer> kinds = new TreeMap<>();
        private final Map<String, Integer> tags = new TreeMap<>();
        private final Map<String, Integer> styles = new TreeMap<>();
        private int maxDepth;
        private int anchors;
        private int total;

        void visit(Node node, int depth) {
            total++;
            count("nodes", 1);
            maxDepth = Math.max(maxDepth, depth);
            kinds.merge(node.getNodeType().toString(), 1, Integer::sum);
            tags.merge(node.getTag().getValue(), 1, Integer::sum);
            if (node.getAnchor().isPresent()) {
                anchors++;
            }
            if (node instanceof ScalarNode) {
                styles.merge(((ScalarNode) node).getScalarStyle().name(), 1, Integer::sum);
            } else if (node instanceof SequenceNode) {
                for (Node child : ((SequenceNode) node).getValue()) {
                    visit(child, depth + 1);
                }
            } else if (node instanceof MappingNode) {
                for (NodeTuple tuple : ((MappingNode) node).getValue()) {
                    visit(tuple.getKeyNode(), depth + 1);
                    visit(tuple.getValueNode(), depth + 1);
                }
            }
        }

        String shape() {
            return total + " " + maxDepth + " " + anchors + " " + kinds + " " + tags;
        }

        @Override
        public String toString() {
            return total + " nodes, depth " + maxDepth + ", anchors " + anchors + ", kinds " + kinds
                    + ", tags " + tags + ", styles " + styles;
        }
    }

    private static final class StringBuilderWriter implements StreamDataWriter {
        private final StringBuilder text = new StringBuilder();

        @Override
        public void write(String str) {
            text.append(str);
        }

        @Override
        public void write(String str, int off, int len) {
            text.append(str, off, off + len);
        }

        String text() {
            return text.toString();
        }
    }

    private static final class Point {
        private final int x;
        private final int y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        @Override
        public String toString() {
            return "Point(" + x + ", " + y + ")";
        }
    }
}
