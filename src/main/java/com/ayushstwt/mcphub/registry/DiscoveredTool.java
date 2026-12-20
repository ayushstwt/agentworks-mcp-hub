package com.ayushstwt.mcphub.registry;

import java.util.Map;

/** A tool as read from a server, already within the stored length limits. */
public record DiscoveredTool(String name, String title, String description, boolean descriptionTruncated,
		Map<String, Object> inputSchema) {
}
