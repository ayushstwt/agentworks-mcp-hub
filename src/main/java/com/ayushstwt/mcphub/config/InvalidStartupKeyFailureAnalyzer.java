package com.ayushstwt.mcphub.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

public class InvalidStartupKeyFailureAnalyzer extends AbstractFailureAnalyzer<InvalidStartupKeyException> {

	@Override
	protected FailureAnalysis analyze(Throwable rootFailure, InvalidStartupKeyException cause) {
		return new FailureAnalysis(cause.getMessage(), cause.getAction(), cause);
	}

}
