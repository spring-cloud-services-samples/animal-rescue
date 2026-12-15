package io.spring.cloud.samples.animalrescue.assessor;

import java.time.Clock;
import java.util.function.Function;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** A Spring Cloud Stream processor: the single Function bean is bound to input/output by Tanzu Data Flow. */
@SpringBootApplication
public class AdoptionAssessorApplication {

	public static void main(String[] args) {
		SpringApplication.run(AdoptionAssessorApplication.class, args);
	}

	@Bean
	AdoptionAssessor adoptionAssessor(ChatModel chatModel, @Value("${spring.ai.openai.chat.options.model}") String model) {
		return new AdoptionAssessor(ChatClient.create(chatModel), model, Clock.systemUTC());
	}

	@Bean
	Function<AdoptionRequestSubmitted, AdoptionAssessment> assess(AdoptionAssessor assessor) {
		return assessor::assess;
	}
}
