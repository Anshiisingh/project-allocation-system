package dev.allocation.people;

import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface FacultyRepository extends JpaRepository<Faculty, Long> {

    /** In a fixed order, so that a tie between two supervisors is always settled the same way. */
    @Override
    @Query("select f from Faculty f order by f.id")
    List<Faculty> findAll();

    /** Serialises everything that spends supervisor capacity, across all rounds. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Faculty f order by f.id")
    List<Faculty> lockAll();
}
