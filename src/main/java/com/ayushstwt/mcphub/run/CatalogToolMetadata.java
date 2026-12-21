package com.ayushstwt.mcphub.run;

import com.ayushstwt.mcphub.constants.ToolRiskLevel;

import org.springframework.ai.tool.metadata.ToolMetadata;

/** Tells Spring AI the risk level that the catalog has for a tool. */
public record CatalogToolMetadata(ToolRiskLevel riskLevel) implements ToolMetadata {

	@Override
	public boolean requiresConfirmation() {
		return riskLevel != ToolRiskLevel.SAFE;
	}

}
