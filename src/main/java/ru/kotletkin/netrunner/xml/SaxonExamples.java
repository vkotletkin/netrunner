package ru.kotletkin.netrunner.xml;

/**
 * Примеры Saxon-HE 13.1 (XSLT 3.0 / XPath 3.1). Код специально закомментирован — раскомментируй при необходимости.
 *
 * <pre>
 * Зависимость: net.sf.saxon:Saxon-HE:13.1
 * </pre>
 */
public final class SaxonExamples {

    private SaxonExamples() {
    }

    /*
    // --- Пример 1: XPath 3.1 по XML-строке ---
    public static String xpath31(String xml, String xpathExpr) throws Exception {
        net.sf.saxon.s9api.Processor processor = new net.sf.saxon.s9api.Processor(false);
        net.sf.saxon.s9api.DocumentBuilder builder = processor.newDocumentBuilder();
        net.sf.saxon.s9api.XdmNode doc = builder.build(
                new javax.xml.transform.stream.StreamSource(new java.io.StringReader(xml)));

        net.sf.saxon.s9api.XPathCompiler xpath = processor.newXPathCompiler();
        // XPath 3.1: maps, arrays, arrow operator и т.д.
        net.sf.saxon.s9api.XdmValue result = xpath.evaluate(xpathExpr, doc);
        return result.toString();
    }

    // Вызов:
    // String xml = "<orders><order id='1' total='10'/><order id='2' total='20'/></orders>";
    // String out = xpath31(xml, "sum(/orders/order/@total)"); // -> 30
    */

    /*
    // --- Пример 2: XSLT 3.0 трансформация ---
    public static String xslt30(String xml, String xslt) throws Exception {
        net.sf.saxon.s9api.Processor processor = new net.sf.saxon.s9api.Processor(false);
        net.sf.saxon.s9api.XsltCompiler compiler = processor.newXsltCompiler();
        net.sf.saxon.s9api.XsltExecutable exec = compiler.compile(
                new javax.xml.transform.stream.StreamSource(new java.io.StringReader(xslt)));

        net.sf.saxon.s9api.Xslt30Transformer transformer = exec.load30();
        java.io.StringWriter writer = new java.io.StringWriter();
        transformer.transform(
                new javax.xml.transform.stream.StreamSource(new java.io.StringReader(xml)),
                processor.newSerializer(writer));
        return writer.toString();
    }

    // Вызов:
    // String xml = "<root><item>hi</item></root>";
    // String xslt = """
    //     <xsl:stylesheet xmlns:xsl="http://www.w3.org/1999/XSL/Transform" version="3.0">
    //       <xsl:output method="text"/>
    //       <xsl:template match="/">
    //         <xsl:value-of select="upper-case(/root/item)"/>
    //       </xsl:template>
    //     </xsl:stylesheet>
    //     """;
    // String out = xslt30(xml, xslt); // -> HI
    */
}
