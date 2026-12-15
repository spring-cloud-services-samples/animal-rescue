package io.spring.cloud.samples.animalrescue.assessor;

/** Message from the backend. Deliberately carries no email address: the assessor does not need it. */
public record AdoptionRequestSubmitted(Long requestId, Long animalId, String animalName, String animalDescription,
		String adopterName, String notes, int revision) {
}
