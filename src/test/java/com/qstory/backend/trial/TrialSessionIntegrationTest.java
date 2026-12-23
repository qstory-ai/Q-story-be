package com.qstory.backend.trial;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.story.service.StoryRegistryService;
import com.qstory.backend.storyreport.service.StoryCompletionService;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs against disposable PostgreSQL only; all per-test writes roll back. */
@EnabledIfEnvironmentVariable(named="QSTORY_TRIAL_TEST_DB_URL", matches=".+")
class TrialSessionIntegrationTest {
    static DriverManagerDataSource db;
    static String schema;
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    ObjectMapper json = new ObjectMapper();
    TrialSessionService service;
    PlaySessionService plays;
    StoryCompletionService completions;
    MockHttpServletRequest request;
    final UUID id = UUID.randomUUID(), beta = UUID.randomUUID(), owner = UUID.randomUUID();
    final String token = "c".repeat(64);
    CurrentUser parent() { return new CurrentUser(owner, Role.PARENT, null); }

    @BeforeAll static void schema() throws Exception {
        schema = "trial_test_" + UUID.randomUUID().toString().replace("-", "");
        String url = System.getenv("QSTORY_TRIAL_TEST_DB_URL");
        var admin = new DriverManagerDataSource(url);
        new JdbcTemplate(admin).execute("create schema " + schema);
        db = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema);
        try (Connection connection = db.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new org.springframework.core.io.ClassPathResource("trial-base-schema.sql"));
            String migration = new String(Objects.requireNonNull(TrialSessionIntegrationTest.class.getResourceAsStream("/db/schema/134-trial-records.sql")).readAllBytes(), StandardCharsets.UTF_8);
            // JDBC executes this migration as one script so PL/pgSQL semicolons stay inside the function.
            try (var statement = connection.createStatement()) { statement.execute(migration.replace("public.",schema + ".")); }
            String guardianCode = new String(Objects.requireNonNull(TrialSessionIntegrationTest.class.getResourceAsStream("/db/schema/140-trial-guardian-code.sql")).readAllBytes(), StandardCharsets.UTF_8);
            try (var statement = connection.createStatement()) { statement.execute(guardianCode.replace("public.",schema + ".")); }
        }
    }
    @AfterAll static void cleanup() { if (db != null) new JdbcTemplate(db).execute("drop schema " + schema + " cascade"); }
    @BeforeEach void setup() {
        jdbc = new JdbcTemplate(db); tx = new TransactionTemplate(new DataSourceTransactionManager(db));
        plays = new PlaySessionService(jdbc); request = new MockHttpServletRequest();
        ReflectionTestUtils.setField(plays,"trialAccess",new TrialActivityAccess(jdbc,request));
        completions = mock(StoryCompletionService.class);
        service = new TrialSessionService(jdbc,json,plays,mock(StoryRegistryService.class),completions);
    }
    void rollback(Runnable body) { tx.executeWithoutResult(status -> { try { body.run(); } finally { status.setRollbackOnly(); } }); }
    UUID activity(String name) { return jdbc.queryForObject("select session_id from trial_activity where trial_id=? and activity=?",UUID.class,id,name); }
    int count(String table) { return jdbc.queryForObject("select count(*) from " + table,Integer.class); }
    void open() { service.open(id,token,beta,"SLEEP",null); }
    void user() { jdbc.update("insert into app_user(id) values (?)",owner); }

    @Test void createsOneReadingAndFourStableActivitiesAcrossRetries() { rollback(() -> {
        open(); UUID pre = activity("PRE_READING"); open();
        assertThat(activity("PRE_READING")).isEqualTo(pre);
        assertThat(count("trial_session")).isEqualTo(1); assertThat(count("activity_session")).isEqualTo(4);
        assertThat(jdbc.queryForObject("select status from activity_session where id=?",String.class,pre)).isEqualTo("NOT_STARTED");
        assertThatThrownBy(() -> service.open(id,"d".repeat(64),beta,"SLEEP",null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.open(id,token,beta,"HG",null)).isInstanceOf(ApiException.class);
    }); }
    @Test void savesEachActivityAndIgnoresStaleRetries() { rollback(() -> {
        open();
        for (String name : TrialSessionService.ACTIVITIES) {
            var finished = json.createObjectNode().put("completed",true); finished.putObject("result").put("answer",name);
            service.checkpoint(id,token,name,20,finished,null);
            service.checkpoint(id,token,name,19,json.createObjectNode().put("completed",false),null);
            assertThat(jdbc.queryForObject("select status from activity_session where id=?",String.class,activity(name))).isEqualTo("FINISHED");
        }
        assertThat((List<?>)service.open(id,token,beta,"SLEEP",null).get("results")).hasSize(4);
    }); }
    @Test void recoversReadingTurnsWithoutDuplicatesAndRejectsBetaOnlyAccess() { rollback(() -> {
        open();
        var snapshot = json.createObjectNode(); snapshot.putObject("state").put("status","complete");
        snapshot.putArray("turns").addObject().put("seq",1).put("role","CHILD").put("sceneId","SLEEP-F01").put("text","hello");
        service.checkpoint(id,token,"READING",10,snapshot,null); service.checkpoint(id,token,"READING",11,snapshot,null);
        assertThat(count("play_turn")).isEqualTo(1);
        assertThat(service.open(id,token,beta,"SLEEP",null).get("readingRevision")).isEqualTo(11L);
        var body=json.createObjectNode().put("storyId","SLEEP").put("betaSessionId",beta.toString()); body.putArray("turns");
        assertThatThrownBy(() -> plays.appendTurns(null,id,body)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> plays.linkForCompletion(id,owner,beta)).isInstanceOf(ApiException.class);
        request.addHeader("x-qstory-trial-token",token);
        assertThatCode(() -> plays.appendTurns(null,id,body)).doesNotThrowAnyException();
    }); }
    @Test void recoveredAttemptArtStaysWithItsReadingAndNewOwner() { rollback(() -> {
        open(); user(); UUID image=UUID.randomUUID();
        var snapshot=json.createObjectNode();
        snapshot.putArray("turns").addObject().put("seq",1).put("role","CHILD")
                .put("sceneId","SLEEP-F01").put("text","hello").put("resultVisualId","realtime:"+image);
        service.checkpoint(id,token,"READING",1,snapshot,null);
        jdbc.update("insert into realtime_image(id,session_id,story_id,kind,status,image_url) values (?,?,'SLEEP','ATTEMPT','READY','https://example.test/art.png')",image,id);
        assertThat(plays.listAnonymousTurns(id).getFirst()).containsEntry("resultImageUrl","https://example.test/art.png");
        jdbc.update("update realtime_image set session_id=? where id=?",UUID.randomUUID(),image);
        assertThat(plays.listAnonymousTurns(id).getFirst()).doesNotContainKey("resultImageUrl");
        jdbc.update("update realtime_image set session_id=?, kind='ACTIVITY' where id=?",id,image);
        assertThat(plays.listAnonymousTurns(id).getFirst()).doesNotContainKey("resultImageUrl");
        jdbc.update("update realtime_image set kind='ATTEMPT', status='FAILED' where id=?",image);
        assertThat(plays.listAnonymousTurns(id).getFirst()).doesNotContainKey("resultImageUrl");
        jdbc.update("update realtime_image set status='READY' where id=?",image);
        service.claim(id,token,null,parent());
        assertThat(plays.listAnonymousTurns(id)).isEmpty();
        assertThat(plays.listTurns(id,owner).getFirst()).containsEntry("resultImageUrl","https://example.test/art.png");
        assertThat(plays.listTurns(id,UUID.randomUUID())).isEmpty();
    }); }
    @Test void claimsAllRecordsOnceAndRestrictsReportsToOwner() { rollback(() -> {
        open(); user(); UUID robot=activity("ROBOT");
        jdbc.update("insert into conversation_record(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        jdbc.update("insert into activity_work(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        jdbc.update("insert into credential_issue(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        var snapshot=json.createObjectNode().put("completed",true); snapshot.putObject("result").put("answer","robot");
        service.checkpoint(id,token,"ROBOT",1,snapshot,null);
        var reading=json.createObjectNode().put("elapsedSeconds",30); reading.putObject("state").put("status","complete");
        service.checkpoint(id,token,"READING",1,reading,null);
        service.claim(id,token,null,parent()); service.claim(id,token,null,parent());
        for (String table : List.of("play_session","activity_session","conversation_record","activity_work","credential_issue"))
            assertThat(jdbc.queryForList("select distinct user_id from " + table,UUID.class)).containsExactly(owner);
        verify(completions,times(2)).record(eq(parent()),argThat(value -> id.equals(value.companionConversationId()) && value.durationSeconds()==30 && "COMPLETED".equals(value.endStatus())));
        UUID completion=UUID.randomUUID(); jdbc.update("insert into story_completion(id,user_id,session_id) values (?,?,?)",completion,owner,id);
        assertThat(service.forCompletion(completion,parent())).hasSize(1);
        var stranger=new CurrentUser(UUID.randomUUID(),Role.PARENT,null);
        assertThat(service.forCompletion(completion,stranger)).isEmpty();
        assertThatThrownBy(() -> service.claim(id,token,null,stranger)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.open(id,token,beta,"SLEEP",null)).isInstanceOf(ApiException.class);
    }); }
    @Test void claimSavesTheReadingAsTheChosenChildsRecord() { rollback(() -> {
        open(); user(); UUID child=UUID.randomUUID();
        jdbc.update("insert into parent_child(id,parent_id,name) values (?,?,?)",child,owner,"민서");
        var reading=json.createObjectNode().put("elapsedSeconds",12); reading.putObject("state").put("status","complete");
        service.checkpoint(id,token,"READING",1,reading,null);
        service.claim(id,token,child,parent());
        verify(completions).record(eq(parent()),argThat(value -> child.equals(value.childId()) && id.equals(value.companionConversationId())));
    }); }
    @Test void claimMovesTrialActivitiesAndCredentialsToTheChildOnce() { rollback(() -> {
        open(); user(); UUID child=UUID.randomUUID(); UUID pre=activity("PRE_READING"), robot=activity("ROBOT");
        jdbc.update("insert into parent_child(id,parent_id,name) values (?,?,?)",child,owner,"김민서");
        var credentials=mock(com.qstory.backend.activity.CredentialService.class);
        when(credentials.issue(any())).thenAnswer(call -> {
            com.qstory.backend.activity.CredentialService.Issue issue=call.getArgument(0);
            jdbc.update("insert into credential_issue(id,session_id,user_id,child_id,job,kind) values (?,?,?,?,?,?)",UUID.randomUUID(),
                    issue.attribution().sessionId(),issue.attribution().userId(),issue.attribution().childId(),issue.job(),issue.kind());
            return Map.of();
        });
        ReflectionTestUtils.setField(service,"credentials",credentials);
        ReflectionTestUtils.setField(service,"activityTalk",new com.qstory.backend.reportanalysis.service.ActivityTalkReader(jdbc));
        UUID work=UUID.randomUUID(), record=UUID.randomUUID(), other=UUID.randomUUID();
        jdbc.update("insert into activity_work(id,session_id,activity,title,layout) values (?,?,'ROBOT','날개 로봇','{}'::jsonb)",work,robot);
        jdbc.update("insert into conversation_record(id,session_id) values (?,?)",record,pre);
        jdbc.update("insert into conversation_record(id,session_id) values (?,?)",other,UUID.randomUUID());
        jdbc.update("insert into activity_turn(session_id,seq,question_text,child_text,reply_text,input_mode) values (?,1,'잠은 왜 잘까?','꿈 꾸려고','좋아','VOICE')",pre);
        for (String name : List.of("PRE_READING","ROBOT")) {
            var done=json.createObjectNode().put("completed",true); done.putObject("result").put("version",2).put("answer",name);
            service.checkpoint(id,token,name,1,done,null);
        }
        var reading=json.createObjectNode().put("elapsedSeconds",30); reading.putObject("state").put("status","complete");
        service.checkpoint(id,token,"READING",1,reading,null);
        assertThat((List<?>)service.open(id,token,beta,"SLEEP",null).get("activityTurns")).hasSize(3);

        service.claim(id,token,child,parent()); service.claim(id,token,child,parent());

        assertThat(jdbc.queryForObject("select child_id from activity_work where id=?",UUID.class,work)).isEqualTo(child);
        assertThat(jdbc.queryForObject("select child_id from conversation_record where id=?",UUID.class,record)).isEqualTo(child);
        assertThat(jdbc.queryForObject("select child_id from conversation_record where id=?",UUID.class,other)).isNull();
        assertThat(jdbc.queryForList("select distinct child_id from activity_session",UUID.class)).containsExactly(child);
        var saved=jdbc.queryForList("select activity_type,payload->>'readingSessionId' ref,payload->>'answer' answer from child_story_activity where child_id=? order by activity_type",child);
        assertThat(saved).hasSize(2);
        assertThat(saved).extracting(row -> row.get("activity_type")).containsExactly("PRE_READING","ROBOT");
        assertThat(saved).allSatisfy(row -> assertThat(row.get("ref")).isEqualTo(id.toString()));
        assertThat(jdbc.queryForList("select job from credential_issue where child_id=? and user_id=?",String.class,child,owner)).containsExactly("ROBOT");
        verify(credentials,times(1)).issue(argThat(issue -> "김민서 박사".equals(issue.vars().get("owner")) && work.equals(issue.workId())
                && "날개 로봇".equals(issue.vars().get("workTitle")) && "첫".equals(issue.vars().get("ordinal")) && child.equals(issue.attribution().childId())));
        var view=service.open(id,token,beta,"SLEEP",parent());
        assertThat(view).containsEntry("activityChildLineCount",1);
        assertThat(((List<Map<String,Object>>)view.get("activityTurns"))).anySatisfy(turn -> assertThat(turn).containsEntry("text","꿈 꾸려고"));
        // 남의 아이(이 부모의 아이가 아닌 id)로는 가져갈 수 없다.
        assertThatThrownBy(() -> service.claim(id,token,UUID.randomUUID(),parent())).isInstanceOf(ApiException.class);
    }); }
    @Test void memberReportReadsTheActivityTalkOfTheSameReadingOnly() { rollback(() -> {
        user(); UUID child=UUID.randomUUID(), reading=UUID.randomUUID(), robot=UUID.randomUUID(), pre=UUID.randomUUID(), old=UUID.randomUUID(), strangerRobot=UUID.randomUUID();
        var done=java.time.Instant.parse("2026-12-23T10:00:00Z");
        String insert="insert into activity_session(id,story_id,activity,user_id,child_id,status,started_at) values (?,'SLEEP',?,?,?,'FINISHED',?)";
        jdbc.update(insert,robot,"ROBOT",owner,child,java.sql.Timestamp.from(done.plusSeconds(60)));
        jdbc.update(insert,pre,"PRE_READING",owner,child,java.sql.Timestamp.from(done.minusSeconds(900)));
        jdbc.update(insert,old,"PRE_READING",owner,child,java.sql.Timestamp.from(done.minusSeconds(3*86400)));
        jdbc.update(insert,strangerRobot,"ROBOT",UUID.randomUUID(),null,java.sql.Timestamp.from(done.plusSeconds(60)));
        String ref=com.qstory.backend.common.util.ReadingSessionRef.of(reading);
        jdbc.update("insert into activity_work(id,session_id,user_id,activity,title,layout) values (?,?,?,'ROBOT','t',jsonb_build_object('readingSessionRef',?::text))",UUID.randomUUID(),robot,owner,ref);
        jdbc.update("insert into activity_work(id,session_id,user_id,activity,title,layout) values (?,?,?,'ROBOT','t',jsonb_build_object('readingSessionRef',?::text))",UUID.randomUUID(),strangerRobot,UUID.randomUUID(),ref);
        for (UUID session : List.of(robot,pre,old,strangerRobot))
            jdbc.update("insert into activity_turn(session_id,seq,child_text) values (?,1,?)",session,"말 "+session);
        var turns=new com.qstory.backend.reportanalysis.service.ActivityTalkReader(jdbc).forCompletion(reading,owner,"SLEEP",child,done,600);
        assertThat(turns).extracting(turn -> turn.get("text")).containsExactly("말 "+pre,"말 "+robot);
    }); }
    @Test void linksApplicationWithoutRequiringLoginOrCompletedReading() { rollback(() -> {
        open(); user(); UUID application=UUID.randomUUID();
        jdbc.update("insert into launch_notification_requests(id) values (?)",application);
        service.linkRegistration(application,id,token);
        assertThat(jdbc.queryForObject("select trial_id from launch_notification_requests where id=?",UUID.class,application)).isEqualTo(id);
        service.claim(id,token,null,parent()); verifyNoInteractions(completions);
    }); }
    @Test void linksSurveyOnlyWithTheTrialTokenAndNeverThrows() { rollback(() -> {
        open(); user(); UUID survey=UUID.randomUUID();
        jdbc.update("insert into completion_surveys(id) values (?)",survey);
        assertThat(service.linkSurvey(survey,id,"d".repeat(64))).isFalse();
        assertThat(service.linkSurvey(survey,UUID.randomUUID(),token)).isFalse();
        assertThat(service.linkSurvey(survey,id,"short")).isFalse();
        assertThat(service.linkSurvey(survey,id,null)).isFalse();
        assertThat(jdbc.queryForObject("select trial_id from completion_surveys where id=?",UUID.class,survey)).isNull();
        service.claim(id,token,null,parent());
        assertThat(service.linkSurvey(survey,id,token)).isTrue();
        assertThat(jdbc.queryForObject("select trial_id from completion_surveys where id=?",UUID.class,survey)).isEqualTo(id);
    }); }
    @Test void retentionRemovesActivityRecordsBeforeTheirCapabilityMapping() { rollback(() -> {
        open(); UUID robot=activity("ROBOT"); UUID application=UUID.randomUUID();
        jdbc.update("insert into launch_notification_requests(id,trial_id) values (?,?)",application,id);
        jdbc.update("insert into conversation_record(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        jdbc.update("insert into activity_work(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        jdbc.update("insert into credential_issue(id,session_id) values (?,?)",UUID.randomUUID(),robot);
        jdbc.update("delete from play_session where id=?",id);
        for (String table : List.of("trial_session","trial_activity","activity_session","conversation_record","activity_work","credential_issue")) assertThat(count(table)).isZero();
        assertThat(jdbc.queryForObject("select trial_id from launch_notification_requests where id=?",UUID.class,application)).isNull();
    }); }
}
