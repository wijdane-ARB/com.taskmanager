package com.taskmanager.core;

import com.taskmanager.core.dto.request.CreateProjectRequest;
import com.taskmanager.core.dto.request.CreateTeamRequest;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.enums.ProjectStatus;
import com.taskmanager.core.repository.ProjectRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.service.ProjectService;
import com.taskmanager.core.service.TeamService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ProjectLimitIntegrationTest extends DisposableInfrastructure {
    @Autowired private TeamService teams;
    @Autowired private ProjectService projects;
    @Autowired private UserRepository users;
    @Autowired private ProjectRepository projectRepository;

    @Test
    void simultaneousProjectCreatesCannotExceedTheTeamCap() throws Exception {
        User owner = new User("Owner", UUID.randomUUID() + "@example.test", "unused-hash");
        owner.setEmailVerified(true);
        UUID ownerId = users.saveAndFlush(owner).getId();
        UUID teamId = teams.createTeam(ownerId, new CreateTeamRequest("Concurrent projects")).id();
        // Team creation includes one active Inbox project.
        for (int i = 0; i < 3; i++) {
            projects.createProject(ownerId, new CreateProjectRequest(teamId, "Before " + i, null, null));
        }

        assertThat(projectRepository.countByTeamIdAndStatus(teamId, ProjectStatus.ACTIVE)).isEqualTo(4);
        var ready = new CountDownLatch(6);
        var results = new ArrayList<Future<Boolean>>();
        try (var pool = Executors.newFixedThreadPool(6)) {
            for (int i = 0; i < 6; i++) {
                String name = "Concurrent " + i;
                results.add(pool.submit(() -> {
                    ready.countDown();
                    assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                    try {
                        projects.createProject(ownerId, new CreateProjectRequest(teamId, name, null, null));
                        return true;
                    } catch (IllegalStateException e) {
                        assertThat(e).hasMessageContaining("active projects");
                        return false;
                    }
                }));
            }
            int created = 0;
            for (Future<Boolean> result : results) if (result.get(15, TimeUnit.SECONDS)) created++;
            assertThat(created).isOne();
        }
        assertThat(projectRepository.countByTeamIdAndStatus(teamId, ProjectStatus.ACTIVE)).isEqualTo(5);
    }
}
