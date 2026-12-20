package com.ayushstwt.mcphub.entity;

import java.time.Instant;

import com.ayushstwt.mcphub.constants.McpProtocol;
import com.ayushstwt.mcphub.constants.McpServerStatus;
import com.ayushstwt.mcphub.constants.McpTransportType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

@Getter
@Setter
@Entity
@Table(name = "mcp_server")
@SQLRestriction("is_deleted = false")
public class McpServer extends BaseEntity {

	@Version
	@Column(nullable = false)
	private long version;

	@Column(nullable = false, length = 120)
	private String name;

	@Column(nullable = false, length = 63)
	private String slug;

	@Column(name = "base_url", nullable = false, length = 2048)
	private String baseUrl;

	@Column(name = "endpoint_path", nullable = false, length = 512)
	private String endpointPath;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private McpTransportType transport;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private McpProtocol protocol;

	@Column(name = "auth_header_name", length = 100)
	private String authHeaderName;

	@Column(name = "auth_secret_encrypted", columnDefinition = "text")
	private String authSecretEncrypted;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private McpServerStatus status = McpServerStatus.NEVER_CHECKED;

	@Column(name = "last_checked_at")
	private Instant lastCheckedAt;

	@Column(name = "last_error")
	private String lastError;

	@Column(name = "discovery_complete", nullable = false)
	private boolean discoveryComplete;

}
