package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.conversationrecord.ConversationInputMode;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.AdditionalAnswers;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

/** Real repositories and transaction locks, in a disposable database with no application services. */
@EnabledIfEnvironmentVariable(named="QSTORY_TRIAL_TEST_DB_URL", matches=".+")
class ActivitySessionConcurrencyTest {
    static String database;
    static JdbcTemplate admin, jdbc;
    static LocalContainerEntityManagerFactoryBean factory;
    static ActivitySessionRecorder recorder;

    @BeforeAll static void setup() throws Exception {
        String url = System.getenv("QSTORY_TRIAL_TEST_DB_URL");
        database = "activity_test_" + UUID.randomUUID().toString().replace("-", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(url));
        admin.execute("create database " + database);
        String testUrl = url.replaceFirst("(jdbc:postgresql://[^/]+/)[^?]+", "$1" + database);
        var source = new DriverManagerDataSource(testUrl);
        jdbc = new JdbcTemplate(source);
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setManagedTypes(PersistenceManagedTypes.of(ActivitySession.class.getName(), ActivityTurn.class.getName()));
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        var emf = Objects.requireNonNull(factory.getObject());
        jdbc.execute("alter table activity_turn add constraint unique_session_seq unique(session_id,seq)");
        var repositories = new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf));
        var sessions = repositories.getRepository(ActivitySessionRepository.class);
        var realTurns = repositories.getRepository(ActivityTurnRepository.class);
        var turns = mock(ActivityTurnRepository.class, AdditionalAnswers.delegatesTo(realTurns));
        doAnswer(call -> {
            var result = realTurns.findTopBySessionIdOrderBySeqDesc(call.getArgument(0));
            // Make concurrent requests overlap after reading the last turn unless the session is locked.
            Thread.sleep(50);
            return result;
        }).when(turns).findTopBySessionIdOrderBySeqDesc(any());
        recorder = new ActivitySessionRecorder(sessions, turns, new JpaTransactionManager(emf));
    }

    @AfterAll static void cleanup() {
        if (factory != null && factory.getObject() != null) factory.destroy();
        if (admin != null && database != null) admin.execute("drop database " + database + " with (force)");
    }

    @Test void concurrentAnswersKeepEveryChildReplyAndUniqueSequence() throws Exception {
        UUID id = UUID.randomUUID();
        var who = new ConversationAttribution(id, null, null, null, ConversationInputMode.TEXT, null, null);
        recorder.question("SLEEP", "PRE_READING", "guide", "Opening question", who);
        assertThat(jdbc.queryForObject("select count(*) from activity_turn where session_id=?", Integer.class, id)).isEqualTo(1);
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                String answer = "answer-" + i;
                tasks.add(pool.submit(() -> {
                    start.await();
                    recorder.answer("SLEEP", "PRE_READING", answer, "Reply " + answer, "guide", "ANSWER", "TEXT", who);
                    return null;
                }));
            }
            start.countDown();
            for (var task : tasks) task.get(20, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForList("select child_text from activity_turn where session_id=?", String.class, id))
                .containsExactlyInAnyOrderElementsOf(IntStream.range(0,8).mapToObj(i -> "answer-" + i).toList());
        assertThat(jdbc.queryForList("select seq from activity_turn where session_id=? order by seq", Integer.class, id))
                .containsExactly(1,2,3,4,5,6,7,8);
    }
}
