package com.ayushstwt.mcphub.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.ayushstwt.mcphub.constants.ApprovalStatus;
import com.ayushstwt.mcphub.entity.ApprovalRequest;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {

	/** With the runs loaded. Uses fk(), because the path to the id would leave out the approvals of deleted agents. */
	@Query(value = """
			select a from ApprovalRequest a join fetch a.run r
			where a.status in :statuses and (:agentId is null or fk(r.agent) = :agentId)
			""", countQuery = """
			select count(a) from ApprovalRequest a join a.run r
			where a.status in :statuses and (:agentId is null or fk(r.agent) = :agentId)
			""")
	Page<ApprovalRequest> search(Collection<ApprovalStatus> statuses, Long agentId, Pageable pageable);

	List<ApprovalRequest> findByRunIdOrderById(Long runId);

	List<ApprovalRequest> findByRunIdAndStatusOrderById(Long runId, ApprovalStatus status);

	Optional<ApprovalRequest> findByRunIdAndStepSeqAndToolCallId(Long runId, int stepSeq, String toolCallId);

	@Query("select a.run.id from ApprovalRequest a where a.id = :id")
	Optional<Long> findRunId(Long id);

	long countByStatus(ApprovalStatus status);

	@Query("""
			select count(a) from ApprovalRequest a
			where a.run.agent.id = :agentId and a.status = com.ayushstwt.mcphub.constants.ApprovalStatus.PENDING
			""")
	long countPendingByAgentId(Long agentId);

	/** Lets only one transaction at a time count and add pending approvals. */
	@Query(value = "select cast(pg_advisory_xact_lock(7203115) as text)", nativeQuery = true)
	String lockCounting();

	/** Returns 0 if the approval is not valid or was used before. */
	@Modifying
	@Query("""
			update ApprovalRequest a set a.executedAt = :now, a.updatedOn = :now, a.version = a.version + 1
			where a.id = :id and a.status = com.ayushstwt.mcphub.constants.ApprovalStatus.APPROVED
			and a.executedAt is null
			""")
	int markExecuted(Long id, Instant now);

}
