package com.ayushstwt.mcphub.entity;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.Hibernate;

/**
 * Id, timestamps and flags shared by all entities. Each entity needs its own
 * {@code @SQLRestriction("is_deleted = false")} to hide soft-deleted rows.
 */
@Getter
@Setter
@MappedSuperclass
public abstract class BaseEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "created_on", nullable = false, updatable = false)
	private Instant createdOn;

	@Column(name = "updated_on", nullable = false)
	private Instant updatedOn;

	@JsonIgnore
	@Column(name = "is_active", nullable = false)
	private boolean active = true;

	@JsonIgnore
	@Column(name = "is_deleted", nullable = false)
	private boolean deleted;

	@PrePersist
	protected void onCreate() {
		createdOn = Instant.now();
		updatedOn = createdOn;
	}

	@PreUpdate
	protected void onUpdate() {
		updatedOn = Instant.now();
	}

	@JsonIgnore
	public boolean isNew() {
		return id == null;
	}

	/** Equal if saved under the same id. Unsaved entities are only equal to themselves. */
	@Override
	public final boolean equals(Object other) {
		return this == other || (other instanceof BaseEntity that && getId() != null && getId().equals(that.getId())
				&& Hibernate.getClass(this) == Hibernate.getClass(that));
	}

	/** Constant per type, so it does not change when the id is assigned. */
	@Override
	public final int hashCode() {
		return Hibernate.getClass(this).hashCode();
	}

}
