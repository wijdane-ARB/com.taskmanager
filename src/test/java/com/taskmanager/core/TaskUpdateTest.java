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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:task-updates",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "spring.datasource.password=Disposable-H2-test-only-78D3",
        "app.security.code-hmac-secret=local-hmac-fixture-only-PL742eKt3",
        "spring.mail.password=disposable-smtp-fixture-only-93",
        "jwt.secret=local-h2-test-only-signing-key-123456789012",
        "app.security.revocation-pub-sub=false",
        "app.storage.team-quota-bytes=20",
        "app.storage.cleanup-enabled=false"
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

    @MockitoBean private com.taskmanager.core.service.StorageService storage;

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
    void fourColumnMovesPersistAndEmitVersionedWorkspaceEvents() throws Exception {
        Task original = createTask(null);
        UUID id = original.getId();
        String token = jwtService.generateAccessToken(original.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        long v = original.getVersion();
        v = move(mvc, token, id, "IN_PROGRESS", v);
        Instant started = entityManager.find(Task.class, id).getActualStartTime();
        assertThat(started).isNotNull();
        long progressVersion = v;
        v = move(mvc, token, id, "IN_REVIEW", v);
        Task reviewed = entityManager.find(Task.class, id);
        assertThat(reviewed.getActualStartTime()).isEqualTo(started);
        assertThat(reviewed.getCompletedAt()).isNull();
        assertThat(reviewed.getVersion()).isEqualTo(v);
        assertThat(reviewed.getStatus()).isEqualTo(TaskStatus.IN_REVIEW);
        mvc.perform(get("/api/v1/tasks?status=IN_REVIEW&projectId=" + original.getProject().getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].status").value("IN_REVIEW"));
        mvc.perform(boardPatch(id, "COMPLETED", progressVersion).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        assertThat(entityManager.find(Task.class, id).getStatus()).isEqualTo(TaskStatus.IN_REVIEW);
        v = move(mvc, token, id, "COMPLETED", v);
        assertThat(entityManager.find(Task.class, id).getCompletedAt()).isNotNull();
        for (String target : List.of("IN_REVIEW", "IN_PROGRESS", "PENDING")) {
            v = move(mvc, token, id, target, v);
            Task reopened = entityManager.find(Task.class, id);
            assertThat(reopened.getCompletedAt()).isNull();
            assertThat(reopened.getActualStartTime()).isEqualTo(started);
            v = move(mvc, token, id, "COMPLETED", v);
        }
        assertThat(entityManager.find(Task.class, id).getReopenedCount()).isEqualTo(3);
        String destination = "/topic/teams/" + original.getProject().getTeam().getId() + "/tasks";
        ArgumentCaptor<Object> messages = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, times(9)).convertAndSend(eq(destination), messages.capture(),
                ArgumentMatchers.<Map<String, Object>>isNull());
        assertThat(messages.getAllValues().stream().map(message -> (TaskResponse) ((Map<?, ?>) message).get("task"))
                .map(TaskResponse::status).toList()).containsExactly(TaskStatus.IN_PROGRESS, TaskStatus.IN_REVIEW,
                TaskStatus.COMPLETED, TaskStatus.IN_REVIEW, TaskStatus.COMPLETED, TaskStatus.IN_PROGRESS,
                TaskStatus.COMPLETED, TaskStatus.PENDING, TaskStatus.COMPLETED);
    }

    @Test
    void reviewMoveRejectsUnauthorizedStaleAndMalformedPatches() throws Exception {
        Task task = createTask(null);
        Task foreign = createTask(null);
        UUID id = task.getId();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        String outsider = jwtService.generateAccessToken(foreign.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        mvc.perform(boardPatch(id, "IN_REVIEW", task.getVersion()))
                .andExpect(status().isUnauthorized());
        mvc.perform(boardPatch(id, "IN_REVIEW", task.getVersion()).header("Authorization", "Bearer " + outsider))
                .andExpect(status().isNotFound());
        for (String body : List.of("{\"status\":\"IN_REVIEW\"}", "{\"status\":\"IN_REVIEW\",\"version\":-1}",
                "{\"status\":\"UNKNOWN\",\"version\":0}", "{\"status\":2,\"version\":0}")) {
            mvc.perform(patch("/api/v1/tasks/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body)
                            .header("Authorization", "Bearer " + token)).andExpect(status().isBadRequest());
        }
        mvc.perform(boardPatch(id, "REOPENED", task.getVersion()).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        Task unchanged = entityManager.find(Task.class, id);
        assertThat(unchanged.getVersion()).isEqualTo(task.getVersion());
        assertThat(unchanged.getStatus()).isEqualTo(TaskStatus.PENDING);
        long review = move(mvc, token, id, "IN_REVIEW", task.getVersion());
        assertThat(entityManager.find(Task.class, id).getActualStartTime()).isNotNull();
        mvc.perform(boardPatch(id, "COMPLETED", task.getVersion()).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        move(mvc, token, id, "CANCELLED", review);
        mvc.perform(boardPatch(id, "IN_REVIEW", review + 1).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder boardPatch(UUID id, String target, long version) {
        return patch("/api/v1/tasks/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","version":%d}
                        """.formatted(target, version));
    }

    private long move(MockMvc mvc, String token, UUID id, String target, long version) throws Exception {
        String response = mvc.perform(boardPatch(id, target, version).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value(target))
                .andReturn().getResponse().getContentAsString();
        long saved = JsonPath.from(response).getLong("data.version");
        assertThat(saved).isGreaterThan(version);
        assertThat(entityManager.find(Task.class, id).getVersion()).isEqualTo(saved);
        return saved;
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

    @Test
    void patchRequiresARuleForRecurringTasks() throws Exception {
        Task task = createTask(null);
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();

        mvc.perform(patch("/api/v1/tasks/{taskId}", task.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"isRecurring":true,"dueDate":"2035-03-10T12:00:00Z","version":%d}
                                """.formatted(task.getVersion())))
                .andExpect(status().isBadRequest());
        assertThat(entityManager.find(Task.class, task.getId()).isRecurring()).isFalse();
    }

    @Test
    void patchAndDeleteBothCancelPendingAndStartedSiblings() throws Exception {
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        for (boolean patch : List.of(true, false)) {
            Task task = createTask("DAILY");
            UUID pending = createSibling(task, TaskStatus.PENDING);
            UUID started = createSibling(task, TaskStatus.IN_PROGRESS);
            UUID review = createSibling(task, TaskStatus.IN_REVIEW);
            UUID reopened = createSibling(task, TaskStatus.REOPENED);
            UUID completed = createSibling(task, TaskStatus.COMPLETED);
            String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);

            var request = patch
                    ? patch("/api/v1/tasks/{taskId}", task.getId()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"CANCELLED\",\"version\":" + task.getVersion() + "}")
                    : delete("/api/v1/tasks/{taskId}", task.getId());
            mvc.perform(request.header("Authorization", "Bearer " + token)).andExpect(status().isOk());

            for (UUID id : List.of(task.getId(), pending, started, review, reopened)) {
                assertThat(entityManager.find(Task.class, id).getStatus()).isEqualTo(TaskStatus.CANCELLED);
            }
            assertThat(entityManager.find(Task.class, completed).getStatus()).isEqualTo(TaskStatus.COMPLETED);
        }
    }

    private UUID createSibling(Task task, TaskStatus status) {
        return new TransactionTemplate(transactionManager).execute(transaction -> {
            Task sibling = new Task("Series sibling", null,
                    entityManager.getReference(User.class, task.getCreator().getId()),
                    entityManager.getReference(Project.class, task.getProject().getId()));
            sibling.setRecurring(true);
            sibling.setRecurrenceRule("DAILY");
            sibling.setRecurrenceGroupId(task.getRecurrenceGroupId());
            sibling.setDueDate(task.getDueDate().plus(1, ChronoUnit.DAYS));
            sibling.setStatus(status);
            entityManager.persist(sibling);
            return sibling.getId();
        });
    }

    @Test
    void aDaylightSavingGapDoesNotMoveTheFollowingOccurrence() throws Exception {
        Task task = createTask("DAILY");
        ZoneId zone = ZoneId.of("America/New_York");
        LocalDate gap = LocalDate.of(2035, 3, 1)
                .with(java.time.temporal.TemporalAdjusters.dayOfWeekInMonth(2, java.time.DayOfWeek.SUNDAY));
        LocalTime anchor = LocalTime.of(2, 30);
        Instant due = gap.minusDays(1).atTime(anchor).atZone(zone).toInstant();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        mvc.perform(patch("/api/v1/tasks/{taskId}", task.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recurrenceTimeZone":"America/New_York","dueDate":"%s","scheduledTime":"%s","version":%d}
                                """.formatted(due, due, task.getVersion())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recurrenceTimeZone").value(zone.getId()));

        completeTask(mvc, token, task.getId());
        Task sunday = entityManager.find(Task.class, pendingOccurrenceIds(task.getRecurrenceGroupId()).getFirst());
        assertThat(sunday.getDueDate().atZone(zone).toLocalTime()).isEqualTo(LocalTime.of(3, 30));
        assertThat(sunday.getScheduledTime()).isEqualTo(sunday.getDueDate());
        completeTask(mvc, token, sunday.getId());

        Task monday = entityManager.find(Task.class, pendingOccurrenceIds(task.getRecurrenceGroupId()).getFirst());
        assertThat(monday.getDueDate()).isEqualTo(gap.plusDays(1).atTime(anchor).atZone(zone).toInstant());
        assertThat(monday.getScheduledTime()).isEqualTo(monday.getDueDate());
        assertThat(monday.getRecurrenceTimeZone()).isEqualTo(zone.getId());
    }

    @Test
    void calendarPreservesTheListContractAndExposesTheNextPage() throws Exception {
        Task task = createTask(null);
        Instant due = Instant.parse("2035-11-14T10:00:00Z");
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            User user = entityManager.getReference(User.class, task.getCreator().getId());
            Project project = entityManager.getReference(Project.class, task.getProject().getId());
            for (int i = 0; i < 1_002; i++) {
                Task calendarTask = new Task("Calendar task " + i, null, user, project);
                calendarTask.setDueDate(due);
                entityManager.persist(calendarTask);
            }
        });
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        String path = "/api/v1/calendar?teamId=" + task.getProject().getTeam().getId()
                + "&from=2035-11-14T00:00:00Z&to=2035-11-15T00:00:00Z";

        String first = mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-More", "true"))
                .andExpect(header().string("X-Next-Page", "1"))
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(get(path + "&page=1").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Has-More", "false"))
                .andExpect(header().doesNotExist("X-Next-Page"))
                .andReturn().getResponse().getContentAsString();
        var firstIds = JsonPath.from(first).getList("data.id", String.class);
        var secondIds = JsonPath.from(second).getList("data.id", String.class);
        assertThat(firstIds).hasSize(1000).doesNotContainAnyElementsOf(secondIds);
        assertThat(secondIds).hasSize(2);
    }

    @Test
    void uploadChecksBytesAndTeamQuotaAndReturnsPublicDto() throws Exception {
        Task task = createTask(null);
        UUID id = task.getId();
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        var invalid = new org.springframework.mock.web.MockMultipartFile(
                "file", "invoice.pdf", "application/pdf", "plain text".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/tasks/{id}/attachments", id)
                        .file(invalid).header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());

        var valid = new org.springframework.mock.web.MockMultipartFile(
                "file", "invoice.pdf", "application/pdf", "%PDF-1.7\nexample".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        org.mockito.Mockito.when(storage.store(eq(id), ArgumentMatchers.any(), eq("application/pdf")))
                .thenReturn("local:private-test-path");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/tasks/{id}/attachments", id)
                        .file(valid).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.fileName").value("invoice.pdf"))
                .andExpect(jsonPath("$.data.url").value(org.hamcrest.Matchers.startsWith("/api/v1/tasks/")));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/tasks/{id}/attachments", id)
                        .file(valid).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
        verify(storage, times(1)).store(eq(id), ArgumentMatchers.any(), eq("application/pdf"));
    }

    @Test
    void githubUrlCanBeSetReplacedPreservedAndCleared() throws Exception {
        Task task = createTask(null);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();
        String issue = "https://github.com/octocat/example/issues/7#issuecomment-123";
        String pullRequest = "https://github.com/octocat/example/pull/8";

        long version = responseVersion(patchTask(mvc, task,
                """
                {"version":%d,"githubUrl":"%s"}
                """.formatted(task.getVersion(), issue))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.githubUrl").value(issue)));
        assertThat(entityManager.find(Task.class, task.getId()).getGithubUrl()).isEqualTo(issue);

        version = responseVersion(patchTask(mvc, task,
                """
                {"version":%d,"githubUrl":"%s"}
                """.formatted(version, pullRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.githubUrl").value(pullRequest)));

        version = responseVersion(patchTask(mvc, task,
                """
                {"version":%d,"title":"Unrelated edit"}
                """.formatted(version))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.githubUrl").value(pullRequest)));
        assertThat(entityManager.find(Task.class, task.getId()).getGithubUrl()).isEqualTo(pullRequest);

        patchTask(mvc, task,
                """
                {"version":%d,"githubUrl":null}
                """.formatted(version))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.githubUrl").hasJsonPath())
                .andExpect(jsonPath("$.data.githubUrl").value(nullValue()));
        assertThat(entityManager.find(Task.class, task.getId()).getGithubUrl()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"http://github.com/octocat/example/issues/7\"",
            "\"https://github.com.evil.example/octocat/example/issues/7\"",
            "\"https://github.com/octocat/example/discussions/7\"",
            "\"https://github.com/octocat/example/pull/not-a-number\"",
            "7"
    })
    void rejectsInvalidGithubUrls(String linkJson) throws Exception {
        Task task = createTask(null);
        MockMvc mvc = webAppContextSetup(webContext).apply(springSecurity()).build();

        patchTask(mvc, task,
                """
                {"version":%d,"githubUrl":%s}
                """.formatted(task.getVersion(), linkJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("githubUrl must be an HTTPS GitHub issue or pull request URL."));
        assertThat(entityManager.find(Task.class, task.getId()).getVersion()).isEqualTo(task.getVersion());
    }

    private ResultActions patchTask(MockMvc mvc, Task task, String body) throws Exception {
        String token = jwtService.generateAccessToken(task.getCreator().getId(), 0);
        return mvc.perform(patch("/api/v1/tasks/{taskId}", task.getId())
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long responseVersion(ResultActions response) throws Exception {
        return JsonPath.from(response.andReturn().getResponse().getContentAsString()).getLong("data.version");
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
