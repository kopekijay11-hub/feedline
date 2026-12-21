package ca.feedline.repository;

import ca.feedline.domain.StoryCluster;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface StoryClusterRepository extends JpaRepository<StoryCluster, Long> {

    List<StoryCluster> findByLastSeenAtGreaterThanEqual(Instant cutoff);
}
