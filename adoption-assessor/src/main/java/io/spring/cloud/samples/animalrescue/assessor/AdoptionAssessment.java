package io.spring.cloud.samples.animalrescue.assessor;

import java.time.Instant;
import java.util.List;

/** Message back to the backend. Advisory only: a human decides on the adoption. */
public record AdoptionAssessment(Long requestId, int revision, String summary, Fit fit, Concern concern,
		List<String> flags, List<String> followUps, String model, Instant assessedAt) {

	public enum Fit { STRONG, OK, WEAK }

	public enum Concern { NONE, LOW, HIGH }
}
