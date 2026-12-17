package com.example.zolieapi.model;

import com.example.zolieapi.model.id.RestrictionId;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "restrictions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Restriction {

    @EmbeddedId
    private RestrictionId id;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;
}
