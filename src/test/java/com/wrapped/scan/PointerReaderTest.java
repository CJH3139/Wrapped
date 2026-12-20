package com.wrapped.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PointerReaderTest {
    @Test
    void jsonKeepsOnlyMatchingPaths() throws IOException {
        String body = "{\"authenticationDatabase\":{\"x\":{\"gameDir\":\"leak\"}},\"clientToken\":\"secret\","
                + "\"profiles\":{\"a\":{\"gameDir\":\"D:/one\",\"name\":\"n\"},\"b\":{\"gameDir\":\"E:/two\",\"lastVersionId\":\"1.21\"}},"
                + "\"settings\":{\"gameDir\":\"nope\"}}";
        Map<String, List<String>> result = PointerReader.json(new StringReader(body), Set.of("profiles.*.gameDir"));
        assertEquals(Map.of("profiles.*.gameDir", List.of("D:/one", "E:/two")), result);
    }

    @Test
    void jsonIgnoresNonStringValuesAtMatchingPaths() throws IOException {
        String body = "{\"profiles\":{\"a\":{\"gameDir\":5},\"b\":{\"gameDir\":null},\"c\":{\"gameDir\":\"F:/x\"}}}";
        assertEquals(List.of("F:/x"), PointerReader.json(new StringReader(body), Set.of("profiles.*.gameDir")).get("profiles.*.gameDir"));
    }

    @Test
    void jsonStarMatchesArrayIndexes() throws IOException {
        String body = "{\"list\":[{\"p\":\"a\"},{\"p\":\"b\"}]}";
        assertEquals(List.of("a", "b"), PointerReader.json(new StringReader(body), Set.of("list.*.p")).get("list.*.p"));
    }

    @Test
    void jsonMalformedReturnsWhatWasReadSoFarOrEmptyWithoutThrowing() throws IOException {
        String body = "{\"profiles\":{\"a\":{\"gameDir\":\"D:/one\"},\"b\":{\"gameDir\":\"E:/tw";
        Map<String, List<String>> partial = PointerReader.json(new StringReader(body), Set.of("profiles.*.gameDir"));
        assertEquals(List.of("D:/one"), partial.get("profiles.*.gameDir"));
        assertTrue(PointerReader.json(new StringReader("not json at all"), Set.of("a")).isEmpty());
        assertTrue(PointerReader.json(new StringReader(""), Set.of("a")).isEmpty());
    }

    @Test
    void keyValueReadsFlatAndQtIni() throws IOException {
        String body = "[General]\nInstanceDir=D:/MC/instances\n# Other=1\n; Other=2\nProxyPass=secret\nIconTheme=x\n";
        Map<String, String> result = PointerReader.keyValue(new StringReader(body), Set.of("InstanceDir", "Other"));
        assertEquals(Map.of("InstanceDir", "D:/MC/instances"), result);
        assertFalse(result.containsValue("secret"));
    }

    @Test
    void keyValueKeepsLastOccurrenceAndStripsQuotes() throws IOException {
        String body = "InstanceDir=first\nInstanceDir = \"second\"\nOther==x\n";
        Map<String, String> result = PointerReader.keyValue(new StringReader(body), Set.of("InstanceDir", "Other"));
        assertEquals("second", result.get("InstanceDir"));
        assertEquals("=x", result.get("Other"));
    }

    @Test
    void keyValueDecodesQtEscapes() throws IOException {
        String body = "A=\"\\x4e2d\\\\x\\\"q\"\n";
        assertEquals("中\\x\"q", PointerReader.keyValue(new StringReader(body), Set.of("A")).get("A"));
    }

    private static Map<String, String> props(String body, String... keys) throws IOException {
        return PointerReader.properties(new StringReader(body), Set.of(keys));
    }

    @Test
    void propertiesSkipsCommentHeaderAndDiscardsOtherKeys() throws IOException {
        String body = "#Mon Dec 14 10:00:00 UTC 2026\n! another\n\nlogin.secret=hunter2\nminecraft.gamedir=D:/g\npass=hunter3\n";
        Map<String, String> result = props(body, "minecraft.gamedir");
        assertEquals(Map.of("minecraft.gamedir", "D:/g"), result);
        assertFalse(result.containsValue("hunter2"));
        assertFalse(result.containsValue("hunter3"));
    }

    @Test
    void propertiesAcceptsSeparatorsAndWhitespace() throws IOException {
        assertEquals("a", props("k=a", "k").get("k"));
        assertEquals("a", props("k:a", "k").get("k"));
        assertEquals("a", props("  k   =   a", "k").get("k"));
        assertEquals("a", props("k : a", "k").get("k"));
        assertEquals("a", props("k a", "k").get("k"));
        assertEquals("a b ", props("k=a b ", "k").get("k"));
        assertEquals("", props("k", "k").get("k"));
        assertEquals("=x", props("k==x", "k").get("k"));
    }

    @Test
    void propertiesDecodesEveryEscape() throws IOException {
        assertEquals("C:\\Users\\me\\game", props("k=C\\:\\\\Users\\\\me\\\\game", "k").get("k"));
        assertEquals("a=b:c#d!e", props("k=a\\=b\\:c\\#d\\!e", "k").get("k"));
        assertEquals("\t\n\r\f", props("k=\\t\\n\\r\\f", "k").get("k"));
        assertEquals("\u0416x", props("k=\\u0416x", "k").get("k"));
        assertEquals("a b", props("k=a\\ b", "k").get("k"));
    }

    @Test
    void propertiesEscapedKeyMatches() throws IOException {
        assertEquals("v", props("a\\:b=v", "a:b").get("a:b"));
        assertEquals("v", props("a\\ b=v", "a b").get("a b"));
    }

    @Test
    void propertiesJoinsContinuationLines() throws IOException {
        assertEquals("abc", props("k=a\\\n   b\\\n  c\nother=1", "k").get("k"));
        assertEquals("a\\", props("k=a\\\\\nother=1", "k").get("k"));
        assertEquals("a#b", props("k=a\\\n#b\n", "k").get("k"));
    }

    @Test
    void propertiesMalformedEscapesDoNotThrow() throws IOException {
        assertEquals("u12", props("k=\\u12", "k").get("k"));
        assertEquals("uZZZZ", props("k=\\uZZZZ", "k").get("k"));
        assertEquals("a", props("k=a\\", "k").get("k"));
        assertTrue(props("\0\0garbage\n=\n", "k").isEmpty());
        assertTrue(props("", "k").isEmpty());
    }

    @Test
    void propertiesLastOccurrenceWinsAndOversizeLineIsDropped() throws IOException {
        assertEquals("2", props("k=1\nk=2\n", "k").get("k"));
        assertEquals(Map.of("k", "ok"), props("k=" + "x".repeat(100_000) + "\nk=ok\n", "k"));
        assertTrue(props("k=" + "x".repeat(100_000) + "\n", "k").isEmpty());
    }

    @Test
    void lineReturnsFirstNonBlank() throws IOException {
        assertEquals(Optional.of("D:/Games"), PointerReader.line(new StringReader("\n   \n  D:/Games  \nnext\n")));
        assertEquals(Optional.empty(), PointerReader.line(new StringReader("\n \n")));
    }

    @Test
    void lineIsCappedAt4096() throws IOException {
        String body = "x".repeat(5000);
        assertEquals(4096, PointerReader.line(new StringReader(body)).orElseThrow().length());
    }
}
