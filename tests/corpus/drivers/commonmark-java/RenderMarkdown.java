// Parses a fixed Markdown document and prints the HTML that commonmark renders for it. The
// document has no named entity references, because commonmark decodes those from a classpath
// resource that the corpus build does not include.

import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

public final class RenderMarkdown {
    private static final String DOCUMENT = String.join("\n",
            "# Corpus check",
            "",
            "This is *Sparta*, and this is **bold** with `code`.",
            "",
            "- one",
            "- two with a [link](https://example.org \"title\")",
            "  1. nested",
            "  2. list",
            "",
            "> A quote",
            "> spanning lines.",
            "",
            "```java",
            "int x = 1 < 2 ? 3 : 4;",
            "```",
            "",
            "Setext heading",
            "--------------",
            "",
            "Hard  ",
            "break, a backslash \\* escape, and <b>inline html</b>.",
            "",
            "***",
            "");

    public static void main(String[] args) {
        Parser parser = Parser.builder().build();
        Node document = parser.parse(DOCUMENT);
        HtmlRenderer renderer = HtmlRenderer.builder().build();
        System.out.print(renderer.render(document));
    }
}
