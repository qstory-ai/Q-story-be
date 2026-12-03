package com.qstory.backend.trial;

import com.qstory.backend.identity.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class TrialActivityAccess {
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final HttpServletRequest request;
    public TrialActivityAccess(org.springframework.jdbc.core.JdbcTemplate jdbc, HttpServletRequest request) { this.jdbc=jdbc; this.request=request; }
    public void check(UUID session, CurrentUser caller) { checkOwner(session, caller == null ? null : caller.userId()); }
    public void checkOwner(UUID session, UUID caller) {
        checkToken(session, caller, request.getHeader("x-qstory-trial-token"));
    }
    public void checkToken(UUID session, UUID caller, String token) {
        if (session == null) return;
        var trials = jdbc.query("select t.id,t.beta_session_id,t.story_id,t.user_id,t.token_hash,t.reading::text,t.reading_revision from trial_session t where t.id=? or t.id in (select trial_id from trial_activity where session_id=?)",
                (rs,n) -> new TrialSessionService.Trial(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getObject(4,UUID.class),rs.getString(5),rs.getString(6),rs.getLong(7)), session, session);
        for (var trial : trials) TrialSessionService.authorize(trial, token,
                caller == null ? null : new CurrentUser(caller, com.qstory.backend.identity.Role.PARENT, null));
    }
}
