package com.example.zolieapi.model;

import com.example.zolieapi.model.id.MuteId;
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
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "mutes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Mute {

    @EmbeddedId
    private MuteId id;

    private boolean mutePosts;

    private boolean muteStories;

    private boolean muteNotes;

    @CreationTimestamp
    @Column(updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;
}
