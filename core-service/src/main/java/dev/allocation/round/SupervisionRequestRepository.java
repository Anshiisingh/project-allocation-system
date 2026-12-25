package dev.allocation.round;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SupervisionRequestRepository extends JpaRepository<SupervisionRequest, Long> {

    List<SupervisionRequest> findByRoundIdAndStudentIdOrderByIdDesc(long roundId, long studentId);

    List<SupervisionRequest> findByRoundIdAndStatusOrderById(long roundId,
                                                             SupervisionRequest.Status status);

    /** Oldest first, so that whoever asked first is read first. */
    @Query("""
            select r from SupervisionRequest r join fetch r.round
            where r.faculty.id = :facultyId and r.status = :status order by r.id""")
    List<SupervisionRequest> of(long facultyId, SupervisionRequest.Status status);

    boolean existsByRoundIdAndStudentIdAndStatusIn(long roundId, long studentId,
                                                   Collection<SupervisionRequest.Status> statuses);

    long countByFacultyIdAndStatus(long facultyId, SupervisionRequest.Status status);

    long countByStatus(SupervisionRequest.Status status);

    @Query("select r.round.id from SupervisionRequest r where r.id = :id and r.student.id = :studentId")
    Optional<Long> roundIdForStudent(long id, long studentId);

    @Query("select r.round.id from SupervisionRequest r where r.id = :id and r.faculty.id = :facultyId")
    Optional<Long> roundIdForFaculty(long id, long facultyId);
}
