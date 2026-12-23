package com.oddsouls.dasha;

import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import static org.junit.Assert.*;

public class BatteryFunctionTest {
    @Test public void metadataMatchesTheSingleStringFunction() throws Exception {
        Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/assets/dasha_functions.xml")).getDocumentElement();
        assertEquals(1, root.getElementsByTagName("appfunction").getLength());
        Element function = (Element) root.getElementsByTagName("appfunction").item(0);
        assertEquals(BatteryFunctionService.FUNCTION, function.getElementsByTagName("id").item(0).getTextContent());
        assertEquals(BatteryFunctionService.FUNCTION, function.getElementsByTagName("functionId").item(0).getTextContent());
        assertEquals(0, function.getElementsByTagName("parameters").getLength());
        assertEquals("8", function.getElementsByTagName("type").item(0).getTextContent());
    }
}
