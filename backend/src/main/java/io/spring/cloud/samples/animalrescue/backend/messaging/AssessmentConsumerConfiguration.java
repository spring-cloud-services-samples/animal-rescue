package io.spring.cloud.samples.animalrescue.backend.messaging;

import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.spring.cloud.samples.animalrescue.backend.domain.AssessmentStore;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Binds assessmentResult-in-0 to the adoption-assessments destination. Off unless adoption-assessment.consumer.enabled. */
@Configuration
@ConditionalOnProperty("adoption-assessment.consumer.enabled")
public class AssessmentConsumerConfiguration {

	private static final Logger LOGGER = LoggerFactory.getLogger(AssessmentConsumerConfiguration.class);

	@Bean
	Consumer<AdoptionAssessment> assessmentResult(AssessmentStore store) {
		return assessment -> {
			LOGGER.info("Received assessment for adoption request {} (revision {})", assessment.requestId(), assessment.revision());
			store.save(assessment).block();
		};
	}
}
