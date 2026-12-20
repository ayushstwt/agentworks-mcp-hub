package com.ayushstwt.mcphub.registry;

import com.ayushstwt.mcphub.entity.McpServer;

/** Connects to a registered server and reads its tools. */
public interface McpServerConnector {

	/** Reports server problems in the result instead of throwing. Must not run in a transaction. */
	DiscoveryResult discover(McpServer server);

	/**
	 * Connects for several calls. The caller has to close the session. Must not run in a transaction.
	 *
	 * @throws McpConnectionException if the server cannot be used
	 */
	McpSession open(McpServer server);

}
