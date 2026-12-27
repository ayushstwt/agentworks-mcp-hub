package com.ayushstwt.mcphub.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ayushstwt.mcphub.entity.AgentRun;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AgentRunRepository extends JpaRepository<AgentRun, Long>, JpaSpecificationExecutor<AgentRun> {

	Page<AgentRun> findByAgentId(Long agentId, Pageable pageable);

	/** Deciding, resuming, cancelling and expiring all start with this, so they cannot overlap. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from AgentRun r where r.id = :id")
	Optional<AgentRun> lockById(Long id);

	/** Paused runs with nothing left to decide. */
	@Query("""
			select r.id from AgentRunState s join s.run r
			where r.status = com.ayushstwt.mcphub.constants.RunStatus.AWAITING_APPROVAL and s.expiresAt > :now
			and not exists (select 1 from ApprovalRequest a where a.run.id = r.id
			and a.status = com.ayushstwt.mcphub.constants.ApprovalStatus.PENDING)
			order by s.id
			""")
	List<Long> findReadyToResume(Instant now, Limit limit);

	/** Paused runs that waited too long or have lost their state. */
	@Query("""
			select r.id from AgentRun r
			where r.status = com.ayushstwt.mcphub.constants.RunStatus.AWAITING_APPROVAL
			and not exists (select 1 from AgentRunState s where s.run.id = r.id and s.expiresAt > :now)
			""")
	List<Long> findExpired(Instant now);

	/** Ends runs that were started or resumed before the given time and never finished. */
	@Modifying
	@Query("""
			update AgentRun r set r.status = com.ayushstwt.mcphub.constants.RunStatus.FAILED,
			r.errorCode = :errorCode, r.finishedAt = :now, r.updatedOn = :now
			where r.status = com.ayushstwt.mcphub.constants.RunStatus.RUNNING and coalesce(r.runningSince, r.startedAt) < :before
			""")
	int failStale(Instant before, String errorCode, Instant now);

}
