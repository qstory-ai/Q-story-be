package com.qstory.backend.activity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.stereotype.Component;

/**
 * 꼬마 기자단 기사(activity_work 한 행)를 A4 PDF로 그린다. 글꼴은 resources/fonts의 나눔고딕(OFL)을 문서에 넣는다.
 * 쓰인 글자만 넣어서 파일이 작다. 글꼴에 없는 글자(이모지 등)는 빼고 그린다.
 */
@Component
public class ActivityReportPdf {
    private static final float MARGIN = 56;
    private static final float WIDTH = PDRectangle.A4.getWidth() - MARGIN * 2;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일").withZone(ZoneId.of("Asia/Seoul"));
    private static final float[] INK = {0.13f, 0.13f, 0.13f};
    private static final float[] SOFT = {0.42f, 0.42f, 0.42f};
    private static final float[] ACCENT = {0.0f, 0.55f, 0.65f};

    public byte[] render(ActivityWorkRecord work, String reporterName) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDFont regular = load(doc, "fonts/NanumGothic-Regular.ttf");
            PDFont bold = load(doc, "fonts/NanumGothic-Bold.ttf");
            Writer out = new Writer(doc, regular, bold);
            Map<String, Object> layout = work.getLayout() == null ? Map.of() : work.getLayout();

            String label = text(layout.get("articleLabel"));
            out.line(label.isBlank() ? "큐스토리 꼬마 기자단" : "큐스토리 꼬마 기자단  ·  " + label, false, 10, ACCENT);
            out.rule();
            out.paragraph(work.getTitle(), true, 22, INK, 8);
            String caption = text(layout.get("caption"));
            if (!caption.isBlank()) out.paragraph(caption, false, 12, SOFT, 6);
            String byline = (reporterName == null || reporterName.isBlank() ? "" : reporterName + " 기자  ·  ")
                    + DATE.format(work.getCreatedAt());
            out.paragraph(byline, false, 10, SOFT, 14);

            for (String part : work.getBody().split("\\n+")) {
                if (!part.isBlank()) out.paragraph(part.trim(), false, 12, INK, 8);
            }

            if (layout.get("interviews") instanceof List<?> interviews && !interviews.isEmpty()) {
                out.gap(10);
                String guest = text(layout.get("guestName"));
                out.paragraph(guest.isBlank() ? "인터뷰" : guest + " 인터뷰", true, 14, ACCENT, 8);
                for (Object item : interviews) {
                    if (!(item instanceof Map<?, ?> qa)) continue;
                    out.paragraph("Q. " + text(qa.get("question")), true, 12, INK, 4);
                    out.paragraph("A. " + text(qa.get("answer")), false, 12, INK, 10);
                }
            }
            section(out, "기자의 생각", text(layout.get("thought")));
            section(out, "편집장 한마디", text(layout.get("editorComment")));
            out.close();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            doc.save(bytes);
            return bytes.toByteArray();
        }
    }

    private static void section(Writer out, String heading, String value) throws IOException {
        if (value.isBlank()) return;
        out.gap(6);
        out.paragraph(heading, true, 14, ACCENT, 6);
        out.paragraph(value, false, 12, INK, 10);
    }

    private static PDFont load(PDDocument doc, String path) throws IOException {
        try (InputStream in = ActivityReportPdf.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IOException("font missing: " + path);
            return PDType0Font.load(doc, in, true);
        }
    }

    private static String text(Object value) { return value == null ? "" : value.toString().trim(); }

    /** 위에서 아래로 줄을 쌓고, 쪽이 차면 새 쪽을 연다. 띄어쓰기 단위로 자르고, 한 줄보다 긴 낱말은 글자 단위로 자른다. */
    private static final class Writer {
        private final PDDocument doc;
        private final PDFont regular;
        private final PDFont bold;
        private PDPageContentStream stream;
        private float y;

        Writer(PDDocument doc, PDFont regular, PDFont bold) throws IOException {
            this.doc = doc;
            this.regular = regular;
            this.bold = bold;
            newPage();
        }

        void paragraph(String value, boolean strong, float size, float[] color, float after) throws IOException {
            PDFont font = strong ? bold : regular;
            for (String row : wrap(clean(font, value == null ? "" : value), font, size)) line(row, strong, size, color);
            y -= after;
        }

        void line(String value, boolean strong, float size, float[] color) throws IOException {
            PDFont font = strong ? bold : regular;
            float height = size * 1.55f;
            if (y - height < MARGIN) newPage();
            y -= height;
            stream.beginText();
            stream.setFont(font, size);
            stream.setNonStrokingColor(color[0], color[1], color[2]);
            stream.newLineAtOffset(MARGIN, y);
            stream.showText(clean(font, value));
            stream.endText();
        }

        void rule() throws IOException {
            stream.setStrokingColor(ACCENT[0], ACCENT[1], ACCENT[2]);
            stream.setLineWidth(1.2f);
            stream.moveTo(MARGIN, y - 6);
            stream.lineTo(MARGIN + WIDTH, y - 6);
            stream.stroke();
            y -= 18;
        }

        void gap(float space) { y -= space; }

        void close() throws IOException { stream.close(); }

        private void newPage() throws IOException {
            if (stream != null) stream.close();
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        private static List<String> wrap(String value, PDFont font, float size) throws IOException {
            List<String> rows = new ArrayList<>();
            StringBuilder row = new StringBuilder();
            for (String word : value.split(" ")) {
                String next = row.isEmpty() ? word : row + " " + word;
                if (width(font, size, next) <= WIDTH) {
                    row.setLength(0);
                    row.append(next);
                    continue;
                }
                if (!row.isEmpty()) {
                    rows.add(row.toString());
                    row.setLength(0);
                }
                for (int i = 0; i < word.length(); ) {
                    int cp = word.codePointAt(i);
                    String piece = new String(Character.toChars(cp));
                    if (!row.isEmpty() && width(font, size, row + piece) > WIDTH) {
                        rows.add(row.toString());
                        row.setLength(0);
                    }
                    row.append(piece);
                    i += Character.charCount(cp);
                }
            }
            if (!row.isEmpty()) rows.add(row.toString());
            return rows;
        }

        private static float width(PDFont font, float size, String value) throws IOException {
            return font.getStringWidth(value) / 1000 * size;
        }

        /** 줄바꿈과 탭은 띄어쓰기로 바꾸고, 글꼴에 없는 글자는 뺀다. */
        static String clean(PDFont font, String value) {
            StringBuilder out = new StringBuilder();
            value.replaceAll("[\\r\\n\\t]+", " ").codePoints().forEach(cp -> {
                String piece = new String(Character.toChars(cp));
                try {
                    font.encode(piece);
                    out.append(piece);
                } catch (Exception ignored) {
                    // 글꼴에 없는 글자(이모지 등)
                }
            });
            return out.toString();
        }
    }
}
