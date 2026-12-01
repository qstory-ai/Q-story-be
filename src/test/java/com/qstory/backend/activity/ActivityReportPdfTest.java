package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class ActivityReportPdfTest {

    static ActivityWorkRecord work(String body) {
        ActivityWorkRecord work = new ActivityWorkRecord();
        work.setId(UUID.randomUUID());
        work.setCreatedAt(Instant.parse("2026-12-01T03:00:00Z"));
        work.setSessionId(UUID.randomUUID());
        work.setStoryId("hansel-gretel");
        work.setActivity("REPORTER");
        work.setTitle("과자집에서 만난 그레텔");
        work.setBody(body);
        work.setLayout(Map.of("articleLabel", "첫 기사", "caption", "숲속 특종", "guestName", "그레텔",
                "interviews", List.of(Map.of("question", "무섭지 않았어?", "answer", "조금 무서웠지만 오빠가 있었어")),
                "thought", "그레텔은 용감해 🦁", "editorComment", "질문이 아주 좋았어요"));
        return work;
    }

    @Test
    void rendersKoreanArticleAndDropsGlyphsTheFontLacks() throws Exception {
        String longBody = "그레텔은 숲속에서 길을 잃었어요. ".repeat(120) + "\n두 번째 문단이에요 😀";
        byte[] bytes = new ActivityReportPdf().render(work(longBody), "지우");
        assertThat(new String(bytes, 0, 5)).isEqualTo("%PDF-");
        try (var doc = Loader.loadPDF(bytes)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("과자집에서 만난 그레텔", "지우 기자", "무섭지 않았어?", "기자의 생각", "편집장 한마디");
        }
    }
}
