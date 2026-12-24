package com.taskmanager.core;

import com.taskmanager.core.dto.request.CreateTeamRequest;
import com.taskmanager.core.entity.ChatMessage;
import com.taskmanager.core.entity.Team;
import com.taskmanager.core.entity.TeamMember;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.repository.ChatMessageRepository;
import com.taskmanager.core.repository.TeamMemberRepository;
import com.taskmanager.core.repository.TeamRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.security.JwtService;
import com.taskmanager.core.service.TeamService;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatReadIntegrationTest extends DisposableInfrastructure {
    @LocalServerPort int port;
    @Autowired private UserRepository users;
    @Autowired private TeamRepository teamRepository;
    @Autowired private TeamMemberRepository members;
    @Autowired private ChatMessageRepository messages;
    @Autowired private JwtService jwt;
    @Autowired private TeamService teams;

    @Test
    void readPositionsArePerUserPerTeamAndNeverMoveBackwards() {
        User reader = user(), sender = user(), other = user();
        Team first = team(sender, reader);
        Team second = team(sender, reader);
        members.saveAndFlush(new TeamMember(first, other));

        var older = messages.saveAndFlush(new ChatMessage(first, sender, "Older", null));
        var newest = messages.saveAndFlush(new ChatMessage(first, sender, "Newest", null));
        messages.saveAndFlush(new ChatMessage(first, reader, "Own", null));
        var otherTeam = messages.saveAndFlush(new ChatMessage(second, sender, "Other team", null));
        assertThat(counts(reader)).containsEntry(first.getId().toString(), 2L).containsEntry(second.getId().toString(), 1L);
        assertThat(counts(other)).containsEntry(first.getId().toString(), 3L);

        String token = jwt.generateAccessToken(reader.getId(), 0);
        mark(token, first.getId(), otherTeam.getId(), 404);
        mark(token, first.getId(), newest.getId(), 204);
        mark(token, first.getId(), older.getId(), 204);
        assertThat(counts(reader)).containsEntry(first.getId().toString(), 0L).containsEntry(second.getId().toString(), 1L);

        given().port(port).auth().oauth2(token).get("/api/v1/teams/{id}/messages", second.getId())
                .then().statusCode(200);
        assertThat(counts(reader)).containsEntry(second.getId().toString(), 0L);
        assertThat(counts(other)).containsEntry(first.getId().toString(), 3L);
    }

    private void mark(String token, UUID team, UUID message, int status) {
        given().port(port).auth().oauth2(token).contentType(ContentType.JSON)
                .body(Map.of("messageId", message)).post("/api/v1/teams/{id}/messages/read", team)
                .then().statusCode(status);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> counts(User user) {
        return (Map<String, Long>) teams.getTeamSummary(user.getId()).get("unreadCounts");
    }

    private Team team(User sender, User reader) {
        UUID id = teams.createTeam(sender.getId(), new CreateTeamRequest("Chat test")).id();
        Team team = teamRepository.findById(id).orElseThrow();
        members.saveAndFlush(new TeamMember(team, reader));
        return team;
    }

    private User user() {
        User user = new User("Chat member", UUID.randomUUID() + "@example.test", "unused-hash");
        user.setEmailVerified(true);
        return users.saveAndFlush(user);
    }
}
