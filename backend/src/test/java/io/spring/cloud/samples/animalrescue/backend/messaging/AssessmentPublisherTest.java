package io.spring.cloud.samples.animalrescue.backend.messaging;

import dev.openfeature.sdk.Client;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.spring.cloud.samples.animalrescue.backend.domain.AdoptionRequest;
import io.spring.cloud.samples.animalrescue.backend.domain.Animal;

import org.springframework.cloud.stream.function.StreamBridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssessmentPublisherTest {

	private final StreamBridge streamBridge = Mockito.mock(StreamBridge.class);
	private final Client flags = Mockito.mock(Client.class);
	private final AssessmentPublisher publisher = new AssessmentPublisher(streamBridge, flags);

	private final AdoptionRequest request = new AdoptionRequest();
	private final Animal animal = new Animal();

	@BeforeEach
	void setUp() {
		request.setId(42L);
		request.setAdopterName("Pat");
		request.setEmail("pat@email.com");
		request.setNotes("We have a fenced yard");
		request.setRevision(2);
		animal.setId(7L);
		animal.setName("Rex");
		animal.setDescription("Rex is energetic");
	}

	@Test
	void publishesTheRequestWithoutTheEmailWhenTheFlagIsOn() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(true);
		when(streamBridge.send(eq("adoption-requests"), any())).thenReturn(true);

		publisher.publish(request, animal);

		ArgumentCaptor<Object> message = ArgumentCaptor.forClass(Object.class);
		verify(streamBridge, timeout(2000)).send(eq("adoption-requests"), message.capture());
		assertThat(message.getValue()).isEqualTo(new AdoptionRequestSubmitted(42L, 7L, "Rex", "Rex is energetic", "Pat",
				"We have a fenced yard", 2));
		assertThat(message.getValue().toString()).doesNotContain("pat@email.com");
	}

	@Test
	void doesNothingWhenTheFlagIsOff() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(false);

		publisher.publish(request, animal);

		verify(streamBridge, after(300).never()).send(any(String.class), any());
	}

	@Test
	void aBrokerFailureNeverReachesTheCaller() {
		when(flags.getBooleanValue("adoption-assessment", false)).thenReturn(true);
		when(streamBridge.send(eq("adoption-requests"), any())).thenThrow(new IllegalStateException("broker down"));

		publisher.publish(request, animal);

		verify(streamBridge, timeout(2000)).send(eq("adoption-requests"), any());
	}
}
