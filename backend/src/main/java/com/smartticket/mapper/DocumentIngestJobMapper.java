package com.smartticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartticket.entity.DocumentIngestJob;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface DocumentIngestJobMapper extends BaseMapper<DocumentIngestJob> {

    @Select("""
            SELECT * FROM document_ingest_job
            WHERE document_id = #{documentId}
              AND active_flag = 1
              AND status IN ('PENDING', 'RUNNING', 'RETRY_WAITING')
            ORDER BY create_time DESC
            LIMIT 1
            """)
    DocumentIngestJob selectActiveByDocumentId(@Param("documentId") Long documentId);

    @Select("""
            SELECT * FROM document_ingest_job
            WHERE active_flag = 1
              AND attempt_count < #{retryLimit}
              AND (
                  status = 'PENDING'
                  OR (status = 'RETRY_WAITING' AND (lease_until IS NULL OR lease_until <= #{now}))
                  OR (status = 'RUNNING' AND lease_until <= #{now})
              )
            ORDER BY create_time ASC
            LIMIT #{limit}
            """)
    List<DocumentIngestJob> selectClaimableJobs(@Param("now") LocalDateTime now,
                                                @Param("retryLimit") Integer retryLimit,
                                                @Param("limit") Integer limit);

    // A reclaimed attempt writes a different set of chunk IDs from the previous worker.
    @Update("""
            UPDATE document_ingest_job
            SET status = 'RUNNING',
                phase = #{phase},
                attempt_count = attempt_count + 1,
                lease_owner = #{workerId},
                lease_token = #{leaseToken},
                ingest_version = #{leaseToken},
                lease_until = #{leaseUntil},
                started_at = COALESCE(started_at, #{now}),
                update_time = #{now}
            WHERE id = #{id}
              AND active_flag = 1
              AND attempt_count < #{retryLimit}
              AND (
                  status = 'PENDING'
                  OR (status = 'RETRY_WAITING' AND (lease_until IS NULL OR lease_until <= #{now}))
                  OR (status = 'RUNNING' AND lease_until <= #{now})
              )
            """)
    int claimJob(@Param("id") Long id,
                 @Param("workerId") String workerId,
                 @Param("leaseToken") String leaseToken,
                 @Param("leaseUntil") LocalDateTime leaseUntil,
                 @Param("now") LocalDateTime now,
                 @Param("retryLimit") Integer retryLimit,
                 @Param("phase") String phase);

    @Update("""
            UPDATE document_ingest_job
            SET lease_until = #{leaseUntil},
                update_time = #{now}
            WHERE id = #{id}
              AND status = 'RUNNING'
              AND lease_owner = #{workerId}
              AND lease_token = #{leaseToken}
            """)
    int renewLease(@Param("id") Long id,
                   @Param("workerId") String workerId,
                   @Param("leaseToken") String leaseToken,
                   @Param("leaseUntil") LocalDateTime leaseUntil,
                   @Param("now") LocalDateTime now);
}
