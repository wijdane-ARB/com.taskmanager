package com.taskmanager.core;

import com.taskmanager.core.dto.request.CreateProjectRequest;
import com.taskmanager.core.dto.request.CreateTaskRequest;
import com.taskmanager.core.dto.request.CreateTeamRequest;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.repository.AttachmentRepository;
import com.taskmanager.core.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "app.storage.cleanup-enabled=false")
class StorageConsistencyIntegrationTest extends DisposableInfrastructure {
    @Autowired private TeamService teams;
    @Autowired private ProjectService projects;
    @Autowired private TaskService tasks;
    @Autowired private UserRepository users;
    @Autowired private AttachmentRepository attachments;
    @Autowired private StorageDeletionQueue queue;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @MockitoBean private StorageService storage;

    @Test
    void rollingBackUploadRemovesTheObject() {
        Fixture row = fixture();
        String reference = "local:rollback-test";
        when(storage.store(eq(row.task()), any(), eq("text/plain"))).thenReturn(reference);
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            tasks.addAttachment(row.user(), row.task(), textFile());
            transaction.setRollbackOnly();
        });
        verify(storage).delete(reference);
        assertThat(attachments.findByTaskIdOrderByUploadedAtAsc(row.task())).isEmpty();
    }

    @Test
    void deletingProjectsAndTeamsQueuesFilesAndRetriesFailedStorage() {
        Fixture project = fixture(), team = fixture();
        String projectRef = "local:project-test", teamRef = "local:team-test";
        when(storage.store(eq(project.task()), any(), eq("text/plain"))).thenReturn(projectRef);
        when(storage.store(eq(team.task()), any(), eq("text/plain"))).thenReturn(teamRef);
        tasks.addAttachment(project.user(), project.task(), textFile());
        tasks.addAttachment(team.user(), team.task(), textFile());
        projects.deleteProject(project.user(), project.project());
        teams.deleteTeam(team.user(), team.team());

        assertThat(jobs(projectRef)).isOne();
        assertThat(jobs(teamRef)).isOne();
        verify(storage, never()).delete(any());
        doThrow(new IllegalStateException("Temporary storage failure")).doNothing().when(storage).delete(projectRef);
        queue.processBatch();
        assertThat(jobs(projectRef)).isOne();
        assertThat(jobs(teamRef)).isZero();
        jdbc.update("UPDATE storage_deletions SET next_attempt_at = CURRENT_TIMESTAMP WHERE storage_ref = ?", projectRef);
        queue.processBatch();
        assertThat(jobs(projectRef)).isZero();
        verify(storage, times(2)).delete(projectRef);
        verify(storage).delete(teamRef);
    }

    private int jobs(String reference) {
        return jdbc.queryForObject("SELECT count(*) FROM storage_deletions WHERE storage_ref = ?", Integer.class, reference);
    }

    private Fixture fixture() {
        User user = new User("Storage account", UUID.randomUUID() + "@example.test", "unused-hash");
        user.setEmailVerified(true);
        UUID id = users.saveAndFlush(user).getId();
        UUID team = teams.createTeam(id, new CreateTeamRequest("Storage team")).id();
        UUID project = projects.createProject(id, new CreateProjectRequest(team, "Storage project", null, null)).id();
        UUID task = tasks.createTask(id, new CreateTaskRequest("Storage task", null, project, null, null,
                null, null, null, false, null, null)).id();
        return new Fixture(id, team, project, task);
    }

    private MockMultipartFile textFile() {
        return new MockMultipartFile("file", "test.txt", "text/plain", "test upload".getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(UUID user, UUID team, UUID project, UUID task) {}
}
