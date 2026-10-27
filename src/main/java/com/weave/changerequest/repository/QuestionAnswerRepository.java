package com.weave.changerequest.repository;

import com.weave.changerequest.entity.QuestionAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface QuestionAnswerRepository extends JpaRepository<QuestionAnswer, UUID> {
}
