package com.wrapped.server.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.wrapped.server.config.CardKind;
import com.wrapped.server.render.PackStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

class PackBuilderTest {
    private static final byte[] ICON_A = {1, 2, 3};
    private static final byte[] ICON_B = {4, 5, 6};

    private static Map<String, byte[]> entries(Pack pack) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(pack.zip()))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                out.put(e.getName(), in.readAllBytes());
            }
        }
        return out;
    }

    private static JsonObject json(Map<String, byte[]> entries, String name) {
        return JsonParser.parseString(new String(entries.get(name), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void zipHasMcmetaAndFonts() throws IOException {
        Map<String, byte[]> e = entries(PackBuilder.build(Optional.empty()));
        assertTrue(e.containsKey("pack.mcmeta"));
        assertTrue(e.containsKey("assets/wrapped/font/bg.json"));
        assertTrue(e.containsKey("assets/wrapped/font/big.json"));
        assertTrue(e.containsKey("assets/wrapped/textures/font/rays.png"));
        assertFalse(e.containsKey("assets/wrapped/textures/font/server_icon.png"));
    }

    @Test
    void mcmetaSpansVersions() throws IOException {
        JsonObject pack = json(entries(PackBuilder.build(Optional.empty())), "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(13, pack.get("pack_format").getAsInt());
        assertEquals(13, pack.get("min_format").getAsInt());
        assertEquals(999, pack.get("max_format").getAsInt());
        JsonArray supported = pack.getAsJsonArray("supported_formats");
        assertEquals(13, supported.get(0).getAsInt());
        assertEquals(999, supported.get(1).getAsInt());
        assertEquals("Wrapped server cards", pack.get("description").getAsString());
    }

    @Test
    void deterministic() {
        Pack a = PackBuilder.build(Optional.of(ICON_A));
        Pack b = PackBuilder.build(Optional.of(ICON_A));
        Pack c = PackBuilder.build(Optional.of(ICON_B));
        assertEquals(a.sha1Hex(), b.sha1Hex());
        assertArrayEquals(a.zip(), b.zip());
        assertEquals(a.id(), b.id());
        assertNotEquals(a.sha1Hex(), c.sha1Hex());
        assertNotEquals(a.sha1Hex(), PackBuilder.build(Optional.empty()).sha1Hex());
        assertEquals(40, a.sha1Hex().length());
    }

    @Test
    void iconIncludedWhenPresent() throws IOException {
        Map<String, byte[]> e = entries(PackBuilder.build(Optional.of(ICON_A)));
        assertArrayEquals(ICON_A, e.get("assets/wrapped/textures/font/server_icon.png"));
        String bg = new String(e.get("assets/wrapped/font/bg.json"), StandardCharsets.UTF_8);
        assertTrue(bg.contains("wrapped:font/server_icon.png"));
        assertTrue(bg.contains(String.valueOf((char) 92) + "ue100"));
    }

    @Test
    void bgGlyphsUseVanillaTextures() throws IOException {
        Map<String, byte[]> e = entries(PackBuilder.build(Optional.empty()));
        JsonArray providers = json(e, "assets/wrapped/font/bg.json").getAsJsonArray("providers");
        Map<String, String> fileByChar = new HashMap<>();
        for (var p : providers) {
            JsonObject o = p.getAsJsonObject();
            assertEquals("bitmap", o.get("type").getAsString());
            fileByChar.put(o.getAsJsonArray("chars").get(0).getAsString(), o.get("file").getAsString());
        }
        for (CardKind kind : CardKind.values()) {
            String file = fileByChar.get(String.valueOf(PackStyle.glyph(kind)));
            assertNotNull(file, kind.name());
            assertTrue(file.startsWith("minecraft:block/"), file);
        }
        assertEquals("wrapped:font/rays.png", fileByChar.get(String.valueOf(PackBuilder.RAYS)));
        assertFalse(fileByChar.containsKey(String.valueOf(PackBuilder.SERVER_ICON)));
        assertEquals(CardKind.values().length + 1, fileByChar.size());
        for (String name : e.keySet()) {
            assertFalse(name.contains("textures/block"), name);
        }
    }

    @Test
    void bigFontScalesAscii() throws IOException {
        JsonObject big = json(entries(PackBuilder.build(Optional.empty())), "assets/wrapped/font/big.json")
                .getAsJsonArray("providers").get(0).getAsJsonObject();
        assertEquals("minecraft:font/ascii.png", big.get("file").getAsString());
        assertEquals(32, big.get("height").getAsInt());
        assertEquals(28, big.get("ascent").getAsInt());
        JsonArray chars = big.getAsJsonArray("chars");
        assertEquals(16, chars.size());
        for (var row : chars) {
            assertEquals(16, row.getAsString().length());
        }
        assertTrue(chars.get(3).getAsString().startsWith("0123456789"));
    }
}
