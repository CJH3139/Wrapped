package com.wrapped.server.pack;

import com.wrapped.server.config.CardKind;
import com.wrapped.server.render.PackStyle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class PackBuilder {
    public static final char SERVER_ICON = '';
    public static final char RAYS = '';

    private static final long FIXED_TIME = 1767225600000L;
    private static final int RAYS_SIZE = 64;
    private static final int RAYS_COUNT = 12;
    private static final int RAYS_COLOR = 0x47FFFAD2;

    private static final String MCMETA = "{\"pack\":{\"pack_format\":13,\"min_format\":13,\"max_format\":999,"
            + "\"supported_formats\":[13,999],\"description\":\"Wrapped server cards\"}}";

    private static final String EMPTY_ROW = "\u0000".repeat(16);

    private static final String[] ASCII_ROWS = {
            EMPTY_ROW,
            EMPTY_ROW,
            " !\"#$%&'()*+,-./",
            "0123456789:;<=>?",
            "@ABCDEFGHIJKLMNO",
            "PQRSTUVWXYZ[\\]^_",
            "`abcdefghijklmno",
            "pqrstuvwxyz{|}~\u0000",
            "ÇüéâäàåçêëèïîìÄÅ",
            "ÉæÆôöòûùÿÖÜø£Ø×ƒ",
            "áíóúñÑªº¿®¬½¼¡«»",
            EMPTY_ROW,
            EMPTY_ROW,
            EMPTY_ROW,
            EMPTY_ROW,
            EMPTY_ROW
    };

    private PackBuilder() {
    }

    public static Pack build(Optional<byte[]> serverIconPng) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
                put(zip, "pack.mcmeta", MCMETA.getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/wrapped/font/bg.json", bgJson(serverIconPng.isPresent()).getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/wrapped/font/big.json", bigJson().getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/wrapped/textures/font/rays.png", raysPng());
                if (serverIconPng.isPresent()) {
                    put(zip, "assets/wrapped/textures/font/server_icon.png", serverIconPng.get());
                }
            }
            byte[] zipBytes = bytes.toByteArray();
            byte[] sha1 = MessageDigest.getInstance("SHA-1").digest(zipBytes);
            return new Pack(zipBytes, HexFormat.of().formatHex(sha1), UUID.nameUUIDFromBytes(sha1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(FIXED_TIME);
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    private static String texture(CardKind kind) {
        return switch (kind) {
            case TITLE, SUMMARY -> "minecraft:block/obsidian.png";
            case TOTAL_HOURS -> "minecraft:block/moss_block.png";
            case CROWD -> "minecraft:block/oak_planks.png";
            case WHEN -> "minecraft:block/deepslate.png";
            case PODIUMS -> "minecraft:block/gold_block.png";
            case TOTALS -> "minecraft:block/diamond_ore.png";
            case LOYAL -> "minecraft:block/emerald_block.png";
        };
    }

    private static String bgJson(boolean withIcon) {
        StringBuilder sb = new StringBuilder("{\"providers\":[");
        for (CardKind kind : CardKind.values()) {
            sb.append(bitmap(texture(kind), 16, 8, String.valueOf(PackStyle.glyph(kind)))).append(',');
        }
        if (withIcon) {
            sb.append(bitmap("wrapped:font/server_icon.png", 16, 8, String.valueOf(SERVER_ICON))).append(',');
        }
        sb.append(bitmap("wrapped:font/rays.png", 16, 8, String.valueOf(RAYS)));
        return sb.append("]}").toString();
    }

    private static String bigJson() {
        return "{\"providers\":[" + bitmap("minecraft:font/ascii.png", 32, 28, ASCII_ROWS) + "]}";
    }

    private static String bitmap(String file, int height, int ascent, String... rows) {
        StringBuilder sb = new StringBuilder("{\"type\":\"bitmap\",\"file\":\"").append(file)
                .append("\",\"height\":").append(height)
                .append(",\"ascent\":").append(ascent)
                .append(",\"chars\":[");
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"');
            for (char c : rows[i].toCharArray()) {
                if (c == '"' || c == '\\') {
                    sb.append('\\').append(c);
                } else if (c < 0x20 || c > 0x7e) {
                    sb.append(String.format("\\u%04x", (int) c));
                } else {
                    sb.append(c);
                }
            }
            sb.append('"');
        }
        return sb.append("]}").toString();
    }

    private static byte[] raysPng() throws IOException {
        BufferedImage image = new BufferedImage(RAYS_SIZE, RAYS_SIZE, BufferedImage.TYPE_INT_ARGB);
        double centre = (RAYS_SIZE - 1) / 2.0;
        int baseAlpha = RAYS_COLOR >>> 24;
        int rgb = RAYS_COLOR & 0xFFFFFF;
        for (int y = 0; y < RAYS_SIZE; y++) {
            for (int x = 0; x < RAYS_SIZE; x++) {
                double dx = x - centre;
                double dy = y - centre;
                double dist = Math.sqrt(dx * dx + dy * dy) / centre;
                if (dist > 1.0) {
                    continue;
                }
                double sector = (Math.atan2(dy, dx) + Math.PI) / (2 * Math.PI) * RAYS_COUNT * 2;
                if (((int) Math.floor(sector)) % 2 != 0) {
                    continue;
                }
                int alpha = (int) Math.round(baseAlpha * (1.0 - dist));
                image.setRGB(x, y, (alpha << 24) | rgb);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
