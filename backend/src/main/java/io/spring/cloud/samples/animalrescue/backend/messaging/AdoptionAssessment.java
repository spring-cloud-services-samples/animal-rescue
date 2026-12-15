package io.spring.cloud.samples.animalrescue.backend.messaging;

import java.time.Instant;
import java.util.List;

/** Consumed from the adoption-assessments destination (produced by the adoption-assessor processor). */
public record AdoptionAssessment(Long requestId, int revision, String summary, String fit, String concern,
		List<String> flags, List<String> followUps, String model, Instant assessedAt) {
}
