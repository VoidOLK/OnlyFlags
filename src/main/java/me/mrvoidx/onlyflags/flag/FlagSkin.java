package me.mrvoidx.onlyflags.flag;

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
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import me.mrvoidx.onlyflags.net.Http;

public final class FlagSkin {

    public static final int RENDER_VERSION = 1;

    private static final int FACE_X = 8;
    private static final int HAT_X = 40;
    private static final int FACE_Y = 8;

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

    public static byte[] forCountry(HttpClient http, String code) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create("https://flagcdn.com/w160/" + code.toLowerCase(Locale.ROOT) + ".png"))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", Http.USER_AGENT)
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

    public static byte[] fromImage(BufferedImage source) throws IOException {
        return toSkin(tile(source));
    }

    public static byte[] unknown() throws IOException {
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

    private static int[] tile(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] out = new int[64];
        for (int ty = 0; ty < 8; ty++) {
            int y0 = ty * h / 8;
            int y1 = Math.max(y0 + 1, (ty + 1) * h / 8);
            for (int tx = 0; tx < 8; tx++) {
                int x0 = tx * w / 8;
                int x1 = Math.max(x0 + 1, (tx + 1) * w / 8);
                long r = 0, g = 0, b = 0;
                int n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int argb = src.getRGB(x, y);
                        r += (argb >> 16) & 0xFF;
                        g += (argb >> 8) & 0xFF;
                        b += argb & 0xFF;
                        n++;
                    }
                }
                out[ty * 8 + tx] = 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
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
        for (int ty = 0; ty < 8; ty++) {
            for (int tx = 0; tx < 8; tx++) {
                skin.setRGB(FACE_X + tx, FACE_Y + ty, tile[ty * 8 + tx]);
                skin.setRGB(HAT_X + tx, FACE_Y + ty, tile[ty * 8 + tx]);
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
