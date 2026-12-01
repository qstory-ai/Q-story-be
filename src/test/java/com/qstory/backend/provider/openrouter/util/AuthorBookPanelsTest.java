package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class AuthorBookPanelsTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test void keepsOpeningPanelFirstAndChildTurnsInOrderUpToThree() throws Exception {
        var panels = OpenRouterClient.authorPanels(mapper.readTree("""
                [{"turn":-1,"text":" 원작 장면 "},{"turn":0,"text":"첫 생각"},{"turn":-1,"text":"두 번째 시작은 버림"},
                 {"turn":0,"text":"같은 번호는 버림"},{"turn":2,"text":"셋째 생각"},{"turn":3,"text":"넷째"},{"turn":4,"text":"다섯째"},
                 {"turn":9,"text":"없는 번호"},{"turn":1,"text":"   "}]
                """), 6);
        assertThat(panels).extracting(OpenRouterClient.AuthorPanel::turn).containsExactly(null, 0, 2, 3);
        assertThat(panels.get(0).text()).isEqualTo("원작 장면");
    }

    @Test void openingPanelMustComeFirstAndLongTextIsCut() throws Exception {
        var panels = OpenRouterClient.authorPanels(mapper.readTree(
                "[{\"turn\":0,\"text\":\"" + "가".repeat(400) + "\"},{\"turn\":-1,\"text\":\"늦은 시작\"}]"), 1);
        assertThat(panels).hasSize(1);
        assertThat(panels.get(0).turn()).isEqualTo(0);
        assertThat(panels.get(0).text()).hasSize(300);
    }
}
