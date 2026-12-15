package io.spring.cloud.samples.animalrescue.assessor;

import java.util.List;

/** The part of the assessment the model is asked to produce (structured output). */
public record AssessmentDraft(String summary, AdoptionAssessment.Fit fit, AdoptionAssessment.Concern concern,
		List<String> flags, List<String> followUps) {
}
