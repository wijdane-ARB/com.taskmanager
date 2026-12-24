package com.taskmanager.core.service.impl;

import com.taskmanager.core.dto.request.CreateTeamRequest;
import com.taskmanager.core.dto.request.TeamInviteRequest;
import com.taskmanager.core.dto.response.TeamInviteResponse;
import com.taskmanager.core.dto.response.TeamMemberResponse;
import com.taskmanager.core.dto.response.TeamResponse;
import com.taskmanager.core.entity.Team;
import com.taskmanager.core.entity.TeamInvite;
import com.taskmanager.core.entity.TeamMember;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.enums.InviteStatus;
import com.taskmanager.core.event.TeamMemberRemovedEvent;
import com.taskmanager.core.exception.ResourceNotFoundException;
import com.taskmanager.core.exception.ForbiddenException;
import com.taskmanager.core.repository.TeamInviteRepository;
import com.taskmanager.core.repository.TeamMemberRepository;
import com.taskmanager.core.repository.TeamRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.service.EmailService;
import com.taskmanager.core.service.TeamService;
import com.taskmanager.core.service.StorageDeletionQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Duration;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Access model: a user has access to a team iff they have a TeamMember row
 * for it (the owner is always inserted as a TeamMember at creation time —
 * see createTeam() — so there is exactly one membership check anywhere in
 * this class: hasTeamAccess()).
 *
 * Enumeration hardening: every read/mutate path that takes a teamId goes
 * through findTeamWithAccessOrThrow(), which collapses "team doesn't
 * exist" and "team exists but you're not a member" into the same 404.
 * Same principle as ProjectServiceImpl.findProjectOrThrow() and
 * validateInviteBelongsToCaller() below — never let an authenticated user
 * distinguish "not found" from "not yours" via status code or message.
 */
@Service
@Transactional(readOnly = true)
public class TeamServiceImpl implements TeamService {

    private final StorageDeletionQueue storageDeletions;

    private static final Logger log = LoggerFactory.getLogger(TeamServiceImpl.class);

    private final TeamRepository teamRepository;
    private final com.taskmanager.core.repository.ChatReadPositions chatReadPositions;
    private final TeamMemberRepository teamMemberRepository;
    private final TeamInviteRepository teamInviteRepository;
    private final UserRepository userRepository;
    private final com.taskmanager.core.repository.TaskRepository taskRepository;
    private final com.taskmanager.core.repository.ProjectRepository projectRepository;
    private final com.taskmanager.core.service.NotificationService notificationService;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;

    public TeamServiceImpl(
            TeamRepository teamRepository,
            com.taskmanager.core.repository.ChatReadPositions chatReadPositions,
            StorageDeletionQueue storageDeletions,
            TeamMemberRepository teamMemberRepository,
            TeamInviteRepository teamInviteRepository,
            UserRepository userRepository,
            com.taskmanager.core.repository.TaskRepository taskRepository,
            com.taskmanager.core.repository.ProjectRepository projectRepository,
            com.taskmanager.core.service.NotificationService notificationService,
            org.springframework.context.ApplicationEventPublisher eventPublisher
    ) {
        this.teamRepository = teamRepository;
        this.chatReadPositions = chatReadPositions;
        this.storageDeletions = storageDeletions;
        this.teamMemberRepository = teamMemberRepository;
        this.teamInviteRepository = teamInviteRepository;
        this.userRepository = userRepository;
        this.taskRepository = taskRepository;
        this.projectRepository = projectRepository;
        this.notificationService = notificationService;
        this.eventPublisher = eventPublisher;
    }

    // ── Create ────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public TeamResponse createTeam(UUID ownerId, CreateTeamRequest request) {
        User owner = findUserOrThrow(ownerId);

        Team team = new Team(request.name(), owner);
        if (request.edition() != null) team.setEdition(request.edition());
        Team saved = teamRepository.saveAndFlush(team);

        // Owner is also a TeamMember row — single source of truth for
        // membership queries, no separate "is this the owner" branch
        // needed anywhere downstream.
        teamMemberRepository.save(new TeamMember(saved, owner));

        // Create initial "Inbox" project for the new team
        com.taskmanager.core.entity.Project inbox = new com.taskmanager.core.entity.Project(
            "Inbox", 
            "Capture tasks that don't belong to a specific project yet.", 
            saved, 
            owner
        );
        inbox.setColor("#6366F1");
        inbox.setStatus(com.taskmanager.core.enums.ProjectStatus.ACTIVE);
        projectRepository.save(inbox);

        log.info("Team {} created by user {}", saved.getId(), ownerId);
        return TeamResponse.from(saved, 1L);
    }

    // ── Read ──────────────────────────────────────────────────────────────

    @Override
    public List<TeamResponse> getMyTeams(UUID userId) {
        List<UUID> teamIds = teamMemberRepository.findTeamIdsForUser(userId);
        if (teamIds.isEmpty()) return List.of();

        Map<UUID, Long> memberCountMap = teamMemberRepository.countMembersForTeams(teamIds);

        return teamRepository.findAllById(teamIds).stream()
                .map(t -> TeamResponse.from(t, memberCountMap.getOrDefault(t.getId(), 0L)))
                .toList();
    }

    @Override
    public TeamResponse getTeamById(UUID userId, UUID teamId) {
        Team team = findTeamWithAccessOrThrow(teamId, userId);
        long memberCount = teamMemberRepository.findByTeamIdOrderByJoinedAtAsc(teamId).size();
        return TeamResponse.from(team, memberCount);
    }

    @Override
    public Map<String, Long> getEnterpriseOverview(UUID userId, UUID teamId) {
        Team team = findTeamWithAccessOrThrow(teamId, userId);
        if (team.getEdition() != com.taskmanager.core.enums.WorkspaceEdition.ENTERPRISE ||
                !team.getOwner().getId().equals(userId)) {
            throw new ForbiddenException("Enterprise owner access required.");
        }
        var active = com.taskmanager.core.enums.TaskStatus.ACTIVE;
        var done = List.of(com.taskmanager.core.enums.TaskStatus.COMPLETED);
        return Map.of("active", taskRepository.countWorkspaceStatus(teamId, active),
                "inReview", taskRepository.countWorkspaceStatus(teamId, List.of(com.taskmanager.core.enums.TaskStatus.IN_REVIEW)),
                "completed", taskRepository.countWorkspaceStatus(teamId, done),
                "overdue", taskRepository.countWorkspaceOverdue(teamId, active, Instant.now()),
                "completedOnTime", taskRepository.countWorkspaceCompletedOnTime(teamId));
    }

    @Override
    public List<TeamMemberResponse> getMembers(UUID userId, UUID teamId) {
        Team team = findTeamWithAccessOrThrow(teamId, userId);

        return teamMemberRepository.findByTeamIdOrderByJoinedAtAsc(teamId).stream()
                .map(tm -> new TeamMemberResponse(
                        tm.getUser().getId(),
                        tm.getUser().getDisplayName(),
                        tm.getUser().getEmail(),
                        tm.getUser().getId().equals(team.getOwner().getId()),
                        tm.getJoinedAt()
                ))
                .toList();
    }

    @Override
    public Map<String, Object> getTeamSummary(UUID userId) {
        List<UUID> teamIds = teamMemberRepository.findTeamIdsForUser(userId);
                
        if (teamIds.isEmpty()) {
            return Map.of("activeTasks", 0, "inReviewTasks", 0, "completedTasks", 0, "overdueTasks", 0, "completionRate", 0, "unreadCounts", Map.of());
        }
        
        long activeTasks = taskRepository.countTasksForUserInTeamsByStatus(userId, teamIds,
                com.taskmanager.core.enums.TaskStatus.ACTIVE);
        long inReviewTasks = taskRepository.countTasksForUserInTeamsByStatus(userId, teamIds,
                List.of(com.taskmanager.core.enums.TaskStatus.IN_REVIEW));
        long completedTasks = taskRepository.countTasksForUserInTeamsByStatus(userId, teamIds, List.of(com.taskmanager.core.enums.TaskStatus.COMPLETED));
        long overdueTasks = taskRepository.countOverdueTasksForUserInTeams(userId, teamIds, java.time.Instant.now(), List.of(com.taskmanager.core.enums.TaskStatus.COMPLETED, com.taskmanager.core.enums.TaskStatus.CANCELLED));
        
        // Total tasks is active + completed (overdue is a subset of active tasks)
        long totalTasks = activeTasks + completedTasks;
        int completionRate = totalTasks > 0 ? (int) Math.round((double) completedTasks / totalTasks * 100) : 0;
        
        Map<String, Object> summary = new java.util.HashMap<>();
        summary.put("activeTasks", activeTasks);
        summary.put("inReviewTasks", inReviewTasks);
        summary.put("completedTasks", completedTasks);
        summary.put("overdueTasks", overdueTasks);
        summary.put("completionRate", completionRate);
        
        summary.put("unreadCounts", chatReadPositions.unreadByTeam(userId));

        return summary;
    }

    @Override
    @Transactional
    public TeamResponse updateTeam(UUID callerId, UUID teamId, String newName) {
        Team team = findTeamWithAccessOrThrow(teamId, callerId);
        if (!team.getOwner().getId().equals(callerId)) {
            throw new ForbiddenException("Only the team owner can rename the team.");
        }
        team.setName(newName);
        teamRepository.save(team);
        long memberCount = teamMemberRepository.countByTeamId(teamId);
        return TeamResponse.from(team, memberCount);
    }

    @Override
    @Transactional
    public void deleteTeam(UUID callerId, UUID teamId) {
        Team team = findTeamWithAccessOrThrow(teamId, callerId);
        if (!team.getOwner().getId().equals(callerId)) {
            throw new ForbiddenException("Only the team owner can delete the team.");
        }
        teamRepository.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found."));
        storageDeletions.enqueueTeam(teamId);
        teamRepository.delete(team);
        log.info("Team {} deleted by owner {}", teamId, callerId);
    }

    // ── Invites ───────────────────────────────────────────────────────────

    @Override
    @Transactional
    public TeamInviteResponse inviteMember(UUID inviterId, UUID teamId, TeamInviteRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (!hasTeamAccess(teamId, inviterId)) throw new ResourceNotFoundException("Team not found.");
        Team team = teamRepository.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found."));
        if (!team.getOwner().getId().equals(inviterId)) {
            throw new ForbiddenException("Only the team owner can invite members.");
        }
        Instant now = Instant.now();
        teamInviteRepository.expirePending(teamId, email, now);
        
        // Strip carriage returns/newlines to prevent SMTP header injection
        String cleanTeamName = team.getName().replaceAll("[\\r\\n]", "");
        
        User inviter = findUserOrThrow(inviterId);

        // No-op guard: already a member?
        userRepository.findByEmail(email).ifPresent(existing -> {
            if (teamMemberRepository.existsByTeamIdAndUserId(teamId, existing.getId())) {
                throw new IllegalStateException("This user is already a member of the team.");
            }
        });

        // No-op guard: pending invite already outstanding for this email?
        teamInviteRepository
                .findByTeamIdAndInvitedEmailIgnoreCaseAndStatus(teamId, email, InviteStatus.PENDING)
                .ifPresent(existing -> {
                    throw new IllegalStateException("An invite is already pending for this email.");
                });

        TeamInvite invite = new TeamInvite(team, email, inviter, now.plus(Duration.ofDays(7)));
        TeamInvite saved = teamInviteRepository.saveAndFlush(invite);

        log.info("Team {} invite sent to {} by user {}", teamId, email, inviterId);
        
        eventPublisher.publishEvent(new com.taskmanager.core.event.SendEmailEvent(
                email, inviter.getDisplayName(), cleanTeamName, com.taskmanager.core.event.SendEmailEvent.EmailType.TEAM_INVITE));

        // Create in-app notification if the user exists
        userRepository.findByEmail(email).ifPresent(invitee -> {
            notificationService.createNotification(
                invitee,
                "New Team Invite",
                inviter.getDisplayName() + " invited you to join " + cleanTeamName,
                "TEAM_INVITE"
            );
        });

        return TeamInviteResponse.from(saved);
    }

    @Override
    public List<TeamInviteResponse> getMyPendingInvites(UUID userId) {
        User user = findUserOrThrow(userId);
        return teamInviteRepository
                .findByInvitedEmailIgnoreCaseAndStatusAndExpiresAtAfter(user.getEmail(), InviteStatus.PENDING, Instant.now())
                .stream()
                .map(TeamInviteResponse::from)
                .toList();
    }

    @Override
    @Transactional
    public TeamResponse acceptInvite(UUID userId, UUID inviteId) {
        User user = findUserOrThrow(userId);
        TeamInvite invite = findInviteOrThrow(inviteId);

        validateInviteBelongsToCaller(invite, user);

        if (invite.getStatus() != InviteStatus.PENDING || !Instant.now().isBefore(invite.getExpiresAt())) {
            throw new IllegalStateException("This invite is no longer pending.");
        }

        Team team = invite.getTeam();

        if (!teamMemberRepository.existsByTeamIdAndUserId(team.getId(), userId)) {
            teamMemberRepository.save(new TeamMember(team, user));
        }

        invite.accept();
        teamInviteRepository.save(invite);

        log.info("User {} accepted invite to team {}", userId, team.getId());

        // Notify team owner
        notificationService.createNotification(
            team.getOwner(),
            "Invite Accepted",
            user.getDisplayName() + " has joined your team " + team.getName(),
            "TEAM_JOINED"
        );

        long memberCount = teamMemberRepository.findByTeamIdOrderByJoinedAtAsc(team.getId()).size();
        return TeamResponse.from(team, memberCount);
    }

    @Override
    @Transactional
    public void declineInvite(UUID userId, UUID inviteId) {
        User user = findUserOrThrow(userId);
        TeamInvite invite = findInviteOrThrow(inviteId);

        validateInviteBelongsToCaller(invite, user);

        if (invite.getStatus() != InviteStatus.PENDING || !Instant.now().isBefore(invite.getExpiresAt())) {
            throw new IllegalStateException("This invite is no longer pending.");
        }

        invite.decline();
        teamInviteRepository.save(invite);
        log.info("User {} declined invite {}", userId, inviteId);
    }

    // ── Membership management ────────────────────────────────────────────

    @Override
    @Transactional
    public void removeMember(UUID callerId, UUID teamId, UUID memberUserId) {
        Team team = findTeamWithAccessOrThrow(teamId, callerId); // 404 if not a member at all

        if (!team.getOwner().getId().equals(callerId)) {
            throw new ForbiddenException("Only the team owner can remove members.");
        }
        if (team.getOwner().getId().equals(memberUserId)) {
            throw new IllegalStateException("The team owner cannot be removed. Delete the team instead.");
        }

        int removed = teamMemberRepository.deleteByTeamIdAndUserId(teamId, memberUserId);
        taskRepository.unassignUserFromTeamTasks(memberUserId, teamId);
        if (removed > 0) {
            eventPublisher.publishEvent(new TeamMemberRemovedEvent(teamId, memberUserId));
            log.info("User {} removed from team {} by owner {}", memberUserId, teamId, callerId);
        }
    }

    // ── Access check ─────────────────────────────────────────────────────

    @Override
    public boolean hasTeamAccess(UUID teamId, UUID callerId) {
        return teamMemberRepository.existsByTeamIdAndUserId(teamId, callerId);
    }

    // ── Private helpers ──────────────────────────────────────────────────

    private void validateInviteBelongsToCaller(TeamInvite invite, User caller) {
        if (!invite.getInvitedEmail().equalsIgnoreCase(caller.getEmail())) {
            // Deliberately the same message as ResourceNotFoundException would
            // give — don't reveal that an invite exists for a different email.
            throw new ResourceNotFoundException("Invite not found.");
        }
    }

    private User findUserOrThrow(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));
    }

    private Team findTeamOrThrow(UUID teamId) {
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found: " + teamId));
    }

    /**
     * Team lookup + membership check collapsed into a single 404 — same
     * enumeration-hardening as ProjectServiceImpl.findProjectOrThrow().
     * Use this (not findTeamOrThrow + requireAccess separately) on every
     * path where "team doesn't exist" and "you're not on it" must be
     * indistinguishable to the caller.
     */
    private Team findTeamWithAccessOrThrow(UUID teamId, UUID callerId) {
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found."));
        if (!hasTeamAccess(teamId, callerId)) {
            throw new ResourceNotFoundException("Team not found.");
        }
        return team;
    }

    private TeamInvite findInviteOrThrow(UUID inviteId) {
        UUID teamId = teamInviteRepository.findTeamId(inviteId)
                .orElseThrow(() -> new ResourceNotFoundException("Invite not found."));
        teamRepository.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Invite not found."));
        return teamInviteRepository.findByIdForUpdate(inviteId)
                .orElseThrow(() -> new ResourceNotFoundException("Invite not found."));
    }
}
