package com.taskmanager.core;

import com.taskmanager.core.dto.request.*;
import com.taskmanager.core.dto.response.*;
import com.taskmanager.core.enums.PriorityLevel;
import com.taskmanager.core.enums.TaskStatus;
import com.taskmanager.core.service.EmailService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class IntegrationTests extends DisposableInfrastructure {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Value("${app.security.code-hmac-secret}")
    private String codeHmacSecret;

    @MockitoBean
    private EmailService emailService;

    private static String user1Token;
    private static String user2Token;
    private static UUID user1Id;
    private static UUID team1Id;

    @BeforeEach
    public void setUp() throws Exception {
        RestAssured.port = port;
        var client = io.lettuce.core.RedisClient.create(redisUrl());
        try (var connection = client.connect()) {
            connection.sync().flushdb();
        } finally {
            client.shutdown();
        }
    }

    private String setSignupTestCode(UUID attemptId) {
        // Manually overwrite the hash in DB with the hash of "123456" for testing
        String testCode = "123456";
        String testHash;
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(codeHmacSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
            
            String message = attemptId + ":SIGNUP:" + testCode;
            byte[] hash = mac.doFinal(message.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) sb.append(String.format("%02x", b));
            testHash = sb.toString();
            
            jdbcTemplate.update("UPDATE signup_attempts SET code_hash = ? WHERE id = ?", testHash, attemptId);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return testCode;
    }

    @Test
    @Order(1)
    void authFlow_and_RegisterOverUnverified() {
        // 1. Register unverified user
        RegisterRequest reg1 = new RegisterRequest("User One", "user1@test.com", "Password@123!");
        given().contentType(ContentType.JSON).body(reg1).when().post("/api/v1/auth/register")
                .then().statusCode(201);
        
        // 2. Start a second signup attempt for the same address.
        RegisterRequest reg2 = new RegisterRequest("User One Replaced", "user1@test.com", "NewPassword@123!");
        UUID attemptId = register(reg2);

        // 3. Verify the second attempt.
        String code = setSignupTestCode(attemptId);
        VerifyEmailRequest ver = new VerifyEmailRequest("user1@test.com", attemptId, code);
        Response r3 = given().contentType(ContentType.JSON).body(ver).when().post("/api/v1/auth/verify-email");
        r3.then().statusCode(200);
        
        user1Token = r3.jsonPath().getString("data.accessToken");
        user1Id = UUID.fromString(r3.jsonPath().getString("data.userId"));
        String refreshToken1 = r3.jsonPath().getString("data.refreshToken");

        // Register user2
        UUID attemptId2 = register(new RegisterRequest("User Two", "user2@test.com", "Password@123!"));
        String code2 = setSignupTestCode(attemptId2);
        Response rUser2 = given().contentType(ContentType.JSON)
                .body(new VerifyEmailRequest("user2@test.com", attemptId2, code2))
                .when().post("/api/v1/auth/verify-email");
        rUser2.then().statusCode(200);
        user2Token = rUser2.jsonPath().getString("data.accessToken");

        // 4. Refresh rotation
        Response r4 = given().contentType(ContentType.JSON).body(new RefreshRequest(refreshToken1)).when().post("/api/v1/auth/refresh");
        r4.then().statusCode(200);
        user1Token = r4.jsonPath().getString("data.accessToken");
        String newRefreshToken = r4.jsonPath().getString("data.refreshToken");

        // Bypass the 30-second "parallel network request" grace period
        // Otherwise, the reuse below will just throw 401 without wiping all sessions
        jdbcTemplate.update("UPDATE refresh_tokens SET rotated_at = NOW() - INTERVAL '35 seconds' WHERE rotated_at IS NOT NULL");

        // 5. Reuse of revoked refresh token
        given().contentType(ContentType.JSON).body(new RefreshRequest(refreshToken1)).when().post("/api/v1/auth/refresh")
                .then().statusCode(401);

        // Even the new refresh token should be revoked (all sessions wiped out)
        given().contentType(ContentType.JSON).body(new RefreshRequest(newRefreshToken)).when().post("/api/v1/auth/refresh")
                .then().statusCode(401);

        // Log back in
        Response r7 = given().contentType(ContentType.JSON).body(new LoginRequest("user1@test.com", "NewPassword@123!")).when().post("/api/v1/auth/login");
        r7.then().statusCode(200);
        user1Token = r7.jsonPath().getString("data.accessToken");
    }

    private UUID register(RegisterRequest request) {
        return UUID.fromString(given().contentType(ContentType.JSON).body(request)
                .when().post("/api/v1/auth/register").then().statusCode(201)
                .extract().jsonPath().getString("data.attemptId"));
    }

    @Test
    @Order(2)
    void rateLimiter_returns429On6thLogin() {
        LoginRequest login = new LoginRequest("wrong@test.com", "Wrong@123!");
        for (int i = 0; i < 5; i++) {
            given().contentType(ContentType.JSON).body(login).when().post("/api/v1/auth/login")
                    .then().statusCode(401);
        }
        // 6th attempt -> 429
        given().contentType(ContentType.JSON).body(login).when().post("/api/v1/auth/login")
                .then().statusCode(429);
    }

    @Test
    @Order(3)
    void taskAccessDeniedAcrossTeams_and_OptimisticLocking_and_StatusTransitions() {
        // Setup: User1 gets their team ID
        Response t1 = given().header("Authorization", "Bearer " + user1Token).when().get("/api/v1/teams");
        t1.then().statusCode(200);
        team1Id = UUID.fromString(t1.jsonPath().getString("data[0].id"));

        // Setup: Create a project
        Response p1 = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON)
                .body(Map.of("name", "Project 1", "teamId", team1Id.toString()))
                .when().post("/api/v1/projects");
        p1.then().statusCode(201);
        UUID projectId = UUID.fromString(p1.jsonPath().getString("data.id"));

        // 1. Create a task in team 1
        CreateTaskRequest createReq = new CreateTaskRequest("Task 1", "Desc", projectId, user1Id, null, null, PriorityLevel.NORMAL, null, false, null, null);
        Response taskRes = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON)
                .body(createReq)
                .when().post("/api/v1/tasks");
        taskRes.then().statusCode(201);
        UUID taskId = UUID.fromString(taskRes.jsonPath().getString("data.id"));
        Long v = taskRes.jsonPath().getLong("data.version");

        // 2. User 2 tries to access Task 1
        given().header("Authorization", "Bearer " + user2Token)
                .when().get("/api/v1/tasks/" + taskId)
                .then().statusCode(404);

        // 3. Status transitions
        UpdateTaskRequest completeReq = new UpdateTaskRequest(null, null, null, null, null, null, null, TaskStatus.COMPLETED, null, null, null, null, v);
        Response statRes1 = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(completeReq)
                .when().patch("/api/v1/tasks/" + taskId);
        statRes1.then().statusCode(200);
        v = statRes1.jsonPath().getLong("data.version");

        // A drag from Done to In Review atomically reopens the task.
        UpdateTaskRequest reviewReq = new UpdateTaskRequest(null, null, null, null, null, null, null, TaskStatus.IN_REVIEW, null, null, null, null, v);
        Response reviewed = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(reviewReq)
                .when().patch("/api/v1/tasks/" + taskId);
        reviewed.then().statusCode(200).body("data.status", org.hamcrest.Matchers.equalTo("IN_REVIEW"))
                .body("data.reopenedCount", org.hamcrest.Matchers.equalTo(1));
        given().header("Authorization", "Bearer " + user1Token)
                .when().post("/api/v1/tasks/" + taskId + "/complete").then().statusCode(200);

        // Legacy COMPLETED -> REOPENED remains valid.
        Response reopenRes = given().header("Authorization", "Bearer " + user1Token)
                .when().post("/api/v1/tasks/" + taskId + "/reopen");
        reopenRes.then().statusCode(200);
        v = reopenRes.jsonPath().getLong("data.version");

        // 4. Optimistic locking: PATCH with stale version -> 409
        UpdateTaskRequest staleReq = new UpdateTaskRequest("Stale Edit", null, null, null, null, null, null, null, null, null, null, null, v - 1);
        given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(staleReq)
                .when().patch("/api/v1/tasks/" + taskId)
                .then().statusCode(409);
    }

    @Test
    @Order(4)
    void recurringTasks_and_CalendarReschedule_and_Attachments() {
        Response p1 = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON)
                .body(Map.of("name", "Project 2", "teamId", team1Id.toString()))
                .when().post("/api/v1/projects");
        UUID projectId = UUID.fromString(p1.jsonPath().getString("data.id"));

        // 1. Recurring complete creates next, delete cancels group
        CreateTaskRequest recReq = new CreateTaskRequest("Rec Task", null, projectId, user1Id, Instant.now(), null, PriorityLevel.NORMAL, null, true, "DAILY", null);
        Response recRes = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(recReq)
                .when().post("/api/v1/tasks");
        recRes.then().statusCode(201);
        UUID recTaskId = UUID.fromString(recRes.jsonPath().getString("data.id"));
        
        given().header("Authorization", "Bearer " + user1Token)
                .when().post("/api/v1/tasks/" + recTaskId + "/complete")
                .then().statusCode(200);
        
        Response pageRes = given().header("Authorization", "Bearer " + user1Token)
                .when().get("/api/v1/tasks?projectId=" + projectId);
        pageRes.then().statusCode(200);
        List<Map<String,Object>> tasks = pageRes.jsonPath().getList("data.content");
        
        UUID nextTaskId = null;
        for (Map<String,Object> t : tasks) {
            if ("PENDING".equals(t.get("status"))) {
                nextTaskId = UUID.fromString(t.get("id").toString());
            }
        }
        assertThat(nextTaskId).isNotNull();

        // Delete cancels occurrences
        given().header("Authorization", "Bearer " + user1Token)
                .when().delete("/api/v1/tasks/" + nextTaskId)
                .then().statusCode(200);
        
        // 2. Calendar range & reschedule
        CreateTaskRequest calReq = new CreateTaskRequest("Cal Task", null, projectId, user1Id, Instant.parse("2026-10-15T10:00:00Z"), null, PriorityLevel.NORMAL, null, false, null, null);
        Response calRes = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(calReq)
                .when().post("/api/v1/tasks");
        UUID calTaskId = UUID.fromString(calRes.jsonPath().getString("data.id"));
        
        RescheduleTaskRequest reschReq = new RescheduleTaskRequest(Instant.parse("2026-10-16T10:00:00Z"), null, false);
        Response reschedTaskRes = given().header("Authorization", "Bearer " + user1Token)
                .contentType(ContentType.JSON).body(reschReq)
                .when().patch("/api/v1/tasks/" + calTaskId + "/reschedule");
        reschedTaskRes.then().statusCode(200);
        assertThat(reschedTaskRes.jsonPath().getInt("data.snoozedCount")).isEqualTo(0);

        Response calList = given().header("Authorization", "Bearer " + user1Token)
                .when().get("/api/v1/calendar?teamId=" + team1Id + "&from=2026-10-01T00:00:00Z&to=2026-11-01T00:00:00Z");
        calList.then().statusCode(200);
        assertThat((List<?>) calList.jsonPath().getList("data")).isNotEmpty();

        // 3. Attachment upload, list, download, delete
        Response attRes = given().header("Authorization", "Bearer " + user1Token)
                .multiPart("file", "test.txt", "test content".getBytes(), "text/plain")
                .when().post("/api/v1/tasks/" + calTaskId + "/attachments");
        attRes.then().statusCode(200);

        Response listRes = given().header("Authorization", "Bearer " + user1Token)
                .when().get("/api/v1/tasks/" + calTaskId + "/attachments");
        listRes.then().statusCode(200);
        List<Map<String,Object>> attachments = listRes.jsonPath().getList("data");
        assertThat(attachments).hasSize(1);
        UUID attId = UUID.fromString(attachments.get(0).get("id").toString());

        Response dlRes = given().header("Authorization", "Bearer " + user1Token)
                .when().get("/api/v1/tasks/" + calTaskId + "/attachments/" + attId);
        dlRes.then().statusCode(200);
        assertThat(dlRes.getBody().asByteArray()).isEqualTo("test content".getBytes());

        given().header("Authorization", "Bearer " + user1Token)
                .when().delete("/api/v1/tasks/" + calTaskId + "/attachments/" + attId)
                .then().statusCode(200);
    }

    @Test
    @Order(5)
    void rateLimiter_payloadTooLarge() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 9000; i++) sb.append("a");
        String largeBody = "{\"email\":\"toolarge@test.com\",\"password\":\"" + sb.toString() + "\"}";
        
        given().contentType(ContentType.JSON)
                .body(largeBody)
                .when().post("/api/v1/auth/login")
                .then().statusCode(413);
    }

    @Test
    @Order(6)
    void rateLimiter_alternateContentType() {
        String body = "{\"email\":\"x@test.com\"}";
        given().contentType("application/problem+json")
                .body(body)
                .when().post("/api/v1/auth/forgot-password")
                .then().statusCode(200);
                
        given().contentType("application/problem+json")
                .body(body)
                .when().post("/api/v1/auth/forgot-password")
                .then().statusCode(200);
                
        given().contentType("application/problem+json")
                .body(body)
                .when().post("/api/v1/auth/forgot-password")
                .then().statusCode(429);
    }
}