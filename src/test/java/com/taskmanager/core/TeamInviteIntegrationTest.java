package com.taskmanager.core;

import com.taskmanager.core.dto.request.CreateTeamRequest;
import com.taskmanager.core.dto.request.TeamInviteRequest;
import com.taskmanager.core.entity.TeamMember;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.exception.ForbiddenException;
import com.taskmanager.core.repository.TeamMemberRepository;
import com.taskmanager.core.repository.TeamRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.service.EmailService;
import com.taskmanager.core.service.TeamService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class TeamInviteIntegrationTest extends DisposableInfrastructure {
    @Autowired private TeamService teams;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository members;
    @Autowired private UserRepository users;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private EmailService mail;

    @Test
    void onlyOwnerCanInviteAndExpiredInvitesCanBeReplaced() {
        User owner = user(), member = user(), target = user();
        UUID team = teams.createTeam(owner.getId(), new CreateTeamRequest("Invite team")).id();
        members.saveAndFlush(new TeamMember(teamRepository.findById(team).orElseThrow(), member));
        var request = new TeamInviteRequest(target.getEmail());

        assertThatThrownBy(() -> teams.inviteMember(member.getId(), team, request)).isInstanceOf(ForbiddenException.class);
        UUID original = teams.inviteMember(owner.getId(), team, request).id();
        assertThatThrownBy(() -> teams.inviteMember(owner.getId(), team, request)).isInstanceOf(IllegalStateException.class);
        jdbc.update("UPDATE team_invites SET expires_at = NOW() - INTERVAL '1 second' WHERE id = ?", original);
        assertThat(teams.getMyPendingInvites(target.getId())).isEmpty();
        assertThatThrownBy(() -> teams.acceptInvite(target.getId(), original)).isInstanceOf(IllegalStateException.class);
        assertThat(teams.inviteMember(owner.getId(), team, request).id()).isNotEqualTo(original);
    }

    @Test
    void concurrentAcceptAndDeclineHaveOneWinner() throws Exception {
        User owner = user(), target = user();
        UUID team = teams.createTeam(owner.getId(), new CreateTeamRequest("Race team")).id();
        UUID invite = teams.inviteMember(owner.getId(), team, new TeamInviteRequest(target.getEmail())).id();
        var ready = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var accept = pool.submit(() -> consume(ready, () -> teams.acceptInvite(target.getId(), invite)));
            var decline = pool.submit(() -> consume(ready, () -> teams.declineInvite(target.getId(), invite)));
            boolean accepted = accept.get(15, TimeUnit.SECONDS);
            assertThat(decline.get(15, TimeUnit.SECONDS)).isNotEqualTo(accepted);
            assertThat(members.existsByTeamIdAndUserId(team, target.getId())).isEqualTo(accepted);
        }
    }

    private boolean consume(CountDownLatch ready, Runnable action) throws InterruptedException {
        ready.countDown();
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        try {
            action.run();
            return true;
        } catch (IllegalStateException e) {
            assertThat(e).hasMessageContaining("no longer pending");
            return false;
        }
    }

    private User user() {
        User user = new User("Invite account", UUID.randomUUID() + "@example.test", "unused-hash");
        user.setEmailVerified(true);
        return users.saveAndFlush(user);
    }
}
