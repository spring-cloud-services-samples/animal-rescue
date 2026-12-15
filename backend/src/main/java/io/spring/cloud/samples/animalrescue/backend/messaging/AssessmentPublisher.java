package io.spring.cloud.samples.animalrescue.backend.messaging;

import dev.openfeature.sdk.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import io.spring.cloud.samples.animalrescue.backend.domain.AdoptionRequest;
import io.spring.cloud.samples.animalrescue.backend.domain.Animal;

import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.stereotype.Component;

/**
 * Sends adoption requests to the Tanzu Data Flow pipeline. Best effort and off the request path: a missing
 * broker is logged and never fails or slows an adoption request.
 */
@Component
public class AssessmentPublisher {

	public static final String FLAG = "adoption-assessment";
	static final String DESTINATION = "adoption-requests";

	private static final Logger LOGGER = LoggerFactory.getLogger(AssessmentPublisher.class);

	private final StreamBridge streamBridge;
	private final Client flags;

	public AssessmentPublisher(StreamBridge streamBridge, Client flags) {
		this.streamBridge = streamBridge;
		this.flags = flags;
	}

	public void publish(AdoptionRequest request, Animal animal) {
		if (!flags.getBooleanValue(FLAG, false)) {
			return;
		}
		AdoptionRequestSubmitted message = new AdoptionRequestSubmitted(request.getId(), animal.getId(), animal.getName(),
				animal.getDescription(), request.getAdopterName(), request.getNotes(), request.getRevision());
		Mono.fromRunnable(() -> {
					if (!streamBridge.send(DESTINATION, message)) {
						LOGGER.warn("Adoption request {} was not accepted by the broker", request.getId());
					}
				})
				.subscribeOn(Schedulers.boundedElastic())
				.doOnError(e -> LOGGER.warn("Could not publish adoption request {} for assessment: {}", request.getId(), e.toString()))
				.onErrorResume(e -> Mono.empty())
				.subscribe();
	}
}
