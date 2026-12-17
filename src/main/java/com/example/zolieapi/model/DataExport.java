package com.example.zolieapi.model;

import com.example.zolieapi.model.enums.DataExportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "data_exports")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DataExport {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private UUID userId;

    @Builder.Default
    private DataExportStatus status = DataExportStatus.QUEUED;

    private String objectKey;

    private Long sizeBytes;

    private short attempts;

    private String error;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant requestedAt;

    private Instant startedAt;

    private Instant completedAt;

    private Instant expiresAt;
}
