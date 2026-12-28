package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ToolRiskRequest(
		@Schema(example = "SAFE") @NotNull ToolRiskLevel riskLevel,
		@Schema(example = HASH_EXAMPLE, description = "The definitionHash of the tool as it was read and reviewed")
		@NotNull @Pattern(regexp = HASH, message = "must be 64 lowercase hexadecimal digits") String definitionHash) {

	static final String HASH = "[0-9a-f]{64}";

	static final String HASH_EXAMPLE = "3f1c9a5e7b2d4086a1c3e5f70918273645566778899aabbccddeeff001122334";

}
