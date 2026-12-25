package dev.allocation.report;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ReportFileRepository extends JpaRepository<ReportFile, Long> {

    record Name(long reportId, String name) {
    }

    @Query("""
            select new dev.allocation.report.ReportFileRepository$Name(f.reportId, f.name)
            from ReportFile f where f.reportId in :reportIds""")
    List<Name> names(Collection<Long> reportIds);
}
