package ca.feedline.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "cluster_bank_versions")
public class ClusterBankVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cluster_id", nullable = false)
    private long clusterId;

    @Column(name = "banked_at", nullable = false)
    private Instant bankedAt;

    @Column(name = "representative_item_id")
    private Long representativeItemId;

    @Column(name = "representative_title", columnDefinition = "TEXT")
    private String representativeTitle;

    @Column(name = "cluster_created_at")
    private Instant clusterCreatedAt;

    @Column(name = "first_seen_at", nullable = false)
    private Instant firstSeenAt;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "member_count", nullable = false)
    private int memberCount;

    @Column(name = "state_hash", nullable = false, length = 64)
    private String stateHash;

    @Column(name = "vanished", nullable = false)
    private boolean vanished;

    @Column(name = "payload", columnDefinition = "TEXT", nullable = false)
    private String payload;

    public ClusterBankVersion() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public long getClusterId() {
        return clusterId;
    }

    public void setClusterId(long clusterId) {
        this.clusterId = clusterId;
    }

    public Instant getBankedAt() {
        return bankedAt;
    }

    public void setBankedAt(Instant bankedAt) {
        this.bankedAt = bankedAt;
    }

    public Long getRepresentativeItemId() {
        return representativeItemId;
    }

    public void setRepresentativeItemId(Long representativeItemId) {
        this.representativeItemId = representativeItemId;
    }

    public String getRepresentativeTitle() {
        return representativeTitle;
    }

    public void setRepresentativeTitle(String representativeTitle) {
        this.representativeTitle = representativeTitle;
    }

    public Instant getClusterCreatedAt() {
        return clusterCreatedAt;
    }

    public void setClusterCreatedAt(Instant clusterCreatedAt) {
        this.clusterCreatedAt = clusterCreatedAt;
    }

    public Instant getFirstSeenAt() {
        return firstSeenAt;
    }

    public void setFirstSeenAt(Instant firstSeenAt) {
        this.firstSeenAt = firstSeenAt;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public void setLastSeenAt(Instant lastSeenAt) {
        this.lastSeenAt = lastSeenAt;
    }

    public int getMemberCount() {
        return memberCount;
    }

    public void setMemberCount(int memberCount) {
        this.memberCount = memberCount;
    }

    public String getStateHash() {
        return stateHash;
    }

    public void setStateHash(String stateHash) {
        this.stateHash = stateHash;
    }

    public boolean isVanished() {
        return vanished;
    }

    public void setVanished(boolean vanished) {
        this.vanished = vanished;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }
}
