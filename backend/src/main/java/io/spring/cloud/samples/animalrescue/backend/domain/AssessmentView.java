package io.spring.cloud.samples.animalrescue.backend.domain;

import java.time.Instant;
import java.util.List;

/** What the API shows for an adoption request. status is PENDING until the pipeline has assessed the current revision. */
public record AssessmentView(String status, String summary, String fit, String concern, List<String> flags,
		List<String> followUps, Instant assessedAt) {

	public static final String PENDING = "PENDING";
	public static final String ASSESSED = "ASSESSED";

	public static AssessmentView pending() {
		return new AssessmentView(PENDING, null, null, null, List.of(), List.of(), null);
	}
}
