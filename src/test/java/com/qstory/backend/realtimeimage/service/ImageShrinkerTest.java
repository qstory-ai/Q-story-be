package com.qstory.backend.realtimeimage.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.qstory.backend.provider.higgsfield.util.HiggsfieldImageClient;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** 생성 그림을 올리기 전에 가로 상한으로 줄이고 JPEG로 바꾸는지, 못 읽는 바이트는 그대로 두는지 고정한다. */
class ImageShrinkerTest {

    @Test
    void shrinksALargePngToAJpegWithinTheWidth() throws Exception {
        BufferedImage png = new BufferedImage(2048, 1152, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(1);
        for (int y = 0; y < png.getHeight(); y += 8)
            for (int x = 0; x < png.getWidth(); x += 8) {
                int rgb = new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256)).getRGB();
                for (int dy = 0; dy < 8; dy++) for (int dx = 0; dx < 8; dx++) png.setRGB(x + dx, y + dy, rgb);
            }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(png, "png", out);
        var original = new HiggsfieldImageClient.Image(out.toByteArray(), "image/png", "req-1");

        var shrunk = ImageShrinker.shrink(original, 1280);

        assertThat(shrunk.mimeType()).isEqualTo("image/jpeg");
        assertThat(shrunk.requestId()).isEqualTo("req-1");
        assertThat(shrunk.bytes().length).isLessThan(original.bytes().length);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(shrunk.bytes()));
        assertThat(decoded.getWidth()).isEqualTo(1280);
        assertThat(decoded.getHeight()).isEqualTo(720);
    }

    @Test
    void keepsBytesItCannotRead() {
        var original = new HiggsfieldImageClient.Image(new byte[] {1, 2, 3}, "image/webp", "req-2");
        assertThat(ImageShrinker.shrink(original, 1280)).isSameAs(original);
    }
}
