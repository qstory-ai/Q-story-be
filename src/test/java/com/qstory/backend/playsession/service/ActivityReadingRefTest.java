package com.qstory.backend.playsession.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.qstory.backend.common.util.ReadingSessionRef;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class ActivityReadingRefTest {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final PlaySessionService service=new PlaySessionService(jdbc);
    final UUID session=UUID.randomUUID(), user=UUID.randomUUID(), child=UUID.randomUUID();
    final CurrentUser caller=new CurrentUser(user,Role.PARENT,null);
    @Test void validAssociationBindsOwnerStoryAndLearner() {
        when(jdbc.queryForList(anyString(),eq(UUID.class),eq(session),eq(user),eq("SLEEP"),eq(child),isNull(),isNull())).thenReturn(List.of(session));
        assertThat(service.activityReadingRef(session,caller,"SLEEP",child,null,null)).isEqualTo(ReadingSessionRef.of(session));
        verify(jdbc).queryForList(contains("child_id is not distinct from cast(? as uuid)"),eq(UUID.class),eq(session),eq(user),eq("SLEEP"),eq(child),isNull(),isNull());
        assertThatThrownBy(()->service.activityReadingRef(session,caller,"SLEEP",UUID.randomUUID(),null,null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->service.activityReadingRef(session,caller,"HG",child,null,null)).isInstanceOf(RuntimeException.class);
    }
    @Test void anonymousAndLegacyRequestsCannotAttachUnverifiedReferences() {
        assertThat(service.activityReadingRef(session,null,"SLEEP",child,null,null)).isNull();
        assertThat(service.activityReadingRef(null,caller,"SLEEP",child,null,null)).isNull();
        verifyNoInteractions(jdbc);
    }
}
