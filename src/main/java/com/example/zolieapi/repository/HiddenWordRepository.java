package com.example.zolieapi.repository;

import com.example.zolieapi.model.HiddenWord;
import com.example.zolieapi.model.id.HiddenWordId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface HiddenWordRepository extends JpaRepository<HiddenWord, HiddenWordId> {

    @Query(value = "select word from hidden_words where user_id = :userId order by created_at, word", nativeQuery = true)
    List<String> findWords(UUID userId);

    @Modifying
    @Query(value = "delete from hidden_words where user_id = :userId", nativeQuery = true)
    void deleteAllOf(UUID userId);

    @Modifying
    @Query(value = "insert into hidden_words (user_id, word) values (:userId, :word) on conflict do nothing",
            nativeQuery = true)
    void insert(UUID userId, String word);

    @Query(value = "select hide_offensive_words from users where id = :userId", nativeQuery = true)
    boolean hidesOffensiveWords(UUID userId);

    @Modifying
    @Query(value = "update users set hide_offensive_words = :hide where id = :userId", nativeQuery = true)
    void setHideOffensiveWords(UUID userId, boolean hide);
}
