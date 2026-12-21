import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StreamTokenizer;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

public class StreamTokenizerCases {
    private static void run(String label, StreamTokenizer tokenizer) throws IOException {
        System.out.println(label);
        for (int i = 0; i < 30; i++) {
            int type = tokenizer.nextToken();
            System.out.println(type + ":" + tokenizer.sval + ":" + tokenizer.nval + ":" + tokenizer.lineno());
            if (type == StreamTokenizer.TT_EOF) break;
        }
    }

    public static void main(String[] args) throws Exception {
        StreamTokenizer descriptions = new StreamTokenizer(new StringReader("hello 12 \"quoted\" ;\r\n"));
        descriptions.eolIsSignificant(true);
        System.out.println("string before: " + descriptions.toString());
        for (int i = 0; i < 6; i++) {
            descriptions.nextToken();
            System.out.println("string token: " + descriptions.toString());
        }

        run("default", new StreamTokenizer(new StringReader("hi 42 .5 -. -1.5 1.2.3 /skip\r\n'abc\\n' \u0100 \u2603")));
        run("bytes", new StreamTokenizer(new ByteArrayInputStream("abc 12\r\n/skip\nend".getBytes(StandardCharsets.UTF_8))));

        StreamTokenizer changed = new StreamTokenizer(new StringReader("Aa|Bb # comment\r\n\"x\\141\\n\" 12 - ."));
        changed.resetSyntax();
        changed.wordChars('A', 'z');
        changed.whitespaceChars(' ', ' ');
        changed.commentChar('#');
        changed.quoteChar('"');
        changed.eolIsSignificant(true);
        changed.parseNumbers();
        changed.lowerCaseMode(true);
        run("changed", changed);

        StreamTokenizer pushed = new StreamTokenizer(new StringReader("a b"));
        pushed.pushBack();
        System.out.println("push " + pushed.nextToken());
        pushed.pushBack();
        System.out.println("push " + pushed.nextToken());
        run("rest", pushed);

        StreamTokenizer comments = new StreamTokenizer(new StringReader("a /* multi\r\n line */ b // single\nc"));
        comments.slashStarComments(true);
        comments.slashSlashComments(true);
        run("comments", comments);

        StreamTokenizer range = new StreamTokenizer(new StringReader("a 1 \u0100"));
        range.resetSyntax();
        range.wordChars(-100, 1000);
        range.ordinaryChars(10, 1);
        range.whitespaceChars(500, 1000);
        range.ordinaryChar(1000);
        run("range", range);

        for (int which = 0; which < 2; which++) {
            try {
                if (which == 0) new StreamTokenizer((Reader) null);
                else new StreamTokenizer((java.io.InputStream) null);
            } catch (NullPointerException e) {
                System.out.println("null " + which + ":" + e.getMessage());
            }
        }
    }
}
