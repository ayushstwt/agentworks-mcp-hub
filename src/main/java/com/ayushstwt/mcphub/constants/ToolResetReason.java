package com.ayushstwt.mcphub.constants;

/** Why the hub set a classified tool back to UNCLASSIFIED. */
public enum ToolResetReason {

	/** Noticed when the server was refreshed. */
	DEFINITION_CHANGED,

	/** Noticed when an agent run connected to the server. */
	DEFINITION_CHANGED_AT_RUN_START,

	/** The base URL, the endpoint path or the header name of the server changed. */
	DESTINATION_CHANGED

}
