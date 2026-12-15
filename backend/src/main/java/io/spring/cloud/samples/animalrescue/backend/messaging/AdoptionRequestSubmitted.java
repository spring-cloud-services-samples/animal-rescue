package io.spring.cloud.samples.animalrescue.backend.messaging;

/** Published to the adoption-requests destination. No email address: the assessor does not need it. */
public record AdoptionRequestSubmitted(Long requestId, Long animalId, String animalName, String animalDescription,
		String adopterName, String notes, int revision) {
}
