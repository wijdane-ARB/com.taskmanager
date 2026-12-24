package com.taskmanager.core.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "teams", indexes = @Index(name = "idx_teams_owner_id", columnList = "owner_id"))
public class Team {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(name = "edition", nullable = false, length = 20)
    private com.taskmanager.core.enums.WorkspaceEdition edition = com.taskmanager.core.enums.WorkspaceEdition.COLLABORATION;

    public com.taskmanager.core.enums.WorkspaceEdition getEdition() { return edition; }
    public void setEdition(com.taskmanager.core.enums.WorkspaceEdition edition) { this.edition = java.util.Objects.requireNonNull(edition); }

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Team() {}

    public Team(String name, User owner) {
        this.name = name;
        this.owner = owner;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public User getOwner() { return owner; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}