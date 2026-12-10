package me.mrvoidx.onlyflags;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

final class FlagSkin {

    static final int RENDER_VERSION = 2;

    private static final int[][] FACES = {{8, 0}, {16, 0}, {0, 8}, {8, 8}, {16, 8}, {24, 8}};
    private static final int OVERLAY_OFFSET = 32;
    private static final int BINS = 4096;
    private static final double EMBLEM_SHARE = 0.4;

    private static final String[] UNKNOWN_ART = {
            "oooooooo",
            "o.####.o",
            "o#....#o",
            "o....#.o",
            "o...#..o",
            "o......o",
            "o...#..o",
            "oooooooo",
    };

    private FlagSkin() {
    }

    static byte[] forCountry(HttpClient http, String code) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("https://flagcdn.com/w320/" + code.toLowerCase(Locale.ROOT) + ".png"))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", OnlyFlags.USER_AGENT)
                .GET().build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() == 404) {
            throw new FileNotFoundException("flagcdn.com has no flag for " + code);
        }
        if (response.statusCode() != 200) {
            throw new IOException("flagcdn.com returned HTTP " + response.statusCode());
        }
        BufferedImage source;
        ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(response.body()));
        try {
            source = ImageIO.read(in);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
        if (source == null) {
            throw new IOException("flag image could not be decoded");
        }
        return fromImage(source);
    }

    static byte[] fromImage(BufferedImage source) throws IOException {
        return toSkin(tile(source));
    }

    static byte[] unknown() throws IOException {
        int[] tile = new int[64];
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                tile[y * 8 + x] = switch (UNKNOWN_ART[y].charAt(x)) {
                    case 'o' -> 0xFF5A5A5A;
                    case '#' -> 0xFF2E2E2E;
                    default -> 0xFFC8C8C8;
                };
            }
        }
        return toSkin(tile);
    }

    private static int bin(int argb) {
        return (((argb >> 20) & 0xF) << 8) | (((argb >> 12) & 0xF) << 4) | ((argb >> 4) & 0xF);
    }

    private static int[] tile(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();

        int[] overall = new int[BINS];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                overall[bin(src.getRGB(x, y))]++;
            }
        }
        int background = 0;
        for (int i = 1; i < BINS; i++) {
            if (overall[i] > overall[background]) {
                background = i;
            }
        }

        int[] count = new int[BINS];
        long[] red = new long[BINS];
        long[] green = new long[BINS];
        long[] blue = new long[BINS];
        int[] out = new int[64];

        for (int ty = 0; ty < 8; ty++) {
            int y0 = ty * h / 8;
            int y1 = Math.max(y0 + 1, (ty + 1) * h / 8);
            for (int tx = 0; tx < 8; tx++) {
                int x0 = tx * w / 8;
                int x1 = Math.max(x0 + 1, (tx + 1) * w / 8);
                Arrays.fill(count, 0);
                Arrays.fill(red, 0);
                Arrays.fill(green, 0);
                Arrays.fill(blue, 0);
                int pixels = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int argb = src.getRGB(x, y);
                        int b = bin(argb);
                        count[b]++;
                        red[b] += (argb >> 16) & 0xFF;
                        green[b] += (argb >> 8) & 0xFF;
                        blue[b] += argb & 0xFF;
                        pixels++;
                    }
                }
                int best = 0;
                for (int i = 1; i < BINS; i++) {
                    if (count[i] > count[best]) {
                        best = i;
                    }
                }
                if (best == background) {
                    int other = -1;
                    for (int i = 0; i < BINS; i++) {
                        if (i != background && count[i] > 0 && (other < 0 || count[i] > count[other])) {
                            other = i;
                        }
                    }
                    if (other >= 0 && count[other] >= EMBLEM_SHARE * pixels) {
                        best = other;
                    }
                }
                int n = count[best];
                out[ty * 8 + tx] = 0xFF000000
                        | ((int) (red[best] / n) << 16)
                        | ((int) (green[best] / n) << 8)
                        | (int) (blue[best] / n);
            }
        }
        return out;
    }

    private static byte[] toSkin(int[] tile) throws IOException {
        long r = 0, g = 0, b = 0;
        for (int argb : tile) {
            r += (argb >> 16) & 0xFF;
            g += (argb >> 8) & 0xFF;
            b += argb & 0xFF;
        }
        int average = 0xFF000000 | ((int) (r / 64) << 16) | ((int) (g / 64) << 8) | (int) (b / 64);

        BufferedImage skin = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 64; y++) {
            for (int x = 0; x < 64; x++) {
                skin.setRGB(x, y, average);
            }
        }
        for (int[] face : FACES) {
            for (int ty = 0; ty < 8; ty++) {
                for (int tx = 0; tx < 8; tx++) {
                    int color = tile[ty * 8 + tx];
                    skin.setRGB(face[0] + tx, face[1] + ty, color);
                    skin.setRGB(face[0] + OVERLAY_OFFSET + tx, face[1] + ty, color);
                }
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.write(skin);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
