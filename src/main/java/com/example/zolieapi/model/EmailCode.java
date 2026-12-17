package com.example.zolieapi.model;

import com.example.zolieapi.model.enums.EmailCodePurpose;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "email_codes")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmailCode {

    @Id
    private UUID id;

    private String email;

    private EmailCodePurpose purpose;

    private String codeHash;

    private short attempts;

    private Instant expiresAt;

    private Instant consumedAt;

    private Instant createdAt;
}
