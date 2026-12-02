package com.qstory.backend.realtimeimage.service;

import com.qstory.backend.provider.higgsfield.util.HiggsfieldImageClient;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 생성 그림을 올리기 전에 줄인다. Higgsfield는 PNG를 주는데 2k면 3~5MB라 아이 기기가 받는 데 오래 걸린다.
 * 가로를 maxWidth 이하로 줄이고 JPEG(품질 0.85)로 바꾸면 수백 KB가 된다. 그림책 삽화라 투명한 곳이 없어 JPEG로 충분하다.
 * 읽지 못하는 형식이거나 바꿔도 작아지지 않으면 원본을 그대로 쓴다.
 */
final class ImageShrinker {

    private static final Logger log = LoggerFactory.getLogger(ImageShrinker.class);
    private static final float QUALITY = 0.85f;

    private ImageShrinker() {}

    static HiggsfieldImageClient.Image shrink(HiggsfieldImageClient.Image image, int maxWidth) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(image.bytes()));
            if (source == null) return image;
            int width = Math.min(source.getWidth(), maxWidth);
            int height = Math.max(1, Math.round(source.getHeight() * (width / (float) source.getWidth())));
            BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = target.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.drawImage(source, 0, 0, width, height, null);
            graphics.dispose();
            byte[] jpeg = encodeJpeg(target);
            if (jpeg.length == 0 || jpeg.length >= image.bytes().length) return image;
            log.info("realtime-image.shrunk from={}x{}/{}KB to={}x{}/{}KB", source.getWidth(), source.getHeight(),
                    image.bytes().length / 1024, width, height, jpeg.length / 1024);
            return new HiggsfieldImageClient.Image(jpeg, "image/jpeg", image.requestId());
        } catch (Exception error) {
            log.warn("realtime-image.shrink-failed cause={}", error.toString());
            return image;
        }
    }

    private static byte[] encodeJpeg(BufferedImage image) throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITY);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
