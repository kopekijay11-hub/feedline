package ca.feedline.repository;

import ca.feedline.domain.ClusterBankVersion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ClusterBankVersionRepository extends JpaRepository<ClusterBankVersion, Long> {

    Optional<ClusterBankVersion> findTopByClusterIdOrderByBankedAtDesc(long clusterId);

    @Query("select distinct v.clusterId from ClusterBankVersion v")
    List<Long> findBankedClusterIds();

    long countByVanishedFalse();
}
