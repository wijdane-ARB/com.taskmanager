package com.taskmanager.core;
import com.taskmanager.core.dto.request.*;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.enums.*;
import com.taskmanager.core.exception.*;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.service.*;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:h2:mem:workspace-editions",
  "spring.datasource.driver-class-name=org.h2.Driver",
  "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
  "spring.jpa.hibernate.ddl-auto=create-drop",
  "spring.flyway.enabled=false",
  "spring.datasource.password=fictional-db-only",
  "app.security.code-hmac-secret=fictional-hmac-key-only-1234567890",
  "spring.mail.password=fictional-smtp-only",
  "jwt.secret=fictional-jwt-signing-key-only-1234567890123456",
  "app.security.revocation-pub-sub=false",
  "app.storage.cleanup-enabled=false"
})
class WorkspaceEditionTest {
  @Autowired TeamService teams;
  @Autowired ProjectService projects;
  @Autowired TaskService tasks;
  @Autowired UserRepository users;
  @MockitoBean LettuceBasedProxyManager<byte[]> proxyManager;
  @MockitoBean EmailService mail;
  @MockitoBean StorageService storage;
  // Native chat-read table is Flyway-managed and absent in this H2 fixture.
  @MockitoBean com.taskmanager.core.repository.ChatReadPositions chatReadPositions;
  @MockitoBean(name="brokerMessagingTemplate") SimpMessagingTemplate messagingTemplate;
  private User user(){
    User u = new User("Fixture collaborator",UUID.randomUUID()+"@example.test","unused-hash");
    u.setEmailVerified(true); return users.saveAndFlush(u);
  }
  @Test void collaborationInviteCompletionAndRevocation(){
    var owner=user(); var peer=user();
    var shared=teams.createTeam(owner.getId(),new CreateTeamRequest("Shared"));
    assertThat(shared.edition()).isEqualTo(WorkspaceEdition.COLLABORATION);
    var personal=teams.createTeam(peer.getId(),new CreateTeamRequest("Private"));
    var invite=teams.inviteMember(owner.getId(),shared.id(),new TeamInviteRequest(peer.getEmail()));
    assertThat(teams.getMyPendingInvites(peer.getId())).extracting(x->x.id()).contains(invite.id());
    teams.acceptInvite(peer.getId(),invite.id());
    var project=projects.createProject(owner.getId(),new CreateProjectRequest(shared.id(),"Shared work",null,null));
    var task=tasks.createTask(owner.getId(),new CreateTaskRequest("Draft",null,project.id(),peer.getId(),Instant.now().plusSeconds(3600),null,PriorityLevel.NORMAL,null,false,null,null));
    assertThat(tasks.getTaskById(peer.getId(),task.id()).title()).isEqualTo("Draft");
    tasks.completeTask(peer.getId(),task.id());
    assertThat(tasks.getTaskById(owner.getId(),task.id()).status()).isEqualTo(TaskStatus.COMPLETED);
    assertThatThrownBy(()->teams.getTeamById(owner.getId(),personal.id())).isInstanceOf(ResourceNotFoundException.class);
    teams.removeMember(owner.getId(),shared.id(),peer.getId());
    assertThatThrownBy(()->tasks.getTaskById(peer.getId(),task.id())).isInstanceOf(ResourceNotFoundException.class);
    assertThat(teams.getTeamById(peer.getId(),personal.id()).id()).isEqualTo(personal.id());
  }
  @Test void enterpriseOverviewIsScopedToOwnerAndEdition(){
    var owner=user(); var employee=user(); var outsider=user();
    var org=teams.createTeam(owner.getId(),new CreateTeamRequest("Company",WorkspaceEdition.ENTERPRISE));
    assertThat(org.edition()).isEqualTo(WorkspaceEdition.ENTERPRISE);
    var small=teams.createTeam(owner.getId(),new CreateTeamRequest("Private"));
    teams.acceptInvite(employee.getId(),teams.inviteMember(owner.getId(),org.id(),new TeamInviteRequest(employee.getEmail())).id());
    var project=projects.createProject(owner.getId(),new CreateProjectRequest(org.id(),"Delivery",null,null));
    var task=tasks.createTask(owner.getId(),new CreateTaskRequest("Due",null,project.id(),employee.getId(),Instant.now().plusSeconds(3600),null,PriorityLevel.NORMAL,null,false,null,null));
    var review = tasks.updateTask(employee.getId(), task.id(), new UpdateTaskRequest(null,null,null,null,null,null,null,TaskStatus.IN_REVIEW,null,null,null,null,task.version()));
    assertThat(review.status()).isEqualTo(TaskStatus.IN_REVIEW);
    assertThat(teams.getEnterpriseOverview(owner.getId(),org.id())).containsEntry("active",1L).containsEntry("inReview",1L).containsEntry("completed",0L);
    assertThat(teams.getTeamSummary(employee.getId())).containsEntry("activeTasks",1L).containsEntry("inReviewTasks",1L);
    assertThatThrownBy(() -> tasks.updateTask(outsider.getId(),task.id(), new UpdateTaskRequest(null,null,null,null,null,null,null,TaskStatus.COMPLETED,null,null,null,null,review.version()))).isInstanceOf(ResourceNotFoundException.class);
    tasks.completeTask(employee.getId(),task.id());
    assertThat(teams.getEnterpriseOverview(owner.getId(),org.id())).containsEntry("completed",1L).containsEntry("completedOnTime",1L).containsEntry("active",0L).containsEntry("inReview",0L);
    assertThatThrownBy(()->teams.getEnterpriseOverview(employee.getId(),org.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(()->teams.getEnterpriseOverview(owner.getId(),small.id())).isInstanceOf(ForbiddenException.class);
    assertThatThrownBy(()->teams.getEnterpriseOverview(outsider.getId(),org.id())).isInstanceOf(ResourceNotFoundException.class);
  }
}

