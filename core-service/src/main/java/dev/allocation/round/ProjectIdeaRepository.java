package dev.allocation.round;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectIdeaRepository extends JpaRepository<ProjectIdea, Long> {

    List<ProjectIdea> findByRoundId(long roundId);

    Optional<ProjectIdea> findByRoundIdAndStudentId(long roundId, long studentId);
}
