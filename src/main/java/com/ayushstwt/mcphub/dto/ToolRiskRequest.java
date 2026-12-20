package com.ayushstwt.mcphub.dto;

import com.ayushstwt.mcphub.constants.ToolRiskLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record ToolRiskRequest(@Schema(example = "SAFE") @NotNull ToolRiskLevel riskLevel) {
}
