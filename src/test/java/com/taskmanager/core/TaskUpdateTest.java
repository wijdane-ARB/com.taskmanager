package com.taskmanager.core;

import com.taskmanager.core.dto.response.TaskResponse;
import com.taskmanager.core.entity.Project;
import com.taskmanager.core.entity.Task;
import com.taskmanager.core.entity.Team;
import com.taskmanager.core.entity.TeamMember;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.enums.TaskStatus;
import com.taskmanager.core.security.JwtService;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.restassured.path.json.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:task-updates",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "jwt.secret=local-h2-test-only-signing-key-123456789012",
        "app.security.revocation-pub-sub=false"
})
class TaskUpdateTest {

    @Autowired
    private WebApplicationContext webContext;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    @MockitoBean
    private LettuceBasedProxyManager<byte[]> proxyManager;

    @MockitoBean(name = "brokerMessagingTemplate")
    private SimpMessagingTemplate messagingTemplate;

    @Test
    void consecutiveEditsReturnAndBroadcastTheirSavedVersions() throws Exception {
        Task task = createTask(null);
        UUID taskId = task.getId();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();

        long firstVersion = editTitle(mvc, token, taskId, "First edit", task.getVersion());
        long firstSavedVersion = entityManager.find(Task.class, taskId).getVersion();
        long secondVersion = editTitle(mvc, token, taskId, "Second edit", firstVersion);
        long secondSavedVersion = entityManager.find(Task.class, taskId).getVersion();

        assertThat(firstVersion).isEqualTo(firstSavedVersion).isGreaterThan(task.getVersion());
        assertThat(secondVersion).isEqualTo(secondSavedVersion).isGreaterThan(firstVersion);

        String destination = "/topic/teams/" + task.getProject().getTeam().getId() + "/tasks";
        ArgumentCaptor<Object> messages = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(2)).convertAndSend(
                eq(destination), messages.capture(), ArgumentMatchers.<Map<String, Object>>isNull());
        assertThat(messages.getAllValues())
                .extracting(message -> (TaskResponse) ((Map<?, ?>) message).get("task"))
                .extracting(TaskResponse::version)
                .containsExactly(firstVersion, secondVersion);
    }

    @Test
    void statusAndSchedulingMutationsReturnAndBroadcastTheStoredVersion() throws Exception {
        Task task = createTask(null);
        UUID id = task.getId();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();

        long completed = mutate(mvc, token, post("/api/v1/tasks/{taskId}/complete", id));
        assertThat(completed).isEqualTo(entityManager.find(Task.class, id).getVersion())
                .isGreaterThan(task.getVersion());
        long edited = editTitle(mvc, token, id, "Edit after completion", completed);
        assertThat(edited).isGreaterThan(completed);

        long reopened = mutate(mvc, token, post("/api/v1/tasks/{taskId}/reopen", id));
        assertThat(reopened).isEqualTo(entityManager.find(Task.class, id).getVersion()).isGreaterThan(edited);
        long snoozed = mutate(mvc, token, post("/api/v1/tasks/{taskId}/snooze", id));
        assertThat(snoozed).isEqualTo(entityManager.find(Task.class, id).getVersion()).isGreaterThan(reopened);
        long scheduled = mutate(mvc, token, patch("/api/v1/tasks/{taskId}/reschedule", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dueDate\":\"2031-12-01T09:00:00Z\"}"));
        assertThat(scheduled).isEqualTo(entityManager.find(Task.class, id).getVersion()).isGreaterThan(snoozed);

        String destination = "/topic/teams/" + task.getProject().getTeam().getId() + "/tasks";
        ArgumentCaptor<Object> messages = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(5)).convertAndSend(
                eq(destination), messages.capture(), ArgumentMatchers.<Map<String, Object>>isNull());
        assertThat(messages.getAllValues())
                .extracting(message -> (TaskResponse) ((Map<?, ?>) message).get("task"))
                .extracting(TaskResponse::version)
                .containsExactly(completed, edited, reopened, snoozed, scheduled);
    }

    private long mutate(MockMvc mvc, String token,
                        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        String json = mvc.perform(request.header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.from(json).getLong("data.version");
    }

    @Test
    void patchReopenCancelsOldOccurrenceBeforeCompletingAgain() throws Exception {
        Task task = createTask("DAILY");
        UUID taskId = task.getId();
        UUID groupId = task.getRecurrenceGroupId();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();

        completeTask(mvc, token, taskId);
        List<UUID> firstOccurrences = pendingOccurrenceIds(groupId);
        assertThat(firstOccurrences).hasSize(1);
        UUID oldOccurrenceId = firstOccurrences.getFirst();
        long occurrenceVersion = entityManager.find(Task.class, oldOccurrenceId).getVersion();
        long completedVersion = entityManager.find(Task.class, taskId).getVersion();

        mvc.perform(patch("/api/v1/tasks/{taskId}", taskId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"REOPENED","version":%d}
                                """.formatted(completedVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REOPENED"));

        Task cancelled = entityManager.find(Task.class, oldOccurrenceId);
        assertThat(cancelled.getStatus()).isEqualTo(TaskStatus.CANCELLED);
        assertThat(cancelled.getVersion()).isEqualTo(occurrenceVersion + 1);
        assertThat(pendingOccurrenceIds(groupId)).isEmpty();

        completeTask(mvc, token, taskId);
        assertThat(pendingOccurrenceIds(groupId)).hasSize(1).doesNotContain(oldOccurrenceId);
    }

    private List<UUID> pendingOccurrenceIds(UUID groupId) {
        return entityManager.createQuery("""
                        select t.id from Task t where t.recurrenceGroupId = :groupId and t.status = :status
                        """, UUID.class)
                .setParameter("groupId", groupId)
                .setParameter("status", TaskStatus.PENDING)
                .getResultList();
    }

    private void completeTask(MockMvc mvc, String token, UUID taskId) throws Exception {
        mvc.perform(post("/api/v1/tasks/{taskId}/complete", taskId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    private Task createTask(String recurrenceRule) {
        return new TransactionTemplate(transactionManager).execute(transaction -> {
            User owner = new User("Task Owner", "task-owner-" + UUID.randomUUID() + "@example.com", "unused-password-hash");
            owner.setEmailVerified(true);
            entityManager.persist(owner);
            Team team = new Team("Task Team", owner);
            entityManager.persist(team);
            entityManager.persist(new TeamMember(team, owner));
            Project project = new Project("Task Project", null, team, owner);
            entityManager.persist(project);
            Task task = new Task("Original title", null, owner, project);
            if (recurrenceRule != null) {
                task.setDueDate(Instant.now().plus(1, ChronoUnit.DAYS));
                task.setRecurring(true);
                task.setRecurrenceRule(recurrenceRule);
                task.setRecurrenceGroupId(UUID.randomUUID());
            }
            entityManager.persist(task);
            return task;
        });
    }

    private long editTitle(MockMvc mvc, String token, UUID taskId, String title, long version) throws Exception {
        String response = mvc.perform(patch("/api/v1/tasks/{taskId}", taskId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"%s","version":%d}
                                """.formatted(title, version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value(title))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.from(response).getLong("data.version");
    }
}
