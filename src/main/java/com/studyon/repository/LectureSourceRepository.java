package com.studyon.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.studyon.domain.LectureSource;

public interface LectureSourceRepository extends JpaRepository<LectureSource, Long> {

    Optional<LectureSource> findByLectureId(Long lectureId);
}
