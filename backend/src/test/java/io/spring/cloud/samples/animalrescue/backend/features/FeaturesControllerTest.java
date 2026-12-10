package io.spring.cloud.samples.animalrescue.backend.features;

import dev.openfeature.sdk.Client;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.when;

class FeaturesControllerTest {

	private final Client flags = Mockito.mock(Client.class);

	private final FeaturesController controller = new FeaturesController(flags);

	@Test
	void reportsChatEnabledWhenTheFlagIsOn() {
		when(flags.getBooleanValue("chat-enabled", true)).thenReturn(true);

		StepVerifier.create(controller.features())
			.expectNext(new FeaturesController.Features(true))
			.verifyComplete();
	}

	@Test
	void reportsChatDisabledWhenTheFlagIsOff() {
		when(flags.getBooleanValue("chat-enabled", true)).thenReturn(false);

		StepVerifier.create(controller.features())
			.expectNext(new FeaturesController.Features(false))
			.verifyComplete();
	}

}
