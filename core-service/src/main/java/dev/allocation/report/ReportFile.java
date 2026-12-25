package dev.allocation.report;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** The document as it was uploaded. Kept apart from the report so that lists stay light. */
@Entity
public class ReportFile {

    @Id
    private Long reportId;
    private String name;
    private byte[] content;

    protected ReportFile() {
    }

    ReportFile(Long reportId, String name, byte[] content) {
        this.reportId = reportId;
        this.name = name;
        this.content = content;
    }

    public String getName() {
        return name;
    }

    public byte[] getContent() {
        return content;
    }
}
