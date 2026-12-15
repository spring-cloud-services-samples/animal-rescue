package io.spring.cloud.samples.animalrescue.assessor;

import java.time.Instant;
import java.util.List;

/** Message back to the backend. Advisory only: a human decides on the adoption. */
public record AdoptionAssessment(Long requestId, int revision, String summary, Fit fit, Concern concern,
		List<String> flags, List<String> followUps, String model, Instant assessedAt) {

	/** UNKNOWN: the model's reply could not be used, so nothing is claimed either way. */
	public enum Fit { STRONG, OK, WEAK, UNKNOWN }

	public enum Concern { NONE, LOW, HIGH, UNKNOWN }
}
