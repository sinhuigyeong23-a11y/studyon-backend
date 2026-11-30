package com.studyon.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.studyon.domain.Lecture;

public interface LectureRepository extends JpaRepository<Lecture, Long> {

    List<Lecture> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Lecture> findByIdAndUserId(Long id, Long userId);
}
