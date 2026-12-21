import javax.xml.parsers.DocumentBuilderFactory;

/** Missing: XML (DOM, SAX and JAXP parsers). */
public class XmlParsers {
    public static void main(String[] args) {
        System.out.println(DocumentBuilderFactory.newInstance().isNamespaceAware());
    }
}
