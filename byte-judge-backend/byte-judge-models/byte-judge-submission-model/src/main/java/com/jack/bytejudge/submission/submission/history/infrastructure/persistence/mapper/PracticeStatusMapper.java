package com.jack.bytejudge.submission.submission.history.infrastructure.persistence.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;
import java.util.Set;

/** All reads are scoped to the session user and include only accepted formal submissions. */
@Mapper
public interface PracticeStatusMapper {

    @Select("SELECT DISTINCT effectiveVerdict FROM submission WHERE userId = #{userId} AND problemId = #{problemId}")
    Set<String> verdictsFor(@Param("userId") long userId, @Param("problemId") long problemId);

    @Select("SELECT DISTINCT problemId FROM submission WHERE userId = #{userId}")
    Set<Long> problemIdsWithAny(@Param("userId") long userId);

    @Select("SELECT DISTINCT problemId FROM submission WHERE userId = #{userId} AND effectiveVerdict = 'AC'")
    Set<Long> problemIdsWithAc(@Param("userId") long userId);
}
